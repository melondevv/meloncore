# MelonCore — Module Contracts & Team Boundaries

All Phase 4–5 workers **MUST** read and comply with these contracts before editing any file. Violations block PR acceptance during Team 7 independent review.

---

## 1. Universal Module Rules (Applies to Every Module)
1. **Lifecycle Interface:** Every module implements `dev.melondev.meloncore.core.module.MelonModule`:
   - `String id()` (lowercase kebab-case, e.g., `combat`, `teleport`, `kits`)
   - `String displayName()`
   - `void onLoad(ModuleContext ctx)`
   - `void onEnable(ModuleContext ctx)`
   - `void onDisable()` — MUST cancel every tracked `ScheduledHandle`, unregister dynamic listeners, clear temporary player session maps, and flush pending data.
   - `ValidationResult validateConfig(YamlConfiguration candidate)` — validates before reload swaps state.
   - `void onReload(YamlConfiguration validated)` — applies validated config atomically.
2. **Folia Mandatory:** ZERO calls to `Bukkit.getScheduler()` or `new BukkitRunnable()`. Use `ctx.scheduler()` (`PlatformScheduler`) and `Entity#teleportAsync` exclusively.
3. **Storage Mandatory:** YAML ONLY via `ctx.storage()` (`YamlFileStore`) and `ctx.playerData()` (`PlayerDataRepository`). Never call `FileConfiguration#save` synchronously on the server/region thread.
4. **Permissions Mandatory:** Every command and GUI action MUST check permissions via `ctx.permissions()` (`PermissionService`). Bypass permissions use `ctx.permissions().hasExplicitPermission(player, node, allowOpBypass)`.
5. **Audit Logging:** All staff/admin actions (punishments, inventory edits, kit resets, force-saves, config edits, world border changes, vanish toggles) MUST emit an entry to `ctx.auditLog()`.
6. **Memory Leak Prevention:** Every per-player map MUST clean up on `PlayerQuitEvent` and in `onDisable()`.
7. **Zero Excluded Features:** No Teams, Alliances, Team Banks, Land Claims, Territory, Economy, Currency, or Player Shops.
8. **Clean-Room Originality:** Zero copied code, class structures, or config strings from any reference project.

---

## 2. Module Ownership & File Contracts

| Module ID | Team | Package | Config File | Data Files | Primary Permissions |
|---|---|---|---|---|---|
| `core` | Team 1 + Team 5 | `dev.melondev.meloncore.core.*` | `config.yml`, `messages.yml` | `players/<uuid>.yml`, `backups/`, `logs/` | `meloncore.use`, `meloncore.admin.*`, `meloncore.reload`, `meloncore.setup` |
| `gui` | Team 3 | `dev.melondev.meloncore.core.gui.*`, `plugin.menu.*` | `modules/gui.yml` | — | `meloncore.menu.player`, `meloncore.staff.gui`, `meloncore.admin.gui`, `meloncore.admin.settings` |
| `smp-world` | Team 2 | `dev.melondev.meloncore.modules.smpworld` | `modules/smp-world.yml` | `data/world-state.yml` | `meloncore.world.*`, `meloncore.smp.start`, `meloncore.smp.grace` |
| `teleport` | Team 2 | `dev.melondev.meloncore.modules.teleport` | `modules/teleport.yml` | `players/<uuid>.yml` (`homes`), `data/warps.yml`, `data/spawn.yml` | `meloncore.home.*`, `meloncore.tpa.*`, `meloncore.rtp`, `meloncore.warp.*`, `meloncore.spawn`, `meloncore.back` |
| `kits` | Team 2 | `dev.melondev.meloncore.modules.kits` | `modules/kits.yml` | `data/kits.yml`, `players/<uuid>.yml` (`kit-cooldowns`) | `meloncore.kit.use`, `meloncore.kit.<name>`, `meloncore.kit.admin` |
| `combat` | Team 2 | `dev.melondev.meloncore.modules.combat` | `modules/combat.yml` | `data/combat-bans.yml` | `meloncore.combat.bypass`, `meloncore.pvp.toggle`, `meloncore.combat.admin` |
| `stats` | Team 2 | `dev.melondev.meloncore.modules.stats` | `modules/stats.yml` | `players/<uuid>.yml` (`stats`, `achievements`), `data/leaderboards.yml` | `meloncore.stats.view`, `meloncore.stats.others`, `meloncore.leaderboard.view`, `meloncore.achievements.view` |
| `custom-content` | Team 2 | `dev.melondev.meloncore.modules.customcontent` | `modules/custom-content.yml` | `data/custom-items.yml`, `data/recipes.yml`, `data/altars.yml`, `data/one-craft.yml` | `meloncore.custom.admin`, `meloncore.ritual.use`, `meloncore.ritual.<name>`, `meloncore.goldenhead.give` |
| `restrictions` | Team 2 | `dev.melondev.meloncore.modules.restrictions` | `modules/restrictions.yml` | — | `meloncore.restrictions.admin`, `meloncore.restrictions.bypass.*`, `meloncore.afk.use` |
| `moderation` | Team 4 | `dev.melondev.meloncore.modules.moderation` | `modules/moderation.yml` | `data/punishments.yml`, `data/whitelist-plus.yml` | `meloncore.mod.*`, `meloncore.vanish.*`, `meloncore.invsee.*`, `meloncore.endersee.*`, `meloncore.staff.chat`, `meloncore.audit.view` |
| `defensive` | Team 4 | `dev.melondev.meloncore.modules.defensive` | `modules/defensive.yml` | `data/anti-alt.yml` | `meloncore.defensive.admin`, `meloncore.defensive.alerts`, `meloncore.defensive.<check>.bypass` |
| `integrations` | Team 6 | `dev.melondev.meloncore.integrations.*` | `modules/integrations.yml` | — | — |

---

## 3. Required Testing & Definition of Done per Module
Every module PR MUST include JUnit 5 tests covering:
- Config validation (valid config, malformed values, bounds clamping, rollback safety).
- Core domain logic (state transitions, cooldowns, expiry, permissions, explicit non-OP bypass).
- Abuse / security edge cases (invalid args, unauthorized actions, concurrent access, quit cleanup).
- Zero compiler warnings/errors on Java 21 (`--release 21`) and full pass on `mvn test`.
