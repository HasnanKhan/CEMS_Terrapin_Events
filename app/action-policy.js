import { auditAccessDenied, requireRole } from '../lib/auth.js'
import { optionalId, Problem } from '../lib/input.js'

const protectedActions = new Map([
  ['save', { role: 'organizer', auditAction: 'draft_save' }],
  ['submit', { role: 'organizer', auditAction: 'submit' }],
  ['approve', { role: 'administrator', auditAction: 'approve' }],
  ['capacity', { role: 'organizer', auditAction: 'capacity' }],
  ['register', { role: 'attendee', auditAction: 'registration_create' }],
  ['cancel', { role: 'attendee', auditAction: 'registration_cancel' }],
  ['account', { role: 'system_admin', auditAction: 'account_update' }]
])

export async function authorizeAction(user, action, target) {
  const policy = protectedActions.get(action)
  if (!policy) {
    await auditAccessDenied(user, 'unknown_action', null)
    throw new Problem('Action unavailable.', { status: 403, code: 'ACCESS_DENIED' })
  }
  await requireRole(user, [policy.role], policy.auditAction, optionalId(target))
}
