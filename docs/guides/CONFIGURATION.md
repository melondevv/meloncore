# Configuration Reference

MelonCore stores all configuration and data as YAML under `plugins/MelonCore/`. There is no SQLite, MySQL, or MongoDB backend.

## Directory layout

```text
plugins/MelonCore/
├── config.yml              # Global settings (schema-version 1)
├── messages.yml            # English MiniMessage strings and theme tokens
├── modules/                # Per-module configuration: modules/<id>.yml
│   ├── smp-world.yml
│   ├── teleport.yml
│   ├── kits.yml
│   ├── combat.yml
│   ├── stats.yml
│   ├── custom-content.yml
│   ├── restrictions.yml
│   ├── moderation.yml
│   └── defensive.yml
├── players/                # One file per player, keyed strictly by UUID: <uuid>.yml
├── data/                   # Shared module state:
│   │                       #   warps.yml, kits.yml, spawn.yml, altars.yml, recipes.yml,
│   │                       #   custom-items.yml, one-craft.yml, combat-bans.yml,
│   │                       #   punishments.yml, whitelist-plus.yml, anti-alt.yml
│   ├── leaderboards.yml    # Cached leaderboard snapshots
│   └── world-state.yml     # SMP world border/timer state
├── backups/                # Timestamped zip backups (backup-YYYYMMDD-HHmmss-reason.zip)
└── logs/                   # Structured staff audit logs: audit-YYYY-MM-DD.log
                            # plus migration logs
```

## Global config (`config.yml`)

Default file created on first start:

```yaml
schema-version: 1

setup:
  # Set to true automatically when an administrator completes /melon setup.
  completed: false

storage:
  # Maximum number of timestamped zip backups kept in plugins/MelonCore/backups/.
  max-backups: 10
  # Maximum player YAML documents held concurrently in memory cache.
  player-cache-limit: 500

updates:
  # Optional asynchronous GitHub release checker (never blocks startup).
  check-enabled: false

metrics:
  # Anonymous bStats telemetry is DISABLED by default.
  # Never collects player data, IP addresses, or credentials.
  enabled: false
  bstats-id: 0
```

| Key | Type | Default | Validation / notes |
|---|---|---|---|
| `schema-version` | integer | `1` | Global config schema version. Existing files are migrated through the migration registry when needed, with a pre-migration backup. |
| `setup.completed` | boolean | `false` | Set to `true` by completing `/melon setup`. Does not restrict later changes. |
| `storage.max-backups` | integer | `10` | Must be between `1` and `500`. Older backups beyond this count are pruned after a new backup is created. |
| `storage.player-cache-limit` | integer | `500` | Must be between `64` and `50000`. Bounds the in-memory player YAML cache. |
| `updates.check-enabled` | boolean | `false` | When `true`, runs one asynchronous check of the GitHub releases API on startup and logs if a newer version exists. No player/server data is sent. |
| `metrics.enabled` | boolean | `false` | When `true` (and `bstats-id` > 0), starts optional anonymous bStats metrics. Disabled by default; no outbound connection otherwise. |
| `metrics.bstats-id` | integer | `0` | bStats plugin ID; `0` keeps metrics inactive even if `metrics.enabled` is `true`. |

## Messages (`messages.yml`)

`messages.yml` uses the MiniMessage format. The default theme palette:

| Token | Use |
|---|---|
| `<#1B1F24>` | Dark charcoal background |
| `<#252B33>` | Slightly lighter charcoal |
| `<#5CE65C>` / `<#34D399>` | Melon green primary accents |
| `<#2E7D32>` / `<#FB7185>` | Secondary green / destructive coral-red |
| `<#E5E7EB>` | Primary light text |
| `<#9CA3AF>` | Muted lore/secondary text |

The file defines `prefix` and message keys for `command.*`, `reload.*`, and `gui.*` (for example `command.no-permission`, `command.player-only`, `command.unknown`, `command.cooldown`, `command.invalid-args`, `command.help-header`, `reload.success`, `reload.failed`, `gui.input-timeout`, `gui.input-cancelled`). Placeholders are supplied in angle brackets by the plugin where applicable, such as `<permission>`, `<subcommand>`, `<label>`, `<seconds>`, `<error>`, and `<usage>`.

Invalid MiniMessage markup is handled defensively when messages are parsed; a failed `messages.yml` load during reload is logged. Restart or reload after editing.

## Module configs (`modules/<id>.yml`)

Each module has one YAML file named after its module ID. Every module config requires:

```yaml
schema-version: 1
enabled: true
```

| Module ID | Config file | Primary shared data files |
|---|---|---|
| `smp-world` | `modules/smp-world.yml` | `data/world-state.yml` |
| `teleport` | `modules/teleport.yml` | `players/<uuid>.yml` (`homes`), `data/warps.yml`, `data/spawn.yml` |
| `kits` | `modules/kits.yml` | `data/kits.yml`, `players/<uuid>.yml` (`kit-cooldowns`) |
| `combat` | `modules/combat.yml` | `data/combat-bans.yml` |
| `stats` | `modules/stats.yml` | `players/<uuid>.yml` (`stats`, `achievements`), `data/leaderboards.yml` |
| `custom-content` | `modules/custom-content.yml` | `data/custom-items.yml`, `data/recipes.yml`, `data/altars.yml`, `data/one-craft.yml` |
| `restrictions` | `modules/restrictions.yml` | — |
| `moderation` | `modules/moderation.yml` | `data/punishments.yml`, `data/whitelist-plus.yml` |
| `defensive` | `modules/defensive.yml` | `data/anti-alt.yml` |

Validation rules for module configs:

- The file must be valid YAML.
- `enabled` must be a boolean (`true`/`false`). If missing when created, defaults are merged and `enabled` defaults to `true`; during reload a non-boolean `enabled` is a validation error.
- Each module registers its own validator for its settings. Failed validation aborts the entire reload with the file/key/reason reported and leaves the previously active config untouched.
- Unknown or missing top-level keys: missing defaults from the bundled module resource are merged when the file is first loaded. Complex values (lists/maps) are edited directly in YAML, while scalar settings can be edited in-game through the Settings Editor.

## Hot reload and rollback

`/melon reload` (permission `meloncore.reload`) performs a **staged reload**:

1. Parses every global and module YAML file strictly.
2. Validates `config.yml` bounds and each module's `enabled` flag plus its domain validator.
3. Only if **all** files pass does it swap live configuration and call module reload hooks or enable/disable modules as needed.
4. If any file fails, the previous working configuration remains active and the exact errors are returned to the command sender/console. A `MelonConfigReloadEvent` is fired for API consumers with success status, reloaded module IDs, and error list.

Reload does **not** reload `messages.yml` if validation fails; a failed message reload is logged separately.

## Atomic writes, `.bak`, and corruption handling

- Every YAML write is serialized as immutable snapshot data and enqueued on a per-file/per-player single-writer executor. Older writes cannot overwrite newer state.
- Writes go to a temporary file, are flushed with `FileChannel.force(true)`, and atomically renamed into place (`ATOMIC_MOVE`, with `REPLACE_EXISTING` fallback).
- Each file keeps a rolling `.bak` copy.
- Malformed YAML is quarantined to `<file>.broken-<timestamp>` (never silently deleted), logged clearly, and auto-restored from a valid `.bak` when available.
- Disk IO errors never overwrite a valid file.

## Backups and migrations

- `backups/` holds zip archives of the plugin data folder (excluding the backups directory itself, `.tmp` files, and active backup contents).
- Backups are created manually (`/melon backup [create]`), automatically before migrations, and automatically before a backup restore (`pre-restore` tag).
- The `BackupManager` prunes the oldest archives beyond `storage.max-backups`.
- Schema migrations run via `MigrationRegistry`; before migrating a file, a pre-migration backup is created. Migration logs are written under `logs/`.

## Player data (`players/<uuid>.yml`)

Player files are keyed strictly by UUID. Stored sections include:

- `homes` — per-player home records (teleport module)
- `kit-cooldowns` — per-player kit cooldown timestamps (kits module)
- `stats` and `achievements` — player statistics and unlocked achievements (stats module)

Files are cached up to `storage.player-cache-limit` and saved atomically on player quit and plugin disable. Do not rename player files to player names; UUID keys are required.

## In-game Settings Editor

Administrators with `meloncore.admin.settings` can edit scalar module settings live from the admin dashboard Settings Editor. Boolean keys toggle on click; numbers and strings use a 30-second chat-input prompt (type `cancel` to abort). Every change is validated against the module validator before saving; invalid values are rejected and reported. Lists and nested/complex values must be edited in `modules/<id>.yml`.

## Manual editing guidance

- Stop editing while saving if you want to avoid racing a reload; `/melon reload` parses current disk files.
- Keep indentation at 2 spaces; do not introduce tabs.
- Keep `schema-version: 1` and boolean `enabled` values.
- Do not place secrets, keys, or `.env` contents in YAML files that are included in backups you might share.
