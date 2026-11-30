import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useId, useRef, useState, type ReactNode } from 'react'
import { unlinkPlex, type PlexConnection } from '../api/client.ts'
import {
  Banner,
  BUSY_BUTTON_CLASSES,
  COMPACT_FIELD_CLASSES,
  DANGER_BUTTON_CLASSES,
  GHOST_BUTTON_CLASSES,
  SECONDARY_BUTTON_CLASSES,
  Spinner,
  UNAVAILABLE_BUTTON_CLASSES,
} from '../auth/formParts.tsx'
import { Icon, type IconName } from '../shell/Icon.tsx'
import { LaterTag } from '../shell/LaterTag.tsx'
import {
  CardFooter,
  CardHead,
  FieldRow,
  LaterButton,
  LaterZone,
  Pill,
  ROW,
  ROW_LABEL,
  SectionTitle,
  SMALL_TEXT,
  type PillTone,
} from './cardParts.tsx'
import { focusOnMount } from './focus.ts'
import { plexConnectionQuery } from './servers.ts'

const NOTHING_SAVED: PlexConnection = { url: null, source: null, tokenState: 'NONE' }
// Break points after each underscore, so a narrow card head wraps the names between words, not inside one.
const SEEDED_META = (
  <>
    Seeded from CONTINUARR_
    <wbr />
    PLEX_
    <wbr />
    URL and CONTINUARR_
    <wbr />
    PLEX_
    <wbr />
    TOKEN
  </>
)
const SERVER_LATER = 'Choosing a server comes with plex.tv linking.'

/** A saved URL with no token is a link that needs renewing, such as one saved before secrets were stored as text. */
type LinkState = 'notLinked' | 'linked' | 'expired'

function linkState(saved: PlexConnection): LinkState {
  if (!saved.url) return 'notLinked'
  return saved.tokenState === 'STORED' ? 'linked' : 'expired'
}

interface LinkView {
  pill: { tone: PillTone; text: string }
  meta: ReactNode
  banner?: { title: string; body: string }
  account: { icon: IconName; text: string; tone: string }
  link: { label: string; primary: boolean }
  help: string
  canUnlink: boolean
}

const PLEX_TV_HELP = 'Plex signs in through plex.tv, so there is no key to paste. Continuarr never shows the Plex token.'

// The API has no account name, server list, or sync time, so each line says only what it does know.
const LINK_VIEWS: Record<LinkState, LinkView> = {
  notLinked: {
    pill: { tone: 'off', text: 'Not linked' },
    meta: 'Not linked yet',
    account: { icon: 'unlock', text: 'No Plex account is linked yet.', tone: 'text-ink-400' },
    link: { label: 'Link with plex.tv', primary: true },
    help: PLEX_TV_HELP,
    canUnlink: false,
  },
  linked: {
    pill: { tone: 'ok', text: 'Linked' },
    meta: 'Signed in with plex.tv',
    account: { icon: 'lock', text: 'A Plex token is saved.', tone: 'text-ink-100' },
    link: { label: 'Re-link', primary: false },
    help: PLEX_TV_HELP,
    canUnlink: true,
  },
  expired: {
    pill: { tone: 'warn', text: 'Re-link needed' },
    meta: "No token saved, so Continuarr can't read from Plex",
    banner: { title: 'The plex.tv sign-in expired.', body: 'Syncing is paused. Re-link to pick up where it stopped.' },
    account: { icon: 'unlock', text: 'No Plex token is saved anymore.', tone: 'text-ink-400' },
    link: { label: 'Re-link with plex.tv', primary: true },
    help: PLEX_TV_HELP,
    canUnlink: true,
  },
}

// A seeded connection never went through plex.tv, so it can't be re-linked, and its fix is the env var.
const SEEDED_VIEWS: Partial<Record<LinkState, Partial<LinkView>>> = {
  linked: {
    meta: SEEDED_META,
    link: { label: 'Link with plex.tv', primary: false },
    help: 'This server comes from CONTINUARR_PLEX_URL and CONTINUARR_PLEX_TOKEN. Continuarr never shows the Plex token.',
  },
  expired: {
    pill: { tone: 'warn', text: 'Token missing' },
    meta: SEEDED_META,
    banner: {
      title: 'The Plex token from CONTINUARR_PLEX_TOKEN is gone.',
      body: 'Set CONTINUARR_PLEX_TOKEN again and restart Continuarr to read from Plex.',
    },
    link: { label: 'Link with plex.tv', primary: false },
    help: 'This server comes from CONTINUARR_PLEX_URL. Set CONTINUARR_PLEX_TOKEN and restart Continuarr.',
  },
}

function hostOf(url: string): string {
  return URL.canParse(url) ? new URL(url).host : url
}

/** Where Unlink is, from the inline confirm to what the last attempt left to say. */
type Outcome = 'confirming' | 'unlinking' | 'unlinked' | 'failed'

export function PlexCard({ onUnlinked }: { onUnlinked?: () => void }) {
  const titleId = useId()
  // The page loads this, so a card that mounts or remounts reads that result instead of fetching or retrying again.
  const query = useQuery({ ...plexConnectionQuery, refetchOnMount: false, retryOnMount: false })

  return (
    <section aria-labelledby={titleId} className="min-w-0 rounded-lg border border-ink-700 bg-ink-900">
      {query.data ? (
        <PlexLink titleId={titleId} saved={query.data} onUnlinked={onUnlinked} />
      ) : query.isError ? (
        <>
          <CardHead kind="plex" titleId={titleId} meta="Settings not loaded" pill={<Pill tone="warn">Unknown</Pill>} />
          <div role="alert" className="m-3.5">
            <Banner
              tone="danger"
              title="Couldn't load settings."
              action={
                <button
                  type="button"
                  aria-disabled={query.isFetching}
                  onClick={() => void query.refetch()}
                  className={SECONDARY_BUTTON_CLASSES}
                >
                  Retry
                </button>
              }
            >
              Retry before you change anything here.
            </Banner>
          </div>
        </>
      ) : (
        <>
          <CardHead kind="plex" titleId={titleId} meta="Loading…" />
          <div aria-busy="true" className="px-3.5 py-2.5">
            <span className="block h-3 w-3/5 rounded-sm bg-ink-800 motion-safe:animate-pulse" />
          </div>
        </>
      )}
    </section>
  )
}

interface PlexLinkProps {
  titleId: string
  saved: PlexConnection
  onUnlinked: (() => void) | undefined
}

function PlexLink({ titleId, saved, onUnlinked }: PlexLinkProps) {
  const queryClient = useQueryClient()
  const ids = {
    server: useId(),
    serverHelp: useId(),
    serverLater: useId(),
    account: useId(),
    question: useId(),
    confirm: useId(),
  }
  const [outcome, setOutcome] = useState<Outcome>()
  const refocusUnlink = useRef(false)
  const state = linkState(saved)
  const seeded = saved.source === 'ENVIRONMENT'
  const view: LinkView = seeded ? { ...LINK_VIEWS[state], ...SEEDED_VIEWS[state] } : LINK_VIEWS[state]
  const confirming = outcome === 'confirming' || outcome === 'unlinking'

  async function unlink() {
    if (outcome === 'unlinking') return
    setOutcome('unlinking')
    const response = await unlinkPlex().catch(() => undefined)
    if (response?.ok) {
      // First, so the page keeps this card once the cache says nothing is saved.
      onUnlinked?.()
      await queryClient.cancelQueries({ queryKey: plexConnectionQuery.queryKey })
      queryClient.setQueryData(plexConnectionQuery.queryKey, NOTHING_SAVED)
      setOutcome('unlinked')
      // The confirm that held focus is gone, so focus lands on the card rather than the page.
      document.getElementById(titleId)?.focus()
    } else {
      setOutcome('failed')
    }
  }

  return (
    <>
      <CardHead
        kind="plex"
        titleId={titleId}
        meta={view.meta}
        pill={<Pill tone={view.pill.tone}>{view.pill.text}</Pill>}
      />
      <div aria-live="polite">
        {view.banner && (
          <div className="mx-3.5 mt-2.5">
            <Banner tone="warn" title={view.banner.title}>
              {view.banner.body}
            </Banner>
          </div>
        )}
        {outcome === 'failed' && (
          <div className="mx-3.5 mt-2.5">
            <Banner
              tone="danger"
              title="Couldn't unlink Plex."
              action={
                <button type="button" onClick={() => void unlink()} className={SECONDARY_BUTTON_CLASSES}>
                  Try again
                </button>
              }
            >
              The link is unchanged.
            </Banner>
          </div>
        )}
      </div>
      <SectionTitle>Connection</SectionTitle>
      <div className="px-3.5 pt-1.5 pb-2.5">
        {saved.url ? (
          <FieldRow
            label="Server"
            inputId={ids.server}
            error={undefined}
            hints={
              <>
                <p id={ids.serverHelp} className={`text-ink-400 ${SMALL_TEXT}`}>
                  Reached at {hostOf(saved.url)}.
                </p>
                <p id={ids.serverLater} className={`flex items-center gap-2 text-ink-400 ${SMALL_TEXT}`}>
                  <LaterTag />
                  {SERVER_LATER}
                </p>
              </>
            }
          >
            <select
              id={ids.server}
              disabled
              aria-describedby={`${ids.serverHelp} ${ids.serverLater}`}
              className={`${COMPACT_FIELD_CLASSES} cursor-not-allowed bg-ink-850 text-ink-400`}
            >
              <option>{saved.url}</option>
            </select>
          </FieldRow>
        ) : (
          <div className={ROW}>
            <span className={ROW_LABEL}>Server</span>
            <p className="text-ink-400 tablet:pt-2">None. Link a Plex account to choose a server.</p>
          </div>
        )}
        <div className={ROW}>
          <span id={ids.account} className={ROW_LABEL}>
            Account
          </span>
          <div className="flex min-w-0 flex-col gap-1.25">
            {confirming ? (
              <fieldset aria-labelledby={ids.question} className="flex min-w-0 flex-wrap items-center gap-x-3 gap-y-2">
                <p id={ids.confirm} className={`min-w-0 flex-[1_1_14rem] tablet:pt-0.5 ${SMALL_TEXT}`}>
                  <span id={ids.question} className="font-semibold">
                    Unlink Plex?
                  </span>{' '}
                  Continuarr forgets this server and its token.
                  {seeded && ' It comes back on the next start while the env vars are set.'}
                </p>
                <div className="flex w-full gap-2 tablet:ml-auto tablet:w-auto">
                  <button
                    type="button"
                    ref={focusOnMount}
                    aria-disabled={outcome === 'unlinking'}
                    onClick={() => {
                      if (outcome === 'unlinking') return
                      refocusUnlink.current = true
                      setOutcome(undefined)
                    }}
                    className={`flex-1 ${SECONDARY_BUTTON_CLASSES} ${UNAVAILABLE_BUTTON_CLASSES}`}
                  >
                    Cancel
                  </button>
                  <button
                    type="button"
                    aria-disabled={outcome === 'unlinking'}
                    aria-describedby={ids.confirm}
                    onClick={() => void unlink()}
                    className={`flex-1 ${DANGER_BUTTON_CLASSES} ${outcome === 'unlinking' ? BUSY_BUTTON_CLASSES : ''}`}
                  >
                    {outcome === 'unlinking' && <Spinner />}
                    {outcome === 'unlinking' ? 'Unlinking…' : 'Unlink'}
                  </button>
                </div>
              </fieldset>
            ) : (
              <div className="flex flex-wrap items-center gap-2 tablet:min-h-control">
                <p className={`flex items-start gap-1.5 ${view.account.tone} ${SMALL_TEXT}`}>
                  <Icon name={view.account.icon} className="mt-0.5 size-3.75" />
                  {view.account.text}
                </p>
                <div className="ml-auto flex flex-wrap gap-1.5">
                  <LaterButton label={view.link.label} primary={view.link.primary} />
                  {view.canUnlink && (
                    <button
                      type="button"
                      ref={(button) => {
                        if (button && refocusUnlink.current) {
                          refocusUnlink.current = false
                          button.focus()
                        }
                      }}
                      aria-describedby={ids.account}
                      onClick={() => setOutcome('confirming')}
                      className={GHOST_BUTTON_CLASSES}
                    >
                      Unlink
                    </button>
                  )}
                </div>
              </div>
            )}
            <p className={`text-ink-400 ${SMALL_TEXT}`}>{view.help}</p>
          </div>
        </div>
      </div>
      <CardFooter
        notes={
          <output>
            {outcome === 'unlinked' && (
              <p className="flex items-center gap-1.5 font-semibold text-ok">
                <Icon name="check" className="size-3.75" />
                Unlinked. Continuarr no longer reads from this server.
              </p>
            )}
          </output>
        }
        // Plex has nothing to save until server choice comes with plex.tv linking.
        save={
          <LaterButton label="Save" primary={!view.link.primary} className="flex-1">
            <Icon name="save" className="size-3.75" />
            Save
          </LaterButton>
        }
      />
      <LaterZone kind="plex" configured={state !== 'notLinked'} />
    </>
  )
}
