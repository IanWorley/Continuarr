export type LaterTagTone = 'muted' | 'inherit'

// Inherit takes the color of a filled button the tag sits in, where the muted gray can't be read.
const TONES: Record<LaterTagTone, string> = {
  muted: 'border-ink-500 text-ink-400',
  inherit: 'border-current text-current',
}

/** The small dashed tag on parts that have no page or endpoint yet. */
export function LaterTag({ label = 'Later', tone = 'muted' }: { label?: string; tone?: LaterTagTone }) {
  return (
    <span
      className={`inline-flex items-center rounded-sm border border-dashed px-1.25 text-xs font-semibold tracking-wide whitespace-nowrap uppercase tablet:text-tag ${TONES[tone]}`}
    >
      {label}
    </span>
  )
}
