import assert from 'node:assert/strict'
import { createServer } from 'node:http'
import { register } from 'node:module'
import test from 'node:test'
import { Problem } from '../lib/input.js'
import { springApproval } from '../lib/spring-approval.js'
import { runRequest } from './support/request.js'

register('./support/resolve.js', import.meta.url)

const token = 'ab'.repeat(32)
const digest = 'cd'.repeat(32)

async function serverFor(t, handler) {
  const server = createServer(handler)
  const origin = await new Promise((resolve, reject) => {
    server.once('error', reject)
    server.listen(0, '127.0.0.1', () => resolve('http://127.0.0.1:' + server.address().port))
  })
  t.after(() => new Promise(resolve => {
    server.close(resolve)
    server.closeAllConnections()
  }))
  return origin
}

test('sends the approval decision and digest without forwarding the browser session cookie', async t => {
  let requestData
  const origin = await serverFor(t, async (request, response) => {
    const chunks = []
    for await (const chunk of request) chunks.push(chunk)
    requestData = {
      method: request.method,
      path: request.url,
      headers: request.headers,
      body: JSON.parse(Buffer.concat(chunks))
    }
    response.writeHead(200, { 'Content-Type': 'application/json' }).end('{"result":"PUBLISHED"}')
  })
  assert.equal(await springApproval(origin, token, digest, 27, '192.0.2.1'), 'Event published.')
  assert.equal(requestData.method, 'POST')
  assert.equal(requestData.path, '/api/events/27/decision')
  assert.deepEqual(requestData.body, { decision: 'approve' })
  assert.equal(requestData.headers.authorization, 'Bearer ' + token)
  assert.equal(requestData.headers['x-cems-session-hash'], digest)
  assert.equal(requestData.headers['x-cems-source-ip'], '192.0.2.1')
  assert.equal(requestData.headers.cookie, undefined)
})

test('accepts only the expected status and result pairs from Spring', async t => {
  let status = 401
  let result = 'SESSION_ENDED'
  const origin = await serverFor(t, (_, response) => {
    response.writeHead(status, { 'Content-Type': 'application/json' }).end(JSON.stringify({ result }))
  })
  await assert.rejects(springApproval(origin, token, digest, 27), { status: 401, code: 'AUTHENTICATION_REQUIRED' })
  status = 409
  result = 'APPROVAL_CLOSED'
  await assert.rejects(springApproval(origin, token, digest, 27), { status: 409, code: 'INVALID_STATE_TRANSITION' })
  status = 200
  await assert.rejects(springApproval(origin, token, digest, 27), { status: 503, code: 'SERVICE_UNAVAILABLE' })
})

test('reports an unavailable configured approval service without falling back to a local write', async t => {
  const { changeEvent } = await import('../lib/event/service.js')
  const paths = []
  const origin = await serverFor(t, (request, response) => {
    paths.push(request.url)
    response.writeHead(302, { Location: '/unexpected' }).end()
  })
  t.after(() => {
    delete process.env.SPRING_APPROVAL_URL
    delete process.env.SPRING_APPROVAL_SERVICE_TOKEN
  })
  process.env.SPRING_APPROVAL_URL = origin
  process.env.SPRING_APPROVAL_SERVICE_TOKEN = token
  const administrator = { id: 7, roles: ['administrator'], sessionHash: digest }
  const unavailable = { status: 503, code: 'SERVICE_UNAVAILABLE' }
  await runRequest('127.0.0.1', async () => {
    await assert.rejects(changeEvent(administrator, 27, 'approve'), error => {
      assert.ok(error instanceof Problem)
      assert.equal(error.status, unavailable.status)
      assert.equal(error.code, unavailable.code)
      return true
    })
    delete process.env.SPRING_APPROVAL_SERVICE_TOKEN
    await assert.rejects(changeEvent(administrator, 27, 'approve'), unavailable)
  })
  assert.deepEqual(paths, ['/api/events/27/decision'])
})
