// A channel delivers within the caller's transaction so a notice and its state change commit together.
export const inAppNotificationChannel = {
  async deliver(db, { accountId, eventId, kind, message }) {
    await db.query('select public.deliver_in_app_notification($1,$2,$3,$4)', [accountId, eventId, kind, message])
  }
}
