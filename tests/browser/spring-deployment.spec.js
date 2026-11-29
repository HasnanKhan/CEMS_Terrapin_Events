import { randomBytes } from 'node:crypto'
import { expect, test } from '@playwright/test'
import pg from 'pg'
import { testDatabase } from '../support/database.js'

test.skip(!process.env.TEST_SPRING_BACKEND_URL, 'Requires the isolated full Spring backend')

test('checks Spring readiness and authenticates cleanup through the public Next.js routes', async ({ request }) => {
  const readiness = await request.get('/api/health')
  expect(readiness.ok()).toBe(true)
  expect(readiness.headers()['cache-control']).toBe('no-store')
  expect(await readiness.json()).toEqual({ status: 'ok' })

  const privateRoute = await request.post('/internal/auth/session', { data: { action: 'login' } })
  expect(privateRoute.status()).toBe(404)
  const anonymous = await request.get('/api/cron/cleanup')
  expect(anonymous.status()).toBe(401)

  const subject = randomBytes(32).toString('hex')
  const db = new pg.Client({ connectionString: testDatabase().href })
  await db.connect()
  try {
    await db.query(`insert into rate_limits(scope,subject,attempts,last_seen)
      values ('login',$1,array[now()-interval '2 hours'],now()-interval '2 hours')`, [subject])
    const cleanup = await request.get('/api/cron/cleanup', {
      headers: { Authorization: 'Bearer ' + process.env.TEST_CRON_SECRET }
    })
    expect(cleanup.ok()).toBe(true)
    const result = await cleanup.json()
    expect(result).toEqual({
      status: 'ok', expiredSessions: expect.any(Number), staleRateLimits: expect.any(Number)
    })
    expect(result.staleRateLimits).toBeGreaterThanOrEqual(1)
    const count = await db.query("select 1 from rate_limits where scope='login' and subject=$1", [subject])
    expect(count.rowCount).toBe(0)
  } finally {
    await db.query("delete from rate_limits where scope='login' and subject=$1", [subject])
    await db.end()
  }
})
