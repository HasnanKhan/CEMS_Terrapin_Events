import { defineConfig } from '@playwright/test'
import { testDatabase } from './tests/support/database.js'

const database = testDatabase()

function testSpringOrigin(key) {
  const value = process.env[key] ?? ''
  if (!value) return ''
  const origin = new URL(value)
  if (origin.protocol !== 'http:' || !['localhost', '127.0.0.1', '[::1]'].includes(origin.hostname)
    || origin.href !== origin.origin + '/') {
    throw new Error(`Set ${key} to an isolated HTTP origin on localhost.`)
  }
  return origin.origin
}

function testSpringService(service) {
  const originKey = `TEST_SPRING_${service}_URL`
  const tokenKey = `TEST_SPRING_${service}_SERVICE_TOKEN`
  const origin = testSpringOrigin(originKey)
  const token = process.env[tokenKey] ?? ''
  if ((origin && !token) || (token && ((!origin && !springBackend) || !/^[a-f0-9]{64}$/.test(token)))) {
    throw new Error(`Set both ${originKey} and a 64-character hexadecimal ${tokenKey}.`)
  }
  return { origin, token }
}

const springBackend = testSpringOrigin('TEST_SPRING_BACKEND_URL')
const runtimeDatabase = springBackend ? null :
  testDatabase(process.env.TEST_RUNTIME_DATABASE_URL ?? database.href, 'TEST_RUNTIME_DATABASE_URL')
if (runtimeDatabase && (runtimeDatabase.protocol !== database.protocol ||
    runtimeDatabase.host !== database.host || runtimeDatabase.pathname !== database.pathname)) {
  throw new Error('TEST_RUNTIME_DATABASE_URL must target the same isolated test database.')
}
const springCatalog = testSpringOrigin('TEST_SPRING_CATALOG_URL')
const springSession = testSpringService('SESSION')
const springApproval = testSpringService('APPROVAL')
const springRegistration = testSpringService('REGISTRATION')
const springEvents = testSpringService('EVENTS')
const springInbox = testSpringService('INBOX')
const springAccounts = testSpringService('ACCOUNTS')
const springAuth = testSpringService('AUTH')
const springRate = testSpringService('RATE')
const springAudit = testSpringService('AUDIT')
const springMaintenance = testSpringService('MAINTENANCE')

const scripts = 'npm run db:setup && '
const withoutDatabase = 'DATABASE_URL= DATABASE_URL_UNPOOLED= TEST_DATABASE_URL= TEST_RUNTIME_DATABASE_URL= '

const baseURL = 'http://localhost:3117'
export default defineConfig({
  testDir: './tests/browser',
  timeout: 60000,
  workers: process.env.CI ? 2 : undefined,
  use: {
    baseURL,
    browserName: 'chromium',
    launchOptions: { executablePath: process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH },
    trace: 'retain-on-failure'
  },
  webServer: {
    command: scripts + (springBackend ? withoutDatabase : '') + 'npm run start -- --hostname localhost --port 3117',
    url: baseURL,
    timeout: 30000,
    reuseExistingServer: false,
    env: {
      DATABASE_URL: runtimeDatabase?.href ?? '',
      DATABASE_URL_UNPOOLED: database.href,
      BOOTSTRAP_EMAIL: 'browser-coordinator@umd.edu',
      BOOTSTRAP_PASSWORD: 'BrowserCoordinatorTest1',
      SEED_DEMO: 'false',
      SELF_SIGNUP_ENABLED: 'true',
      SPRING_BACKEND_URL: springBackend,
      SPRING_CATALOG_URL: springCatalog,
      SPRING_SESSION_URL: springSession.origin,
      SPRING_SESSION_SERVICE_TOKEN: springSession.token,
      SPRING_APPROVAL_URL: springApproval.origin,
      SPRING_APPROVAL_SERVICE_TOKEN: springApproval.token,
      SPRING_REGISTRATION_URL: springRegistration.origin,
      SPRING_REGISTRATION_SERVICE_TOKEN: springRegistration.token,
      SPRING_EVENTS_URL: springEvents.origin,
      SPRING_EVENTS_SERVICE_TOKEN: springEvents.token,
      SPRING_INBOX_URL: springInbox.origin,
      SPRING_INBOX_SERVICE_TOKEN: springInbox.token,
      SPRING_ACCOUNTS_URL: springAccounts.origin,
      SPRING_ACCOUNTS_SERVICE_TOKEN: springAccounts.token,
      SPRING_AUTH_URL: springAuth.origin,
      SPRING_AUTH_SERVICE_TOKEN: springAuth.token,
      SPRING_RATE_URL: springRate.origin,
      SPRING_RATE_SERVICE_TOKEN: springRate.token,
      SPRING_AUDIT_URL: springAudit.origin,
      SPRING_AUDIT_SERVICE_TOKEN: springAudit.token,
      SPRING_MAINTENANCE_URL: springMaintenance.origin,
      SPRING_MAINTENANCE_SERVICE_TOKEN: springMaintenance.token,
      CRON_SECRET: process.env.TEST_CRON_SECRET ?? ''
    }
  }
})
