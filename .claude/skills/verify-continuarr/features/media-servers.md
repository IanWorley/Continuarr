# Media servers page

The Media servers page shows one card per configured server. A server with nothing saved has no card until the admin picks it from `Add server`, which lists only the types without a card and goes away once both have one. The toolbar's `Reload server settings` loads what is saved again. When a card has unsaved edits, the toolbar first asks `Discard unsaved changes to <servers>?` in place of `Reload` and `Add server`. The Plex card shows whether Plex is linked, and `Unlink` forgets the saved connection after a confirm in its Account row. Linking through plex.tv, `Re-link`, Plex's `Save`, and every card's `Test connection` are shown but `aria-disabled` until that backend exists, and their names end in `, coming later`. The `Server` picker is a disabled list that shows only the saved URL. Each card ends in a dashed `Coming later` zone of sample data. Nothing in it takes a Tab stop or accepts input.

## Sub-features

- `page-empty` shows `No media servers yet.` when nothing is saved, and `Add server` offers Jellyfin and Plex.
- `page-add` adds a card, moves focus to its heading, and drops that type from `Add server`.
- `page-reload` loads again without asking when nothing is unsaved.
- `page-reload-confirm` asks `Discard unsaved changes to Jellyfin?` in the toolbar, on a full-width row on phones. `Cancel` keeps the edits, and `Discard changes` puts back what is saved.
- `page-reload-failed` keeps the cards as they were and shows `Couldn't reload settings.` with `Try again`.
- `plex-linked` shows `Linked`. A plex.tv link has the meta line `Signed in with plex.tv` and offers `Re-link`. A seeded one has `Seeded from CONTINUARR_PLEX_URL and CONTINUARR_PLEX_TOKEN` and offers `Link with plex.tv`.
- `plex-seeded-no-token` shows `Token missing` and a banner that points at `CONTINUARR_PLEX_TOKEN`, never at plex.tv.
- `plex-expired` shows `Re-link needed`, the `The plex.tv sign-in expired.` banner, and a disabled `Re-link with plex.tv`.
- `plex-unlink` asks `Unlink Plex?`, then shows `Unlinked.` and `Not linked`, and `GET /api/v1/plex/connection` returns nothing saved. For a seeded server the question adds `It comes back on the next start while the env vars are set.`
- `plex-unlink-failed` keeps the connection and shows `Couldn't unlink Plex.` with `Try again`.
- `plex-load-failed` shows `Couldn't load settings.` and the `Unknown` pill, and `Retry` loads again.
- `card-later-zone` is a disabled group named `Coming later` whose switch is `aria-disabled` and out of the tab order, with a disabled `Sync interval`. `Test connection, coming later` is `aria-disabled`.

## How to get to it (user POV)

- Sign in. Home opens Settings, on the Media servers page.

## Driving it with control.sh

Preconditions:

- Export a made-up `CONTINUARR_PLEX_URL` and `CONTINUARR_PLEX_TOKEN` for both `launch` and `drive`, so Plex starts linked.
- `control.sh drive first-run-setup` passed earlier in this launch, and nothing else is saved.

- **Journey.** Run `control.sh drive media-servers`. It runs at 1440 by 900, then at 390 by 844.
- **Seeded.** Step `01-desktop-plex-seeded` shows only the Plex card. Step `02-desktop-add-server-open` shows `Add server` offering only Jellyfin. Step `03-desktop-both-cards` adds it.
- **Reload.** Step `04-desktop-reload-asks` types a URL and presses `Reload`. Step `05-desktop-reload-discarded` discards the edit.
- **Plex states.** The journey changes the Plex row with `psql` to reach states a fresh database can't, and the step names say so. Step `06` sets the source to plex.tv. Step `07` clears the token, which shows the expired link. Step `08` sets the source back to the env vars with no token, which shows `plex-seeded-no-token`.
- **Failures.** Steps `09-desktop-reload-failed-stubbed-500`, `11-desktop-unlink-failed-stubbed-500`, and `14-desktop-plex-load-failed-stubbed-500` answer the request with a `500` from the browser's network layer, because a live server can't be made to fail on demand. `Try again` or `Retry` then reaches the real server.
- **Unlink.** Steps `10-desktop-unlink-asks`, `11`, and `12-desktop-unlinked`. `GET` then returns `{"url":null,"source":null,"tokenState":"NONE"}`.
- **Empty.** Step `13-desktop-empty` reloads the browser, so the unsaved Jellyfin card and the unlinked Plex card are gone.
- **Phone.** Steps `15-phone-empty` and `16-phone-both-cards`, with 44px toolbar buttons. Step `17-phone-reload-asks` shows the question on its own full-width toolbar row, with `Cancel` and `Discard changes` sharing the row below it.
- **Side effect.** `media-servers.json` holds the `GET` bodies, the `Coming later` zone's state, and the status of an `Unlink` without a session. No response and no line of `backend.log` holds the token.

## Gotchas

- Run it on a launch of its own. It unlinks Plex, so `plex-connection` can't follow it in the same launch.
- An unlinked seed comes back on the next start while the variables are set.
- Cards are regions named `Jellyfin` and `Plex`. Scope locators to them, because both cards have a `Server` row and buttons with the same names.
