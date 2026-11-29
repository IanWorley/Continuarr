# Media server writes go through sync mode

## Decision

No code writes to Plex or Jellyfin (watched flags, unwatches, resume positions) except through the sync mode gate in [Sync safety in `docs/plan.md`](../plan.md#sync-safety). Every write is a `sync_writes` row first. It runs only in `LIVE`, under the `CONTINUARR_MAX_SYNC_MODE` ceiling and the auto-trip. A test, script, or dev tool that writes to a real server directly is out too.

Sync mode is also how a new write path ships dark. A new kind of write lands while installs stay in `DRY_RUN`, so it shows up on the planned writes page before anything performs it.

| | |
|---|---|
| Owner | Ian |
| Metric | Planned versus performed rows in `sync_writes`, and auto-trips with their reason |
| Removal | None. Sync mode is a permanent product setting, not a temporary flag. A new write path is "live" when the planned writes page shows it correctly for real data and the admin switches to `LIVE`. |

## Why

A wrong write marks someone's shows watched or wipes their resume positions on a server Continuarr doesn't own. Jellyfin marks every version of a movie at once, so one bad write can touch several files. Continuarr can record a correction, but it can't undo what the server already showed the user. The gate is what lets the admin review a plan before anything happens.

## Revisit if

- Continuarr gains a per-library or per-person sync switch that replaces the global mode.
- A server offers a transactional or undoable write API.
