import { Problem } from './input.js'
import { springJson, springOrigin } from './spring-http.js'

const hexDigest = /^[0-9a-f]{64}$/
const results = new Map([
  ['PUBLISHED', [200, 'Event published.']],
  ['SESSION_ENDED', [401, 'Your session ended. Please sign in again.', 'AUTHENTICATION_REQUIRED']],
  ['ACCESS_DENIED', [403, 'You do not have permission for this action.', 'ACCESS_DENIED']],
  ['EVENT_NOT_FOUND', [404, 'Event does not exist.', 'NOT_FOUND']],
  ['EVENT_BUSY', [503, 'This event is busy. Try again.', 'EVENT_BUSY']],
  ['EVENT_STARTED', [409, 'This event has already started.', 'INVALID_STATE_TRANSITION']],
  ['APPROVAL_CLOSED', [409, 'Only pending events with an open registration deadline can be approved.', 'INVALID_STATE_TRANSITION']]
])

export async function springApproval(origin, serviceToken, sessionHash, eventId, sourceIp) {
  let outcome
  try {
    if (!hexDigest.test(serviceToken) || !hexDigest.test(sessionHash)) throw new Error('Invalid approval credentials')
    const headers = {
      Accept: 'application/json',
      Authorization: 'Bearer ' + serviceToken,
      'Content-Type': 'application/json',
      'X-CEMS-Session-Hash': sessionHash
    }
    if (sourceIp) headers['X-CEMS-Source-IP'] = sourceIp
    const response = await fetch(new URL(`/api/events/${eventId}/decision`, springOrigin(origin)), {
      method: 'POST',
      headers,
      body: JSON.stringify({ decision: 'approve' }),
      cache: 'no-store',
      credentials: 'omit',
      redirect: 'error',
      // Preview containers can cold-start on the first approval.
      signal: AbortSignal.timeout(20_000)
    })
    outcome = results.get((await springJson(response, 1024))?.result)
    if (outcome?.[0] !== response.status) throw new Error('Invalid approval response')
  } catch {
    throw new Problem('The approval service is temporarily unavailable. Refresh the event to check its status.', {
      status: 503, code: 'SERVICE_UNAVAILABLE'
    })
  }
  const [status, message, code] = outcome
  if (code) throw new Problem(message, { status, code })
  return message
}
