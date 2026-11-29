import { query } from '../db.js'
import { currentSessionHash } from '../auth.js'
import { optionalId, Problem } from '../input.js'
import { springJson, springOrigin } from '../spring-http.js'
import { inAppNotificationChannel } from './channel.js'

export async function inbox(user) {
  const { SPRING_INBOX_URL, SPRING_INBOX_BINDING_URL, SPRING_INBOX_SERVICE_TOKEN: token } = process.env
  if (!SPRING_INBOX_URL && !token) return query(`select id,event_id,message,delivered_at from notifications
    where account_id=$1 order by id desc limit 100`, [user.id])

  try {
    if (!/^[0-9a-f]{64}$/.test(token)) throw new Error('Invalid inbox service credentials')
    const sessionHash = await currentSessionHash()
    if (!sessionHash) return { rows: [], rowCount: 0 }
    const response = await fetch(new URL('/internal/notifications/inbox', springOrigin(SPRING_INBOX_URL || SPRING_INBOX_BINDING_URL || process.env.SPRING_BACKEND_URL)), {
      method: 'POST',
      headers: {
        Accept: 'application/json', Authorization: 'Bearer ' + token,
        'Content-Type': 'application/json', 'X-CEMS-Session-Hash': sessionHash
      },
      body: JSON.stringify({ id: user.id }),
      cache: 'no-store',
      credentials: 'omit',
      redirect: 'error',
      signal: AbortSignal.timeout(20_000)
    })
    if (response.status === 204) return { rows: [], rowCount: 0 }
    if (response.status !== 200) {
      await response.body?.cancel()
      throw new Error('Invalid inbox response')
    }
    const notices = await springJson(response, 512 * 1024)
    if (!Array.isArray(notices) || notices.length > 100) throw new Error('Invalid inbox rows')
    const rows = notices.map(({ id, event_id, message, delivered_at }) => {
      const deliveredAt = new Date(delivered_at)
      if (!optionalId(id) || !optionalId(event_id) || typeof message !== 'string' ||
        typeof delivered_at !== 'string' || Number.isNaN(deliveredAt.getTime())) throw new Error('Invalid inbox entry')
      return { id, event_id, message, delivered_at: deliveredAt }
    })
    return { rows, rowCount: rows.length }
  } catch {
    throw new Problem('Inbox temporarily unavailable.', { status: 503, code: 'SERVICE_UNAVAILABLE' })
  }
}

export function notify(db, event, account, kind, message) {
  return inAppNotificationChannel.deliver(db, { accountId: account, eventId: event.id, kind, message })
}
