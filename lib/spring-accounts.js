import { Problem } from './input.js'
import { springJson, springOrigin } from './spring-http.js'

const hexDigest = /^[0-9a-f]{64}$/
const errors = new Map([
  ['SESSION_ENDED', [401, 'AUTHENTICATION_REQUIRED', 'Your session ended. Please sign in again.']],
  ['ACCESS_DENIED', [403, 'ACCESS_DENIED', 'You do not have permission for this action.']],
  ['NOT_FOUND', [404, 'NOT_FOUND', 'Account does not exist.']],
  ['LAST_ADMIN', [409, 'INVALID_STATE_TRANSITION', 'Keep at least one active system administrator.']],
  ['INVALID_REQUEST', [400, 'VALIDATION_FAILED', 'Choose valid account roles and status.']]
])

export function springAccountsEnabled() {
  return Boolean(process.env.SPRING_ACCOUNTS_URL || process.env.SPRING_ACCOUNTS_SERVICE_TOKEN)
}

export async function springManageAccounts(request, sessionHash, sourceIp) {
  const { SPRING_ACCOUNTS_URL, SPRING_ACCOUNTS_BINDING_URL, SPRING_ACCOUNTS_SERVICE_TOKEN: token } = process.env
  let failure
  try {
    if (!hexDigest.test(token) || !hexDigest.test(sessionHash)) throw new Error('Invalid account service credentials')
    const headers = {
      Accept: 'application/json', Authorization: 'Bearer ' + token,
      'Content-Type': 'application/json', 'X-CEMS-Session-Hash': sessionHash
    }
    if (sourceIp) headers['X-CEMS-Source-IP'] = sourceIp
    const response = await fetch(new URL('/internal/accounts/administration', springOrigin(SPRING_ACCOUNTS_URL || SPRING_ACCOUNTS_BINDING_URL || process.env.SPRING_BACKEND_URL)), {
      method: 'POST', headers, body: JSON.stringify(request), cache: 'no-store',
      credentials: 'omit', redirect: 'error', signal: AbortSignal.timeout(20_000)
    })
    const data = await springJson(response, 4 * 1024 * 1024)
    failure = errors.get(data?.result)
    if (failure?.[0] !== response.status) {
      if (response.status === 200 && request.action === 'list' && data?.result === 'OK' && Array.isArray(data.rows)) {
        return { rows: data.rows, rowCount: data.rows.length }
      }
      if (response.status === 200 && request.action === 'update' && data?.result === 'UPDATED') return
      throw new Error('Invalid Spring account response')
    }
  } catch {
    throw new Problem('Account administration temporarily unavailable. Refresh the page to check the result.', {
      status: 503, code: 'SERVICE_UNAVAILABLE'
    })
  }
  const [status, code, message] = failure
  throw new Problem(message, { status, code })
}
