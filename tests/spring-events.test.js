import assert from 'node:assert/strict'
import { createServer } from 'node:http'
import { register } from 'node:module'
import test from 'node:test'
import { tokenHash } from '../lib/password.js'
import { springDraftChange, springEventRead, springEventsEnabled } from '../lib/spring-events.js'
import { cookies, runRequest } from './support/request.js'

register('./support/resolve.js', import.meta.url)

const token = 'ab'.repeat(32)
const digest = 'cd'.repeat(32)

test('saves and submits through the authorized Spring event route and preserves error feedback', async t => {
  const requests = []
  let result = { result: 'SAVED', id: 17 }
  let httpStatus = 200
  const server = createServer(async (request, response) => {
    const chunks = []
    for await (const chunk of request) chunks.push(chunk)
    requests.push(JSON.parse(Buffer.concat(chunks)))
    assert.equal(request.url, '/internal/events/manage')
    assert.equal(request.headers.authorization, 'Bearer ' + token)
    assert.equal(request.headers['x-cems-session-hash'], digest)
    assert.equal(request.headers.cookie, undefined)
    response.writeHead(httpStatus, { 'Content-Type': 'application/json' }).end(JSON.stringify(result))
  })
  const origin = await new Promise((resolve, reject) => {
    server.once('error', reject)
    server.listen(0, '127.0.0.1', () => resolve('http://127.0.0.1:' + server.address().port))
  })
  process.env.SPRING_EVENTS_BINDING_URL = origin
  t.after(async () => {
    delete process.env.SPRING_EVENTS_BINDING_URL
    delete process.env.SPRING_EVENTS_SERVICE_TOKEN
    await new Promise(resolve => {
      server.close(resolve)
      server.closeAllConnections()
    })
  })
  assert.equal(springEventsEnabled(), false)
  process.env.SPRING_EVENTS_SERVICE_TOKEN = token
  assert.equal(springEventsEnabled(), true)
  const { saveDraft, changeEvent } = await import('../lib/event/service.js')
  const organizer = { id: 21, roles: ['organizer'], sessionHash: digest }
  const form = new FormData()
  for (const [name, value] of Object.entries({
    title: 'Workshop', description: 'Draft', category: 'Academic', host: 'Course',
    venue: '2', capacity: '3', starts: '2098-05-01T17:00', ends: '2098-05-01T18:00', deadline: '2098-05-01T16:00'
  })) form.set(name, value)
  await runRequest('127.0.0.1', async () => {
    assert.equal(await saveDraft(organizer, null, form), 17)
    result = { result: 'SUBMITTED', id: 17 }
    assert.equal(await changeEvent(organizer, 17, 'submit'), 'Submitted for approval.')
    httpStatus = 409
    result = { result: 'PENDING_LIMIT' }
    await assert.rejects(changeEvent(organizer, 17, 'submit'),
      { status: 409, message: 'You already have five events awaiting approval.' })
  })
  assert.deepEqual(requests[0], { action: 'save', id: null, draft: {
    title: 'Workshop', description: 'Draft', category: 'Academic', host: 'Course', venue: 2, capacity: 3,
    starts: '2098-05-01T17:00', ends: '2098-05-01T18:00', deadline: '2098-05-01T16:00'
  } })
  httpStatus = 200
  result = { result: 'SUBMITTED', id: 18 }
  await assert.rejects(springDraftChange({ action: 'submit', id: 17 }, digest),
    { status: 503, code: 'SERVICE_UNAVAILABLE' })
})

test('reads event details and account-scoped lists through Spring, with dates and denials preserved', async t => {
  let body
  const calls = []
  const server = createServer(async (request, response) => {
    const chunks = []
    for await (const chunk of request) chunks.push(chunk)
    calls.push({ path: request.url, body: JSON.parse(Buffer.concat(chunks)), session: request.headers['x-cems-session-hash'] })
    assert.ok(['/internal/events/read', '/internal/venues/options'].includes(request.url))
    assert.equal(request.headers.authorization, 'Bearer ' + token)
    assert.equal(request.headers.cookie, undefined)
    response.writeHead(200, { 'Content-Type': 'application/json' }).end(JSON.stringify(body))
  })
  process.env.SPRING_EVENTS_URL = await new Promise(resolve =>
    server.listen(0, '127.0.0.1', () => resolve('http://127.0.0.1:' + server.address().port)))
  process.env.SPRING_EVENTS_SERVICE_TOKEN = token
  t.after(async () => {
    delete process.env.SPRING_EVENTS_URL
    delete process.env.SPRING_EVENTS_SERVICE_TOKEN
    await new Promise(resolve => {
      server.close(resolve)
      server.closeAllConnections()
    })
  })
  const { organizerEvents, approvalQueue, approvalOwners, visibleEvent } = await import('../lib/event/service.js')
  const { organizerVenueOptions } = await import('../lib/venue/service.js')
  const user = { id: 21 }
  const eventDate = '2099-01-02T09:00:00-05:00'
  const listed = { id: 17, owner_id: 22, status: 'published', title: 'Fixture event' }
  await runRequest('127.0.0.1', async () => {
    assert.equal((await organizerVenueOptions(user)).rowCount, 0)
    assert.equal(calls.length, 0)
    body = { result: 'OK', event: { ...listed, description: 'Sample', category: 'Academic', host: 'Test host',
      venue_id: 1, venue: 'Test venue', capacity: 5, confirmed: 2, waiting: 0,
      starts_at: eventDate, ends_at: eventDate, deadline: eventDate } }
    const event = await visibleEvent(17, null)
    assert.equal(event.starts_at.toISOString(), '2099-01-02T14:00:00.000Z')
    assert.equal(calls.at(-1).session, undefined)
    assert.equal(calls.at(-1).body.viewerId, null)
    body = { result: 'NOT_FOUND' }
    assert.equal(await visibleEvent(99, null), null)
    body = { result: 'DENIED' }
    assert.deepEqual(await springEventRead('detail', 17, null, null), { accessible: false })
    cookies().set('terrapin_session', digest)
    assert.equal((await approvalOwners(user)).rowCount, 0)
    assert.equal(calls.at(-1).session, tokenHash(digest))
    body = { result: 'OK', rows: [{ ...listed, venue: 'Test venue', starts_at: eventDate }] }
    assert.equal((await organizerEvents(user)).rows[0].starts_at.getUTCHours(), 14)
    body = { result: 'OK', rows: [{ ...listed, status: 'pending', organizer: 'Test organizer', submitted_at: null }] }
    assert.deepEqual((await approvalQueue(user, 22)).rows, body.rows)
    assert.deepEqual(calls.at(-1).body, { action: 'queue', id: 22, viewerId: 21 })
    body = { result: 'OK', rows: [{ id: 0 }] }
    await assert.rejects(approvalOwners(user), { status: 503 })
    body = { result: 'OK', rows: [{ ...listed, venue: 'Test venue', starts_at: 'invalid' }] }
    await assert.rejects(organizerEvents(user), { status: 503 })
    body = { result: 'OK', event: { ...listed, starts_at: eventDate } }
    await assert.rejects(visibleEvent(17, user), { status: 503 })
    body = { result: 'OK', rows: [{ id: 22, name: 'Test organizer', email: 'test@umd.edu' }] }
    assert.deepEqual((await approvalOwners(user)).rows, body.rows)
    body = [{ id: 7, name: 'Test venue', capacity: 99 }]
    assert.deepEqual((await organizerVenueOptions(user)).rows, body)
    assert.deepEqual(calls.at(-1), { path: '/internal/venues/options', body: { id: 21 }, session: tokenHash(digest) })
    body = [{ id: 7, name: 'Test venue', capacity: 0 }]
    await assert.rejects(organizerVenueOptions(user), { status: 503 })
  })
})
