import { Problem } from './input.js'
import { springJson, springOrigin } from './spring-http.js'

const hex = /^[0-9a-f]{64}$/
const errors = {
  signup: new Map([
    ['BAD_EMAIL', [400, 'Use an @umd.edu email address.']],
    ['BAD_PASSWORD', [400, 'Use 12–128 characters with at least one letter and one number.']],
    ['BAD_NAME', [400, 'Enter your full name.']],
    ['DUPLICATE_EMAIL', [409, 'An account with this email already exists.']],
    ['SIGNUP_DISABLED', [403, 'Account creation is currently unavailable.']]
  ]),
  login: new Map([
    ['INCORRECT_CREDENTIALS', [401, 'Email or password is incorrect.']],
    ['LOCKED', [401, 'This account is temporarily locked. Try again in 15 minutes.']]
  ])
}

export function springAuthenticationEnabled() {
  return Boolean(process.env.SPRING_AUTH_URL || process.env.SPRING_AUTH_SERVICE_TOKEN)
}

export async function springAuthenticate(request, sourceIp) {
  const { SPRING_AUTH_URL, SPRING_AUTH_BINDING_URL, SPRING_AUTH_SERVICE_TOKEN: token } = process.env
  let failure
  try {
    if (!hex.test(token)) throw new Error('Invalid authentication service token')
    const headers = { Accept: 'application/json', Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' }
    if (sourceIp) headers['X-CEMS-Source-IP'] = sourceIp
    const response = await fetch(new URL('/internal/auth/session', springOrigin(SPRING_AUTH_URL || SPRING_AUTH_BINDING_URL || process.env.SPRING_BACKEND_URL)), {
      method: 'POST', headers, body: JSON.stringify(request), cache: 'no-store',
      credentials: 'omit', redirect: 'error', signal: AbortSignal.timeout(10_000)
    })
    const data = await springJson(response, 4096)
    if (request.action === 'login' && response.status === 200 && data?.result === 'SIGNED_IN' && hex.test(data.token)) {
      return data.token
    }
    if (request.action === 'signup' && response.status === 201 && data?.result === 'CREATED') return
    if (request.action === 'logout' && response.status === 200 && data?.result === 'SIGNED_OUT') return
    failure = errors[request.action]?.get(data?.result)
    if (failure?.[0] !== response.status) throw new Error('Invalid authentication service response')
  } catch {
    throw new Problem('Authentication temporarily unavailable. Try again shortly.', { status: 503, code: 'SERVICE_UNAVAILABLE' })
  }
  throw new Problem(failure[1])
}
