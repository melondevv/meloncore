# Optional Integrations

MelonCore has **zero mandatory external plugin dependencies**. Every integration is optional, listed as a `softdepend` in `plugin.yml`, implemented behind an isolated bridge in `meloncore-integrations`, and degrades safely when the other plugin is absent or fails.

**Vault is intentionally excluded** (owner decision DEC-004): MelonCore has no economy scope, and LuckPerms already handles permissions/meta.

## Supported optional integrations

| Plugin | Status | Purpose in MelonCore | Behavior when absent |
|---|---|---|---|
| **LuckPerms** | Optional (supported) | Prefix and primary-group metadata providers via `PermissionService` | Native Bukkit/Paper `Permissible` permission checks; prefix/group lookups return empty |
| **PlaceholderAPI** | Optional (supported) | Outbound `%meloncore_*%` placeholders (stats, combat, AFK, homes, grace, vanish, PvP) | Internal placeholders only |
| **MiniPlaceholders** | Optional (supported) | Native MiniMessage `<meloncore_*>` tag expansion | Standard MiniMessage rendering without external tags |
| **WorldGuard** | Optional (supported) | Combat region barriers (`RegionBarrierProvider`) & `WorldGuardRegionService` | Region barriers are skipped safely |
| **WorldEdit** | Optional (supported) | Exposes optional `WorldEditSelectionService` in `ServiceRegistry` for admin/extension use | Selection lookup returns empty |
| **DiscordSRV** | Optional (supported) | Optional staff audit-log forwarding (`modules/integrations.yml`: `integrations.discordsrv.audit-channel`) | Local file logs and in-game notifications only |
| **ProtocolLib** | Optional (supported) | Reflective presence/version bridge (`ProtocolLibStatus`) alongside `IndicatorMaskingConfig` hook | Native Paper entity hiding and server-side checks only |

## How isolation works

- Integration bridges live only in `meloncore-integrations`; gameplay modules depend on service interfaces, never on third-party classes directly.
- Each bridge catches `Throwable` / `NoClassDefFoundError` at initialization boundaries and logs one structured warning rather than breaking core functionality.
- On plugin disable, all integration hooks are shut down: external metadata providers are cleared, external audit sinks are cleared, and integration status is reset.
- All third-party plugins are optional; do not install them just to run MelonCore.

## PlaceholderAPI placeholders

When PlaceholderAPI is installed and enabled, MelonCore exposes outbound `%meloncore_*%` style placeholders for supported module values (for example stats, combat state, AFK status, home counts, and grace period status) and can parse PlaceholderAPI placeholders in configured messages. Exact placeholder names follow the module config/docs for the installed build. Without PlaceholderAPI, messages using those placeholders fall back to raw/internal placeholder text rather than failing.

## MiniPlaceholders

When MiniPlaceholders is installed, configured `<meloncore_*>` tags expand inside MiniMessage output. Without it, standard MiniMessage formatting still works; external tags remain literal unless defined locally.

## WorldGuard / WorldEdit

- **WorldGuard:** used to check whether a teleport target (RTP, home, altar) or combat action is inside a protected region or combat-barrier region. If absent, those checks are skipped.
- **WorldEdit:** helper for administrator workflows that define altar or world-border regions/selections. Manual coordinates remain available if it is absent.

## DiscordSRV

When installed (and enabled in the module/integration configuration), MelonCore can forward audit entries, moderation alerts, and ritual/grace announcements to Discord through DiscordSRV. Without DiscordSRV, these events remain in local audit logs (`logs/audit-YYYY-MM-DD.log`) and in-game notifications. MelonCore never requires a Discord webhook to function.

## ProtocolLib and defensive scope

ProtocolLib is optional and detected reflectively (`ProtocolLibStatus` in `ServiceRegistry`) so extensions can consume `IndicatorMaskingConfig` when desired. MelonCore's built-in Anti-ESP relies on native Paper entity visibility (`hidePlayer`/`hideEntity`) and server-side checks; MelonCore never uses raw Netty chunk codecs and does not claim to be a full anti-cheat.

## Configuration (`modules/integrations.yml`)

Each optional bridge can be toggled in `plugins/MelonCore/modules/integrations.yml` (`integrations.<name>.enabled`, plus `integrations.discordsrv.audit-channel`). Changes to `modules/integrations.yml` take effect on server restart.

## LuckPerms

Used for prefix/suffix/primary-group metadata and explicit permission-node inspection where available. Without LuckPerms, Bukkit/Paper permissions work normally. Bypass checks still require explicit attachment per the strict bypass rule in [PERMISSIONS.md](PERMISSIONS.md), regardless of whether LuckPerms is present.

## Checking integration status

- Startup logs report integration initialization (`[MelonCore/Integrations]`).
- Errors from an optional integration are logged once at warning level and do not disable MelonCore or its modules.
- To troubleshoot an integration, confirm the third-party plugin is installed, enabled, and version-compatible with your server platform; then restart the server so the bridge initializes after the dependency loads.

## Not supported

- **Vault** — removed; no economy, currency, or shops.
- **Essentials/Spawn/Home plugins** — no importers or automatic data migration from them; MelonCore manages its own homes, warps, spawn, and kits in YAML.
- **Chat/economy/permissions plugins other than LuckPerms** — not explicitly bridged; standard permission checks still apply via Bukkit/Paper.
- **MySQL/Redis/RedisBungee** — no external storage or messaging backends; MelonCore is YAML-only.
