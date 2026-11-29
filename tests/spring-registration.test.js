import assert from 'node:assert/strict'
import { createServer } from 'node:http'
import { register } from 'node:module'
import test from 'node:test'
import { tokenHash } from '../lib/password.js'
import { springRegistrationEnabled, springRegistrationRead, springSeatChange } from '../lib/spring-registration.js'
import { cookies, runRequest } from './support/request.js'

register('./support/resolve.js', import.meta.url)

const token = 'ab'.repeat(32)
const digest = 'cd'.repeat(32)

async function serverFor(t, handler) {
  const server = createServer(handler)
  const origin = await new Promise((resolve, reject) => {
    server.once('error', reject)
    server.listen(0, '127.0.0.1', () => resolve('http://127.0.0.1:' + server.address().port))
  })
  const originalOrigin = process.env.SPRING_REGISTRATION_URL
  const originalToken = process.env.SPRING_REGISTRATION_SERVICE_TOKEN
  process.env.SPRING_REGISTRATION_URL = origin
  process.env.SPRING_REGISTRATION_SERVICE_TOKEN = token
  t.after(async () => {
    if (originalOrigin === undefined) delete process.env.SPRING_REGISTRATION_URL
    else process.env.SPRING_REGISTRATION_URL = originalOrigin
    if (originalToken === undefined) delete process.env.SPRING_REGISTRATION_SERVICE_TOKEN
    else process.env.SPRING_REGISTRATION_SERVICE_TOKEN = originalToken
    await new Promise(resolve => {
      server.close(resolve)
      server.closeAllConnections()
    })
  })
}

test('authenticates the private request and maps confirmed, waitlisted, cancelled, and capacity responses', async t => {
  let seen
  let status
  let body
  await serverFor(t, async (request, response) => {
    const chunks = []
    for await (const chunk of request) chunks.push(chunk)
    seen = { method: request.method, path: request.url, headers: request.headers, body: JSON.parse(Buffer.concat(chunks)) }
    response.writeHead(status, { 'Content-Type': 'application/json' }).end(JSON.stringify(body))
  })
  assert.equal(springRegistrationEnabled(), true)
  status = 201
  body = { result: 'CONFIRMED', id: 7, status: 'confirmed' }
  assert.deepEqual(await springSeatChange({ action: 'register', id: 12 }, digest, '192.0.2.10'),
    { id: 7, status: 'confirmed', message: 'Your seat is confirmed.' })
  assert.equal(seen.method, 'POST')
  assert.equal(seen.path, '/internal/registration/seat-change')
  assert.equal(seen.headers.authorization, 'Bearer ' + token)
  assert.equal(seen.headers['x-cems-session-hash'], digest)
  assert.equal(seen.headers['x-cems-source-ip'], '192.0.2.10')
  assert.equal(seen.headers.cookie, undefined)
  assert.deepEqual(seen.body, { action: 'register', id: 12 })

  body = { result: 'WAITLISTED', id: 8, status: 'waitlisted', position: 2 }
  assert.deepEqual(await springSeatChange({ action: 'register', id: 12 }, digest),
    { id: 8, status: 'waitlisted', position: 2, message: 'You joined the waitlist at position 2.' })
  status = 200
  for (const [result, message] of [['CANCELLED', 'Registration cancelled.'], ['LEFT_WAITLIST', 'You left the waitlist.']]) {
    body = { result, id: 8, status: 'cancelled' }
    assert.deepEqual(await springSeatChange({ action: 'cancel', id: 8, expectedStatus: 'waitlisted' }, digest),
      { id: 8, status: 'cancelled', message })
    assert.equal(seen.body.expectedStatus, 'waitlisted')
  }
  body = { result: 'CAPACITY_UPDATED' }
  assert.deepEqual(await springSeatChange({ action: 'capacity', id: 12, capacity: 3 }, digest),
    { message: 'Capacity updated.' })
})

test('preserves the typed state conflict and rejects mismatched upstream responses', async t => {
  let status = 409
  await serverFor(t, (_, response) => {
    response.writeHead(status, { 'Content-Type': 'application/json' }).end('{"result":"STATE_CHANGED"}')
  })
  await assert.rejects(springSeatChange({ action: 'cancel', id: 8 }, digest),
    { status: 409, code: 'INVALID_STATE_TRANSITION', message: 'This registration has changed. Refresh the page to review it.' })
  status = 200
  await assert.rejects(springSeatChange({ action: 'cancel', id: 8 }, digest),
    { status: 503, code: 'SERVICE_UNAVAILABLE', message: 'Could not be confirmed, please try again.' })
})

test('returns an unavailable error without falling back to a local capacity write', async t => {
  const { updateCapacity } = await import('../lib/registration/service.js')
  await serverFor(t, (_, response) => response.writeHead(503).end())
  const organizer = { id: 12, roles: ['organizer'], sessionHash: digest }
  const form = new FormData()
  form.set('capacity', '3')
  await runRequest('127.0.0.1', async () => {
    await assert.rejects(updateCapacity(organizer, 28, form), { status: 503, code: 'SERVICE_UNAVAILABLE' })
  })
  delete process.env.SPRING_REGISTRATION_SERVICE_TOKEN
  assert.equal(springRegistrationEnabled(), true)
  await assert.rejects(springSeatChange({ action: 'register', id: 12 }, digest),
    { status: 503, code: 'SERVICE_UNAVAILABLE' })
})

test('a private Vercel binding activates only when the preview token is set', async t => {
  await serverFor(t, (_, response) => response.writeHead(201, { 'Content-Type': 'application/json' })
    .end('{"result":"CONFIRMED","id":7,"status":"confirmed"}'))
  const originalBinding = process.env.SPRING_REGISTRATION_BINDING_URL
  const configuredToken = process.env.SPRING_REGISTRATION_SERVICE_TOKEN
  process.env.SPRING_REGISTRATION_BINDING_URL = process.env.SPRING_REGISTRATION_URL
  delete process.env.SPRING_REGISTRATION_URL
  delete process.env.SPRING_REGISTRATION_SERVICE_TOKEN
  t.after(() => {
    if (originalBinding === undefined) delete process.env.SPRING_REGISTRATION_BINDING_URL
    else process.env.SPRING_REGISTRATION_BINDING_URL = originalBinding
  })
  assert.equal(springRegistrationEnabled(), false)
  process.env.SPRING_REGISTRATION_SERVICE_TOKEN = configuredToken
  assert.equal(springRegistrationEnabled(), true)
  assert.equal((await springSeatChange({ action: 'register', id: 12 }, digest)).status, 'confirmed')
})

test('maps authorized reads, preserves dates, and keeps denial distinct from an unavailable upstream', async t => {
  let status = 200
  let body
  await serverFor(t, (request, response) => {
    assert.equal(request.url, '/internal/registration/read')
    assert.equal(request.headers['x-cems-session-hash'], digest)
    response.writeHead(status, { 'Content-Type': 'application/json' }).end(JSON.stringify(body))
  })
  const time = '2026-11-28T18:00:00+00:00'
  body = {
    result: 'OK',
    event: { id: 12, title: 'Workshop', starts_at: time, status: 'published', owner_id: 5 },
    rows: [{ name: 'Test attendee', email: 'test@umd.edu', status: 'confirmed', created_at: time, account_id: 7 }]
  }
  assert.deepEqual(await springRegistrationRead({ view: 'roster', eventId: 12 }, digest), {
    event: { id: 12, title: 'Workshop', starts_at: new Date(time), status: 'published' },
    rows: [{ name: 'Test attendee', email: 'test@umd.edu', status: 'confirmed', created_at: new Date(time) }]
  })
  body = { result: 'OK', rows: [{ id: 12, starts_at: time }] }
  assert.equal((await springRegistrationRead({ view: 'roster-list', page: 1 }, digest)).rows[0].starts_at.toISOString(),
    new Date(time).toISOString())
  body = { result: 'OK', rows: [{ id: 7, starts_at: time, ends_at: time, deadline: time, created_at: time }] }
  assert.equal((await springRegistrationRead({ view: 'mine' }, digest)).rows[0].ends_at.toISOString(), new Date(time).toISOString())
  assert.equal(await springRegistrationRead({ view: 'mine' }, null), null)
  status = 403
  body = { result: 'ACCESS_DENIED' }
  assert.equal(await springRegistrationRead({ view: 'roster', eventId: 12 }, digest), null)
  status = 503
  await assert.rejects(springRegistrationRead({ view: 'mine' }, digest), { status: 503, code: 'SERVICE_UNAVAILABLE' })
})

test('uses the signed-in account and preserves the repository interfaces for protected views', async t => {
  const { registration, registrations, roster, rosterEvents } = await import('../lib/registration/service.js')
  const session = 'ef'.repeat(32)
  const time = '2026-11-28T18:00:00+00:00'
  const calls = []
  await serverFor(t, async (request, response) => {
    const chunks = []
    for await (const chunk of request) chunks.push(chunk)
    const payload = JSON.parse(Buffer.concat(chunks))
    calls.push(payload)
    assert.equal(request.headers['x-cems-session-hash'], tokenHash(session))
    const event = { id: 12, title: 'Workshop', starts_at: time, status: 'published' }
    const rows = payload.view === 'roster' ? []
      : [{ ...event, ends_at: time, created_at: time, deadline: time }]
    response.writeHead(200, { 'Content-Type': 'application/json' }).end(JSON.stringify({ result: 'OK', event, rows }))
  })

  const administrator = { id: 47, roles: ['attendee', 'administrator'] }
  await runRequest('127.0.0.1', async () => {
    cookies().set('terrapin_session', session)
    assert.equal((await registrations(administrator)).rowCount, 1)
    assert.equal((await registration(administrator, 12)).rows[0].ends_at.toISOString(), new Date(time).toISOString())
    assert.equal((await rosterEvents(administrator, 2)).rowCount, 1)
    assert.equal((await roster(12, administrator)).event.id, 12)
  })
  assert.deepEqual(calls, [
    { view: 'mine', viewerId: 47 },
    { view: 'mine-for-event', eventId: 12, viewerId: 47 },
    { view: 'roster-list', page: 2, viewerId: 47 },
    { view: 'roster', eventId: 12, viewerId: 47 }
  ])
})
