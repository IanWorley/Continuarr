// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { CSRF_COOKIE_NAME, CSRF_HEADER_NAME } from '../api/client.ts'
import { LinkWithPlexButton } from './LinkWithPlexButton.tsx'

const LINK = '/api/v1/plex/link'
const CURRENT = '/api/v1/plex/link/current'
const CONNECTION = '/api/v1/plex/connection'
const POLL_MS = 2_000
const NO_CONTENT = 204
const BAD_GATEWAY = 502
const UNAVAILABLE = 503
const BAD_REQUEST = 400
const CONFLICT = 409
const LABEL = 'Link with plex.tv'
const LOCAL = 'http://plex.lan:32400'
const RELAY = 'https://relay.example'
const SECRET = 'never-display-this'
const SERVERS = {
  state: 'SERVERS',
  servers: [
    { id: 'first', name: 'Office', connections: [] },
    {
      id: 'second',
      name: 'Living room',
      accessToken: SECRET,
      connections: [
        { uri: LOCAL, local: true, relay: false },
        { uri: RELAY, local: false, relay: true },
      ],
    },
  ],
}
const request = vi.fn<(path: string, init: RequestInit) => Promise<Response>>()

beforeEach(() => {
  vi.useFakeTimers()
  vi.stubGlobal('fetch', request)
  document.cookie = `${CSRF_COOKIE_NAME}=csrf; path=/`
  render(
    <QueryClientProvider client={new QueryClient()}>
      <LinkWithPlexButton label={LABEL} primary onStart={vi.fn<() => void>()} />
    </QueryClientProvider>,
  )
})

afterEach(() => {
  cleanup()
  request.mockReset()
  vi.useRealTimers()
  vi.unstubAllGlobals()
  document.cookie = `${CSRF_COOKIE_NAME}=; path=/; max-age=0`
})

async function click(name: string | RegExp) {
  await act(async () => {
    fireEvent.click(screen.getByRole('button', { name }))
  })
}

async function tick() {
  await act(() => vi.advanceTimersByTimeAsync(POLL_MS))
}

async function start() {
  request.mockResolvedValueOnce(Response.json({ state: 'PENDING', code: SECRET }))
  await click(LABEL)
}

it.each([
  [BAD_GATEWAY, 'unexpected response'],
  [UNAVAILABLE, "couldn't reach Plex"],
] as const)('reports a %i on the card without echoing the error body', async (status, message) => {
  request.mockResolvedValueOnce(new Response(SECRET, { status }))
  await click(LABEL)

  expect(screen.getByRole('alert').textContent).toContain(message)
  expect(document.body.innerHTML).not.toContain(SECRET)
  expect(screen.getByRole('button', { name: 'Try again' })).toBeDefined()
})

it('waits on the card and polls only while pending, without a code or external sign-in', async () => {
  await start()
  expect(request).toHaveBeenCalledWith(LINK, expect.objectContaining({ method: 'POST' }))
  expect(new Headers(request.mock.calls[0]?.[1].headers).get(CSRF_HEADER_NAME)).toBe('csrf')
  expect(screen.getByText(/Waiting for plex/)).toBeDefined()
  expect(document.querySelector('iframe, a, input')).toBeNull()
  expect(document.body.innerHTML).not.toContain(SECRET)

  request.mockResolvedValueOnce(Response.json({ state: 'PENDING', code: SECRET }))
  await tick()
  expect(request).toHaveBeenLastCalledWith(CURRENT, expect.objectContaining({ method: 'GET' }))
  expect(document.body.innerHTML).not.toContain(SECRET)
  request.mockResolvedValueOnce(Response.json(SERVERS))
  await tick()
  expect(screen.getByText('Office')).toBeDefined()
  expect(screen.getByText('Living room')).toBeDefined()
  expect(screen.getByText(`Local · ${LOCAL}`)).toBeDefined()
  expect(document.body.innerHTML).not.toContain(SECRET)
  const calls = request.mock.calls.length
  await tick()
  expect(request).toHaveBeenCalledTimes(calls)
})

it('stops on a failed poll and offers a retry without exposing the response', async () => {
  await start()
  request.mockResolvedValueOnce(new Response(SECRET, { status: UNAVAILABLE }))
  await tick()
  await tick()
  expect(screen.getByRole('alert').textContent).toContain("couldn't reach Plex")
  expect(document.body.innerHTML).not.toContain(SECRET)
  expect(request.mock.calls.map(([path]) => path)).toEqual([LINK, CURRENT])
  expect(screen.getByRole('button', { name: 'Try again' })).toBeDefined()
})

it('does not overlap polls and aborts the outstanding request on unmount', async () => {
  await start()
  let resolve: (value: Response) => void = vi.fn<() => void>()
  request.mockReturnValueOnce(
    new Promise((settle) => {
      resolve = settle
    }),
  )
  await tick()
  const signal = request.mock.lastCall?.[1].signal
  expect(signal?.aborted).toBe(false)
  await tick()
  cleanup()
  expect(signal?.aborted).toBe(true)
  resolve(Response.json({ state: 'PENDING' }))
  await tick()
  expect(request.mock.calls.map(([path]) => path)).toEqual([LINK, CURRENT])
})

it('clears the scheduled poll on unmount', async () => {
  await start()
  cleanup()
  await tick()
  expect(request).toHaveBeenCalledTimes(1)
})

it('cancels the pending link without deleting a saved connection', async () => {
  await start()
  request.mockResolvedValueOnce(new Response(null, { status: NO_CONTENT }))
  await click('Cancel')
  await tick()
  expect(request).toHaveBeenLastCalledWith(LINK, expect.objectContaining({ method: 'DELETE' }))
  expect(screen.getByRole('button', { name: LABEL })).toBeDefined()
})

it('retries a failed cancellation without starting another link', async () => {
  await start()
  request.mockResolvedValueOnce(new Response(null, { status: UNAVAILABLE }))
  await click('Cancel')
  expect(screen.getByRole('alert').textContent).toContain("Couldn't cancel")
  request.mockResolvedValueOnce(new Response(null, { status: NO_CONTENT }))
  await click('Try again')
  expect(request).toHaveBeenLastCalledWith(LINK, expect.objectContaining({ method: 'DELETE' }))
  expect(screen.getByRole('button', { name: LABEL })).toBeDefined()
})

it.each(['NONE', 'EXPIRED'])('stops polling on %s and allows a fresh attempt', async (state) => {
  await start()
  request.mockResolvedValueOnce(Response.json({ state }))
  await tick()
  expect(screen.getByRole('alert').textContent).toContain('expired')
  await tick()
  request.mockResolvedValueOnce(Response.json({ state: 'PENDING' }))
  await click('Try again')
  expect(request.mock.calls.map(([path]) => path)).toEqual([LINK, CURRENT, LINK])
  expect(screen.getByText(/Waiting for plex/)).toBeDefined()
})

it.each([BAD_REQUEST, CONFLICT])('sends only the selected server and URI and handles a %i', async (status) => {
  await start()
  request.mockResolvedValueOnce(Response.json(SERVERS))
  await tick()
  request.mockResolvedValueOnce(new Response(SECRET, { status }))
  await click(/Remote \(relay\)/)
  expect(request).toHaveBeenLastCalledWith(CONNECTION, expect.objectContaining({
    method: 'PUT',
    body: JSON.stringify({ serverId: 'second', uri: RELAY }),
  }))
  expect(screen.getByRole('alert').textContent).toContain(status === CONFLICT ? 'expired' : 'no longer available')
  expect(document.body.innerHTML).not.toContain(SECRET)
})
