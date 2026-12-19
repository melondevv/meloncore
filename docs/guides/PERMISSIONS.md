# Permissions Reference

MelonCore uses a granular permission namespace:

```text
meloncore.<module>.<action>
```

Every command and GUI action is checked through `PermissionService`. Bypass permissions follow a strict explicit-node model (see below).

## Default behavior

- `meloncore.use` and `meloncore.menu.player` default to `true` (all players).
- Administrative/staff permission nodes default to `op` as declared in `plugin.yml`.
- Bypass permission nodes default to `false` and require explicit attachment.

## Strict bypass rule (important)

Bypass nodes such as `meloncore.cooldown.bypass`, `meloncore.combat.bypass`, `meloncore.defensive.freecam.bypass`, and `meloncore.restrictions.bypass.*` are checked through `PermissionService.hasExplicitBypass(player, node, allowOpBypass)`:

1. If `allow-op-bypass` is `true` in the relevant module config, holding the node via normal evaluation (including OP) works.
2. If `allow-op-bypass` is `false` (default), **OP status and blanket `*` wildcard do not satisfy bypass checks**. The specific node must be explicitly attached and true for the player.
3. Console is always treated as bypassing.

This prevents operators or `*` holders from accidentally disabling server gameplay rules. Grant bypass nodes only to players who should genuinely bypass them, and check your permissions plugin so the node is directly attached rather than inherited via `*`.

## Core permissions (`plugin.yml`)

| Node | Default | Description |
|---|---|---|
| `meloncore.use` | `true` (all) | Basic access to `/melon` and player help |
| `meloncore.menu.player` | `true` (all) | Open the MelonCore player dashboard |
| `meloncore.staff.gui` | `op` | Open the staff moderation menu |
| `meloncore.admin.gui` | `op` | Open the admin dashboard |
| `meloncore.admin.settings` | `op` | Edit live YAML module settings in-game |
| `meloncore.reload` | `op` | Validate and hot-reload YAML configurations |
| `meloncore.setup` | `op` | Run the interactive setup wizard |
| `meloncore.backup` | `op` | Create and list backups |
| `meloncore.audit.view` | `op` | View staff audit log entries |
| `meloncore.cooldown.bypass` | `false` (explicit) | Bypass command cooldowns; not granted automatically to OP |

## Module permissions

### `smp-world`

| Node | Purpose |
|---|---|
| `meloncore.world.*` | SMP world-rule administration (border, dimensions, spawn, sleep, villagers, explosions, etc.) |
| `meloncore.smp.start` | Start the SMP start/grace sequence |
| `meloncore.smp.grace` | Manage or trigger the grace period |

### `teleport`

| Node | Purpose |
|---|---|
| `meloncore.home.*` | Home commands such as set/delete/list/teleport and admin home management |
| `meloncore.tpa.*` | TPA send/accept/deny and admin controls |
| `meloncore.rtp` | Use safe random teleport |
| `meloncore.warp.*` | Use and manage warps |
| `meloncore.spawn` | Teleport to spawn |
| `meloncore.back` | Return to last location |

Per-home, per-warp, and per-world nodes follow the module's `meloncore.<module>.<action>` pattern; see module config defaults.

### `kits`

| Node | Purpose |
|---|---|
| `meloncore.kit.use` | Access kits generally |
| `meloncore.kit.<name>` | Access a specific kit by name |
| `meloncore.kit.admin` | Create/edit/delete kits and reset cooldowns |

### `combat`

| Node | Purpose |
|---|---|
| `meloncore.combat.bypass` | Explicitly bypass combat restrictions (not granted by OP unless allowed) |
| `meloncore.pvp.toggle` | Toggle PvP state where enabled by the module |
| `meloncore.combat.admin` | Combat module administration |

### `stats`

| Node | Purpose |
|---|---|
| `meloncore.stats.view` | View your own stats |
| `meloncore.stats.others` | View another player's stats |
| `meloncore.leaderboard.view` | View leaderboards |
| `meloncore.achievements.view` | View achievements |

### `custom-content`

| Node | Purpose |
|---|---|
| `meloncore.custom.admin` | Manage custom items, recipes, altars, one-craft items |
| `meloncore.ritual.use` | Start rituals |
| `meloncore.ritual.<name>` | Start a specific named ritual |
| `meloncore.goldenhead.give` | Give golden heads |

### `restrictions`

| Node | Purpose |
|---|---|
| `meloncore.restrictions.admin` | Manage item/enchantment/potion bans, limits, cooldowns, and AFK settings |
| `meloncore.restrictions.bypass.*` | Explicit bypass nodes for restriction checks (not granted by OP unless configured) |
| `meloncore.afk.use` | Use AFK command/status |

### `moderation`

| Node | Purpose |
|---|---|
| `meloncore.mod.*` | Moderation actions (punishments and related admin actions) |
| `meloncore.vanish.*` | Vanish and related visibility controls |
| `meloncore.invsee.*` | Inventory inspection (live/offline) |
| `meloncore.endersee.*` | Ender chest inspection (live/offline) |
| `meloncore.staff.chat` | Staff chat |
| `meloncore.audit.view` | View audit log entries |

### `defensive`

| Node | Purpose |
|---|---|
| `meloncore.defensive.admin` | Defensive module administration/status |
| `meloncore.defensive.alerts` | Receive defensive alerts |
| `meloncore.defensive.freecam.bypass` | Explicitly exempt from Anti-Freecam checks |
| `meloncore.defensive.<check>.bypass` | Explicit exemption for a specific defensive check |

## Per-world permissions

`PermissionService.hasInWorld(player, baseNode, world)` checks a world-specific override node before the base node when the player has the world-specific node set:

```text
<baseNode>.world.<lowercased world name>
```

For example, a world-scoped node follows the pattern `meloncore.<module>.<action>.world.<world>`. World names are lowercased in the check.

## LuckPerms and optional metadata

- LuckPerms is an optional integration used for group/prefix/suffix metadata and node inspection. Without LuckPerms, native Bukkit/Paper permission checks work normally.
- Prefix and primary-group lookups degrade to empty when LuckPerms is absent or errors.
- Never grant bypass nodes through a wildcard-only group if you rely on strict explicit checks.

## Recommended role presets

| Role | Suggested nodes |
|---|---|
| Default player | `meloncore.use`, `meloncore.menu.player`, `meloncore.teleport` player nodes, kit/stat view nodes as desired |
| Helper/Moderator | Moderation nodes (`meloncore.mod.*`), `meloncore.staff.gui`, `meloncore.audit.view`, `meloncore.vanish.*`, `meloncore.invsee.*`, `meloncore.endersee.*`, `meloncore.staff.chat` |
| Admin | `meloncore.admin.gui`, `meloncore.admin.settings`, `meloncore.reload`, `meloncore.setup`, `meloncore.backup`, module admin nodes, `meloncore.defensive.admin`, `meloncore.defensive.alerts` |
| Trusted bypass | Only specific explicit bypass nodes required, granted directly |

Audit log access and admin settings editing are sensitive permissions; restrict them to trusted staff.
