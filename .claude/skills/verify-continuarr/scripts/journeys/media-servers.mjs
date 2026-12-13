import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { join } from 'node:path'
import { BACKEND_URL, FRONTEND_URL, RUN_DIR, runJourney, runSql } from '../journey.mjs'

const HOME_PATH = '/settings/media-servers'
const PLEX_PATH = '/api/v1/plex/connection'
const DESKTOP = { width: 1440, height: 900 }
const PHONE = { width: 390, height: 844 }
const TOUCH_TARGET = 44
const HTTP_INTERNAL_SERVER_ERROR = 500
const PHONE_TOOLBAR_INSET = 8
const TYPED_URL = 'http://jellyfin.verify.local:8096'
const NOTHING_SAVED = { url: null, source: null, tokenState: 'NONE' }

// The launch read these from the same shell, so the journey knows what it seeded and which token must never leak.
const plexUrl = process.env.CONTINUARR_PLEX_URL ?? ''
const plexToken = process.env.CONTINUARR_PLEX_TOKEN ?? ''
if (!plexUrl || !plexToken) throw new Error('Launch and drive with CONTINUARR_PLEX_URL and CONTINUARR_PLEX_TOKEN set')

/** @type {{ username: string, password: string }} */
const admin = JSON.parse(
  await readFile(join(RUN_DIR, 'admin-credentials.json'), 'utf8').catch(() => {
    throw new Error('No admin recorded for this run; drive first-run-setup first')
  }),
)
const backendLog = join((await readFile(join(RUN_DIR, 'evidence-dir'), 'utf8')).trim(), 'backend.log')

await runJourney(async ({ page, step, record }) => {
  const jellyfin = page.getByRole('region', { name: 'Jellyfin' })
  const plex = page.getByRole('region', { name: 'Plex' })
  const addJellyfin = page.getByRole('button', { name: /^Add Jellyfin/ })
  const plexSetup = page.getByRole('button', { name: /^Plex setup/ })
  const reload = page.getByRole('button', { name: 'Reload server settings' })
  const readPlex = async () => {
    const response = await page.request.get(`${FRONTEND_URL}${PLEX_PATH}`)
    const text = await response.text()
    assert.ok(!text.includes(plexToken), 'GET never returns the Plex token')
    return { status: response.status(), body: JSON.parse(text) }
  }
  const comingLater = async (/** @type {import('playwright-core').Locator} */ card) => {
    const preview = card.getByText('Preview sync and libraries')
    const sample = card.getByText(/Sample data only/)
    assert.equal(await sample.isVisible(), false, 'sample settings start collapsed')
    await preview.click()
    await sample.waitFor()
    const zone = card.getByRole('group', { name: 'Coming later' })
    const sync = zone.getByRole('switch', { name: 'Sync' })
    const state = {
      zoneDisabled: await zone.isDisabled(),
      switchAriaDisabled: await sync.getAttribute('aria-disabled'),
      switchFocusable: await sync.evaluate((element) => element.tabIndex >= 0),
      intervalDisabled: await zone.getByLabel('Sync interval').isDisabled(),
      testAriaDisabled: await card.getByRole('button', { name: 'Test connection, coming later' }).getAttribute('aria-disabled'),
    }
    await preview.click()
    await sample.waitFor({ state: 'hidden' })
    return state
  }
  /** @type {Awaited<ReturnType<typeof comingLater>>} */
  const inert = {
    zoneDisabled: true,
    switchAriaDisabled: 'true',
    switchFocusable: false,
    intervalDisabled: true,
    testAriaDisabled: 'true',
  }

  await page.setViewportSize(DESKTOP)
  await page.goto(`${FRONTEND_URL}/login`)
  await page.getByLabel('Username').fill(admin.username)
  await page.getByLabel('Password').fill(admin.password)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await page.waitForURL(`${FRONTEND_URL}${HOME_PATH}`)
  await plex.getByText('Seeded from CONTINUARR_PLEX_URL and CONTINUARR_PLEX_TOKEN').waitFor()
  await plex.getByText('Linked', { exact: true }).waitFor()
  assert.equal(await jellyfin.count(), 0, 'Jellyfin has nothing saved, so it has no card')
  assert.ok(await plex.getByRole('button', { name: 'Link with plex.tv', exact: true }).isEnabled(), 'Link with plex.tv is available')
  const plexZone = await comingLater(plex)
  assert.deepEqual(plexZone, inert, 'the Coming later zone and Test connection are inert')
  const originalPlexBox = await plex.boundingBox()
  assert.ok(originalPlexBox, 'the saved Plex card is visible')
  await step('desktop-plex-seeded')

  assert.equal(await plexSetup.count(), 0, 'the saved Plex server already has a card')
  await plex.getByText('Preview sync and libraries').click()
  await step('desktop-plex-preview')
  await plex.getByText('Preview sync and libraries').click()
  await addJellyfin.click()
  await jellyfin.getByText('Nothing saved yet.').waitFor()
  assert.equal(await addJellyfin.count(), 0, 'the Jellyfin action goes away once it has a card')
  const focusedHeading = await page.evaluate(() => document.activeElement?.textContent ?? null)
  assert.equal(focusedHeading, 'Jellyfin', 'focus moves to the added card')
  assert.equal((await plex.boundingBox())?.x, originalPlexBox.x, 'adding Jellyfin keeps Plex in its column')
  const jellyfinZone = await comingLater(jellyfin)
  assert.deepEqual(jellyfinZone, inert, 'both cards have the same inert Coming later zone')
  await step('desktop-both-cards')

  const urlField = jellyfin.getByLabel('Server URL')
  await urlField.fill(TYPED_URL)
  await reload.click()
  await page.getByText('Discard unsaved changes to Jellyfin?').waitFor()
  await step('desktop-reload-asks')
  await page.getByRole('button', { name: 'Cancel' }).click()
  assert.equal(await urlField.inputValue(), TYPED_URL, 'Cancel keeps what was typed')
  await reload.click()
  await page.getByRole('button', { name: 'Discard changes' }).click()
  await page.getByRole('button', { name: 'Reload server settings', disabled: false }).waitFor()
  assert.equal(await urlField.inputValue(), '', 'Discard changes puts back what is saved')
  await step('desktop-reload-discarded')

  await runSql("UPDATE plex_connection SET source = 'PLEX_TV'")
  await reload.click()
  await plex.getByText('Signed in with plex.tv').waitFor()
  await step('desktop-plex-linked-plex-tv-set-by-sql')

  await runSql('UPDATE plex_connection SET token = NULL')
  await reload.click()
  await plex.getByText('The plex.tv sign-in expired.').waitFor()
  await plex.getByText('Re-link needed').waitFor()
  assert.ok(await plex.getByRole('button', { name: 'Re-link with plex.tv', exact: true }).isEnabled(), 'Re-link with plex.tv is available')
  const expired = await readPlex()
  await step('desktop-plex-expired-token-cleared-by-sql')

  await runSql("UPDATE plex_connection SET source = 'ENVIRONMENT'")
  await reload.click()
  await plex.getByText('The Plex token from CONTINUARR_PLEX_TOKEN is gone.').waitFor()
  await plex.getByText('Token missing', { exact: true }).waitFor()
  await step('desktop-plex-seeded-no-token-set-by-sql')

  await page.route(`**${PLEX_PATH}`, (route) => route.fulfill({ status: HTTP_INTERNAL_SERVER_ERROR }))
  await reload.click()
  await page.getByText("Couldn't reload settings.").waitFor()
  await plex.getByText('Token missing', { exact: true }).waitFor()
  await step('desktop-reload-failed-stubbed-500')
  await page.unroute(`**${PLEX_PATH}`)
  await page.getByRole('button', { name: 'Try again' }).click()
  await page.getByText("Couldn't reload settings.").waitFor({ state: 'hidden' })
  // The banner hides as soon as the retry starts. A reload that lands later remounts the card and drops an open confirm.
  await page.getByRole('button', { name: 'Reload server settings', disabled: false }).waitFor()

  await plex.getByRole('button', { name: 'Unlink' }).click()
  await plex.getByText('Unlink Plex?').waitFor()
  await plex.getByText('It comes back on the next start while the env vars are set.', { exact: false }).waitFor()
  await step('desktop-unlink-asks')
  await page.route(`**${PLEX_PATH}`, (route) =>
    route.request().method() === 'DELETE' ? route.fulfill({ status: HTTP_INTERNAL_SERVER_ERROR }) : route.continue(),
  )
  await plex.getByRole('button', { name: 'Unlink' }).click()
  await plex.getByText("Couldn't unlink Plex.").waitFor()
  assert.equal((await readPlex()).body.url, plexUrl, 'a failed unlink keeps the saved connection')
  await step('desktop-unlink-failed-stubbed-500')
  await page.unroute(`**${PLEX_PATH}`)
  await plex.getByRole('button', { name: 'Try again' }).click()
  await plex.getByText('Unlinked. Continuarr no longer reads from this server.').waitFor()
  await plex.getByText('Not linked', { exact: true }).waitFor()
  const unlinked = await readPlex()
  assert.deepEqual(unlinked.body, NOTHING_SAVED, 'Unlink removed the saved connection')
  await step('desktop-unlinked')

  await page.reload()
  await page.getByText('No media servers yet.').waitFor()
  await addJellyfin.waitFor()
  await plexSetup.waitFor()
  await step('desktop-empty')

  await page.route(`**${PLEX_PATH}`, (route) => route.fulfill({ status: HTTP_INTERNAL_SERVER_ERROR }))
  await page.reload()
  await plex.getByText("Couldn't load settings.").waitFor()
  await plex.getByText('Unknown', { exact: true }).waitFor()
  await step('desktop-plex-load-failed-stubbed-500')
  await page.unroute(`**${PLEX_PATH}`)
  await plex.getByRole('button', { name: 'Retry' }).click()
  await page.getByText("Couldn't load settings.").waitFor({ state: 'hidden' })

  const anonymousUnlink = await fetch(`${BACKEND_URL}${PLEX_PATH}`, { method: 'DELETE' })
  assert.ok(anonymousUnlink.status >= 400, 'Unlink without a session is refused')

  await page.setViewportSize(PHONE)
  await page.reload()
  await page.getByText('No media servers yet.').waitFor()
  await step('phone-empty')
  await plexSetup.click()
  await plex.getByRole('button', { name: 'Link with plex.tv', exact: true }).waitFor()
  await plex.getByText('Not linked', { exact: true }).waitFor()
  await addJellyfin.click()
  await jellyfin.getByText('Nothing saved yet.').waitFor()
  const phoneReload = await reload.boundingBox()
  assert.ok(phoneReload, 'Reload is on screen')
  assert.equal(phoneReload.height, TOUCH_TARGET, 'phone toolbar buttons are 44px')
  await step('phone-both-cards')

  await jellyfin.getByLabel('Server URL').fill(TYPED_URL)
  await reload.click()
  const question = page.getByRole('group', { name: 'Discard unsaved changes to Jellyfin?' })
  await question.waitFor()
  assert.equal(await reload.count(), 0, 'the question takes the place of Reload')
  const phoneQuestion = await question.boundingBox()
  const phoneCancel = await question.getByRole('button', { name: 'Cancel' }).boundingBox()
  const phoneDiscard = await question.getByRole('button', { name: 'Discard changes' }).boundingBox()
  assert.ok(phoneQuestion && phoneCancel && phoneDiscard, 'the question and its buttons are on screen')
  assert.equal(Math.round(phoneQuestion.width), PHONE.width - 2 * PHONE_TOOLBAR_INSET, 'the question takes a full-width row')
  assert.equal(Math.round(phoneCancel.width), Math.round(phoneDiscard.width), 'Cancel and Discard changes share the row')
  await step('phone-reload-asks')
  await question.getByRole('button', { name: 'Cancel' }).click()
  await reload.waitFor()

  assert.ok(!(await readFile(backendLog, 'utf8')).includes(plexToken), 'the backend log never holds the Plex token')
  await record('media-servers', {
    comingLater: plexZone,
    expired: expired.body,
    unlinked,
    anonymousUnlinkStatus: anonymousUnlink.status,
    phoneReloadHeight: phoneReload.height,
    phoneQuestionWidth: phoneQuestion.width,
    tokenInResponsesOrBackendLog: false,
  })
})
