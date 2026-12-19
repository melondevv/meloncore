# Migration Guide

This guide covers upgrading MelonCore data/config between versions, restoring backups safely, and moving an existing MelonCore installation to a new server. MelonCore does **not** provide automatic importers from other SMP core plugins.

## Data layout recap

All persistent state lives under `plugins/MelonCore/`:

```text
config.yml            # global settings, schema-version
messages.yml          # MiniMessage messages
modules/<id>.yml      # per-module configs (schema-version, enabled, module keys)
players/<uuid>.yml    # per-player data keyed by UUID
data/*.yml            # shared module state
backups/*.zip         # timed zip backups
logs/audit-*.log      # daily staff audit logs
```

No SQLite, MySQL, or MongoDB database exists; there is no external database migration step.

## Upgrading MelonCore versions

1. **Back up first**
   - In-game/console: `/melon backup create`
   - Or stop the server and copy `plugins/MelonCore/` to a safe location.
2. Stop the server.
3. Replace the old `MelonCore-*.jar` with the new JAR.
4. Start the server.
5. Watch the startup log:
   - Schema migrations are handled by the migration registry. Before migrating a file, a pre-migration backup is created under `backups/` with a migration reason tag. Migration details are written under `logs/`.
   - Missing default keys from the bundled config resources are merged into existing config files automatically.
   - If `enabled` or `schema-version` is missing from a module YAML, defaults (`enabled: true`, `schema-version: 1`) are added on initial load.
6. Verify with `/melon version`, `/melon modules`, and `/melon reload`.
7. Check that module configurations and permissions still match your intent; new versions may add settings with defaults.

### Schema version changes

- Global config schema version is currently `1` (`config.yml` `schema-version: 1`).
- Module configs use `schema-version: 1`.
- When a future version bumps a schema version, the migration registry runs the registered migration steps for that file and records logs. You can always roll back to the pre-migration zip backup if needed.

## Migrating an existing MelonCore install to a new server/host

1. On the old server, run `/melon backup create` (or stop and zip `plugins/MelonCore/`).
2. Stop the old server.
3. Copy the plugin JAR and the entire `plugins/MelonCore/` folder to the new server's `plugins/` directory.
4. Ensure the new server matches the supported matrix (Paper/Purpur or Folia version and Java 21/25; see [docs/architecture/COMPATIBILITY_MATRIX.md](../architecture/COMPATIBILITY_MATRIX.md)).
5. Start the new server and run `/melon reload` to confirm configs parse cleanly.
6. Reinstall any optional integrations (LuckPerms, PlaceholderAPI, MiniPlaceholders, WorldGuard, WorldEdit, DiscordSRV, ProtocolLib) and grant permissions again in the permissions plugin if it was not migrated.
7. Check `/melon modules` for enabled states and unexpected `FAILED` states.

World names and UUIDs matter: homes/warps/spawn and world-state data reference world names. Keep the same world folder names; otherwise edit the affected data/config entries.

### Changing server platform (Paper ↔ Purpur ↔ Folia)

- The same standalone JAR runs on Paper, Purpur, and Folia when the version is supported.
- Folia does not support `1.21.1`/`1.21.3` or `26.4.x`; choose a supported Folia version before switching.
- No data conversion is required when moving between supported platforms; copy `plugins/MelonCore/` as-is.
- Verify that third-party optional plugins also support the new platform.

## Restoring a backup

MelonCore backs up `plugins/MelonCore/` contents into timestamped zip files (`backup-YYYYMMDD-HHmmss-<reason>.zip`) in `plugins/MelonCore/backups/`.

Automatic restore behavior (when called through the plugin's backup API/restore flow):

- Creates a `pre-restore` safety backup before extracting.
- Rejects any zip entry that would escape `plugins/MelonCore/` (path traversal / zip-slip protection).
- Skips entries inside `backups/`.

Manual restore:

1. Stop the server.
2. Rename or move the current `plugins/MelonCore/` folder aside for safety.
3. Extract the chosen backup zip into a fresh `plugins/MelonCore/` directory (the zip paths are relative to `plugins/MelonCore/`). Never extract untrusted zips.
4. Ensure `config.yml`, `messages.yml`, `modules/`, `players/`, and `data/` are present and intact.
5. Start the server and check the log, then `/melon reload`.

If you only need to recover one corrupt file, first look next to it:

- `<file>.bak` — previous known-good copy.
- `<file>.broken-<timestamp>` — quarantined malformed file (kept, not deleted).

Stop the server before swapping files, then restart and `/melon reload`.

## Moving from a non-MelonCore SMP plugin

There is no automatic data importer. To recreate your setup in MelonCore:

1. Install MelonCore and run `/melon setup`.
2. Recreate kits (`data/kits.yml` or admin GUIs), warps (`data/warps.yml`), spawn (`data/spawn.yml`), altars/recipes, and module settings using the formats in [CONFIGURATION.md](CONFIGURATION.md).
3. Player homes are stored per UUID in `players/<uuid>.yml` under `homes`; they are not automatically read from other plugins' formats.
4. Reassign permissions using [PERMISSIONS.md](PERMISSIONS.md) in LuckPerms or your permissions plugin.
5. Do not delete the old plugin/data until you have verified MelonCore behavior on a test server or after a fresh backup.

## Rollback checklist

1. Stop the server (or be ready to restart).
2. Use the latest `pre-restore` or manual backup zip.
3. Restore the previous `plugins/MelonCore/` directory.
4. Reinstall the previous MelonCore JAR if the rollback includes a plugin downgrade.
5. Start the server, inspect logs, and run `/melon modules` and `/melon reload`.

## Notes for Folia

- Do not rely on global-thread entity/world mutations from external plugins. MelonCore itself obeys Folia region/entity scheduling rules.
- If an integration plugin is not Folia-compatible, disable that integration rather than running it unsupported.
