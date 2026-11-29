# Merged Liquibase changesets are never edited

## Decision

Never edit, rename, reorder, or delete a changeset in `backend/src/main/resources/db/changelog/changes/` once it is on `main`. Change the schema with a new changeset, listed in `db.changelog-master.yaml`.

## Why

Liquibase stores each applied changeset's checksum. On startup it rejects a changeset whose checksum changed, so the app fails to start on any database that already ran it. That includes every `docker compose up` install, whose Postgres volume outlives the app. Tests start a fresh Postgres every run, so `./gradlew test` passes either way. The upgrade check in `.github/workflows/upgrade.yml` is the only automated guard. It migrates a database with `main`'s changelog, restores a backup of it, and starts the branch on the restored copy.

A changeset can't be rolled back on an installed server either. A destructive one, such as `0005-plaintext-secrets` dropping the ciphertext columns, loses that data for good. Plan a destructive change as its own PR and say in it what an upgraded install loses.

## Revisit if

- Continuarr ships with a migration tool other than Liquibase.
- No install outside the maintainer's machine exists, and none will before a release resets the changelog.
