import { springOrigin } from './spring-http.js'

export function springAuditEnabled() {
  return Boolean(process.env.SPRING_AUDIT_URL || process.env.SPRING_AUDIT_SERVICE_TOKEN)
}

const digest = /^[0-9a-f]{64}$/

export async function recordSpringAudit(entry, sessionHash, sourceIp) {
  const { SPRING_AUDIT_URL, SPRING_AUDIT_BINDING_URL, SPRING_AUDIT_SERVICE_TOKEN: token } = process.env
  if (!digest.test(token) || (sessionHash && !digest.test(sessionHash))) throw new Error('Invalid audit service credentials')
  const headers = { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' }
  if (sessionHash) headers['X-CEMS-Session-Hash'] = sessionHash
  if (sourceIp) headers['X-CEMS-Source-IP'] = sourceIp
  const response = await fetch(new URL('/internal/audit/ingress', springOrigin(SPRING_AUDIT_URL || SPRING_AUDIT_BINDING_URL || process.env.SPRING_BACKEND_URL)), {
    method: 'POST', headers, body: JSON.stringify(entry), cache: 'no-store',
    credentials: 'omit', redirect: 'error', signal: AbortSignal.timeout(5000)
  })
  if (response.status !== 204) {
    await response.body?.cancel()
    throw new Error('Audit write failed')
  }
}
