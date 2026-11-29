import { createHash, randomInt } from 'node:crypto'
import { isIP } from 'node:net'
import { query } from './db.js'
import { Problem } from './input.js'
import { springJson, springOrigin } from './spring-http.js'

const limits = { login: 20, signup: 5, registration: 10 }

export function clientIp(requestHeaders, onVercel = process.env.VERCEL === '1') {
  if (!onVercel) return null
  const ip = requestHeaders.get('x-forwarded-for')?.trim()
  return isIP(ip ?? '') ? ip : null
}

export async function enforceRateLimit(scope, subject) {
  // Store a digest rather than a raw IP address or account ID in the counter table.
  const key = createHash('sha256').update(String(subject)).digest('hex')
  const { SPRING_RATE_URL, SPRING_RATE_BINDING_URL, SPRING_RATE_SERVICE_TOKEN: token } = process.env
  const allowed = SPRING_RATE_URL || token
    ? await springRateLimit(SPRING_RATE_URL || SPRING_RATE_BINDING_URL || process.env.SPRING_BACKEND_URL, token, scope, key)
    : await localRateLimit(scope, key)
  if (!allowed) {
    throw new Problem('Too many requests. Wait a minute and try again.', { status: 429, code: 'RATE_LIMIT_EXCEEDED' })
  }
}

async function springRateLimit(origin, token, scope, digest) {
  try {
    if (!/^[0-9a-f]{64}$/.test(token)) throw new Error('Invalid rate service token')
    const response = await fetch(new URL('/internal/rate-limit/consume', springOrigin(origin)), {
      method: 'POST',
      headers: { Accept: 'application/json', Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' },
      body: JSON.stringify({ scope, digest }),
      cache: 'no-store', redirect: 'error', credentials: 'omit', signal: AbortSignal.timeout(8000)
    })
    const decision = await springJson(response, 512)
    if (response.status !== 200 || typeof decision?.allowed !== 'boolean') throw new Error('Invalid rate decision')
    return decision.allowed
  } catch {
    throw new Problem('The request limit could not be checked. Try again shortly.', { status: 503, code: 'SERVICE_UNAVAILABLE' })
  }
}

async function localRateLimit(scope, key) {
  const { rows: [{ allowed }] } = await query(
    'select consume_rate_limit($1,$2,$3) as allowed', [scope, key, limits[scope]]
  )

  if (randomInt(64) === 0) {
    // Cleanup is best-effort and must not turn an allowed request into a failure.
    try {
      await query(`delete from rate_limits where (scope, subject) in (
        select scope, subject from rate_limits where last_seen < now() - interval '1 hour'
        order by last_seen limit 200 for update skip locked
      )`)
    } catch (error) {
      console.error('Rate limit cleanup failed', error.code ?? error.name)
    }
  }

  return allowed
}
