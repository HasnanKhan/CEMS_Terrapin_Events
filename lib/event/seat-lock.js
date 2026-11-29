import { audit, authorizedTransaction } from '../auth.js'
import { Problem } from '../input.js'
import { lockEvent, readEventCutoffs } from './repository.js'

export function eventTransaction(user, role, action, id, write) {
  return authorizedTransaction(user, role, action, id, async db => {
    if (id === null) return null
    await db.query("set local lock_timeout='1s'")
    let event
    try {
      event = await lockEvent(db, id)
    } catch (error) {
      if (error.code === '55P03') {
        throw new Problem('This event is busy. Try again.', { status: 503, code: 'EVENT_BUSY' })
      }
      throw error
    }
    await db.query("set local lock_timeout='1500ms'")
    return event
  }, (db, event) => {
    if (id !== null && !event) throw new Problem('Event does not exist.', { status: 404, code: 'NOT_FOUND' })
    return write(db, event)
  })
}

export async function ownerOnly(db, user, event, action) {
  if (event.owner_id === user.id) return true
  await audit(db, user, action, event.id, 'denied')
  return false
}

// Evaluate cutoffs after waiting for the event lock and checking the session.
export const eventTiming = readEventCutoffs
