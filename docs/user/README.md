# User guide

How to use Continuarr: one concise section per major feature, plus how to run an installed Continuarr server. See [Documentation in `AGENTS.md`](../../AGENTS.md#documentation) before you add a page.

## Media servers

Continuarr reads watch history from Jellyfin and Plex. Connect them under **Settings › Media servers**.

- Choose **Add Jellyfin** to enter your server URL and API key. If you leave before saving, the unsaved card goes away.
- Choose **Plex setup** to see your Plex connection options. Linking through plex.tv can't complete in this version. For local development, set both `CONTINUARR_PLEX_URL` and `CONTINUARR_PLEX_TOKEN` in the shell that starts Continuarr. The default Docker Compose setup ignores these variables.
- Each card saves on its own. **Reload** shows what's saved, and asks first if a card has changes you haven't saved.
- **Unlink** on the Plex card makes Continuarr forget the Plex server and its token. If both variables are still set, the server comes back the next time Continuarr starts.

## Back up and restore

Continuarr keeps everything in its Postgres database: the admin account, the Plex and Jellyfin connections, and the watch history. Back it up before every upgrade, and on a schedule if you rely on the history.

```sh
docker compose exec -T postgres sh -c 'pg_dump -U "$POSTGRES_USER" -Fc "$POSTGRES_DB"' > continuarr.dump
```

The backup holds the Plex token and the Jellyfin API key in plain text, so store it as carefully as those credentials.

To restore, stop the app, replace the database, and start it again:

```sh
docker compose stop app
docker compose exec -T postgres sh -c 'dropdb -U "$POSTGRES_USER" "$POSTGRES_DB" && createdb -U "$POSTGRES_USER" "$POSTGRES_DB"'
docker compose exec -T postgres sh -c 'pg_restore -U "$POSTGRES_USER" -d "$POSTGRES_DB" --no-owner' < continuarr.dump
docker compose up -d app
```

## Upgrade and roll back

1. Back up the database as above.
2. Get the new version, then rebuild and restart: `docker compose up -d --build`.
3. Check that `docker compose ps` shows the app as healthy, and sign in.

An upgrade can change the database, and those changes don't undo themselves. To roll back, check out the version you ran before, build it with `docker compose build app`, then restore the backup you took in step 1 as above. Build before you restore. Otherwise the restore starts the newer version again, and it upgrades the restored database a second time.
