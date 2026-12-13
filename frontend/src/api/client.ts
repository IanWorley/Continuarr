// The one way pages call the backend: same-origin fetch with the session cookie and Spring
// Security's SPA CSRF token. See docs/plan.md#security.

import createClient from 'openapi-fetch'
import type { components, paths } from './schema'

export const CSRF_COOKIE_NAME = 'XSRF-TOKEN'
export const CSRF_HEADER_NAME = 'X-XSRF-TOKEN'
export const AUTH_PATH = '/api/v1/auth'
export const CSRF_PATH = '/api/csrf'
export const LOGIN_PATH = '/api/login'
export const LOGOUT_PATH = '/api/logout'
export const SETUP_PATH = '/api/setup'
export const JELLYFIN_CONNECTION_PATH = '/api/v1/jellyfin/connection'
export const PLEX_CONNECTION_PATH = '/api/v1/plex/connection'
const PLEX_LINK_PATH = '/api/v1/plex/link'
export const API_TIMEOUT_MS = 10_000

export type HttpMethod = 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'

const STATE_CHANGING_METHODS: ReadonlySet<HttpMethod> = new Set(['POST', 'PUT', 'PATCH', 'DELETE'])
const HTTP_METHODS: ReadonlySet<string> = new Set<HttpMethod>(['GET', 'POST', 'PUT', 'PATCH', 'DELETE'])

const isHttpMethod = (method: string): method is HttpMethod => HTTP_METHODS.has(method)

// Typed requests for the paths in openapi.json. Every call still goes out through apiFetch, so CSRF, the session cookie,
// and the timeout stay in one place. openapi-fetch needs an absolute base URL to build its Request.
const api = createClient<paths>({
  baseUrl: globalThis.location.origin,
  fetch: async (request) => {
    const url = new URL(request.url)
    const method = request.method.toUpperCase()
    if (!isHttpMethod(method)) throw new Error(`Unsupported method ${request.method}`)
    const body = request.body ? await request.text() : null
    const response = await apiFetch(`${url.pathname}${url.search}`, { method, headers: request.headers, body })
    if (response.ok) return response
    // openapi-fetch reads an error body before it returns, and a body that never finishes would turn a clear status
    // into a timeout. The fetchers report only the status, so it gets a copy without the body.
    void response.body?.cancel()
    return new Response(null, { status: response.status, statusText: response.statusText, headers: response.headers })
  },
})

export type ApiRequestInit = Omit<RequestInit, 'method' | 'credentials'> & { method?: HttpMethod }

export interface Credentials {
  username: string
  password: string
}

export type Session = components['schemas']['Session']
export type SetupRequest = components['schemas']['SetupRequest']
export type SetupStatus = components['schemas']['SetupStatus']
export type JellyfinConnection = components['schemas']['JellyfinConnectionResponse']
export type JellyfinConnectionRequest = components['schemas']['JellyfinConnectionRequest']
export type JellyfinConnectionProblem = components['schemas']['JellyfinConnectionProblem']
export type PlexConnection = components['schemas']['PlexConnectionResponse']

/**
 * Sends a request to the backend. State-changing methods carry the CSRF token, fetching it
 * first if this browser has none yet. The whole call rejects if it takes longer than
 * API_TIMEOUT_MS.
 */
export async function apiFetch(path: string, init: ApiRequestInit = {}): Promise<Response> {
  const method = init.method ?? 'GET'
  const timeout = AbortSignal.timeout(API_TIMEOUT_MS)
  const signal = init.signal ? AbortSignal.any([timeout, init.signal]) : timeout
  const headers = new Headers(init.headers)
  if (STATE_CHANGING_METHODS.has(method)) {
    headers.set(CSRF_HEADER_NAME, await csrfToken(signal))
  }
  return fetch(path, { ...init, method, headers, credentials: 'same-origin', signal })
}

/** Form login; answers 204 on success and 401 on bad credentials. */
export function login({ username, password }: Credentials): Promise<Response> {
  return apiFetch(LOGIN_PATH, { method: 'POST', body: new URLSearchParams({ username, password }) })
}

export function logout(): Promise<Response> {
  return apiFetch(LOGOUT_PATH, { method: 'POST' })
}

/** The signed-in admin; rejects when this browser has no session. */
export async function fetchSession(): Promise<Session> {
  const { data, response } = await api.GET(AUTH_PATH)
  if (data === undefined) throw new Error(`GET ${AUTH_PATH} returned ${response.status}`)
  return data
}

/** Whether the admin still has to be created; anyone may ask. */
export async function fetchSetupStatus(): Promise<SetupStatus> {
  const { data, response } = await api.GET(SETUP_PATH)
  if (data === undefined) throw new Error(`GET ${SETUP_PATH} returned ${response.status}`)
  return data
}

/** Creates the admin; answers 204, or 400, 403, or 409 as documented in openapi.json. */
export function setUp(request: SetupRequest): Promise<Response> {
  return apiFetch(SETUP_PATH, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  })
}

/** The saved Jellyfin URL and whether an API key is saved. Never the key itself. */
export async function fetchJellyfinConnection(): Promise<JellyfinConnection> {
  const { data, response } = await api.GET(JELLYFIN_CONNECTION_PATH)
  if (data === undefined) throw new Error(`GET ${JELLYFIN_CONNECTION_PATH} returned ${response.status}`)
  return data
}

/** Replaces the saved connection; answers 204, or 400 as documented in openapi.json. */
export function saveJellyfinConnection(request: JellyfinConnectionRequest): Promise<Response> {
  return apiFetch(JELLYFIN_CONNECTION_PATH, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  })
}

/** The saved Plex URL, how it was linked, and whether a token is saved. Never the token itself. */
export async function fetchPlexConnection(): Promise<PlexConnection> {
  const { data, response } = await api.GET(PLEX_CONNECTION_PATH)
  if (data === undefined) throw new Error(`GET ${PLEX_CONNECTION_PATH} returned ${response.status}`)
  return data
}

/** Forgets the saved Plex URL and token; answers 204 even when nothing was saved. */
export function unlinkPlex(): Promise<Response> {
  return apiFetch(PLEX_CONNECTION_PATH, { method: 'DELETE' })
}

// #254 defines these responses until the link routes appear in OpenAPI.
export interface PlexServer {
  id: string
  name: string
  connections: { uri: string; local: boolean; relay: boolean }[]
}

export type PlexLink =
  | { state: 'NONE' | 'PENDING' | 'EXPIRED' }
  | { state: 'SERVERS'; servers: PlexServer[] }

export class PlexLinkError extends Error {}

const BAD_GATEWAY = 502
const SERVICE_UNAVAILABLE = 503

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null
}

function readServer(value: unknown): PlexServer {
  if (!isRecord(value)) throw new Error('Invalid Plex server')
  const { id, name, connections } = value
  if (typeof id !== 'string' || typeof name !== 'string' || !Array.isArray(connections)) {
    throw new Error('Invalid Plex server')
  }
  return {
    id,
    name,
    connections: connections.map((connection: unknown) => {
      if (!isRecord(connection)) throw new Error('Invalid Plex connection')
      const { uri, local, relay } = connection
      if (typeof uri !== 'string' || typeof local !== 'boolean' || typeof relay !== 'boolean') {
        throw new Error('Invalid Plex connection')
      }
      return { uri, local, relay }
    }),
  }
}

async function readPlexLink(response: Response): Promise<PlexLink> {
  if (response.status === BAD_GATEWAY) throw new PlexLinkError('Plex returned an unexpected response.')
  if (response.status === SERVICE_UNAVAILABLE) throw new PlexLinkError("Continuarr couldn't reach Plex.")
  if (!response.ok) throw new Error("Couldn't link Plex.")

  const link: unknown = await response.json()
  if (!isRecord(link)) throw new Error('Invalid Plex link')
  const state = link['state']
  switch (state) {
    case 'NONE':
    case 'PENDING':
    case 'EXPIRED':
      return { state }
    case 'SERVERS':
      if (!Array.isArray(link['servers'])) throw new Error('Invalid Plex servers')
      return { state, servers: link['servers'].map(readServer) }
    default:
      throw new Error("Couldn't link Plex.")
  }
}

export async function startPlexLink(): Promise<void> {
  const link = await readPlexLink(await apiFetch(PLEX_LINK_PATH, { method: 'POST' }))
  if (link.state !== 'PENDING') throw new Error("Couldn't link Plex.")
}

export async function currentPlexLink(signal: AbortSignal): Promise<PlexLink> {
  return readPlexLink(await apiFetch(`${PLEX_LINK_PATH}/current`, { signal }))
}

export function cancelPlexLink(): Promise<Response> {
  return apiFetch(PLEX_LINK_PATH, { method: 'DELETE' })
}

export function choosePlexServer(serverId: string, uri: string): Promise<Response> {
  return apiFetch(PLEX_CONNECTION_PATH, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ serverId, uri }),
  })
}

// Read from the cookie on every request rather than cached: Spring rotates the token on login
// and logout, and the browser's cookie is always the current one.
async function csrfToken(signal: AbortSignal): Promise<string> {
  const existing = readCsrfCookie()
  if (existing) return existing

  const response = await fetch(CSRF_PATH, { credentials: 'same-origin', signal })
  const token = readCsrfCookie()
  if (!response.ok || !token) {
    throw new Error(`GET ${CSRF_PATH} returned ${response.status} without a ${CSRF_COOKIE_NAME} cookie`)
  }
  return token
}

function readCsrfCookie(): string | undefined {
  const prefix = `${CSRF_COOKIE_NAME}=`
  const cookie = document.cookie.split('; ').find((entry) => entry.startsWith(prefix))
  const value = cookie?.slice(prefix.length)
  return value ? decodeURIComponent(value) : undefined
}
