import { randomBytes, randomUUID } from 'node:crypto'
import { mkdir, writeFile } from 'node:fs/promises'
import AxeBuilder from '@axe-core/playwright'
import { expect, test } from '@playwright/test'
import pg from 'pg'
import { tokenHash } from '../../lib/password.js'
import { testDatabase } from '../support/database.js'

const publicPages = [
  { name: 'event directory', url: '/', heading: 'Upcoming events' },
  { name: 'sign-in', url: '/?view=login', heading: 'Sign in' },
  { name: 'signup', url: '/?view=signup', heading: 'Create an account' }
]

async function scan(page, testInfo, report, width) {
  const result = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
    .analyze()
  await mkdir(testInfo.outputDir, { recursive: true })
  await writeFile(testInfo.outputPath(`axe-${width}-${report}.json`), JSON.stringify(result))
  expect(result.violations.map(({ id, nodes }) => ({ id, targets: nodes.map(node => node.target) }))).toEqual([])
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
}

async function withWorkspaceFixtures(page, baseURL, use) {
  const db = new pg.Client({ connectionString: testDatabase().href })
  const marker = randomUUID()
  const token = randomBytes(32).toString('hex')
  let accountId
  let eventIds = []
  await db.connect()
  try {
    const { rows: [account] } = await db.query(`insert into accounts (name,email,password_hash,roles)
      values ('Accessibility fixture',$1,'fixture',array['attendee','organizer','administrator','system_admin'])
      returning id`, [`a11y-${marker.slice(0, 12)}@umd.edu`])
    accountId = account.id
    await db.query("insert into sessions (token_hash,account_id,expires_at) values ($1,$2,now()+interval '30 minutes')",
      [tokenHash(token), accountId])

    const { rows } = await db.query(`insert into events
      (owner_id,venue_id,title,description,category,host,starts_at,ends_at,deadline,capacity,status,submitted_at)
      select $1,v.id,$2 || ' ' || state,'Accessibility fixture','Academic','Test organizer',
        now()+interval '2 days',now()+interval '49 hours',now()+interval '47 hours',3,state,
        case when state='pending' then now() end
      from venues v cross join (values ('published'), ('draft'), ('pending')) states(state)
      where v.name='Iribe Center' returning id,title,status`, [accountId, 'Accessibility ' + marker])
    eventIds = rows.map(event => event.id)
    const published = rows.find(event => event.status === 'published')
    const draft = rows.find(event => event.status === 'draft')
    await db.query("insert into registrations (event_id,account_id,status) values ($1,$2,'confirmed')", [published.id, accountId])
    await db.query("insert into notifications (event_id,account_id,kind,message) values ($1,$2,'confirmed','Accessibility fixture notice')",
      [published.id, accountId])
    await page.context().addCookies([{ name: 'terrapin_session', value: token, url: baseURL }])
    await use({ marker, published, draft })
  } finally {
    try {
      await db.query('delete from notifications where event_id=any($1)', [eventIds])
      await db.query('delete from registrations where event_id=any($1)', [eventIds])
      await db.query('delete from events where id=any($1)', [eventIds])
      if (accountId) {
        await db.query('delete from audit_entries where actor_id=$1', [accountId])
        await db.query('delete from accounts where id=$1', [accountId])
      }
    } finally {
      await db.end()
    }
  }
}

for (const width of [360, 1280]) {
  test.describe(`accessibility at ${width}px`, () => {
    test.use({ viewport: { width, height: 900 } })

    for (const { name, url, heading } of publicPages) {
      test(`${name} has no detected WCAG A or AA violations`, async ({ page }, testInfo) => {
        await page.goto(url)
        await expect(page.getByRole('heading', { name: heading, exact: true })).toBeVisible()
        await scan(page, testInfo, name.replaceAll(' ', '-'), width)
      })
    }

    test('populated workflows have no detected WCAG A or AA violations', async ({ page, baseURL }, testInfo) => {
      await withWorkspaceFixtures(page, baseURL, async ({ marker, published, draft }) => {
        const pages = [
          ['filtered-results', '/?q=' + marker, 'Upcoming events', page.getByRole('link', { name: published.title, exact: true })],
          ['event-detail', '/?event=' + published.id, published.title],
          ['my-events', '/?view=my', 'My events', page.getByText('Confirmed', { exact: true })],
          ['inbox', '/?view=inbox', 'Inbox', page.getByText('Accessibility fixture notice', { exact: true })],
          ['organizer', '/?view=organize', 'Organizer workspace'],
          ['create-draft', '/?view=organize&create=1', 'Create a draft'],
          ['edit-draft', '/?event=' + draft.id, 'Edit draft'],
          ['approvals', '/?view=queue', 'Approval queue'],
          ['roster', '/?view=rosters&event=' + published.id, 'Roster', page.getByRole('table').getByText('Accessibility fixture', { exact: true })],
          ['accounts', '/?view=accounts', 'Accounts']
        ]
        for (const [name, url, heading, populated] of pages) {
          await test.step(name, async () => {
            await page.goto(url)
            await expect(page.getByRole('heading', { name: heading, exact: true })).toBeVisible()
            if (populated) await expect(populated).toBeVisible()
            await scan(page, testInfo, name, width)
          })
        }
      })
    })
  })
}

test('the keyboard skip link moves focus to the main content', async ({ page }) => {
  await page.goto('/')
  await page.keyboard.press('Tab')
  await expect(page.getByRole('link', { name: 'Skip to content', exact: true })).toBeFocused()
  await page.keyboard.press('Enter')
  await expect(page.getByRole('main')).toBeFocused()
})
