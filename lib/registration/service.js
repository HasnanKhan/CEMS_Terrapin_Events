import { headers } from 'next/headers'
import { audit, auditAccessDenied, currentSessionHash, requireRateLimit, requireRole } from '../auth.js'
import { eventsPerPage } from '../catalog/service.js'
import { query } from '../db.js'
import { setEventCapacity } from '../event/repository.js'
import { eventTiming, eventTransaction, ownerOnly } from '../event/seat-lock.js'
import { Problem, formText, integer, optionalId } from '../input.js'
import { notify } from '../notification/service.js'
import { clientIp } from '../rate-limit.js'
import { springRegistrationEnabled, springRegistrationRead, springSeatChange } from '../spring-registration.js'
import {
  cancelActiveRegistration, countStatus, findRegistration, findRegistrationTarget, findRegistrations, findRoster,
  findRosterEvents, insertRegistration, promoteWaiting
} from './repository.js'

export async function registrations(user) {
  if (springRegistrationEnabled()) return readRegistration(user, { view: 'mine' })
  return findRegistrations(user.id)
}

export async function registration(user, id) {
  if (springRegistrationEnabled()) return readRegistration(user, { view: 'mine-for-event', eventId: id })
  return findRegistration(user.id, id)
}

async function readRegistration(user, request) {
  const result = await springRegistrationRead({ ...request, viewerId: user.id }, await currentSessionHash())
  const rows = result?.rows ?? []
  return { rows, rowCount: rows.length }
}

export async function rosterEvents(user, page) {
  await requireRole(user, ['administrator'], 'roster_list', null)
  if (springRegistrationEnabled()) return readRegistration(user, { view: 'roster-list', page })
  return findRosterEvents(user.id, page, eventsPerPage)
}

export async function roster(id, user) {
  if (springRegistrationEnabled()) {
    const result = user && await springRegistrationRead({ view: 'roster', eventId: id, viewerId: user.id }, await currentSessionHash())
    if (result) return result
    await audit({ query }, user, 'roster_view', id, 'denied')
    return null
  }
  const administrator = user?.roles.includes('administrator') ?? false
  const organizer = user?.roles.includes('organizer') ?? false
  // Evaluate access and read personal data in the same PostgreSQL statement.
  const { rows } = await findRoster(id, user?.id ?? null, administrator, organizer)
  if (!rows.length) {
    await audit({ query }, user, 'roster_view', id, 'denied')
    return null
  }
  const { id: eventId, title, starts_at, status } = rows[0]
  return {
    event: { id: eventId, title, starts_at, status },
    rows: rows.filter(row => row.registration_status !== null)
      .map(({ name, email, registration_status, created_at }) => ({ name, email, status: registration_status, created_at }))
  }
}

async function promote(db, event, seats) {
  if (seats <= 0) return
  const { rows } = await promoteWaiting(db, event.id, seats)
  for (const { account_id } of rows) {
    await notify(db, event, account_id, 'promoted', `A seat opened for ${event.title}. You’re confirmed.`)
  }
}

async function changeSpringSeats(user, change) {
  return springSeatChange(change, user.sessionHash, clientIp(await headers()))
}

export async function updateCapacity(user, target, form) {
  await requireRole(user, ['organizer'], 'capacity', optionalId(target))
  const id = integer(target)
  if (springRegistrationEnabled()) {
    const capacity = integer(formText(form, 'capacity'))
    return (await changeSpringSeats(user, { action: 'capacity', id, capacity })).message
  }
  const result = await eventTransaction(user, 'organizer', 'capacity', id, async (db, event) => {
    if (!await ownerOnly(db, user, event, 'capacity')) return null
    if (!(await eventTiming(db, event)).future) throw new Problem('This event has already started.')
    const capacity = integer(formText(form, 'capacity'))
    const confirmed = await countStatus(db, id, 'confirmed')
    if (event.status !== 'published' || capacity < confirmed || capacity > event.venue_capacity) {
      throw new Problem('For published events, capacity must fit the venue and cover all confirmed registrations.')
    }
    await setEventCapacity(db, id, capacity)
    await promote(db, event, capacity - confirmed)
    return 'Capacity updated.'
  })
  if (!result) throw new Problem('You do not own this event.')
  return result
}

async function requireRegistrationAccess(user, target, action) {
  const id = optionalId(target)
  await requireRole(user, ['attendee'], action, id)
  await requireRateLimit('registration', user.id, user, action, id)
  return integer(target)
}

export async function register(user, target) {
  const action = 'registration_create'
  const id = await requireRegistrationAccess(user, target, action)
  if (springRegistrationEnabled()) return changeSpringSeats(user, { action: 'register', id })
  return eventTransaction(user, 'attendee', action, id, async (db, event) => {
    const { future, open } = await eventTiming(db, event)
    if (event.status !== 'published' || !future || !open) {
      throw new Problem('Registration is closed.', { status: 422, code: 'REGISTRATION_CLOSED' })
    }
    const status = await countStatus(db, id, 'confirmed') < event.capacity ? 'confirmed' : 'waitlisted'
    const registrationId = await insertRegistration(db, id, user.id, status)
    if (!registrationId) {
      throw new Problem('You already have a registration for this event.', { status: 409, code: 'DUPLICATE_REGISTRATION' })
    }
    if (status === 'confirmed') {
      await notify(db, event, user.id, 'confirmed', `You’re registered for ${event.title}.`)
      return { id: registrationId, status, message: 'Your seat is confirmed.' }
    }
    const position = await countStatus(db, id, 'waitlisted')
    await notify(db, event, user.id, 'waitlisted', `You joined the waitlist for ${event.title} at position ${position}.`)
    return { id: registrationId, status, position, message: `You joined the waitlist at position ${position}.` }
  })
}

export async function cancelRegistration(user, target, expectedStatus = null) {
  const action = 'registration_cancel'
  const id = await requireRegistrationAccess(user, target, action)
  if (springRegistrationEnabled()) return changeSpringSeats(user, { action: 'cancel', id, expectedStatus })
  const { rows: [registration] } = await findRegistrationTarget(id)
  if (!registration) throw new Problem('Registration does not exist.', { status: 404, code: 'NOT_FOUND' })
  if (registration.account_id !== user.id) {
    await auditAccessDenied(user, action, id)
    throw new Problem('You do not have permission for this action.', { status: 403, code: 'ACCESS_DENIED' })
  }
  return eventTransaction(user, 'attendee', action, registration.event_id, async (db, event) => {
    if (event.status !== 'published' || !(await eventTiming(db, event)).future) {
      throw new Problem('This event has already started.', { status: 422, code: 'REGISTRATION_CLOSED' })
    }
    const cancelled = await cancelActiveRegistration(db, event.id, user.id, id, expectedStatus)
    if (!cancelled) {
      const message = expectedStatus
        ? 'This registration has changed. Refresh the page to review it.'
        : 'You have no active registration for this event.'
      throw new Problem(message, { status: 409, code: 'INVALID_STATE_TRANSITION' })
    }
    if (cancelled.status === 'confirmed') await promote(db, event, 1)
    const wasWaiting = cancelled.status === 'waitlisted'
    await notify(db, event, user.id, 'cancelled', wasWaiting
      ? `You left the waitlist for ${event.title}.`
      : `Your registration for ${event.title} was cancelled.`)
    return {
      id: cancelled.id,
      status: 'cancelled',
      message: wasWaiting ? 'You left the waitlist.' : 'Registration cancelled.'
    }
  })
}
