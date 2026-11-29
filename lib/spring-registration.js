import { Problem, optionalId } from './input.js'
import { springJson, springOrigin } from './spring-http.js'

const hexDigest = /^[0-9a-f]{64}$/
const errors = new Map([
  ['SESSION_ENDED', [401, 'AUTHENTICATION_REQUIRED', 'Your session ended. Please sign in again.']],
  ['ACCESS_DENIED', [403, 'ACCESS_DENIED', 'You do not have permission for this action.']],
  ['NOT_OWNER', [403, 'ACCESS_DENIED', 'You do not own this event.']],
  ['REGISTRATION_MISSING', [404, 'NOT_FOUND', 'Registration does not exist.']],
  ['EVENT_MISSING', [404, 'NOT_FOUND', 'Event does not exist.']],
  ['EVENT_BUSY', [503, 'EVENT_BUSY', 'This event is busy. Try again.']],
  ['REGISTRATION_CLOSED', [422, 'REGISTRATION_CLOSED', 'Registration is closed.']],
  ['CANCELLATION_CLOSED', [422, 'REGISTRATION_CLOSED', 'This event has already started.']],
  ['STATE_CHANGED', [409, 'INVALID_STATE_TRANSITION', 'This registration has changed. Refresh the page to review it.']],
  ['NO_ACTIVE_REGISTRATION', [409, 'INVALID_STATE_TRANSITION', 'You have no active registration for this event.']],
  ['DUPLICATE_REGISTRATION', [409, 'DUPLICATE_REGISTRATION', 'You already have a registration for this event.']],
  ['EVENT_STARTED', [400, 'VALIDATION_FAILED', 'This event has already started.']],
  ['BAD_CAPACITY', [400, 'VALIDATION_FAILED', 'For published events, capacity must fit the venue and cover all confirmed registrations.']],
  ['INVALID_REQUEST', [400, 'VALIDATION_FAILED', 'Enter a valid registration change.']]
])

export function springRegistrationEnabled() {
  return Boolean(process.env.SPRING_REGISTRATION_URL || process.env.SPRING_REGISTRATION_SERVICE_TOKEN)
}

function registrationResult(change, httpStatus, data) {
  const { action } = change
  const id = optionalId(data?.id)
  if (action === 'register' && httpStatus === 201 && id) {
    if (data.result === 'CONFIRMED' && data.status === 'confirmed') {
      return { id, status: 'confirmed', message: 'Your seat is confirmed.' }
    }
    if (data.result === 'WAITLISTED' && data.status === 'waitlisted' && Number.isInteger(data.position) && data.position > 0) {
      return { id, status: 'waitlisted', position: data.position, message: `You joined the waitlist at position ${data.position}.` }
    }
  }
  if (action === 'cancel' && httpStatus === 200 && id === change.id && data.status === 'cancelled') {
    if (data.result === 'CANCELLED') return { id, status: 'cancelled', message: 'Registration cancelled.' }
    if (data.result === 'LEFT_WAITLIST') return { id, status: 'cancelled', message: 'You left the waitlist.' }
  }
  if (action === 'capacity' && httpStatus === 200 && data?.result === 'CAPACITY_UPDATED') {
    return { message: 'Capacity updated.' }
  }
  throw new Error('Invalid Spring registration response')
}

async function registrationRequest(path, payload, sessionHash, sourceIp, maxBytes) {
  const { SPRING_REGISTRATION_URL, SPRING_REGISTRATION_BINDING_URL, SPRING_REGISTRATION_SERVICE_TOKEN: token } = process.env
  const origin = SPRING_REGISTRATION_URL || SPRING_REGISTRATION_BINDING_URL || process.env.SPRING_BACKEND_URL
  if (!hexDigest.test(token) || !hexDigest.test(sessionHash)) throw new Error('Invalid registration credentials')
  const headers = {
    Accept: 'application/json',
    Authorization: 'Bearer ' + token,
    'Content-Type': 'application/json',
    'X-CEMS-Session-Hash': sessionHash
  }
  if (sourceIp) headers['X-CEMS-Source-IP'] = sourceIp
  const response = await fetch(new URL(path, springOrigin(origin)), {
    method: 'POST',
    headers,
    body: JSON.stringify(payload),
    cache: 'no-store',
    credentials: 'omit',
    redirect: 'error',
    signal: AbortSignal.timeout(20_000)
  })
  return { status: response.status, data: await springJson(response, maxBytes) }
}

export async function springSeatChange(change, sessionHash, sourceIp) {
  let failure
  try {
    const { status, data } = await registrationRequest('/internal/registration/seat-change', change, sessionHash, sourceIp, 1024)
    failure = errors.get(data?.result)
    if (failure?.[0] !== status) return registrationResult(change, status, data)
  } catch {
    throw new Problem('Could not be confirmed, please try again.', {
      status: 503, code: 'SERVICE_UNAVAILABLE'
    })
  }
  const [status, code, message] = failure
  throw new Problem(message, { status, code })
}

function date(value) {
  const parsed = new Date(value)
  if (typeof value !== 'string' || Number.isNaN(parsed.getTime())) throw new Error('Invalid registration date')
  return parsed
}

export async function springRegistrationRead(query, sessionHash) {
  if (!sessionHash) return null
  try {
    const { status, data } = await registrationRequest('/internal/registration/read', query, sessionHash, null, 4 * 1024 * 1024)
    if ((status === 401 && data?.result === 'SESSION_ENDED') || (status === 403 && data?.result === 'ACCESS_DENIED')) return null
    if (status !== 200 || data?.result !== 'OK' || !Array.isArray(data.rows)) throw new Error('Invalid registration response')
    if (query.view === 'roster') {
      const { id, title, starts_at, status } = data.event
      return {
        event: { id, title, starts_at: date(starts_at), status },
        rows: data.rows.map(row => ({ name: row.name, email: row.email, status: row.status, created_at: date(row.created_at) }))
      }
    }
    if (query.view === 'roster-list') {
      return { rows: data.rows.map(row => ({ ...row, starts_at: date(row.starts_at) })) }
    }
    return { rows: data.rows.map(row => ({
      ...row, starts_at: date(row.starts_at), deadline: date(row.deadline), ends_at: date(row.ends_at), created_at: date(row.created_at)
    })) }
  } catch {
    throw new Problem('Registration information is temporarily unavailable.', {
      status: 503, code: 'SERVICE_UNAVAILABLE'
    })
  }
}
