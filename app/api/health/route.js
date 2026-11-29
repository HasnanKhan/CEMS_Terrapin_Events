import { query } from '../../../lib/db.js'
import { springJson, springOrigin } from '../../../lib/spring-http.js'

export const dynamic = 'force-dynamic'

const protectedServices = ['SESSION', 'APPROVAL', 'REGISTRATION', 'EVENTS', 'INBOX',
  'MAINTENANCE', 'ACCOUNTS', 'AUTH', 'RATE', 'AUDIT']

async function checkBackend(origin) {
  if (!process.env.DATABASE_URL && (!process.env.CRON_SECRET ||
      protectedServices.some(service => !/^[0-9a-f]{64}$/.test(process.env[`SPRING_${service}_SERVICE_TOKEN`])))) {
    throw new Error('Spring service configuration is incomplete')
  }
  const response = await fetch(new URL('/actuator/health/readiness', springOrigin(origin)), {
    headers: { Accept: 'application/json' }, cache: 'no-store', credentials: 'omit',
    redirect: 'error', signal: AbortSignal.timeout(3000)
  })
  if (!response.ok) {
    await response.body?.cancel()
    throw new Error('Spring readiness failed')
  }
  const health = await springJson(response, 4096)
  if (health?.status !== 'UP') throw new Error('Spring backend is not ready')
}

export async function GET() {
  const headers = { 'Cache-Control': 'no-store' }
  try {
    const origin = process.env.SPRING_BACKEND_URL
    if (origin) await checkBackend(origin)
    else await query('select 1')
  } catch (error) {
    console.error('Readiness check failed', error.code ?? error.name)
    return Response.json({ status: 'unavailable' }, { status: 503, headers })
  }
  return Response.json({ status: 'ok' }, { headers })
}
