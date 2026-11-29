import assert from 'node:assert/strict'
import { createServer } from 'node:http'
import { register } from 'node:module'
import test from 'node:test'
import { tokenHash } from '../lib/password.js'
import { cookies, runRequest } from './support/request.js'

register('./support/resolve.js', import.meta.url)

test('reads the inbox for the signed-in account and handles denial and outage without a database fallback', async t => {
  const { inbox } = await import('../lib/notification/service.js')
  const session = 'ce'.repeat(32)
  const token = 'da'.repeat(32)
  const date = '2026-11-28T17:00:00Z'
  let body = [{ id: 1, event_id: 9, message: 'Your seat is confirmed.', delivered_at: date }]
  let status = 200
  const calls = []
  const server = createServer(async (request, response) => {
    const chunks = []
    for await (const chunk of request) chunks.push(chunk)
    calls.push(JSON.parse(Buffer.concat(chunks)))
    assert.equal(request.url, '/internal/notifications/inbox')
    assert.equal(request.headers.authorization, 'Bearer ' + token)
    assert.equal(request.headers['x-cems-session-hash'], tokenHash(session))
    assert.equal(request.headers.cookie, undefined)
    response.writeHead(status, { 'Content-Type': 'application/json' }).end(JSON.stringify(body))
  })
  process.env.SPRING_INBOX_BINDING_URL = await new Promise((resolve, reject) => {
    server.once('error', reject)
    server.listen(0, '127.0.0.1', () => resolve('http://127.0.0.1:' + server.address().port))
  })
  process.env.SPRING_INBOX_SERVICE_TOKEN = token
  t.after(async () => {
    delete process.env.SPRING_INBOX_BINDING_URL
    delete process.env.SPRING_INBOX_SERVICE_TOKEN
    delete process.env.SPRING_INBOX_URL
    await new Promise(resolve => {
      server.close(resolve)
      server.closeAllConnections()
    })
  })
  await runRequest('127.0.0.1', async () => {
    assert.deepEqual(await inbox({ id: 3 }), { rows: [], rowCount: 0 })
    cookies().set('terrapin_session', session)
    assert.deepEqual(await inbox({ id: 3 }), {
      rows: [{ ...body[0], delivered_at: new Date(date) }], rowCount: 1
    })
    assert.deepEqual(calls, [{ id: 3 }])
    status = 204
    assert.deepEqual(await inbox({ id: 3 }), { rows: [], rowCount: 0 })
    status = 401
    await assert.rejects(inbox({ id: 3 }), { status: 503, code: 'SERVICE_UNAVAILABLE' })
    status = 503
    await assert.rejects(inbox({ id: 3 }), { status: 503, code: 'SERVICE_UNAVAILABLE' })
    status = 200
    body = [{ id: 1, event_id: 9, message: 'Invalid date', delivered_at: null }]
    await assert.rejects(inbox({ id: 3 }), { status: 503, code: 'SERVICE_UNAVAILABLE' })
    delete process.env.SPRING_INBOX_SERVICE_TOKEN
    process.env.SPRING_INBOX_URL = process.env.SPRING_INBOX_BINDING_URL
    await assert.rejects(inbox({ id: 3 }), { status: 503, code: 'SERVICE_UNAVAILABLE' })
  })
})
