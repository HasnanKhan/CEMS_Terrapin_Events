import { randomBytes } from 'node:crypto'
import { cookies, headers } from 'next/headers'
import { query, transaction } from './db.js'
import { dummyHash, hashPassword, passwordNeedsUpgrade, tokenHash, validEmail, validPassword, verifyPassword } from './password.js'
import { Problem, field, formText, integer, optionalId } from './input.js'
import { clientIp, enforceRateLimit } from './rate-limit.js'
import { springSession } from './spring-session.js'
import { springAccountsEnabled, springManageAccounts } from './spring-accounts.js'
import { springAuthenticate, springAuthenticationEnabled } from './spring-authentication.js'
import { recordSpringAudit, springAuditEnabled } from './spring-audit.js'

const cookieName = 'terrapin_session'
export const extraRoles = ['organizer', 'administrator', 'system_admin']

export async function audit(db, actor, action, target, outcome) {
  const source = clientIp(await headers())
  await db.query('insert into audit_entries(actor_id,action,target,outcome,source_ip) values($1,$2,$3,$4,$5)',
    [actor?.id ?? null, action, target == null ? null : String(target), outcome, source || null])
}

export async function currentSessionHash() {
  const token = (await cookies()).get(cookieName)?.value
  return token && /^[a-f0-9]{64}$/.test(token) ? tokenHash(token) : null
}

export async function currentUser({ forWrite = false } = {}) {
  const sessionHash = await currentSessionHash()
  if (!sessionHash) return null
  const { SPRING_SESSION_URL: origin, SPRING_SESSION_SERVICE_TOKEN: serviceToken } = process.env
  if (origin || serviceToken) {
    const user = await springSession(origin || process.env.SPRING_BACKEND_URL, serviceToken, sessionHash)
    return user && forWrite ? { ...user, sessionHash } : user
  }
  const { rows: [user] } = await query(`
    update sessions s set expires_at=least(now()+interval '30 minutes',s.absolute_expires_at)
    from accounts a where s.token_hash=$1 and s.account_id=a.id and a.active
      and s.expires_at > now() and s.absolute_expires_at > now()
    returning a.id,a.name,a.email,a.roles`, [sessionHash])
  return user && forWrite ? { ...user, sessionHash } : user ?? null
}

export async function requireRole(user, roles, action, target) {
  if (user && roles.some(role => user.roles.includes(role))) return
  await auditAccessDenied(user, action, target)
  if (user) throw new Problem('You do not have permission for this action.', { status: 403, code: 'ACCESS_DENIED' })
  throw new Problem('Please sign in first.', { status: 401, code: 'AUTHENTICATION_REQUIRED' })
}

async function auditRequest(actor, action, target, outcome) {
  if (!springAuditEnabled()) return audit({ query }, actor, action, target, outcome)
  const hash = actor ? await currentSessionHash() : null
  const source = clientIp(await headers())
  try {
    await recordSpringAudit({ actorId: actor?.id ?? null, action, target: target == null ? null : String(target), outcome }, hash, source)
  } catch {
    // An audit outage must neither grant access nor reveal which private targets exist.
    console.error('Spring ingress audit write failed', action, outcome)
  }
}

export const auditAccessDenied = (user, action, target) => auditRequest(user, action, target, 'denied')

const permissionDenied = Symbol()
const sessionEnded = Symbol()

async function lockWriteSession(db, user, action, target) {
  // Lock against deletion through commit and check actual time after acquiring the lock.
  const { rowCount } = await db.query(`with locked_session as materialized (
    select expires_at,absolute_expires_at from sessions
    where token_hash=$1 and account_id=$2 for key share
  ) select 1 from locked_session where least(expires_at,absolute_expires_at) > clock_timestamp()`,
  [user.sessionHash, user.id])
  if (rowCount) return true
  await audit(db, user, action, target, 'denied')
  return false
}

function assertWriteAuthorized(result) {
  if (result === permissionDenied) {
    throw new Problem('You do not have permission for this action.', { status: 403, code: 'ACCESS_DENIED' })
  }
  if (result === sessionEnded) {
    throw new Problem('Your session ended. Please sign in again.', { status: 401, code: 'AUTHENTICATION_REQUIRED' })
  }
}

export async function authorizedTransaction(user, role, action, target, lockTarget, write) {
  const result = await transaction(async db => {
    // Serialize permission changes without blocking foreign-key checks on this account.
    const { rows: [actor] } = await db.query(
      'select active,roles from accounts where id=$1 for no key update', [user.id])
    if (!actor?.active || !actor.roles.includes(role)) {
      await audit(db, actor ? user : null, action, target, 'denied')
      return permissionDenied
    }
    const subject = await lockTarget(db)
    if (!await lockWriteSession(db, user, action, target)) return sessionEnded
    return write(db, subject)
  })
  assertWriteAuthorized(result)
  return result
}

export async function requireRateLimit(scope, subject, actor, action, target = null) {
  try {
    await enforceRateLimit(scope, subject)
  } catch (error) {
    if (error instanceof Problem && error.code === 'RATE_LIMIT_EXCEEDED') {
      await auditRequest(actor, action, target, 'rate_limited')
    }
    throw error
  }
}

export function selfSignupEnabled() {
  const setting = process.env.SELF_SIGNUP_ENABLED
  return setting === undefined || setting === 'true'
}

export async function authenticate(form, signup) {
  if (signup && !selfSignupEnabled()) throw new Problem('Account creation is currently unavailable.')
  const action = signup ? 'signup' : 'login'
  const source = clientIp(await headers())
  await requireRateLimit(action, source ?? 'unknown', null, action)
  let email
  let password
  try {
    email = field(form, 'email').toLowerCase()
    password = formText(form, 'password')
  } catch (error) {
    if (!signup && error instanceof Problem) await auditRequest(null, 'login', null, 'invalid')
    throw error
  }
  if (signup) {
    if (!validEmail(email)) throw new Problem('Use an @umd.edu email address.')
    if (!validPassword(password)) throw new Problem('Use 12–128 characters with at least one letter and one number.')
    const name = field(form, 'name', 100)
    if (!name) throw new Problem('Enter your full name.')
    if (springAuthenticationEnabled()) {
      await springAuthenticate({ action, name, email, password }, source)
    } else {
      const result = await query('insert into accounts(name,email,password_hash) values($1,$2,$3) on conflict(email) do nothing',
        [name, email, await hashPassword(password)])
      if (!result.rowCount) throw new Problem('An account with this email already exists.')
    }
    return 'Account created. You can now sign in.'
  }

  const token = springAuthenticationEnabled()
    ? await springAuthenticate({ action, email: email.slice(0, 254), password: password.length > 128 ? ' '.repeat(129) : password }, source)
    : await localLogin(email, password)
  const jar = await cookies()
  jar.set(cookieName, token, {
    httpOnly: true, secure: process.env.NODE_ENV === 'production', sameSite: 'lax', path: '/'
  })
  return 'Signed in.'
}

async function localLogin(email, password) {
  const token = randomBytes(32).toString('hex')
  const result = await transaction(async db => {
    const { rows: [account] } = await db.query(
      'select *, locked_until > now() as locked from accounts where email=$1 for update', [email.slice(0, 254)])
    if (account?.locked) {
      await audit(db, account, 'login', account.id, 'locked')
      return 'This account is temporarily locked. Try again in 15 minutes.'
    }
    const matches = await verifyPassword(password, account?.password_hash ?? dummyHash)
    if (!account?.active || !matches) {
      if (account?.active) {
        const attempts = (account.locked_until ? 0 : account.failed) + 1
        await db.query(`update accounts set failed=$2,locked_until=case when $2 >= 5 then now()+interval '15 minutes' end
          where id=$1`, [account.id, attempts])
        if (attempts >= 5) await audit(db, account, 'account_lockout', account.id, 'success')
      }
      await audit(db, account, 'login', account?.id, 'failed')
      return 'Email or password is incorrect.'
    }
    const upgraded = passwordNeedsUpgrade(account.password_hash) ? await hashPassword(password) : null
    await db.query('update accounts set failed=0,locked_until=null,password_hash=coalesce($2,password_hash) where id=$1',
      [account.id, upgraded])
    await db.query('insert into sessions(token_hash,account_id,expires_at) values($1,$2,now()+interval \'30 minutes\')', [tokenHash(token), account.id])
    await db.query(`delete from sessions where token_hash in (
      select token_hash from sessions where expires_at <= now() for update skip locked
    )`)
    await audit(db, account, 'login', account.id, 'success')
    return null
  })

  if (result) throw new Problem(result)
  return token
}

export async function signOut() {
  const jar = await cookies()
  const token = jar.get(cookieName)?.value
  if (token) {
    if (springAuthenticationEnabled()) {
      if (/^[a-f0-9]{64}$/.test(token)) await springAuthenticate({ action: 'logout', sessionHash: tokenHash(token) })
    } else {
      await query('delete from sessions where token_hash=$1', [tokenHash(token)])
    }
  }
  jar.delete(cookieName)
}

export async function accountDirectory(user) {
  if (springAccountsEnabled()) {
    const hash = await currentSessionHash()
    if (!hash) return { rows: [], rowCount: 0 }
    try {
      return await springManageAccounts({ action: 'list', viewerId: user.id }, hash)
    } catch (error) {
      if (error instanceof Problem && error.code === 'ACCESS_DENIED') return { rows: [], rowCount: 0 }
      throw error
    }
  }
  return query(`select id,name,email,roles,active from accounts
    where exists (select 1 from accounts viewer where viewer.id=$1 and viewer.active and 'system_admin'=any(viewer.roles))
    order by name,email`, [user.id])
}

export async function updateAccount(user, targetId, form) {
  await requireRole(user, ['system_admin'], 'account_update', optionalId(targetId))
  const id = integer(targetId)
  const chosenRoles = form.getAll('role')
  if (chosenRoles.some(role => !extraRoles.includes(role))) throw new Problem('Choose valid account roles.')
  const roles = ['attendee', ...extraRoles.filter(role => chosenRoles.includes(role))]
  const activeValue = formText(form, 'active')
  if (activeValue !== '' && activeValue !== 'on') throw new Problem('Choose a valid account status.')
  const active = activeValue === 'on'
  if (springAccountsEnabled()) {
    await springManageAccounts({ action: 'update', viewerId: user.id, id, roles: chosenRoles, active },
      user.sessionHash, clientIp(await headers()))
    return
  }
  const updated = await transaction(async db => {
    await db.query('select pg_advisory_xact_lock(215734)')
    const { rows: [target] } = await db.query('select id,roles,active from accounts where id=$1 for no key update', [id])
    const { rows: [actor] } = await db.query('select active,roles from accounts where id=$1', [user.id])
    if (!actor?.active || !actor.roles.includes('system_admin')) {
      await audit(db, user, 'account_update', id, 'denied')
      return permissionDenied
    }
    if (!await lockWriteSession(db, user, 'account_update', id)) return sessionEnded
    if (!target) throw new Problem('Account does not exist.')
    if (!active || !roles.includes('system_admin')) {
      const { rowCount } = await db.query("select 1 from accounts where id<>$1 and active and 'system_admin'=any(roles) limit 1", [id])
      if (!rowCount) throw new Problem('Keep at least one active system administrator.')
    }
    await db.query('update accounts set roles=$2,active=$3 where id=$1', [id, roles, active])
    if (!active) await db.query('delete from sessions where account_id=$1', [id])
    if (target.roles.length !== roles.length || roles.some(role => !target.roles.includes(role))) {
      await audit(db, user, 'role_change', id, 'success')
    }
    if (target.active !== active) {
      await audit(db, user, active ? 'account_activation' : 'account_deactivation', id, 'success')
    }
  })
  assertWriteAuthorized(updated)
}
