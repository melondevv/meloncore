# Modules

MelonCore ships as one standalone JAR containing nine approved functional modules. Each module implements `MelonModule`, has its own YAML configuration at `plugins/MelonCore/modules/<id>.yml`, and is registered through `ModuleManager` in deterministic order.

- Disable a module by setting `enabled: false` in its YAML config and running `/melon reload` (or restarting).
- Module state is reported by `/melon modules` (`REGISTERED`, `LOADED`, `ENABLED`, `DISABLED`, `FAILED`).
- If a module fails to enable, MelonCore logs a structured error, cleans up that module's owned resources, marks it `FAILED`, and continues loading other modules.

## Module overview

| Module ID | Display scope | Config file | Shared data files |
|---|---|---|---|
| `smp-world` | SMP rules, start/grace, border, dimensions, spawn, sleep, villagers, explosions | `modules/smp-world.yml` | `data/world-state.yml` |
| `teleport` | Homes, TPA, RTP, warps, spawn, back | `modules/teleport.yml` | `players/<uuid>.yml` (`homes`), `data/warps.yml`, `data/spawn.yml` |
| `kits` | Kits, cooldowns, claim safety, preview/edit GUIs | `modules/kits.yml` | `data/kits.yml`, `players/<uuid>.yml` (`kit-cooldowns`) |
| `combat` | Combat tagging, logout handling, restrictions, PvP toggle, damage/shield tweaks | `modules/combat.yml` | `data/combat-bans.yml` |
| `stats` | Player stats, achievements, async leaderboards | `modules/stats.yml` | `players/<uuid>.yml` (`stats`, `achievements`), `data/leaderboards.yml` |
| `custom-content` | Custom items, recipes, one-craft items, altars, rituals, golden heads | `modules/custom-content.yml` | `data/custom-items.yml`, `data/recipes.yml`, `data/altars.yml`, `data/one-craft.yml` |
| `restrictions` | Item policy engine, bans/limits, cooldowns, AFK, death effects, drop QoL | `modules/restrictions.yml` | — |
| `moderation` | Punishments, vanish, invsee/endersee, command blocker, chat filter, whitelist+/maintenance | `modules/moderation.yml` | `data/punishments.yml`, `data/whitelist-plus.yml` |
| `defensive` | Scoped Anti-Freecam LOS, Anti-Xray auditor, Anti-ESP visibility, exploit guards | `modules/defensive.yml` | `data/anti-alt.yml` |

## `smp-world`

Manages the SMP rule set for the server:

- SMP start and grace period state (with shared `data/world-state.yml`)
- World border configuration
- Dimension allow-list (for example restricting Nether/End)
- Spawn behavior, sleep rules, villager handling, and explosion controls

Permissions: `meloncore.world.*`, `meloncore.smp.start`, `meloncore.smp.grace`.

Note: world border and global time/weather changes run on the global region scheduler; chunk/block/world mutations run on the appropriate region scheduler.

## `teleport`

Player and admin teleportation features:

- Homes (`/home`, `/sethome`, `/delhome`, `/homes`) stored per player UUID in `players/<uuid>.yml`
- TPA requests (`/tpa`, `/tpahere`, `/tpaccept`, `/tpdeny`)
- Safe random teleport (`/rtp`) with async coordinate pre-checks
- Server warps (`data/warps.yml`)
- Spawn (`data/spawn.yml`)
- `/back` last-location return

All teleports use asynchronous entity teleport APIs and fire cancellable `MelonTeleportEvent` (cause identifies the source, destination can be changed by API listeners). Region checks for homes/RTP/altars use WorldGuard when present.

Permissions: `meloncore.home.*`, `meloncore.tpa.*`, `meloncore.rtp`, `meloncore.warp.*`, `meloncore.spawn`, `meloncore.back`.

## `kits`

Kit definitions with cooldowns and claim safety:

- Kit items stored in `data/kits.yml`
- Per-player cooldowns in `players/<uuid>.yml` (`kit-cooldowns`)
- Claim flow re-validates permission and cooldown, checks inventory space for safe claiming, and fires cancellable `MelonKitClaimEvent`
- Preview and edit GUIs for players and admins

Permissions: `meloncore.kit.use`, `meloncore.kit.<name>`, `meloncore.kit.admin`.

## `combat`

Combat state and rules:

- Combat tagging with expiry and reason; fires cancellable `MelonCombatTagEvent` (duration can be modified)
- Logout handling/punishment while tagged; combat bans in `data/combat-bans.yml`
- Actions restricted while in combat (as configured and permitted by module rules)
- PvP toggle (`meloncore.pvp.toggle`)
- Shield/damage tweaks, newbie and naked protection options
- Combat tag state exposed through `CombatService`

Permissions: `meloncore.combat.bypass` (explicit bypass), `meloncore.pvp.toggle`, `meloncore.combat.admin`.

## `stats`

Player statistics, achievements, and leaderboards:

- Per-UUID stats in `players/<uuid>.yml` (`stats`), including kills, deaths, streaks, mob kills, blocks broken/placed, and playtime
- Configurable achievements in `modules/stats.yml`, unlocked state persisted per player; unlocking fires `MelonAchievementUnlockEvent`
- Asynchronous leaderboard sorting with cached leaderboard data in `data/leaderboards.yml`
- Leaderboard GUI and stats/achievement views

Permissions: `meloncore.stats.view`, `meloncore.stats.others`, `meloncore.leaderboard.view`, `meloncore.achievements.view`.

## `custom-content`

Server-specific custom content:

- Custom items (`data/custom-items.yml`) created/identified through `CustomContentService`
- Custom recipes (`data/recipes.yml`)
- One-craft items (`data/one-craft.yml`) with per-item claim tracking
- Altars (`data/altars.yml`) with region awareness; rituals fire cancellable `MelonRitualStartEvent`
- Golden heads (creation/give via API and commands)

Permissions: `meloncore.custom.admin`, `meloncore.ritual.use`, `meloncore.ritual.<name>`, `meloncore.goldenhead.give`.

## `restrictions`

Policy engine for item and gameplay restrictions:

- Item bans and per-item limits (stack/usage limits) checked through `RestrictionService`
- Enchantment bans and limits
- Potion restrictions
- Item cooldowns
- AFK status (`/afk`, `meloncore.afk.use`) tracked through `RestrictionService`
- Death effects and drop/XP quality-of-life rules

Permissions: `meloncore.restrictions.admin`, `meloncore.restrictions.bypass.*` (explicit bypass nodes, not granted by OP unless allowed), `meloncore.afk.use`.

Bypass behavior follows the strict explicit-node model; see [PERMISSIONS.md](PERMISSIONS.md).

## `moderation`

Staff moderation tooling:

- Punishments (`ban`, `tempban`, `mute`, `tempmute`, `warn`, `kick`) with records in `data/punishments.yml` and `MelonPunishmentEvent` (cancellable on issue)
- Vanish state and visibility handling
- Live and offline inventory inspection (`invsee`), ender chest inspection (`endersee`)
- Command blocker and chat filter
- Whitelist-plus/maintenance mode (`data/whitelist-plus.yml`)
- Staff chat, audit log viewer
- Moderation state exposed through `ModerationService`

Permissions: `meloncore.mod.*`, `meloncore.vanish.*`, `meloncore.invsee.*`, `meloncore.endersee.*`, `meloncore.staff.chat`, `meloncore.audit.view`.

## `defensive`

**Scoped defensive deterrents — not a full anti-cheat.** The module explicitly limits its scope to avoid brittle packet/NMS codecs:

- **Anti-Freecam:** server-side line-of-sight checks for suspicious camera angles; configurable alerts and explicit bypass node `meloncore.defensive.freecam.bypass`.
- **Anti-Xray:** a Paper-native auditor/helper that reviews or supports server Anti-Xray configuration. It does not replace proper Paper Anti-Xray settings.
- **Anti-ESP:** native Paper entity visibility handling plus optional ProtocolLib metadata stripping (health, equipment lore, durability). No raw Netty chunk packets.
- **Basic exploit guards:** defensive checks for common abuse patterns.
- Alt tracking data in `data/anti-alt.yml` when used.

Permissions: `meloncore.defensive.admin`, `meloncore.defensive.alerts`, `meloncore.defensive.<check>.bypass`, `meloncore.defensive.freecam.bypass`.

## Explicitly excluded features

The following are **not modules** and are not available in MelonCore 1.0.0:

- Teams, Alliances, Team Banks
- Land Claims, Territory
- Economy, Currency, Player Shops
- Vault integration

Every module contract requires zero excluded features. If you need these, use a separate plugin designed for them.

## Module lifecycle rules operators can rely on

- Modules load in deterministic order; shutdown happens in reverse order.
- Every scheduled task, dynamic listener, per-player session map, and pending save is cleaned up on disable.
- Every module validates its YAML before a reload applies; failed validation leaves the previous config active.
- Every module uses `PlatformScheduler` (no `Bukkit.getScheduler()` or `BukkitRunnable`), so Folia region/entity rules are respected.
