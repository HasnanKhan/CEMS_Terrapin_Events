import { randomUUID } from 'node:crypto'
import { expect, test } from '@playwright/test'
import pg from 'pg'
import { testDatabase } from '../support/database.js'
import { signIn } from './sign-in.js'

test('preserves public event details while Spring registration reads are unavailable', async ({ page }) => {
  test.skip(process.env.TEST_SPRING_REGISTRATION_OUTAGE !== '1', 'Requires the isolated Spring outage configuration')
  const db = new pg.Client({ connectionString: testDatabase().href })
  const title = 'Registration outage fixture ' + randomUUID()
  await db.connect()
  let event
  try {
    ({ rows: [event] } = await db.query(`
      insert into events(owner_id,venue_id,title,description,category,host,starts_at,ends_at,deadline,capacity,status)
      select a.id,v.id,$1,'Public event details stay available.','Academic','Campus Test',
        now()+interval '2 days',now()+interval '3 days',now()+interval '1 day',1,'published'
      from accounts a cross join venues v
      where a.email='browser-coordinator@umd.edu' and v.name='Iribe Center' returning id
    `, [title]))
    await page.goto('/?view=login')
    await signIn(page, 'browser-coordinator@umd.edu', 'BrowserCoordinatorTest1')
    await page.goto('/?event=' + event.id)
    await expect(page.getByRole('heading', { name: title })).toBeVisible()
    await expect(page.getByText('Public event details stay available.')).toBeVisible()
    await expect(page.getByText('Registration information is temporarily unavailable.')).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Roster temporarily unavailable' })).toBeVisible()
    await expect(page.getByRole('button', { name: /Register for event|Join waitlist|Update capacity/ })).toHaveCount(0)
    await page.goto('/?view=my')
    await expect(page.getByRole('heading', { name: 'My events temporarily unavailable' })).toBeVisible()
  } finally {
    if (event) await db.query('delete from events where id=$1', [event.id])
    await db.end()
  }
})
