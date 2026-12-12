import { useEffect, useState } from 'react'
import { cancelPlexLink, currentPlexLink, PlexLinkError, type PlexServer } from '../api/client.ts'
import { SECONDARY_BUTTON_CLASSES } from '../auth/formParts.tsx'
import { focusOnMount } from './focus.ts'
import { ServerPicker } from './ServerPicker.tsx'

const POLL_INTERVAL_MS = 2_000

export function LinkPending({ onFinish }: { onFinish: (message?: string) => void }) {
  const [servers, setServers] = useState<PlexServer[]>()
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    if (servers || busy) return undefined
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
            setServers(link.servers)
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
  }, [busy, servers, onFinish])

  async function cancel() {
    if (busy) return
    setBusy(true)
    const response = await cancelPlexLink().catch(() => undefined)
    onFinish(response?.ok ? undefined : "Couldn't cancel the Plex link.")
  }

  return (
    <div className="flex min-w-0 flex-wrap items-center gap-2">
      {servers ? (
        <ServerPicker servers={servers} busy={busy} onSaving={() => setBusy(true)} onFinish={onFinish} />
      ) : (
        <output>Waiting for plex.tv…</output>
      )}
      <button
        type="button"
        ref={focusOnMount}
        aria-disabled={busy}
        onClick={() => void cancel()}
        className={SECONDARY_BUTTON_CLASSES}
      >
        Cancel
      </button>
    </div>
  )
}
