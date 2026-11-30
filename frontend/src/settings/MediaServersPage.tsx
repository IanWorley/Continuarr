import { useQuery } from '@tanstack/react-query'
import { Link } from '@tanstack/react-router'
import { useId, useRef, useState } from 'react'
import { Banner, DANGER_BUTTON_CLASSES, SECONDARY_BUTTON_CLASSES } from '../auth/formParts.tsx'
import { Icon } from '../shell/Icon.tsx'
import { LaterTag } from '../shell/LaterTag.tsx'
import { SMALL_TEXT } from './cardParts.tsx'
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

const SERVER_LIST = new Intl.ListFormat('en', { type: 'conjunction' })
// v9's borderless toolbar control. On phones it shows only its icon, at touch size.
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
  const shown = SERVER_KINDS.filter((kind) => added.has(kind) || configured[kind])
  const addable = loading ? [] : SERVER_KINDS.filter((kind) => !shown.includes(kind))

  function keep(kind: ServerKind) {
    setAdded((current) => new Set(current).add(kind))
  }

  function add(kind: ServerKind) {
    focusOnAdd.current = kind
    keep(kind)
  }

  /** Refetches, then remounts the cards, which drops the edits in `discard`. Other edits are never dropped. */
  async function reload(discard: readonly ServerKind[]) {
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
    // The fields stay editable while the request runs, so ask about anything typed since Reload was pressed.
    const typedMeanwhile = SERVER_KINDS.filter((kind) => cards.current[kind]?.unsaved && !discard.includes(kind))
    if (typedMeanwhile.length > 0) {
      setDiscarding(typedMeanwhile)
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
      void reload([])
    }
  }

  return (
    <>
      {/* Sticks under the header on phones, where the page scrolls past a long stack of cards. */}
      <div className="sticky top-header z-10 flex min-h-toolbar flex-wrap items-center gap-x-2 gap-y-1 border-b border-ink-700 bg-ink-850 px-2 tablet:static tablet:px-5">
        <nav aria-label="Settings" className="flex gap-0.5 self-stretch">
          <Link
            to={MEDIA_SERVERS_PATH}
            className="flex min-h-touch items-center border-b-2 border-transparent px-3 font-medium text-ink-400 hover:text-ink-100 focus-visible:outline-2 focus-visible:-outline-offset-3 focus-visible:outline-accent aria-[current=page]:border-ink-100 aria-[current=page]:text-ink-100 tablet:min-h-0"
          >
            Media servers
          </Link>
        </nav>
        {discarding ? (
          <ReloadConfirm servers={discarding} onCancel={cancelReload} onDiscard={() => void reload(discarding)} />
        ) : (
          <div className="ml-auto flex gap-2 py-1.5">
            <AddServer kinds={addable} onAdd={add} />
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
      </div>
      <div className="max-w-page px-3 pt-3.5 pb-8 tablet:px-5 tablet:pt-4.5 tablet:pb-10">
        <h1 className="text-2xl font-semibold">Media servers</h1>
        <p className="mt-0.5 text-ink-400">
          The servers Continuarr reads watch history from. Each card saves on its own.
        </p>
        <p className={`mt-2 text-ink-400 ${SMALL_TEXT}`}>
          <LaterTag label="Coming later" /> boxes hold parts with no endpoint yet. They show where that data will go.
        </p>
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
        {/* Two cards side by side above 1100px, stacked below. */}
        <div className="mt-4 grid items-start gap-4 wide:grid-cols-2">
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
                />
              ) : (
                <PlexCard onUnlinked={() => keep('plex')} />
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
            <div className="mt-4 rounded-lg border border-dashed border-ink-700 px-4 py-6 text-center">
              <p className="font-semibold">No media servers yet.</p>
              <p className="mt-0.5 text-ink-400">Use Add server to connect Jellyfin or Plex.</p>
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

/** Takes the place of the toolbar's actions while it asks, and a full-width row of its own on phones. */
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

interface AddServerProps {
  kinds: readonly ServerKind[]
  onAdd: (kind: ServerKind) => void
}

/**
 * Offers each server type that has no card yet, and is gone once every type has one. A native popover, so the
 * browser closes it on Escape or a click elsewhere and tells assistive tech whether it's open.
 */
function AddServer({ kinds, onAdd }: AddServerProps) {
  const listId = useId()
  const list = useRef<HTMLUListElement>(null)
  if (kinds.length === 0) return null

  return (
    <>
      <button type="button" popoverTarget={listId} className={`[anchor-name:--add-server] ${SECONDARY_BUTTON_CLASSES}`}>
        <Icon name="plus" className="size-3.75" />
        Add server
      </button>
      <ul
        ref={list}
        id={listId}
        popover="auto"
        aria-label="Server types"
        className="m-0 mt-1 min-w-36 rounded-md border border-ink-700 bg-ink-850 p-1 text-ink-100 shadow-lg [position-anchor:--add-server] [inset:auto] [top:anchor(bottom)] [right:anchor(right)]"
      >
        {kinds.map((kind) => (
          <li key={kind}>
            <button
              type="button"
              onClick={() => {
                // Before onAdd, which removes this button, and a removed button can't close its popover.
                list.current?.hidePopover()
                onAdd(kind)
              }}
              className="flex h-touch w-full items-center rounded-sm px-3 text-left whitespace-nowrap hover:bg-ink-800 focus-visible:outline-2 focus-visible:outline-accent tablet:h-control"
            >
              {SERVER_NAMES[kind]}
            </button>
          </li>
        ))}
      </ul>
    </>
  )
}
