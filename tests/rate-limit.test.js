import { strict as assert } from 'node:assert'
import { createHash, randomUUID } from 'node:crypto'
import { createServer } from 'node:http'
import { test } from 'node:test'
import { database, query } from '../lib/db.js'
import { clientIp, enforceRateLimit } from '../lib/rate-limit.js'
import { testDatabase } from './support/database.js'

test('NFR-18 uses only a valid, Vercel-supplied client IP', () => {
  const requestHeaders = new Headers({ 'x-forwarded-for': '203.0.113.42' })
  assert.equal(clientIp(requestHeaders, true), '203.0.113.42')
  assert.equal(clientIp(requestHeaders, false), null)
  requestHeaders.set('x-forwarded-for', '203.0.113.42, 203.0.113.5')
  assert.equal(clientIp(requestHeaders, true), null)
})

test('NFR-18 enforces rolling limits across concurrent requests', {
  skip: !process.env.TEST_DATABASE_URL
}, async t => {
  const url = testDatabase()
  process.env.DATABASE_URL = url.href
  const subject = randomUUID()
  t.after(async () => {
    try {
      await query('delete from rate_limits where subject=$1', [subject])
    } finally {
      await database().end()
    }
  })

  async function consume(scope, limit) {
    const { rows: [{ allowed }] } = await query(
      'select consume_rate_limit($1,$2,$3) as allowed', [scope, subject, limit]
    )
    return allowed
  }

  const registrations = await Promise.all(Array.from({ length: 13 }, () => consume('registration', 10)))
  assert.equal(registrations.filter(Boolean).length, 10)
  const logins = await Promise.all(Array.from({ length: 23 }, () => consume('login', 20)))
  assert.equal(logins.filter(Boolean).length, 20)
  assert.equal(await consume('registration', 10), false)

  await query(`update rate_limits
    set attempts=array_prepend(now() - interval '61 seconds', attempts[2:10])
    where scope='registration' and subject=$1`, [subject])
  assert.equal(await consume('registration', 10), true)
  assert.equal(await consume('registration', 10), false)
})

test('sends only the hashed subject and fails closed if the Spring limiter is unavailable', async t => {
  const token = 'af'.repeat(32)
  const key = '192.0.2.1'
  let decision = { allowed: true }
  let calls = 0
  const server = createServer(async (request, response) => {
    const chunks = []
    for await (const chunk of request) chunks.push(chunk)
    assert.deepEqual(JSON.parse(Buffer.concat(chunks)), {
      scope: 'login', digest: createHash('sha256').update(key).digest('hex')
    })
    assert.equal(request.url, '/internal/rate-limit/consume')
    assert.equal(request.headers.authorization, 'Bearer ' + token)
    assert.equal(request.headers.cookie, undefined)
    calls++
    response.writeHead(200, { 'Content-Type': 'application/json' }).end(JSON.stringify(decision))
  })
  process.env.SPRING_RATE_BINDING_URL = await new Promise(resolve =>
    server.listen(0, '127.0.0.1', () => resolve('http://127.0.0.1:' + server.address().port)))
  process.env.SPRING_RATE_SERVICE_TOKEN = token
  t.after(async () => {
    delete process.env.SPRING_RATE_BINDING_URL
    delete process.env.SPRING_RATE_SERVICE_TOKEN
    await new Promise(resolve => {
      server.close(resolve)
      server.closeAllConnections()
    })
  })
  await enforceRateLimit('login', key)
  decision = { allowed: false }
  await assert.rejects(enforceRateLimit('login', key), { status: 429, code: 'RATE_LIMIT_EXCEEDED' })
  decision = { allowed: 'true' }
  await assert.rejects(enforceRateLimit('login', key), { status: 503, code: 'SERVICE_UNAVAILABLE' })
  process.env.SPRING_RATE_SERVICE_TOKEN = 'bad'
  await assert.rejects(enforceRateLimit('login', key), { status: 503 })
  assert.equal(calls, 3)
})
