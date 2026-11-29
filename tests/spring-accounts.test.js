import assert from 'node:assert/strict'
import { createServer } from 'node:http'
import { register } from 'node:module'
import test from 'node:test'
import { tokenHash } from '../lib/password.js'
import { cookies, runRequest } from './support/request.js'

register('./support/resolve.js', import.meta.url)

test('uses the session-bound Spring account directory and preserves administration feedback', async t => {
  const { accountDirectory, updateAccount } = await import('../lib/auth.js')
  const session = 'f1'.repeat(32)
  const token = 'e7'.repeat(32)
  const envKeys = ['SPRING_ACCOUNTS_URL', 'SPRING_ACCOUNTS_BINDING_URL', 'SPRING_ACCOUNTS_SERVICE_TOKEN']
  const saved = new Map(envKeys.map(key => [key, process.env[key]]))
  delete process.env.SPRING_ACCOUNTS_URL
  const administrator = { id: 15, roles: ['attendee', 'system_admin'], sessionHash: tokenHash(session) }
  const rows = [{ id: 17, name: 'Demo user', email: 'test@umd.edu', roles: ['attendee'], active: true }]
  let status = 200
  let body = { result: 'OK', rows }
  const calls = []
  const server = createServer(async (request, response) => {
    const chunks = []
    for await (const chunk of request) chunks.push(chunk)
    calls.push(JSON.parse(Buffer.concat(chunks)))
    assert.equal(request.url, '/internal/accounts/administration')
    assert.equal(request.headers.authorization, 'Bearer ' + token)
    assert.equal(request.headers['x-cems-session-hash'], administrator.sessionHash)
    assert.equal(request.headers.cookie, undefined)
    response.writeHead(status, { 'Content-Type': 'application/json' }).end(JSON.stringify(body))
  })
  process.env.SPRING_ACCOUNTS_BINDING_URL = await new Promise((resolve, reject) => {
    server.once('error', reject)
    server.listen(0, '127.0.0.1', () => resolve('http://127.0.0.1:' + server.address().port))
  })
  process.env.SPRING_ACCOUNTS_SERVICE_TOKEN = token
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
  await runRequest('127.0.0.1', async () => {
    assert.deepEqual(await accountDirectory(administrator), { rows: [], rowCount: 0 })
    cookies().set('terrapin_session', session)
    assert.deepEqual(await accountDirectory(administrator), { rows, rowCount: 1 })
    body = { result: 'UPDATED' }
    const form = new FormData()
    form.set('role', 'organizer')
    form.set('active', 'on')
    await updateAccount(administrator, 17, form)
    assert.deepEqual(calls.slice(0, 2), [
      { action: 'list', viewerId: 15 },
      { action: 'update', viewerId: 15, id: 17, roles: ['organizer'], active: true }
    ])
    status = 409
    body = { result: 'LAST_ADMIN' }
    await assert.rejects(updateAccount(administrator, 15, form), { status: 409, message: 'Keep at least one active system administrator.' })
    status = 403
    body = { result: 'ACCESS_DENIED' }
    assert.deepEqual(await accountDirectory(administrator), { rows: [], rowCount: 0 })
    status = 503
    await assert.rejects(accountDirectory(administrator), { status: 503, code: 'SERVICE_UNAVAILABLE' })
  })
})
