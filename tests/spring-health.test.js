import assert from 'node:assert/strict'
import { createServer } from 'node:http'
import { test } from 'node:test'
import { GET } from '../app/api/health/route.js'

test('reports backend readiness without opening a Node database connection', async t => {
  const log = t.mock.method(console, 'error', () => {})
  const tokenNames = ['SESSION', 'APPROVAL', 'REGISTRATION', 'EVENTS', 'INBOX', 'MAINTENANCE',
    'ACCOUNTS', 'AUTH', 'RATE', 'AUDIT'].map(service => `SPRING_${service}_SERVICE_TOKEN`)
  const names = ['SPRING_BACKEND_URL', 'CRON_SECRET', 'DATABASE_URL', ...tokenNames]
  const previous = new Map(names.map(name => [name, process.env[name]]))
  delete process.env.DATABASE_URL
  for (const name of tokenNames) process.env[name] = 'aa'.repeat(32)
  process.env.CRON_SECRET = 'test-only-secret'
  let status = 200
  let health = 'UP'
  const backend = createServer((request, response) => {
    assert.equal(request.url, '/actuator/health/readiness')
    response.writeHead(status, { 'Content-Type': 'application/json' }).end(JSON.stringify({ status: health }))
  })
  process.env.SPRING_BACKEND_URL = await new Promise(resolve =>
    backend.listen(0, '127.0.0.1', () => resolve('http://127.0.0.1:' + backend.address().port)))
  t.after(async () => {
    for (const [name, value] of previous) {
      if (value === undefined) delete process.env[name]
      else process.env[name] = value
    }
    await new Promise(resolve => {
      backend.close(resolve)
      backend.closeAllConnections()
    })
  })
  const ready = await GET()
  assert.equal(ready.status, 200)
  assert.equal(ready.headers.get('cache-control'), 'no-store')
  assert.deepEqual(await ready.json(), { status: 'ok' })
  delete process.env.SPRING_SESSION_SERVICE_TOKEN
  assert.equal((await GET()).status, 503)
  process.env.SPRING_SESSION_SERVICE_TOKEN = 'aa'.repeat(32)
  health = 'DOWN'
  assert.equal((await GET()).status, 503)
  status = 503
  const unavailable = await GET()
  assert.equal(unavailable.status, 503)
  assert.deepEqual(await unavailable.json(), { status: 'unavailable' })
  assert.equal(log.mock.callCount(), 3)
})
