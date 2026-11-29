import assert from 'node:assert/strict'
import { createServer } from 'node:http'
import { register } from 'node:module'
import test from 'node:test'
import { tokenHash } from '../lib/password.js'
import { cookies, runRequest } from './support/request.js'

register('./support/resolve.js', import.meta.url)

test('forwards trusted metadata and preserves the denial when the audit service is unavailable', async t => {
  const { auditAccessDenied, requireRole } = await import('../lib/auth.js')
  const log = t.mock.method(console, 'error', () => {})
  const credential = 'bf'.repeat(32)
  const session = '50'.repeat(32)
  const calls = []
  let status = 204
  const server = createServer(async (request, response) => {
    const chunks = []
    for await (const chunk of request) chunks.push(chunk)
    assert.equal(request.url, '/internal/audit/ingress')
    assert.equal(request.headers.authorization, 'Bearer ' + credential)
    assert.equal(request.headers.cookie, undefined)
    calls.push({ payload: JSON.parse(Buffer.concat(chunks)), hash: request.headers['x-cems-session-hash'],
      source: request.headers['x-cems-source-ip'] })
    response.writeHead(status).end()
  })
  process.env.SPRING_AUDIT_BINDING_URL = await new Promise(resolve =>
    server.listen(0, '127.0.0.1', () => resolve('http://127.0.0.1:' + server.address().port)))
  process.env.SPRING_AUDIT_SERVICE_TOKEN = credential
  const originalVercel = process.env.VERCEL
  process.env.VERCEL = '1'
  t.after(async () => {
    delete process.env.SPRING_AUDIT_BINDING_URL
    delete process.env.SPRING_AUDIT_SERVICE_TOKEN
    if (originalVercel === undefined) delete process.env.VERCEL
    else process.env.VERCEL = originalVercel
    await new Promise(resolve => {
      server.close(resolve)
      server.closeAllConnections()
    })
  })
  await runRequest('192.0.2.20', async () => {
    cookies().set('terrapin_session', session)
    await auditAccessDenied({ id: 21, email: 'fixture@umd.edu' }, 'roster_view', 22)
    await auditAccessDenied(null, 'account_update', null)
    status = 503
    await assert.rejects(requireRole(null, ['system_admin'], 'page_view', 'accounts'),
      { status: 401, code: 'AUTHENTICATION_REQUIRED' })
  })
  assert.deepEqual(log.mock.calls[0].arguments, ['Spring ingress audit write failed', 'page_view', 'denied'])
  assert.deepEqual(calls[0], { payload: { actorId: 21, action: 'roster_view', target: '22', outcome: 'denied' },
    hash: tokenHash(session), source: '192.0.2.20' })
  assert.deepEqual(calls[1], { payload: { actorId: null, action: 'account_update', target: null, outcome: 'denied' },
    hash: undefined, source: '192.0.2.20' })
})
