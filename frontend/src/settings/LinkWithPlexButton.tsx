import { useCallback, useState, type ReactNode } from 'react'
import { PlexLinkError, startPlexLink } from '../api/client.ts'
import { PRIMARY_BUTTON_CLASSES, SECONDARY_BUTTON_CLASSES } from '../auth/formParts.tsx'
import { LinkPending } from './LinkPending.tsx'

type Attempt = { state: 'idle'; message?: string } | { state: 'starting' | 'pending' }

interface Props {
  label: string
  primary: boolean
  onStart: () => void
  children?: ReactNode
}

export function LinkWithPlexButton({ label, primary, onStart, children }: Props) {
  const [attempt, setAttempt] = useState<Attempt>({ state: 'idle' })
  const finish = useCallback((message?: string) => {
    setAttempt(message ? { state: 'idle', message } : { state: 'idle' })
  }, [])

  async function start() {
    if (attempt.state !== 'idle') return
    onStart()
    setAttempt({ state: 'starting' })
    try {
      await startPlexLink()
      setAttempt({ state: 'pending' })
    } catch (error) {
      finish(error instanceof PlexLinkError ? error.message : "Couldn't link Plex.")
    }
  }

  if (attempt.state === 'pending') return <LinkPending onFinish={finish} />
  const message = attempt.state === 'idle' && attempt.message
  return (
    <>
      {message && <p role="alert" className="w-full text-danger">{message}</p>}
      <button
        type="button"
        aria-disabled={attempt.state === 'starting'}
        onClick={() => void start()}
        className={primary ? PRIMARY_BUTTON_CLASSES : SECONDARY_BUTTON_CLASSES}
      >
        {attempt.state === 'starting' ? 'Linking…' : message ? 'Try again' : label}
      </button>
      {attempt.state === 'idle' && children}
    </>
  )
}
