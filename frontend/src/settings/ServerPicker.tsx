import { useQueryClient } from '@tanstack/react-query'
import { choosePlexServer, type PlexServer } from '../api/client.ts'
import { SECONDARY_BUTTON_CLASSES } from '../auth/formParts.tsx'
import { focusOnMount } from './focus.ts'
import { plexConnectionQuery } from './servers.ts'

const CONFLICT = 409
const BAD_REQUEST = 400

interface Props {
  servers: PlexServer[]
  busy: boolean
  onSaving: () => void
  onFinish: (message?: string) => void
}

export function ServerPicker({ servers, busy, onSaving, onFinish }: Props) {
  const client = useQueryClient()

  async function choose(serverId: string, uri: string) {
    if (busy) return
    onSaving()
    const response = await choosePlexServer(serverId, uri).catch(() => undefined)
    if (!response?.ok) {
      if (response?.status === CONFLICT) return onFinish('The Plex link expired.')
      if (response?.status === BAD_REQUEST) return onFinish('That Plex connection is no longer available.')
      return onFinish("Couldn't save the Plex connection.")
    }

    try {
      await client.invalidateQueries({ queryKey: plexConnectionQuery.queryKey }, { throwOnError: true })
    } catch {
      return onFinish('Plex saved. Reload settings to see the new connection.')
    }
    onFinish()
  }

  return (
    <div className="grid min-w-0 gap-2">
      <output tabIndex={-1} ref={focusOnMount}>{servers.length ? 'Choose a Plex connection.' : 'Plex found no servers.'}</output>
      {servers.map(({ id, name, connections }) => (
        <fieldset key={id} className="grid min-w-0 gap-1">
          <legend className="font-semibold wrap-anywhere">{name}</legend>
          {!connections.length && <p>No connections available.</p>}
          {connections.map(({ uri, local, relay }) => (
            <button
              key={uri}
              type="button"
              aria-disabled={busy}
              className={`${SECONDARY_BUTTON_CLASSES} h-auto min-h-touch text-left wrap-anywhere whitespace-normal! tablet:h-auto`}
              onClick={() => void choose(id, uri)}
            >
              {local ? 'Local' : 'Remote'}{relay && ' (relay)'} · {uri}
            </button>
          ))}
        </fieldset>
      ))}
    </div>
  )
}
