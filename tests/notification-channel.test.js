import assert from 'node:assert/strict'
import test from 'node:test'
import { inAppNotificationChannel } from '../lib/notification/channel.js'

test('the simulated channel delivers through the supplied transaction', async () => {
  const notice = { accountId: 17, eventId: 31, kind: 'approved', message: "You're approved." }
  const calls = []
  await inAppNotificationChannel.deliver({ query: (...args) => calls.push(args) }, notice)
  assert.deepEqual(calls, [[
    'select public.deliver_in_app_notification($1,$2,$3,$4)',
    [17, 31, 'approved', "You're approved."]
  ]])

  const failure = new Error('Notification insert failed')
  const failingTransaction = { query: async () => { throw failure } }
  await assert.rejects(inAppNotificationChannel.deliver(failingTransaction, notice), { message: failure.message })
})
