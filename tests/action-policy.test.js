import assert from 'node:assert/strict'
import { register } from 'node:module'
import test from 'node:test'
import { runRequest } from './support/request.js'

register('./support/resolve.js', import.meta.url)

test('the action policy denies unknown and unauthorized actions with bounded audit entries', async t => {
  const { authorizeAction } = await import('../app/action-policy.js')
  const entries = []
  const token = 'ab'.repeat(32)
  t.mock.method(globalThis, 'fetch', async (url, request) => {
    assert.equal(url.pathname, '/internal/audit/ingress')
    assert.equal(request.headers.Authorization, 'Bearer ' + token)
    entries.push(JSON.parse(request.body))
    return new Response(null, { status: 204 })
  })
  process.env.SPRING_AUDIT_URL = 'http://127.0.0.1:8080'
  process.env.SPRING_AUDIT_SERVICE_TOKEN = token
  t.after(() => {
    delete process.env.SPRING_AUDIT_URL
    delete process.env.SPRING_AUDIT_SERVICE_TOKEN
  })

  const attendee = { id: 11, roles: ['attendee'] }
  const administrator = { id: 12, roles: ['attendee', 'administrator'] }
  await runRequest('192.0.2.1', async () => {
    await assert.rejects(authorizeAction(attendee, 'constructor', 'raw input'), {
      code: 'ACCESS_DENIED', message: 'Action unavailable.'
    })
    await assert.rejects(authorizeAction(attendee, 'approve', 42), { code: 'ACCESS_DENIED' })
    await authorizeAction(administrator, 'approve', 42)
  })
  assert.deepEqual(entries, [
    { actorId: 11, action: 'unknown_action', target: null, outcome: 'denied' },
    { actorId: 11, action: 'approve', target: '42', outcome: 'denied' }
  ])
})
