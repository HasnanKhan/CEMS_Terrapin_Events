import { Problem, optionalId } from './input.js'
import { springJson, springOrigin } from './spring-http.js'

const hexDigest = /^[0-9a-f]{64}$/
const errors = new Map([
  ['SESSION_ENDED', [401, 'AUTHENTICATION_REQUIRED', 'Your session ended. Please sign in again.']],
  ['ACCESS_DENIED', [403, 'ACCESS_DENIED', 'You do not have permission for this action.']],
  ['NOT_OWNER', [403, 'ACCESS_DENIED', 'You do not own this event.']],
  ['NOT_FOUND', [404, 'NOT_FOUND', 'Event does not exist.']],
  ['EVENT_BUSY', [503, 'EVENT_BUSY', 'This event is busy. Try again.']],
  ['PENDING_LIMIT', [409, 'INVALID_STATE_TRANSITION', 'You already have five events awaiting approval.']],
  ['DRAFT_CLOSED', [400, 'VALIDATION_FAILED', 'Only drafts can be edited.']],
  ['BAD_CAPACITY', [400, 'VALIDATION_FAILED', 'Capacity must fit the selected venue.']],
  ['INVALID_DATES', [400, 'VALIDATION_FAILED', 'Choose valid Eastern times. Start must be in the future, end after start, and deadline at or before start.']],
  ['EVENT_STARTED', [400, 'VALIDATION_FAILED', 'This event has already started.']],
  ['SUBMISSION_CLOSED', [400, 'VALIDATION_FAILED', 'Only drafts with an open registration deadline can be submitted.']],
  ['INVALID_REQUEST', [400, 'VALIDATION_FAILED', 'Complete all event fields.']]
])

export function springEventsEnabled() {
  return Boolean(process.env.SPRING_EVENTS_URL || process.env.SPRING_EVENTS_SERVICE_TOKEN)
}

async function eventRequest(path, request, sessionHash, sourceIp, timeout, maxBytes) {
  const { SPRING_EVENTS_URL, SPRING_EVENTS_BINDING_URL, SPRING_EVENTS_SERVICE_TOKEN: token } = process.env
  if (!hexDigest.test(token) || (sessionHash != null && !hexDigest.test(sessionHash))) {
    throw new Error('Invalid event service credentials')
  }
  const headers = { Accept: 'application/json', Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' }
  if (sessionHash) headers['X-CEMS-Session-Hash'] = sessionHash
  if (sourceIp) headers['X-CEMS-Source-IP'] = sourceIp
  const response = await fetch(new URL(path, springOrigin(SPRING_EVENTS_URL || SPRING_EVENTS_BINDING_URL || process.env.SPRING_BACKEND_URL)), {
    method: 'POST', headers, body: JSON.stringify(request), cache: 'no-store',
    credentials: 'omit', redirect: 'error', signal: AbortSignal.timeout(timeout)
  })
  return { status: response.status, data: await springJson(response, maxBytes) }
}

export async function springDraftChange(change, sessionHash, sourceIp) {
  let error
  try {
    if (!sessionHash) throw new Error('Missing event write session')
    const { status, data } = await eventRequest('/internal/events/manage', change, sessionHash, sourceIp, 20_000, 1024)
    error = errors.get(data?.result)
    if (error?.[0] !== status) {
      const id = optionalId(data?.id)
      if (status === 200 && id && (change.id == null || change.id === id)) {
        if (change.action === 'save' && data.result === 'SAVED') return id
        if (change.action === 'submit' && data.result === 'SUBMITTED') return 'Submitted for approval.'
      }
      throw new Error('Invalid Spring event response')
    }
  } catch {
    throw new Problem('The event change could not be confirmed. Refresh the organizer workspace to check its status.', {
      status: 503, code: 'SERVICE_UNAVAILABLE'
    })
  }
  const [status, code, message] = error
  throw new Problem(message, { status, code })
}

const dateFields = {
  detail: ['starts_at', 'ends_at', 'deadline'],
  organizer: ['starts_at'],
  queue: ['submitted_at'],
  owners: []
}
const eventStates = new Set(['draft', 'pending', 'published'])
const textsPresent = (row, fields) => fields.every(field => typeof row[field] === 'string')
const naturalNumber = value => Number.isInteger(value) && value >= 0

function eventRow(row, action) {
  if (!Number.isInteger(row?.id) || row.id < 1) throw new Error('Invalid event identifier')
  if (action === 'owners') {
    if (!textsPresent(row, ['name', 'email'])) throw new Error('Invalid event owner')
    return row
  }
  if (!eventStates.has(row.status) || typeof row.title !== 'string' || !naturalNumber(row.owner_id) || row.owner_id === 0) {
    throw new Error('Invalid event summary')
  }
  if (action === 'detail' && (!textsPresent(row, ['description', 'category', 'host', 'venue']) ||
      ![row.venue_id, row.capacity, row.confirmed, row.waiting].every(naturalNumber) ||
      row.venue_id === 0 || row.capacity === 0 || row.confirmed > row.capacity)) {
    throw new Error('Invalid event details')
  }
  if ((action === 'organizer' && typeof row.venue !== 'string') || (action === 'queue' && typeof row.organizer !== 'string')) {
    throw new Error('Invalid event display fields')
  }
  for (const field of dateFields[action]) {
    if (field === 'submitted_at' && row[field] === null) continue
    const date = new Date(row[field])
    if (typeof row[field] !== 'string' || !Number.isFinite(date.getTime())) throw new Error('Invalid event date')
    row[field] = date
  }
  return row
}

export async function springEventRead(action, id, viewerId, sessionHash) {
  try {
    const { status, data } = await eventRequest('/internal/events/read', { action, id, viewerId }, sessionHash,
      undefined, 5000, 4 * 1024 * 1024)
    if (status !== 200) throw new Error('Event read request failed')
    if (action === 'detail') {
      if (data?.result === 'NOT_FOUND') return null
      if (data?.result === 'DENIED') return { accessible: false }
      if (data?.result === 'OK' && data.event?.id === id) return { ...eventRow(data.event, action), accessible: true }
    } else {
      if (data?.result === 'DENIED') return { rows: [], rowCount: 0 }
      if (data?.result === 'OK' && Array.isArray(data.rows)) {
        return { rows: data.rows.map(row => eventRow(row, action)), rowCount: data.rows.length }
      }
    }
    throw new Error('Invalid event read response')
  } catch {
    throw new Problem('Event information temporarily unavailable. Try again shortly.', { status: 503, code: 'SERVICE_UNAVAILABLE' })
  }
}

export async function springVenueOptions(viewerId, sessionHash) {
  try {
    const { status, data } = await eventRequest('/internal/venues/options', { id: viewerId }, sessionHash,
      undefined, 5000, 384 * 1024)
    if (status !== 200 || !Array.isArray(data) || !data.every(venue =>
      Number.isInteger(venue?.id) && optionalId(venue.id) !== null && typeof venue.name === 'string' &&
      Number.isInteger(venue.capacity) && venue.capacity > 0)) {
      throw new Error('Invalid venue options')
    }
    return { rows: data, rowCount: data.length }
  } catch {
    throw new Problem('Venue options temporarily unavailable.', { status: 503, code: 'SERVICE_UNAVAILABLE' })
  }
}
