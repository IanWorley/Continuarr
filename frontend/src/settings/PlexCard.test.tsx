// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { CSRF_COOKIE_NAME, PLEX_CONNECTION_PATH, type PlexConnection } from '../api/client.ts'
import { PlexCard } from './PlexCard.tsx'

const SAVED_URL = 'http://plex.home.lan:32400'
const HTTP_NO_CONTENT = 204
const HTTP_INTERNAL_SERVER_ERROR = 500

const NOTHING_SAVED: PlexConnection = { url: null, source: null, tokenState: 'NONE' }
const LINKED: PlexConnection = { url: SAVED_URL, source: 'PLEX_TV', tokenState: 'STORED' }
const EXPIRED: PlexConnection = { url: SAVED_URL, source: 'PLEX_TV', tokenState: 'NONE' }
const SEEDED: PlexConnection = { url: SAVED_URL, source: 'ENVIRONMENT', tokenState: 'STORED' }

const fetchMock = vi.fn<(path: string, init?: RequestInit) => Promise<Response>>()

function stubBackend(saved: PlexConnection, unlinkStatus = HTTP_NO_CONTENT) {
  fetchMock.mockImplementation(async (path, init) => {
    if (path !== PLEX_CONNECTION_PATH) throw new Error(`Unexpected request to ${path}`)
    return init?.method === 'DELETE' ? new Response(null, { status: unlinkStatus }) : Response.json(saved)
  })
}

const deletes = () => fetchMock.mock.calls.filter(([, init]) => init?.method === 'DELETE')
const button = (name: string) => screen.getByRole('button', { name })

function openCard() {
  render(
    <QueryClientProvider client={new QueryClient()}>
      <PlexCard />
    </QueryClientProvider>,
  )
}

beforeEach(() => {
  vi.stubGlobal('fetch', fetchMock)
  document.cookie = `${CSRF_COOKIE_NAME}=token; path=/`
})

afterEach(() => {
  cleanup()
  fetchMock.mockReset()
  document.cookie = `${CSRF_COOKIE_NAME}=; path=/; max-age=0`
  vi.unstubAllGlobals()
})

it.each([
  {
    state: 'nothing saved',
    saved: NOTHING_SAVED,
    pill: 'Not linked',
    meta: 'Not linked yet',
    link: 'Link with plex.tv',
    canUnlink: false,
  },
  {
    state: 'a plex.tv link',
    saved: LINKED,
    pill: 'Linked',
    meta: 'Signed in with plex.tv',
    link: 'Re-link',
    canUnlink: true,
  },
  {
    state: 'a link seeded from env vars',
    saved: SEEDED,
    pill: 'Linked',
    meta: 'Seeded from CONTINUARR_PLEX_URL and CONTINUARR_PLEX_TOKEN',
    link: 'Link with plex.tv',
    canUnlink: true,
  },
  {
    state: 'a saved URL with no token',
    saved: EXPIRED,
    pill: 'Re-link needed',
    meta: "No token saved, so Continuarr can't read from Plex",
    link: 'Re-link with plex.tv',
    canUnlink: true,
  },
])('shows $state with its pill, meta line, and plex.tv action', async ({ saved, pill, meta, link, canUnlink }) => {
  stubBackend(saved)
  openCard()

  expect(await screen.findByText(pill)).toBeDefined()
  expect(screen.getByText(meta)).toBeDefined()
  expect(button(link).matches(':disabled, [aria-disabled=true]')).toBe(false)
  expect(screen.queryByRole('button', { name: 'Unlink' }) !== null).toBe(canUnlink)
})

it('warns that an expired link has paused syncing', async () => {
  stubBackend(EXPIRED)
  openCard()

  expect(await screen.findByText('The plex.tv sign-in expired.')).toBeDefined()
})

it('points a seeded connection whose token is gone at the env var, not plex.tv', async () => {
  stubBackend({ ...EXPIRED, source: 'ENVIRONMENT' })
  openCard()

  expect(await screen.findByText('The Plex token from CONTINUARR_PLEX_TOKEN is gone.')).toBeDefined()
  expect(screen.getByText('Token missing')).toBeDefined()
  expect(screen.queryByText(/plex\.tv sign-in|Re-link|no key to paste/)).toBeNull()
  expect(screen.queryByRole('button', { name: /Re-link/ })).toBeNull()
})

it('asks before it unlinks, and Cancel sends nothing', async () => {
  stubBackend(LINKED)
  openCard()

  fireEvent.click(await screen.findByRole('button', { name: 'Unlink' }))
  expect(screen.getByText('Unlink Plex?')).toBeDefined()
  expect(document.activeElement).toBe(button('Cancel'))
  fireEvent.click(button('Cancel'))

  expect(screen.queryByText('Unlink Plex?')).toBeNull()
  expect(document.activeElement).toBe(button('Unlink'))
  expect(deletes()).toHaveLength(0)
})

it('unlinks after the confirm and shows Plex as not linked', async () => {
  stubBackend(LINKED)
  openCard()

  fireEvent.click(await screen.findByRole('button', { name: 'Unlink' }))
  fireEvent.click(button('Unlink'))

  expect(await screen.findByText('Unlinked. Continuarr no longer reads from this server.')).toBeDefined()
  expect(screen.getByText('Not linked')).toBeDefined()
  expect(deletes()).toHaveLength(1)
})

it('ignores Cancel while Unlink runs, so only one request goes out', async () => {
  stubBackend(LINKED)
  openCard()
  fireEvent.click(await screen.findByRole('button', { name: 'Unlink' }))
  fireEvent.click(button('Unlink'))

  fireEvent.click(button('Cancel'))

  expect(screen.getByText('Unlink Plex?')).toBeDefined()
  expect(await screen.findByText('Not linked')).toBeDefined()
  expect(deletes()).toHaveLength(1)
})

it('keeps the link and offers Try again when Unlink fails', async () => {
  stubBackend(LINKED, HTTP_INTERNAL_SERVER_ERROR)
  openCard()

  fireEvent.click(await screen.findByRole('button', { name: 'Unlink' }))
  fireEvent.click(button('Unlink'))

  expect(await screen.findByText("Couldn't unlink Plex.")).toBeDefined()
  expect(screen.getByText('Linked')).toBeDefined()
  expect(button('Try again')).toBeDefined()
})

it.each([
  { scenario: 'on the first read', retry: false },
  { scenario: 'after retrying a failed read', retry: true },
])('reloads the saved server and shows Linked $scenario', async ({ retry }) => {
  const pollMs = 2_000
  const server = { id: 'home', name: 'Home', connections: [{ uri: SAVED_URL, local: true, relay: false }] }
  fetchMock
    .mockResolvedValueOnce(Response.json(NOTHING_SAVED))
    .mockResolvedValueOnce(Response.json({ state: 'PENDING' }))
    .mockResolvedValueOnce(Response.json({ state: 'SERVERS', servers: [server] }))
    .mockResolvedValueOnce(Response.json(LINKED))
  if (retry) fetchMock.mockResolvedValueOnce(new Response(null, { status: HTTP_INTERNAL_SERVER_ERROR }))
  fetchMock.mockResolvedValueOnce(Response.json(LINKED))
  openCard()
  const link = await screen.findByRole('button', { name: 'Link with plex.tv' })
  vi.useFakeTimers()
  try {
    await act(async () => { fireEvent.click(link) })
    await act(() => vi.advanceTimersByTimeAsync(pollMs))
    await act(async () => { fireEvent.click(button(`Local · ${SAVED_URL}`)) })
    await act(() => vi.advanceTimersByTimeAsync(0))
    if (retry) {
      await act(async () => { fireEvent.click(button('Try again')) })
      await act(() => vi.advanceTimersByTimeAsync(0))
    }
    expect(fetchMock).toHaveBeenLastCalledWith(PLEX_CONNECTION_PATH, expect.objectContaining({ method: 'GET' }))
    expect(screen.getByText('Linked')).toBeDefined()
    expect(button('Re-link')).toBeDefined()
  } finally {
    vi.useRealTimers()
  }
})
