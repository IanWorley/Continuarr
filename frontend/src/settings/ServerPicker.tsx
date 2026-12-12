import { choosePlexServer, type PlexServer } from '../api/client.ts'
import { SECONDARY_BUTTON_CLASSES } from '../auth/formParts.tsx'
import { focusOnMount } from './focus.ts'

const CONFLICT = 409
const BAD_REQUEST = 400

interface Props {
  servers: PlexServer[]
  onSaving: () => void
  onSaved: () => void
  onError: (message: string) => void
}

export function ServerPicker({ servers, onSaving, onSaved, onError }: Props) {
  async function choose(serverId: string, uri: string) {
    onSaving()
    const response = await choosePlexServer(serverId, uri).catch(() => undefined)
    if (!response?.ok) {
      if (response?.status === CONFLICT) return onError('The Plex link expired.')
      if (response?.status === BAD_REQUEST) return onError('That Plex connection is no longer available.')
      return onError("Couldn't save the Plex connection.")
    }

    onSaved()
  }

  return (
    <div className="grid min-w-0 gap-2">
      <output tabIndex={-1} ref={focusOnMount}>
        {servers.length ? 'Choose a Plex connection.' : 'Plex found no servers.'}
      </output>
      {servers.map(({ id, name, connections }) => (
        <fieldset key={id} className="grid min-w-0 gap-1">
          <legend className="font-semibold wrap-anywhere">{name}</legend>
          {!connections.length && <p>No connections available.</p>}
          {connections.map(({ uri, local, relay }) => (
            <button
              key={uri}
              type="button"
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
