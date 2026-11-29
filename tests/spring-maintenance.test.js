import assert from 'node:assert/strict'
import { createServer } from 'node:http'
import test from 'node:test'
import { GET } from '../app/api/cron/cleanup/route.js'

test('the cron route authorizes Spring cleanup and reports invalid or unavailable downstream results', async t => {
  const environment = ['SPRING_MAINTENANCE_URL', 'SPRING_MAINTENANCE_BINDING_URL', 'SPRING_MAINTENANCE_SERVICE_TOKEN', 'CRON_SECRET']
  const saved = new Map(environment.map(key => [key, process.env[key]]))
  delete process.env.SPRING_MAINTENANCE_URL
  const token = 'ed'.repeat(32)
  const caller = 'cron-spring-test-secret'
  let status = 200
  let body = { expiredSessions: 3, staleRateLimits: 1 }
  let calls = 0
  const server = createServer((request, response) => {
    calls++
    assert.equal(request.method, 'POST')
    assert.equal(request.url, '/internal/maintenance/cleanup')
    assert.equal(request.headers.authorization, 'Bearer ' + token)
    assert.equal(request.headers.cookie, undefined)
    response.writeHead(status, { 'Content-Type': 'application/json' }).end(JSON.stringify(body))
  })
  process.env.SPRING_MAINTENANCE_BINDING_URL = await new Promise((resolve, reject) => {
    server.once('error', reject)
    server.listen(0, '127.0.0.1', () => resolve('http://127.0.0.1:' + server.address().port))
  })
  process.env.SPRING_MAINTENANCE_SERVICE_TOKEN = token
  process.env.CRON_SECRET = caller
  t.after(async () => {
    for (const [key, value] of saved) {
      if (value === undefined) delete process.env[key]
      else process.env[key] = value
    }
    await new Promise(resolve => {
      server.close(resolve)
      server.closeAllConnections()
    })
  })
  const url = 'http://127.0.0.1/api/cron/cleanup'
  const request = () => new Request(url, { headers: { Authorization: 'Bearer ' + caller } })
  assert.equal((await GET(new Request(url))).status, 401)
  assert.equal(calls, 0)
  let response = await GET(request())
  assert.equal(response.status, 200)
  assert.deepEqual(await response.json(), { status: 'ok', ...body })
  assert.equal(calls, 1)
  body = { expiredSessions: 1001, staleRateLimits: 0 }
  response = await GET(request())
  assert.equal(response.status, 503)
  assert.deepEqual(await response.json(), { status: 'unavailable' })
  status = 503
  assert.equal((await GET(request())).status, 503)
  delete process.env.SPRING_MAINTENANCE_SERVICE_TOKEN
  process.env.SPRING_MAINTENANCE_URL = process.env.SPRING_MAINTENANCE_BINDING_URL
  assert.equal((await GET(request())).status, 503)
})
