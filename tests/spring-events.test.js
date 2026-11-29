import assert from 'node:assert/strict'
import { createServer } from 'node:http'
import { register } from 'node:module'
import test from 'node:test'
import { springDraftChange, springEventsEnabled } from '../lib/spring-events.js'
import { runRequest } from './support/request.js'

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
