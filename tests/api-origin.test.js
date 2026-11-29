import assert from 'node:assert/strict'
import { test } from 'node:test'
import { sameOrigin } from '../app/api/respond.js'

test('compares the browser origin to the configured HTTPS gateway behind a reverse proxy', t => {
  const previous = process.env.APP_ORIGIN
  t.after(() => {
    if (previous === undefined) delete process.env.APP_ORIGIN
    else process.env.APP_ORIGIN = previous
  })
  const gateway = 'https://localhost:8443'
  const request = origin => new Request('http://frontend:3000/api/events/1/registrations', {
    headers: { origin, 'x-forwarded-host': 'untrusted.invalid' }
  })
  delete process.env.APP_ORIGIN
  assert.equal(sameOrigin(request('http://frontend:3000')), true)
  process.env.APP_ORIGIN = gateway
  assert.equal(sameOrigin(request(gateway)), true)
  assert.equal(sameOrigin(request('http://frontend:3000')), false)
  assert.equal(sameOrigin(request('https://untrusted.invalid')), false)
  assert.equal(sameOrigin(new Request('http://frontend:3000')), false)
  process.env.APP_ORIGIN = gateway + '/wrong-path'
  assert.throws(() => sameOrigin(request(gateway)), /must be a web origin/)
})
