import { useQuery } from '@tanstack/react-query'
import { useId, useRef, useState } from 'react'
import { Banner, DANGER_BUTTON_CLASSES, SECONDARY_BUTTON_CLASSES } from '../auth/formParts.tsx'
import { Icon } from '../shell/Icon.tsx'
import { ServerMark } from './cardParts.tsx'
import { focusOnMount } from './focus.ts'
import { JellyfinCard } from './JellyfinCard.tsx'
import { PlexCard } from './PlexCard.tsx'
import {
  isJellyfinConfigured,
  isPlexConfigured,
  jellyfinConnectionQuery,
  plexConnectionQuery,
  SERVER_KINDS,
  SERVER_NAMES,
  type CardHandle,
  type ServerKind,
} from './servers.ts'

export const MEDIA_SERVERS_PATH = '/settings/media-servers'

const SETUP: Record<ServerKind, { action: string; hint: string }> = {
  jellyfin: { action: 'Add Jellyfin', hint: 'Enter your server URL and API key.' },
  plex: { action: 'Plex setup', hint: 'View Plex account and server settings.' },
}

const SERVER_LIST = new Intl.ListFormat('en', { type: 'conjunction' })
const TOOLBAR_BUTTON_CLASSES =
  'inline-flex h-touch min-w-touch items-center justify-center gap-1.5 rounded-md px-3 text-help font-medium ' +
  'text-ink-400 not-aria-disabled:hover:bg-ink-800 not-aria-disabled:hover:text-ink-100 focus-visible:outline-2 ' +
  'focus-visible:outline-offset-2 focus-visible:outline-accent aria-disabled:cursor-wait tablet:h-control'

/**
 * Whether a server has a saved connection, or undefined until its settings load. A load that ever failed counts as
 * yes, so the card and its Retry stay on screen, including while a retry resets the query to pending.
 */
type Configured = Record<ServerKind, boolean | undefined>

export function MediaServersPage() {
  const jellyfin = useQuery(jellyfinConnectionQuery)
  const plex = useQuery(plexConnectionQuery)
  // Unconfigured servers the admin added this visit. They have no card until added, and keep it once shown.
  const [added, setAdded] = useState<ReadonlySet<ServerKind>>(new Set())
  // Bumped by Reload. Each card remounts, so its unsaved edits and last outcome are discarded.
  const [generation, setGeneration] = useState(0)
  const [reloading, setReloading] = useState(false)
  const [discarding, setDiscarding] = useState<readonly ServerKind[]>()
  const [reloadFailed, setReloadFailed] = useState(false)
  const cards = useRef<Partial<Record<ServerKind, CardHandle | null>>>({})
  const focusOnAdd = useRef<ServerKind>(undefined)
  // Reload is hidden while the toolbar asks, so it takes focus back once it renders again.
  const refocusReload = useRef(false)

  const configured: Configured = {
    jellyfin: jellyfin.data ? isJellyfinConfigured(jellyfin.data) : jellyfin.errorUpdateCount > 0 || undefined,
    plex: plex.data ? isPlexConfigured(plex.data) : plex.errorUpdateCount > 0 || undefined,
  }
  const loading = SERVER_KINDS.some((kind) => configured[kind] === undefined)
  // Append new cards in selection order so a server already on screen stays in its column.
  const existing = SERVER_KINDS.filter((kind) => configured[kind] && !added.has(kind))
  const shown = [...existing, ...added]
  const addable = loading ? [] : SERVER_KINDS.filter((kind) => !shown.includes(kind))

  function add(kind: ServerKind) {
    focusOnAdd.current = kind
    setAdded((current) => new Set(current).add(kind))
  }

  function keepPlex() {
    // An unlinked saved server keeps its place ahead of cards added this visit.
    setAdded((current) => (current.has('plex') ? current : new Set<ServerKind>(['plex', ...current])))
  }

  /** Refetches, then remounts the cards. Fields are read-only meanwhile, so it drops only edits the admin confirmed. */
  async function reload() {
    // Discard changes or the failed reload's Try again is about to disappear, so focus goes back to Reload.
    refocusReload.current = true
    setDiscarding(undefined)
    setReloadFailed(false)
    setReloading(true)
    const results = await Promise.all([jellyfin.refetch(), plex.refetch()])
    setReloading(false)
    // The cards keep showing what loaded before, with every edit, so nothing is lost to a failed reload.
    if (results.some((result) => result.isError)) {
      setReloadFailed(true)
      return
    }
    setGeneration((current) => current + 1)
  }

  function cancelReload() {
    refocusReload.current = true
    setDiscarding(undefined)
  }

  function askToReload() {
    if (reloading) return
    const unsaved = shown.filter((kind) => cards.current[kind]?.unsaved)
    if (unsaved.length > 0) {
      setDiscarding(unsaved)
    } else {
      void reload()
    }
  }

  return (
    <>
      {/* Sticks under the header on phones, where the page scrolls past a long stack of cards. */}
      <header className="sticky top-header z-10 flex min-h-toolbar flex-wrap items-center gap-x-1 border-b border-ink-700 bg-ink-900 px-2 tablet:static tablet:px-6 tablet:py-2">
        <div className="flex min-h-touch items-center gap-3">
          <span aria-hidden="true" className="hidden items-center gap-3 text-ink-400 tablet:flex">
            Settings <Icon name="chevron" className="size-4" />
          </span>
          <h1 className="pl-1 text-base font-semibold tablet:pl-0 tablet:text-xl">Media servers</h1>
        </div>
        {discarding ? (
          <ReloadConfirm servers={discarding} onCancel={cancelReload} onDiscard={() => void reload()} />
        ) : (
          <div className="ml-auto flex items-center gap-1 py-1 tablet:gap-2">
            {shown.length > 0 &&
              addable.map((kind) => (
                <button
                  key={kind}
                  type="button"
                  disabled={reloading}
                  onClick={() => add(kind)}
                  className={`${SECONDARY_BUTTON_CLASSES} disabled:cursor-wait disabled:opacity-55`}
                >
                  <Icon name="plus" className="size-4" />
                  {SETUP[kind].action}
                </button>
              ))}
            <button
              ref={(button) => {
                if (button && refocusReload.current) {
                  refocusReload.current = false
                  button.focus()
                }
              }}
              type="button"
              aria-label="Reload server settings"
              aria-disabled={reloading}
              onClick={askToReload}
              className={TOOLBAR_BUTTON_CLASSES}
            >
              <Icon name="refresh" className={`size-4 ${reloading ? 'motion-safe:animate-spin' : ''}`} />
              <span className="max-tablet:hidden">Reload</span>
            </button>
          </div>
        )}
      </header>
      <div className="max-w-page px-3 pb-8 tablet:px-6 tablet:pb-10">
        <div aria-live="polite">
          {reloadFailed && (
            <div role="alert" className="mt-4">
              <Banner
                tone="danger"
                title="Couldn't reload settings."
                action={
                  <button type="button" onClick={askToReload} className={SECONDARY_BUTTON_CLASSES}>
                    Try again
                  </button>
                }
              >
                The cards show what loaded before, and your edits are kept.
              </Banner>
            </div>
          )}
        </div>
        {shown.length > 0 && (
          <p className="mt-4 text-ink-400 tablet:mt-6">
            Manage where Continuarr reads watch history. Each server saves separately.
          </p>
        )}
        <div className="mt-4 grid items-start gap-5 empty:mt-0 wide:grid-cols-2">
          {shown.map((kind) => (
            <div
              key={`${kind}-${generation}`}
              ref={(element) => {
                if (element && focusOnAdd.current === kind) {
                  focusOnAdd.current = undefined
                  element.querySelector('h2')?.focus()
                }
              }}
              className="min-w-0"
            >
              {kind === 'jellyfin' ? (
                <JellyfinCard
                  ref={(handle) => {
                    cards.current.jellyfin = handle
                  }}
                  reloading={reloading}
                />
              ) : (
                <PlexCard onUnlinked={keepPlex} />
              )}
            </div>
          ))}
        </div>
        {loading ? (
          <p aria-busy="true" className="mt-4 text-ink-400">
            Loading media servers…
          </p>
        ) : (
          shown.length === 0 && (
            <div className="mx-auto max-w-xl pt-10 tablet:pt-24">
              <div className="text-center">
                <p className="text-2xl font-semibold">No media servers yet.</p>
                <p className="mt-2 text-ink-400">Choose where Continuarr should read your watch history.</p>
              </div>
              <div className="mt-6 grid gap-3">
                {addable.map((kind) => (
                  <button
                    type="button"
                    key={kind}
                    disabled={reloading}
                    onClick={() => add(kind)}
                    className="group flex items-center gap-4 rounded-xl disabled:cursor-wait disabled:opacity-55 border border-ink-700 bg-ink-900 p-4 text-left hover:border-ink-500 hover:bg-ink-850 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent tablet:p-5"
                  >
                    <ServerMark kind={kind} />
                    <span className="flex-1">
                      <span className="block text-base font-semibold">{SETUP[kind].action}</span>
                      <span className="mt-1 block text-ink-400">{SETUP[kind].hint}</span>
                    </span>
                    <Icon name="chevron" className="size-5 text-ink-400 group-hover:text-accent" />
                  </button>
                ))}
              </div>
            </div>
          )
        )}
      </div>
    </>
  )
}

interface ReloadConfirmProps {
  servers: readonly ServerKind[]
  onCancel: () => void
  onDiscard: () => void
}

function ReloadConfirm({ servers, onCancel, onDiscard }: ReloadConfirmProps) {
  const questionId = useId()
  return (
    <fieldset
      aria-labelledby={questionId}
      className="flex min-w-0 flex-wrap items-center gap-x-2 gap-y-1.5 max-tablet:basis-full max-tablet:border-t max-tablet:border-ink-700 max-tablet:pt-2 max-tablet:pb-2.5 tablet:ml-auto tablet:py-1.5"
    >
      <span id={questionId} className="font-semibold max-tablet:basis-full">
        Discard unsaved changes to {SERVER_LIST.format(servers.map((kind) => SERVER_NAMES[kind]))}?
      </span>
      <button type="button" ref={focusOnMount} onClick={onCancel} className={`max-tablet:flex-1 ${SECONDARY_BUTTON_CLASSES}`}>
        Cancel
      </button>
      <button type="button" onClick={onDiscard} className={`max-tablet:flex-1 ${DANGER_BUTTON_CLASSES}`}>
        Discard changes
      </button>
    </fieldset>
  )
}
