import type { ServerKind } from './servers.ts'

// Made-up values for each card's Coming later zone, from the v9 mockup. Nothing here comes from a server. They
// show where sync and health data will go until there are endpoints for them.

export const SYNC_INTERVALS = ['Every 5 minutes', 'Every 15 minutes', 'Hourly'] as const
export type SyncInterval = (typeof SYNC_INTERVALS)[number]

export interface LibrarySample {
  readonly name: string
  readonly type: string
  readonly items: number
  readonly included: boolean
  /** How long ago it was scanned, or null for a library sync skips. */
  readonly scannedAgo: string | null
}

export interface ServerSample {
  readonly syncOn: boolean
  readonly interval: SyncInterval
  readonly lastSeenAgo: string
  readonly accounts: number
  readonly libraries: readonly LibrarySample[]
  /** Whether the zone previews the certificate check, which only applies to a URL the admin types. */
  readonly checksTls: boolean
  readonly footnote?: string
}

export const LATER_SAMPLES: Record<ServerKind, ServerSample> = {
  jellyfin: {
    syncOn: true,
    interval: 'Every 5 minutes',
    lastSeenAgo: '42s',
    accounts: 3,
    checksTls: true,
    libraries: [
      { name: 'Movies', type: 'movies', items: 1432, included: true, scannedAgo: '2m' },
      { name: 'TV Shows', type: 'shows', items: 6118, included: true, scannedAgo: '2m' },
      { name: 'Anime', type: 'shows', items: 602, included: true, scannedAgo: '2m' },
      { name: 'Kids', type: 'mixed', items: 62, included: true, scannedAgo: '2m' },
      { name: 'Home Videos', type: 'home videos', items: 1940, included: false, scannedAgo: null },
    ],
  },
  plex: {
    syncOn: false,
    interval: 'Every 5 minutes',
    lastSeenAgo: '1m',
    accounts: 4,
    checksTls: false,
    libraries: [
      { name: 'Movies', type: 'movies', items: 1207, included: true, scannedAgo: '1m' },
      { name: 'TV Shows', type: 'shows', items: 4388, included: true, scannedAgo: '1m' },
      { name: 'Documentaries', type: 'movies', items: 312, included: true, scannedAgo: '1m' },
      { name: 'Music', type: 'music', items: 9804, included: false, scannedAgo: null },
    ],
    footnote: '4 Home users. Merge people and enter Home PINs on People.',
  },
}
