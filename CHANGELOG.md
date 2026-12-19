# Changelog

All notable changes to MelonCore are documented in this file. Versions follow Semantic Versioning for the plugin and its public API (`dev.melondev.meloncore.api`).

## [1.0.0] — 2026-12-18

Initial release baseline. MelonCore 1.0.0 targets Paper and Purpur `1.21.1`–`1.21.11` / `26.1.1`–`26.4.1` and Folia `1.21.4`–`1.21.11` / `26.1.2`–`26.3` on Java 21–25 from a single Java 21 bytecode JAR.

### Added

- **Multi-module Maven reactor** (`meloncore-api`, `meloncore-core`, `meloncore-integrations`, `meloncore-modules`, `meloncore-plugin`) producing a standalone shaded `MelonCore-1.0.0.jar` with `plugin.yml` (`api-version: '1.21'`, `folia-supported: true`).
- **Public Developer API (`meloncore-api`)**: `MelonCoreAPI` (`get()`, `find()`, service accessors, module descriptors), service interfaces (`CombatService`, `TeleportService`, `KitService`, `StatsService`, `CustomContentService`, `RestrictionService`, `ModerationService`, `WorldRuleService`), immutable model records, and events (`MelonCombatTagEvent`, `MelonTeleportEvent`, `MelonKitClaimEvent`, `MelonRitualStartEvent`, `MelonAchievementUnlockEvent`, `MelonConfigReloadEvent`, `MelonPunishmentEvent`).
- **YAML-only storage engine**: per-UUID `players/<uuid>.yml` data, serialized per-file async writes, temp-file + `FileChannel.force(true)` + atomic rename, rolling `.bak` copies, corrupted YAML quarantine (`*.broken-<timestamp>`), timestamped zip backups with retention pruning, and safe zip-slip-checked restore.
- **Staged configuration manager**: two-phase validation with full rollback on error, schema versioning, migration registry with pre-migration backups, and missing-default merging.
- **Folia-native `PlatformScheduler`**: global, region, entity, and async execution; `Entity#teleportAsync`; static CI check forbidding `Bukkit.getScheduler()` and `BukkitRunnable`.
- **Core services**: MiniMessage `MessageService`, `PermissionService` with strict explicit non-OP bypass, `AuditLogService` with daily log files and recent-entry ring buffer, `CooldownTracker`, `CommandRegistry` with dynamic standalone command registration, `BackupManager`, `SetupWizardService`, optional opt-in `UpdateChecker` and bStats `MetricsService`.
- **GUI engine**: session-bound `MelonMenuHolder`, blocked click/drag/shift/number-key/offhand/drop exploits, live permission revalidation, `ConfirmMenu`, `PagedMenu`, `StorageMenu`, `SettingsEditorMenu`, and chat-input prompts.
- **Core commands**: `/melon` (alias `/mc`) with `help`, `reload`, `setup`, `modules`, `backup [create|list]`, `version` (aliases `ver`, `info`), and root player dashboard access.
- **Module suite (approved contracts)**: `smp-world`, `teleport`, `kits`, `combat`, `stats`, `custom-content`, `restrictions`, `moderation`, and `defensive`.
- **Scoped defensive protections**: server-side line-of-sight Anti-Freecam, Paper-native Anti-Xray auditor/helper, native visibility plus optional ProtocolLib metadata-stripping Anti-ESP, and basic exploit guards. No raw Netty chunk codecs; not a full anti-cheat.
- **Optional integrations** (all absent-safe isolation): LuckPerms, PlaceholderAPI, MiniPlaceholders, WorldGuard, WorldEdit, DiscordSRV, ProtocolLib.
- **Documentation suite**: README, guides, API docs and examples, security policy, contributing guide, changelog, and license options.

### Changed

- **Vault removed** per owner decision (no economy scope).
- **Strict exclusions enforced**: Teams, Alliances, Team Banks, Land Claims, Territory, Economy, Currency, and Player Shops are not implemented.
- **Privacy defaults**: anonymous bStats metrics (`metrics.enabled`) and GitHub update checks (`updates.check-enabled`) are disabled by default.

### Security

- Bypass permissions (`meloncore.combat.bypass`, `meloncore.defensive.freecam.bypass`, `meloncore.restrictions.bypass.*`, and similar) default to `false` and require explicit attachment; OP or wildcard `*` does not satisfy bypass checks unless the specific node is set or `allow-op-bypass` is enabled in config.
- GUI actions revalidate permissions server-side on every click; stale or mismatched viewer sessions are closed.
- Administrative actions are recorded to `logs/audit-YYYY-MM-DD.log`.
- Corrupted YAML is quarantined, never silently deleted; failed reloads preserve the last valid configuration.

### Known limitations

- **Not an anti-cheat:** `defensive` provides scoped deterrents only (LOS freecam checks, Anti-Xray auditing/helpers, visibility and metadata-based ESP reduction) and does not claim to detect or block every cheat client.
- **YAML only:** no SQL database backend is available; very large player counts are bounded by the configurable player cache and serialized file writes.
- **No economy/claims/teams:** these features are intentionally absent and will not be added.
- **Optional integrations:** integrations degrade cleanly when absent; features backed only by an absent plugin (for example PlaceholderAPI placeholders or DiscordSRV forwarding) are inactive until installed.
- **Verification status:** live server boot verification for each platform/version combination is tracked in the project task board; see [docs/architecture/COMPATIBILITY_MATRIX.md](docs/architecture/COMPATIBILITY_MATRIX.md).

## Unreleased

No unreleased changes yet.
