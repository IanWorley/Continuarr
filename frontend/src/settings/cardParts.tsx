import { useId, type ReactNode } from 'react'
import { SECONDARY_BUTTON_CLASSES } from '../auth/formParts.tsx'
import { Icon } from '../shell/Icon.tsx'
import { LaterTag } from '../shell/LaterTag.tsx'
import { LATER_SAMPLES, SYNC_INTERVALS, type LibrarySample, type ServerSample } from './laterSamples.ts'
import { SERVER_NAMES, type ServerKind } from './servers.ts'

export type PillTone = 'ok' | 'off' | 'warn'

const PILL_TONES: Record<PillTone, string> = {
  ok: 'border-ok/30 bg-ok-surface text-ok',
  off: 'border-ink-500 bg-ink-800 text-ink-400',
  warn: 'border-warn/30 bg-warn-surface text-warn',
}

export const SMALL_TEXT = 'text-help wrap-anywhere'
export const ROW = 'grid gap-x-3 gap-y-1 py-1 tablet:grid-cols-[var(--spacing-label)_minmax(0,1fr)] tablet:py-1.5'
export const ROW_LABEL = 'font-medium tablet:pt-2 tablet:text-right'

export function Pill({ tone, children }: { tone: PillTone; children: ReactNode }) {
  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded-full border px-2.25 py-0.5 text-xs font-semibold whitespace-nowrap before:size-1.5 before:rounded-full before:bg-current tablet:text-pill ${PILL_TONES[tone]}`}
    >
      {children}
    </span>
  )
}

const SERVER_MARKS: Record<ServerKind, ReactNode> = {
  jellyfin: (
    <path
      className="fill-jellyfin"
      fillRule="evenodd"
      d="M12 1C9 1 1 17 1 20c0 3 22 3 22 0C23 17 15 1 12 1Zm0 4C10.5 5 5 16 5 18.5c0 1.5 14 1.5 14 0C19 16 13.5 5 12 5Zm0 5c-1 0-3.5 5-3.5 6 0 .8 7 .8 7 0 0-1-2.5-6-3.5-6Z"
    />
  ),
  plex: <path className="fill-plex" d="M5 1h7.5L20 12l-7.5 11H5l7.5-11Z" />,
}

export function ServerMark({ kind }: { kind: ServerKind }) {
  return (
    <span aria-hidden="true" className="grid size-11 flex-none place-items-center rounded-xl border border-ink-700 bg-ink-950">
      <svg viewBox="0 0 24 24" className="size-6">
        {SERVER_MARKS[kind]}
      </svg>
    </span>
  )
}

interface CardHeadProps {
  kind: ServerKind
  titleId: string
  meta: ReactNode
  pill?: ReactNode
}

/** The head every card state shares, loading included, so the page doesn't jump. */
export function CardHead({ kind, titleId, meta, pill }: CardHeadProps) {
  const name = SERVER_NAMES[kind]
  return (
    <div className="flex flex-wrap items-center gap-3 rounded-t-lg border-b border-ink-700 bg-ink-850 p-3.5 tablet:p-4">
      <ServerMark kind={kind} />
      <div className="min-w-0 flex-1 basis-24">
        {/* Focusable from script only, so the page can move focus to a card it just added. */}
        <h2 id={titleId} tabIndex={-1} className="text-card-title font-semibold outline-none">
          {name}
        </h2>
        <p className={`text-ink-400 ${SMALL_TEXT}`}>{meta}</p>
      </div>
      {pill}
    </div>
  )
}

export function SectionTitle({ id, children }: { id?: string; children: ReactNode }) {
  return (
    <p
      id={id}
      className="flex items-center gap-2 px-3.5 pt-2.5 pb-1 text-xs font-semibold tracking-wider text-ink-400 uppercase tablet:text-section"
    >
      {children}
    </p>
  )
}

interface CardFooterProps {
  notes: ReactNode
  /** The card's Save. Give it `flex-1`, so it fills the row beside Test on phones. */
  save: ReactNode
}

/** The bar right under a card's connection fields, so the Coming later zone below never pushes Save out of reach. */
export function CardFooter({ notes, save }: CardFooterProps) {
  return (
    <div className="flex flex-wrap items-center gap-x-3 gap-y-2 border-y border-ink-700 bg-ink-850 px-3.5 py-2.5">
      <div className={`flex min-w-0 flex-col gap-1.5 ${SMALL_TEXT}`}>{notes}</div>
      <div className="flex w-full flex-wrap gap-2 tablet:ml-auto tablet:w-auto">
        <LaterButton label="Test connection" className="flex-none">
          <Icon name="plug" className="size-3.75" />
          <span>
            Test<span className="max-tablet:hidden"> connection</span>
          </span>
        </LaterButton>
        {save}
      </div>
    </div>
  )
}

interface LaterButtonProps {
  label: string
  /** Layout only, such as `flex-1`. */
  className?: string
  children?: ReactNode
}

/** A button for an action with no endpoint yet. It keeps its tab stop and says in its name that it comes later. */
export function LaterButton({ label, className = '', children }: LaterButtonProps) {
  return (
    <button
      type="button"
      aria-disabled="true"
      aria-label={`${label}, coming later`}
      className={`${className} ${SECONDARY_BUTTON_CLASSES} cursor-not-allowed aria-disabled:border-ink-700 aria-disabled:text-ink-400`}
    >
      {children ?? label}
      <LaterTag />
    </button>
  )
}

const NUMBER = new Intl.NumberFormat('en')
const PLAIN_HTTP = /^http:/i
const TLS_NOTES = {
  plainHttp: 'Not applicable. This URL uses http, so there is no certificate to check.',
  other: 'Checking the server certificate comes in a later release.',
}
const SWITCH_TRACKS = {
  on: 'border-ink-500 bg-ink-500 after:right-px after:bg-ink-100',
  off: 'border-ink-400 bg-ink-800 after:left-px after:bg-ink-400',
}
const LIBRARY_HEAD = 'text-left text-xs font-semibold text-ink-400 tablet:text-pill'
const LIBRARY_CELL =
  'whitespace-nowrap tablet:border-b tablet:border-ink-800 tablet:px-2 tablet:py-1.5 tablet:first:pl-3.5 tablet:last:pr-3.5'
const LIBRARY_DETAIL = 'max-tablet:order-2 max-tablet:mt-0.5 max-tablet:text-xs'

interface LaterZoneProps {
  kind: ServerKind
  configured: boolean
  /** The saved URL, for the TLS check row. */
  url?: string | null
}

export function LaterZone({ kind, configured, url = null }: LaterZoneProps) {
  return (
    <details className="group">
      <summary className="flex min-h-touch cursor-pointer list-none items-center gap-2 rounded-b-lg px-3.5 py-2 text-ink-400 hover:bg-ink-850 hover:text-ink-100 focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent">
        <Icon name="chevron" className="size-4 group-open:rotate-90" />
        <span className="flex-1 text-help font-medium">Preview sync and libraries</span>
        <LaterTag label="Coming later" />
      </summary>
      <SampleSettings kind={kind} configured={configured} url={url} />
    </details>
  )
}

/** Keep sample controls out of the tab order so they can't be mistaken for settings that save. */
function SampleSettings({ kind, configured, url }: LaterZoneProps) {
  const ids = { sync: useId(), interval: useId() }
  const sample = LATER_SAMPLES[kind]
  return (
    <fieldset
      disabled
      aria-disabled="true"
      aria-label="Coming later"
      className="m-3.5 min-w-0 rounded-md border border-dashed border-ink-500"
    >
      <p className={`flex flex-wrap items-center gap-x-2 gap-y-1 px-3.5 py-2 text-ink-400 ${SMALL_TEXT}`}>
        Sample data only. These settings are read-only.
      </p>
      <div className="px-3.5 pb-1.5">
        <div className={ROW}>
          <span id={ids.sync} className={ROW_LABEL}>
            Sync
          </span>
          <div className="flex min-h-touch flex-wrap items-center gap-2 tablet:min-h-control">
            <span
              role="switch"
              aria-checked={sample.syncOn}
              aria-disabled="true"
              aria-labelledby={ids.sync}
              className="flex cursor-not-allowed items-center gap-2 font-semibold opacity-55"
            >
              <span
                className={`relative h-4.5 w-8.5 flex-none rounded-full border after:absolute after:top-px after:size-3.5 after:rounded-full ${SWITCH_TRACKS[sample.syncOn ? 'on' : 'off']}`}
              />
              {sample.syncOn ? 'On' : 'Off'}
            </span>
            <label htmlFor={ids.interval} className="sr-only">
              Sync interval
            </label>
            <select
              id={ids.interval}
              defaultValue={sample.interval}
              className="h-touch rounded-md border border-ink-500 bg-ink-950 px-3.5 text-base text-ink-100 disabled:cursor-not-allowed disabled:opacity-55 tablet:h-control"
            >
              {SYNC_INTERVALS.map((interval) => (
                <option key={interval}>{interval}</option>
              ))}
            </select>
          </div>
        </div>
        {sample.checksTls && (
          <div className={ROW}>
            <span className={ROW_LABEL}>TLS check</span>
            <p className={`text-ink-400 tablet:pt-2 ${SMALL_TEXT}`}>
              {url && PLAIN_HTTP.test(url) ? TLS_NOTES.plainHttp : TLS_NOTES.other}
            </p>
          </div>
        )}
      </div>
      {configured ? (
        <HealthAndLibraries sample={sample} />
      ) : (
        <p className="mx-3.5 mb-3 rounded-md border border-dashed border-ink-500 p-3.5 text-center text-ink-400">
          Library information will become available in a future update.
        </p>
      )}
      {configured && sample.footnote && (
        <p className="flex items-start gap-1.5 border-t border-dashed border-ink-700 px-3.5 py-2.5 text-ink-400">
          <Icon name="users" className="mt-0.5 size-3.75" />
          {sample.footnote}
        </p>
      )}
    </fieldset>
  )
}

function HealthAndLibraries({ sample }: { sample: ServerSample }) {
  const included = sample.libraries.filter((library) => library.included)
  const items = NUMBER.format(included.reduce((sum, library) => sum + library.items, 0))
  const total = sample.libraries.length
  const stats = [
    { label: 'Last seen', value: sample.lastSeenAgo, unit: 'ago' },
    { label: 'Libraries', value: String(included.length), unit: `of ${total}` },
    { label: 'Items', value: items },
    { label: 'Accounts', value: String(sample.accounts) },
  ]

  return (
    <div className="border-t border-dashed border-ink-700">
      <p className="flex min-h-touch flex-wrap items-center gap-x-2 gap-y-0.5 px-3.5 py-2.5 font-semibold tablet:min-h-0">
        Health and libraries
        <span className={`font-normal text-ink-400 max-tablet:ml-5.5 max-tablet:basis-full tablet:ml-auto ${SMALL_TEXT}`}>
          {included.length} of {total} libraries · {items} items
        </span>
      </p>
      <SectionTitle>Health</SectionTitle>
      {/* The gap shows the grid's color, which draws the lines between stats in both layouts. */}
      <dl className="grid grid-cols-2 gap-px bg-ink-700 tablet:grid-cols-4">
        {stats.map((stat) => (
          <div key={stat.label} className="bg-ink-900 px-3.5 pt-2 pb-2.5">
            <dt className="text-xs text-ink-400 tablet:text-pill">{stat.label}</dt>
            <dd className="mt-0.5 text-base font-semibold text-ink-400 tabular-nums">
              {stat.value}
              {stat.unit && <small className="ml-1 text-xs font-normal tablet:text-pill">{stat.unit}</small>}
            </dd>
          </div>
        ))}
      </dl>
      <SectionTitle>Libraries</SectionTitle>
      {/* Chrome gives an overflowing scroller a tab stop, which a large default font size triggers here. */}
      <div tabIndex={-1} className="overflow-x-auto">
        <table className="w-full border-collapse">
          <thead className="max-tablet:sr-only">
            <tr>
              <th scope="col" className={`${LIBRARY_CELL} ${LIBRARY_HEAD}`}>
                Name
              </th>
              <th scope="col" className={`${LIBRARY_CELL} ${LIBRARY_HEAD}`}>
                Type
              </th>
              <th scope="col" className={`${LIBRARY_CELL} ${LIBRARY_HEAD} tablet:text-right`}>
                Items
              </th>
              <th scope="col" className={`${LIBRARY_CELL} ${LIBRARY_HEAD}`}>
                Sync
              </th>
              <th scope="col" className={`${LIBRARY_CELL} ${LIBRARY_HEAD} tablet:text-right`}>
                Last scan
              </th>
            </tr>
          </thead>
          <tbody>
            {sample.libraries.map((library) => (
              <LibraryRow key={library.name} library={library} />
            ))}
          </tbody>
        </table>
      </div>
    </div>
  )
}

/** A table row on desktop. On phones, name and type, then items, sync, and last scan on a second line. */
function LibraryRow({ library }: { library: LibrarySample }) {
  return (
    <tr className="max-tablet:flex max-tablet:flex-wrap max-tablet:items-center max-tablet:border-b max-tablet:border-ink-800 max-tablet:px-3.5 max-tablet:py-2 max-tablet:after:order-1 max-tablet:after:basis-full">
      <td className={`${LIBRARY_CELL} max-tablet:min-w-0 max-tablet:flex-1 max-tablet:font-medium max-tablet:whitespace-normal`}>
        {library.name}
      </td>
      <td className={LIBRARY_CELL}>
        <span className="rounded-sm border border-ink-700 bg-ink-800 px-1.5 py-px text-xs text-ink-400 tablet:text-section">
          {library.type}
        </span>
      </td>
      <td className={`${LIBRARY_CELL} ${LIBRARY_DETAIL} tabular-nums max-tablet:text-ink-400 tablet:text-right`}>
        {NUMBER.format(library.items)}
        <span className="tablet:hidden"> items</span>
      </td>
      <td
        className={`${LIBRARY_CELL} ${LIBRARY_DETAIL} max-tablet:flex max-tablet:items-center max-tablet:before:mx-2 max-tablet:before:size-0.75 max-tablet:before:flex-none max-tablet:before:rounded-full max-tablet:before:bg-ink-400`}
      >
        <span className={`inline-flex items-center gap-1.5 ${library.included ? '' : 'text-ink-400'}`}>
          <Icon name={library.included ? 'check' : 'minus'} className="size-3.5" />
          {library.included ? 'Included' : 'Excluded'}
        </span>
      </td>
      <td className={`${LIBRARY_CELL} ${LIBRARY_DETAIL} text-ink-400 max-tablet:ml-auto max-tablet:pl-2 tablet:text-right`}>
        {library.scannedAgo ? (
          <>
            <span className="tablet:hidden">Scanned </span>
            {library.scannedAgo} ago
          </>
        ) : (
          'Not scanned'
        )}
      </td>
    </tr>
  )
}

interface FieldRowProps {
  label: string
  inputId: string
  error: string | undefined
  hints: ReactNode
  children: ReactNode
}

export function FieldRow({ label, inputId, error, hints, children }: FieldRowProps) {
  return (
    <div data-field-row className={ROW}>
      <label htmlFor={inputId} className={ROW_LABEL}>
        {label}
      </label>
      <div className="flex min-w-0 flex-col gap-1.25">
        {children}
        {error && (
          <p id={`${inputId}-error`} className={`flex items-start gap-1.5 font-medium text-danger ${SMALL_TEXT}`}>
            <Icon name="alert" className="mt-0.5 size-3.5" />
            {error}
          </p>
        )}
        {hints}
      </div>
    </div>
  )
}
