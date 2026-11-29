import { Problem, optionalId } from './input.js'
import { springJson, springOrigin } from './spring-http.js'

const hexDigest = /^[0-9a-f]{64}$/
const errors = new Map([
  ['SESSION_ENDED', [401, 'AUTHENTICATION_REQUIRED', 'Your session ended. Please sign in again.']],
  ['ACCESS_DENIED', [403, 'ACCESS_DENIED', 'You do not have permission for this action.']],
  ['NOT_OWNER', [403, 'ACCESS_DENIED', 'You do not own this event.']],
  ['NOT_FOUND', [404, 'NOT_FOUND', 'Event does not exist.']],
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

export async function springDraftChange(change, sessionHash, sourceIp) {
  const { SPRING_EVENTS_URL, SPRING_EVENTS_BINDING_URL, SPRING_EVENTS_SERVICE_TOKEN: token } = process.env
  const origin = SPRING_EVENTS_URL || SPRING_EVENTS_BINDING_URL
  let error
  try {
    if (!hexDigest.test(token) || !hexDigest.test(sessionHash)) throw new Error('Invalid event service credentials')
    const headers = {
      Accept: 'application/json',
      Authorization: 'Bearer ' + token,
      'Content-Type': 'application/json',
      'X-CEMS-Session-Hash': sessionHash
    }
    if (sourceIp) headers['X-CEMS-Source-IP'] = sourceIp
    const response = await fetch(new URL('/internal/events/manage', springOrigin(origin)), {
      method: 'POST',
      headers,
      body: JSON.stringify(change),
      cache: 'no-store',
      credentials: 'omit',
      redirect: 'error',
      signal: AbortSignal.timeout(20_000)
    })
    const data = await springJson(response, 1024)
    error = errors.get(data?.result)
    if (error?.[0] !== response.status) {
      const id = optionalId(data?.id)
      if (response.status === 200 && id && (change.id == null || change.id === id)) {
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
