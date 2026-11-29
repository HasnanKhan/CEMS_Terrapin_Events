import assert from 'node:assert/strict'
import { createServer } from 'node:http'
import test from 'node:test'
import { springAuthenticate, springAuthenticationEnabled } from '../lib/spring-authentication.js'

test('keeps credentials private and accepts only the expected Spring authentication responses', async t => {
  const token = 'a7'.repeat(32)
  const session = 'b1'.repeat(32)
  const env = ['SPRING_AUTH_URL', 'SPRING_AUTH_BINDING_URL', 'SPRING_AUTH_SERVICE_TOKEN']
  const saved = new Map(env.map(name => [name, process.env[name]]))
  for (const name of env) delete process.env[name]
  assert.equal(springAuthenticationEnabled(), false)
  let status = 200
  let body = { result: 'SIGNED_IN', token: session }
  const calls = []
  const mock = createServer(async (request, response) => {
    const chunks = []
    for await (const chunk of request) chunks.push(chunk)
    calls.push({ path: request.url, headers: request.headers, body: JSON.parse(Buffer.concat(chunks)) })
    response.writeHead(status, { 'Content-Type': 'application/json' }).end(JSON.stringify(body))
  })
  t.after(async () => {
    for (const [name, value] of saved) {
      if (value === undefined) delete process.env[name]
      else process.env[name] = value
    }
    await new Promise(resolve => {
      mock.close(resolve)
      mock.closeAllConnections()
    })
  })
  process.env.SPRING_AUTH_BINDING_URL = await new Promise((resolve, reject) => {
    mock.once('error', reject)
    mock.listen(0, '127.0.0.1', () => resolve('http://127.0.0.1:' + mock.address().port))
  })
  assert.equal(springAuthenticationEnabled(), false)
  process.env.SPRING_AUTH_SERVICE_TOKEN = token
  assert.equal(springAuthenticationEnabled(), true)
  const login = { action: 'login', email: 'fixture@umd.edu', password: 'TestPassword1' }
  assert.equal(await springAuthenticate(login, '192.0.2.1'), session)
  assert.equal(calls[0].path, '/internal/auth/session')
  assert.equal(calls[0].headers.authorization, 'Bearer ' + token)
  assert.equal(calls[0].headers['x-cems-source-ip'], '192.0.2.1')
  assert.equal(calls[0].headers.cookie, undefined)
  assert.deepEqual(calls[0].body, login)
  status = 201
  body = { result: 'CREATED' }
  const signup = { ...login, action: 'signup', name: 'Fixture' }
  await springAuthenticate(signup)
  status = 409
  body = { result: 'DUPLICATE_EMAIL' }
  await assert.rejects(springAuthenticate(signup), { message: 'An account with this email already exists.' })
  status = 401
  body = { result: 'LOCKED' }
  await assert.rejects(springAuthenticate(login), { message: 'This account is temporarily locked. Try again in 15 minutes.' })
  status = 200
  body = { result: 'SIGNED_OUT' }
  await springAuthenticate({ action: 'logout', sessionHash: 'a0'.repeat(32) })
  body = { result: 'SIGNED_IN', token: 'malformed' }
  await assert.rejects(springAuthenticate(login), { code: 'SERVICE_UNAVAILABLE' })
  process.env.SPRING_AUTH_SERVICE_TOKEN = 'malformed'
  await assert.rejects(springAuthenticate(login), { code: 'SERVICE_UNAVAILABLE' })
  assert.equal(calls.length, 6)
})
