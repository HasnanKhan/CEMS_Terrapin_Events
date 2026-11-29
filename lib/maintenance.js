import { query } from './db.js'
import { springJson, springOrigin } from './spring-http.js'

const batchSize = 1000

async function springCleanup(origin, token) {
  if (!/^[0-9a-f]{64}$/.test(token)) throw new Error('Invalid maintenance service credentials')
  const response = await fetch(new URL('/internal/maintenance/cleanup', springOrigin(origin)), {
    method: 'POST',
    headers: { Accept: 'application/json', Authorization: 'Bearer ' + token },
    cache: 'no-store',
    credentials: 'omit',
    redirect: 'error',
    signal: AbortSignal.timeout(20_000)
  })
  if (response.status !== 200) {
    await response.body?.cancel()
    throw new Error('Spring maintenance unavailable')
  }
  const { expiredSessions, staleRateLimits } = await springJson(response, 1024)
  if (![expiredSessions, staleRateLimits].every(count => Number.isInteger(count) && count >= 0 && count <= batchSize)) {
    throw new Error('Invalid Spring cleanup counts')
  }
  return { expiredSessions, staleRateLimits }
}

export async function cleanupExpired() {
  const { SPRING_MAINTENANCE_URL, SPRING_MAINTENANCE_BINDING_URL, SPRING_MAINTENANCE_SERVICE_TOKEN: token } = process.env
  if (SPRING_MAINTENANCE_URL || token) return springCleanup(SPRING_MAINTENANCE_URL || SPRING_MAINTENANCE_BINDING_URL || process.env.SPRING_BACKEND_URL, token)
  // Commit both batches together. Skip rows that an active request is using.
  const { rows: [counts] } = await query(`
    with expired_sessions as (
      delete from public.sessions where token_hash in (
        select token_hash from public.sessions
        where expires_at <= statement_timestamp() or absolute_expires_at <= statement_timestamp()
        order by expires_at
        limit $1 for update skip locked
      )
      returning 1
    ), stale_counters as (
      delete from public.rate_limits where (scope, subject) in (
        select scope, subject from public.rate_limits
        where last_seen < statement_timestamp() - interval '1 hour'
        order by last_seen
        limit $1 for update skip locked
      )
      returning 1
    )
    select (select count(*)::int from expired_sessions) as "expiredSessions",
      (select count(*)::int from stale_counters) as "staleRateLimits"
  `, [batchSize])
  return counts
}
