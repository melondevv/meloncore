# Commands Reference

MelonCore's primary command is `/melon` with the alias `/mc`. Module commands are registered dynamically when their module is enabled; if a module is disabled or absent, its commands are not registered.

## Core command: `/melon` (alias `/mc`)

Permission to use the root command: `meloncore.use` (default: true, all players).

| Command | Permission | Who | Description |
|---|---|---|---|
| `/melon` or `/mc` | `meloncore.menu.player` (player only) | Players | Opens the Player Dashboard. If no player handler applies, shows help. |
| `/melon help` (or `/melon ?`) | `meloncore.use` | Players & console | Lists subcommands you have permission to use. |
| `/melon reload` | `meloncore.reload` | Op/console | Validates and hot-reloads all global and module YAML configs. On any validation error the reload is aborted, previous config stays active, and exact file/key/reason errors are shown. |
| `/melon setup` | `meloncore.setup` | Player only | Opens the interactive first-install setup wizard (combat preset, defensive toggle, update checks, opt-in metrics, complete setup). |
| `/melon modules` | `meloncore.use` | Players & console | Lists registered modules with their live state (`REGISTERED`, `LOADED`, `ENABLED`, `DISABLED`, `FAILED`) and description. |
| `/melon backup [create\|list]` | `meloncore.backup` | Players & console | `create` (default with no args) flushes player data, saves pending files, and creates a timestamped zip backup. `list` lists existing backups. |
| `/melon version` (aliases: `ver`, `info`) | `meloncore.use` | Players & console | Displays plugin version, public API version (`1.0.0`), and detected platform (`Folia` or `Paper/Purpur`). |
| `/melon admin` | `meloncore.admin.gui` | Op | Opens the Admin Dashboard. |
| `/melon staff` | `meloncore.staff.gui` | Op | Opens the Staff Moderation Menu. |

### Tab completion

- Root subcommands are filtered by the sender's permissions.
- `backup` suggests `create` and `list`.
- Module subcommands/commands provide their own permission-filtered suggestions.

### Command cooldowns

Commands may define a cooldown. When a player is on cooldown, they receive the `command.cooldown` message with remaining seconds. Cooldowns are cleared on player quit. `meloncore.cooldown.bypass` bypasses cooldowns only when the node is **explicitly attached** to the player (not merely via OP or `*`); see [PERMISSIONS.md](PERMISSIONS.md).

### Error handling

- Console running a player-only command receives `command.player-only`.
- Missing permission receives `command.no-permission` with the required node.
- Invalid arguments are caught and reported with `command.invalid-args` and the command usage.

---

## Module commands

Each gameplay/staff module registers its command group when `modules/<module-id>.yml` has `enabled: true` at startup/reload. The exact subcommands and aliases are owned by each module; grant permissions from the module tables in [PERMISSIONS.md](PERMISSIONS.md). Use `/melon help` or tab completion on a live server to see the exact registered command set.

### `smp-world` (SMP rules)

Scopes: SMP start/grace period, world border, dimension allow-list, spawn behavior, sleep, villagers, explosions.

Permission families: `meloncore.world.*`, `meloncore.smp.start`, `meloncore.smp.grace`.

### `teleport`

Scopes: homes, TPA requests, safe random teleport, warps, spawn, and last-location return.

| Permission family | Typical command surface (module-registered) |
|---|---|
| `meloncore.home.*` | `/home`, `/sethome`, `/delhome`, `/homes` |
| `meloncore.tpa.*` | `/tpa`, `/tpahere`, `/tpaccept`, `/tpdeny` |
| `meloncore.rtp` | `/rtp` |
| `meloncore.warp.*` | `/warp`, `/warps`, `/setwarp`, `/delwarp` |
| `meloncore.spawn` | `/spawn` |
| `meloncore.back` | `/back` |

All teleports use Paper/Folia asynchronous teleport APIs and emit `MelonTeleportEvent` (cancellable; destination may be changed).

### `kits`

Scopes: kit definitions, cooldowns, safe item claiming, preview, and editing GUIs.

Permissions: `meloncore.kit.use`, `meloncore.kit.<name>`, `meloncore.kit.admin`.

Typical command surface: `/kit`, `/kits`, plus admin kit management commands (guarded by `meloncore.kit.admin`).

### `combat`

Scopes: combat tagging, logout punishment, combat restrictions, PvP toggle, shield/damage tweaks, newbie/naked protection.

Permissions: `meloncore.combat.bypass`, `meloncore.pvp.toggle`, `meloncore.combat.admin`.

Typical command surface: combat/admin commands registered by the module; PvP toggle requires `meloncore.pvp.toggle`.

### `stats`

Scopes: player stats, configurable achievements, async leaderboards.

Permissions: `meloncore.stats.view`, `meloncore.stats.others`, `meloncore.leaderboard.view`, `meloncore.achievements.view`.

Typical command surface: `/stats [player]`, `/leaderboard <metric>`, `/achievements`.

### `custom-content`

Scopes: custom items, custom recipes, one-craft items, altars, rituals, golden heads.

Permissions: `meloncore.custom.admin`, `meloncore.ritual.use`, `meloncore.ritual.<name>`, `meloncore.goldenhead.give`.

Typical command surface: admin commands for custom items/recipes/altars and ritual/player access commands.

### `restrictions`

Scopes: item policy engine, item/enchantment/potion bans and limits, item cooldowns, AFK, death effects, drop/XP QoL.

Permissions: `meloncore.restrictions.admin`, `meloncore.restrictions.bypass.*`, `meloncore.afk.use`.

Typical command surface: `/afk` (`meloncore.afk.use`) and admin restriction management (`meloncore.restrictions.admin`).

### `moderation`

Scopes: punishments (ban/tempban/mute/tempmute/warn/kick), vanish, live/offline invsee/endersee, command blocker, chat filter, whitelist-plus/maintenance, staff chat, audit log viewer.

Permissions: `meloncore.mod.*`, `meloncore.vanish.*`, `meloncore.invsee.*`, `meloncore.endersee.*`, `meloncore.staff.chat`, `meloncore.audit.view`.

Typical command surface: standard moderation commands (`/ban`, `/tempban`, `/mute`, `/tempmute`, `/warn`, `/kick`), `/vanish`, `/invsee`, `/endersee`, `/staffchat`, `/maintenance`, `/whitelistplus`, and audit viewer access via `/melon staff` (`meloncore.audit.view`).

### `defensive`

Scopes: scoped server-side line-of-sight Anti-Freecam, Paper-native Anti-Xray auditor/helper, native visibility plus optional ProtocolLib metadata-stripping Anti-ESP, basic exploit guards.

Permissions: `meloncore.defensive.admin`, `meloncore.defensive.alerts`, `meloncore.defensive.<check>.bypass` (including `meloncore.defensive.freecam.bypass`).

Typical command surface: defensive admin/status commands registered by the module.

---

## Console vs player

- Most administrative commands (`reload`, `backup`, `modules`, `version`) work from console and in-game if the sender has permission. Console is always permitted for `PermissionService.has` checks.
- `/melon setup` and player menus are player-only.
- GUI actions only apply to players and revalidate permissions on every click.

## Common permission errors

| Message | Cause | Fix |
|---|---|---|
| `You lack permission (<node>).` | Sender does not hold the required node | Grant the exact node via permissions plugin |
| `This command can only be executed by a player.` | Player-only command run from console | Run in-game |
| `Reload aborted due to validation errors...` | Invalid YAML or failed module validation | Fix reported file/key, then `/melon reload` |
| `Please wait <n>s before using this command again.` | Command cooldown active | Wait, or grant the bypass node explicitly if intended |
