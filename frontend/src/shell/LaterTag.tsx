/** The small dashed tag on parts that have no page or endpoint yet. */
export function LaterTag({ label = 'Later' }: { label?: string }) {
  return (
    <span
      className="inline-flex items-center rounded-sm border border-dashed border-ink-500 px-1.25 text-xs font-semibold tracking-wide whitespace-nowrap text-ink-400 uppercase tablet:text-tag"
    >
      {label}
    </span>
  )
}
