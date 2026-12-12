import { useQueryClient } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { cancelPlexLink, currentPlexLink, PlexLinkError, type PlexServer } from '../api/client.ts'
import { SECONDARY_BUTTON_CLASSES } from '../auth/formParts.tsx'
import { focusOnMount } from './focus.ts'
import { ServerPicker } from './ServerPicker.tsx'
import { plexConnectionQuery } from './servers.ts'

const POLL_INTERVAL_MS = 2_000

type Step =
  | { state: 'waiting' | 'cancelling' | 'cancelFailed' | 'saving' | 'reloading' | 'reloadFailed' }
  | { state: 'choosing'; servers: PlexServer[] }

export function LinkPending({ onFinish }: { onFinish: (message?: string) => void }) {
  const client = useQueryClient()
  const [step, setStep] = useState<Step>({ state: 'waiting' })

  useEffect(() => {
    if (step.state !== 'waiting') return undefined
    const controller = new AbortController()
    const { signal } = controller

    async function poll() {
      try {
        const link = await currentPlexLink(signal)
        if (signal.aborted) return
        switch (link.state) {
          case 'PENDING':
            timer = setTimeout(poll, POLL_INTERVAL_MS)
            break
          case 'SERVERS':
            setStep({ state: 'choosing', servers: link.servers })
            break
          case 'NONE':
          case 'EXPIRED':
            onFinish('The Plex link expired.')
            break
        }
      } catch (error) {
        if (!signal.aborted) onFinish(error instanceof PlexLinkError ? error.message : "Couldn't check the Plex link.")
      }
    }

    let timer = setTimeout(poll, POLL_INTERVAL_MS)
    return () => {
      clearTimeout(timer)
      controller.abort()
    }
  }, [step.state, onFinish])

  async function cancel() {
    setStep({ state: 'cancelling' })
    const response = await cancelPlexLink().catch(() => undefined)
    if (response?.ok) onFinish()
    else setStep({ state: 'cancelFailed' })
  }

  async function reload() {
    setStep({ state: 'reloading' })
    try {
      await client.invalidateQueries({ queryKey: plexConnectionQuery.queryKey }, { throwOnError: true })
      onFinish()
    } catch {
      setStep({ state: 'reloadFailed' })
    }
  }

  if (step.state === 'saving') return <output>Saving Plex connection…</output>
  if (step.state === 'reloading') return <output>Reloading the Plex connection…</output>
  if (step.state === 'cancelling') return <output>Cancelling…</output>
  const retry = step.state === 'cancelFailed' || step.state === 'reloadFailed'

  return (
    <div className="flex min-w-0 flex-wrap items-center gap-2">
      {step.state === 'waiting' && <output>Waiting for plex.tv…</output>}
      {step.state === 'choosing' && (
        <ServerPicker
          servers={step.servers}
          onSaving={() => setStep({ state: 'saving' })}
          onSaved={() => void reload()}
          onError={onFinish}
        />
      )}
      {step.state === 'cancelFailed' && <p role="alert">Couldn't cancel the Plex link.</p>}
      {step.state === 'reloadFailed' && <output>Plex saved. Couldn't reload the connection.</output>}
      <button
        type="button"
        ref={focusOnMount}
        onClick={() => void (step.state === 'reloadFailed' ? reload() : cancel())}
        className={SECONDARY_BUTTON_CLASSES}
      >
        {retry ? 'Try again' : 'Cancel'}
      </button>
    </div>
  )
}
