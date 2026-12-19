# MelonCore — Architecture & Technical Design

**Product:** MelonCore (`MelonDev.shop`)  
**Repository:** `https://github.com/melondevv/meloncore`  
**Main Command:** `/melon` (alias `/mc`)  
**Chief Architect:** Gemini Neon  
**Status:** Approved Phase 3 Design Baseline

---

## 1. Architecture Decision Records (ADRs)

### ADR-001: Multi-Module Maven Project Packaged as One Standalone Shaded JAR
- **Options Considered:**
  1. *Single-module flat monolith:* Fast to bootstrap, but leaks internal classes into public API consumers and allows gameplay modules to bypass service contracts.
  2. *Multi-JAR modular distribution:* Clean separation, but violates the owner requirement for one drop-in standalone JAR and hurts server-owner UX.
  3. *Multi-module Maven reactor assembled into one standalone shaded JAR (**Chosen**):* Enforces strict compile-time boundaries (`meloncore-api` cannot depend on `meloncore-core` or `meloncore-modules`), keeps public API artifacts clean for external developers, and produces a single self-contained `MelonCore-<version>.jar` via `maven-shade-plugin`.
- **Module Layout:**
  - `meloncore-api` — Pure public Developer API (`dev.melondev.meloncore.api.*`), events, service interfaces, version policy. Zero implementation classes.
  - `meloncore-core` — Core lifecycle, `ModuleManager`, `ServiceRegistry`, Folia-native `PlatformScheduler`, atomic YAML `StorageEngine` & `PlayerDataService`, staged `ConfigManager` (validation + rollback), `MessageService` (MiniMessage), `PermissionService`, `CommandFramework`, `GuiEngine`, `AuditLogService`, `BackupService`, `MigrationService`, `SetupWizardService`.
  - `meloncore-integrations` — Strictly isolated optional bridges (`LuckPerms`, `PlaceholderAPI`, `MiniPlaceholders`, `WorldGuard`, `WorldEdit`, `DiscordSRV`, `ProtocolLib`). Vault is excluded per owner approval (no economy in scope).
  - `meloncore-modules` — The 9 approved functional modules (`smp-world`, `teleport`, `kits`, `combat`, `stats`, `custom-content`, `restrictions`, `moderation`, `defensive`), depending only on `meloncore-api` and `meloncore-core`.
  - `meloncore-plugin` — Bootstrap entry point (`MelonCorePlugin`), `plugin.yml` (`api-version: '1.21'`, `folia-supported: true`), default resource files, and `maven-shade-plugin` assembly producing one standalone JAR.
- **Bytecode Target:** Compiled with `<release>21</release>` against `io.papermc.paper:paper-api:1.21.1-R0.1-SNAPSHOT` (with guarded runtime capability detection for 1.21.4+ / 1.21.11+ / 26.x APIs) so a single JAR runs on Java 21 through Java 25 across Paper, Purpur, and Folia.

### ADR-002: YAML-Only Atomic Persistence & Per-UUID Player Data
- **Layout:**
  ```text
  plugins/MelonCore/
  ├── config.yml              # Global settings, schema version, update/metrics flags (metrics OFF by default)
  ├── messages.yml            # Fully customizable English MiniMessage strings & MelonDev theme tokens
  ├── modules/                # One YAML file per module (e.g., combat.yml, kits.yml, teleport.yml, ...)
  ├── players/                # One YAML file per player, keyed strictly by UUID (<uuid>.yml)
  ├── data/                   # Global non-player YAML state (warps.yml, kits-data.yml, altars.yml, punishments.yml, leaderboards-cache.yml)
  ├── backups/                # Automatic timestamped pre-migration & scheduled backups
  └── logs/                   # Structured staff audit logs (audit-YYYY-MM-DD.log) & migration logs
  ```
- **Durability & Concurrency:**
  - Every write serializes immutable snapshot data on the calling thread (zero Bukkit API calls on async threads), then enqueues onto a **serialized per-file / per-player async single-writer executor** so older writes can never overwrite newer state.
  - Every file write uses **temp file + `FileChannel.force(true)` + atomic rename (`ATOMIC_MOVE` with `REPLACE_EXISTING` fallback)** and maintains a rolling `.bak` copy.
  - Malformed YAML is quarantined to `<file>.broken-<timestamp>` (never silently deleted), auto-restored from `.bak` when valid, and logged clearly.
  - **Hot Reload with Validation & Rollback:** Two-phase reload stages and validates every YAML file into typed immutable config records first. If any critical validation fails, the previously active config snapshot stays untouched and the exact file/key/reason is reported to the admin/console.

### ADR-003: Folia-First Scheduling & Region Ownership
- Direct use of `Bukkit.getScheduler()` and `BukkitRunnable` is **prohibited** across the entire codebase.
- All scheduling goes through `PlatformScheduler`:
  - `runGlobal(Runnable)` / `runGlobalTimer(...)` — Global region scheduler (Folia) / main thread (Paper). Used strictly for global state (e.g., world border, time/weather, global broadcasts).
  - `runRegion(Location, Runnable)` / `runRegion(World, int chunkX, int chunkZ, Runnable)` — Region scheduler for block/chunk/world mutations.
  - `runEntity(Entity, Runnable, Runnable retired)` — Entity scheduler for every player/entity mutation, inventory/GUI open, potion effect, heal/feed, combat tag update.
  - `runAsync(Runnable)` / `runAsyncTimer(...)` — Async scheduler for YAML disk IO, leaderboard sorting, safe-RTP coordinate pre-checks, HTTP update checks.
  - `teleportAsync(Entity, Location)` — Always uses Paper/Folia `Entity#teleportAsync`.
- No global loop may iterate `Bukkit.getOnlinePlayers()` and mutate entity/world state directly on the global thread; per-player ticks dispatch via each player's `EntityScheduler`.

### ADR-004: Dark-Charcoal & Melon-Green GUI Architecture
- **Palette (MiniMessage Tokens):**
  - Background / Dark Charcoal: `<#1B1F24>` / `<#252B33>` (black/gray stained glass borders)
  - Primary Accent (Melon Green): `<#5CE65C>` / `<#34D399>`
  - Secondary Accent (Melon Rind / Coral): `<#2E7D32>` / `<#FB7185>` (destructive warnings)
  - Neutral Text: `<#E5E7EB>` (primary), `<#9CA3AF>` (muted lore)
- **Security Invariants:**
  - Every menu uses a strict `InventoryHolder` (`MelonMenuHolder`) carrying a unique `sessionId` and owner `UUID` — **never** title-string matching.
  - A single central `GuiEngine` listener blocks all top-inventory clicks, drags, shift-clicks, number-key swaps, offhand swaps, double-click collects, and drop actions by default (except controlled `StorageMenu` slots with explicit bounds).
  - Every button click re-validates live permissions (`PermissionService`) and target/session validity server-side before executing.
  - Destructive actions (deleting kits/warps/homes/altars, banning players, resetting data, restoring backups) require a standardized `ConfirmMenu`.
  - Player Dashboard (`/melon` / `/mc`) is strictly separated from Staff Moderation Menu (`meloncore.staff.gui`) and Admin Dashboard (`meloncore.admin.gui`).
  - In-game Settings Editor validates changes against the module's schema and triggers an immediate atomic YAML save.

### ADR-005: Strict-by-Default Permissions & Non-OP Bypass Model
- Permission namespace: `meloncore.<module>.<action>` (plus per-world/per-item/per-kit/per-warp/per-ritual nodes).
- **Explicit Bypass Rule:** Restriction bypass nodes (e.g. `meloncore.restrictions.bypass.*`, `meloncore.defensive.freecam.bypass`, `meloncore.combat.bypass`) default to **`false`** and are verified via explicit permission attachment / LuckPerms check so being OP or holding `*` does **not** accidentally disable server gameplay rules unless `allow-op-bypass` is explicitly enabled in config.
- Every administrative and moderation action is recorded to `AuditLogService`.

### ADR-006: Public Developer API & Versioning Policy
- `meloncore-api` follows Semantic Versioning (`MAJOR.MINOR.PATCH`).
- Interfaces under `dev.melondev.meloncore.api.*` are public and binary-compatible within a `MAJOR` version.
- Implementation packages (`dev.melondev.meloncore.core.*`, `dev.melondev.meloncore.modules.*`, `dev.melondev.meloncore.integrations.*`) are internal and never exposed in API signatures.
- External plugins obtain services via `MelonCoreAPI.get()` or Bukkit `ServicesManager`, and listen to documented cancellable events (`MelonCombatTagEvent`, `MelonTeleportEvent`, `MelonKitClaimEvent`, `MelonRitualStartEvent`, `MelonAchievementUnlockEvent`, `MelonConfigReloadEvent`).

---

## 2. Module Dependency Graph

```mermaid
flowchart TD
    EXT["External Plugins"] --> API["meloncore-api"]
    PLUGIN["meloncore-plugin (Standalone Shaded JAR)"] --> CORE["meloncore-core"]
    PLUGIN --> MODS["meloncore-modules"]
    PLUGIN --> INTS["meloncore-integrations"]
    MODS --> CORE
    MODS --> API
    INTS --> CORE
    INTS --> API
    CORE --> API
```

---

## 3. Package Structure

```text
dev.melondev.meloncore
├── api                         # [meloncore-api] Public Developer API ONLY
│   ├── MelonCoreAPI.java
│   ├── event/                  # Public custom events
│   ├── model/                  # Immutable DTOs (PlayerStatsSnapshot, HomeRecord, KitSummary, ...)
│   ├── module/                 # MelonModuleInfo, ModuleState
│   └── service/                # Public service interfaces (CombatService, KitService, TeleportService, StatsService, ...)
├── core                        # [meloncore-core] Foundation services
│   ├── audit/                  # AuditLogService
│   ├── command/                # CommandRegistry, MelonCommand, SubCommand, ArgumentParsers, CooldownTracker
│   ├── config/                 # ConfigManager, ModuleConfig, ValidationResult, StagedReload
│   ├── gui/                    # GuiEngine, MelonMenu, PagedMenu, ConfirmMenu, StorageMenu, ChatInputSession, SettingsEditorMenu
│   ├── message/                # MessageService, ThemeTokens
│   ├── module/                 # MelonModule, ModuleManager, ServiceRegistry
│   ├── permission/             # PermissionService, PermissionPreset
│   ├── scheduler/              # PlatformScheduler, ScheduledHandle
│   ├── storage/                # YamlFileStore, AtomicFileWriter, BackupManager, MigrationRegistry, PlayerDataRepository
│   └── wizard/                 # SetupWizardService, UpdateChecker, MetricsBridge
├── integrations                # [meloncore-integrations] Isolated optional bridges
│   ├── IntegrationManager.java
│   ├── luckperms/
│   ├── papi/
│   ├── miniplaceholders/
│   ├── worldguard/
│   ├── worldedit/
│   ├── discordsrv/
│   └── protocollib/
├── modules                     # [meloncore-modules] Approved gameplay & admin modules
│   ├── smpworld/               # SMP rules, start/grace, border, dimensions, spawn, sleep, villagers, explosions
│   ├── teleport/               # Homes, TPA, RTP, Warps, Spawn, Back
│   ├── kits/                   # Kits, cooldowns, claim/edit GUIs
│   ├── combat/                 # Combat tagging, logout punishment, restrictions, PvP toggle, damage/shield tweaks
│   ├── stats/                  # Player stats, achievements, async leaderboards
│   ├── customcontent/          # Custom items, custom recipes, one-craft items, altars, rituals, golden heads
│   ├── restrictions/           # ItemPolicy engine, item/enchant/potion bans & limits, cooldowns, AFK, death effects, drop QoL
│   ├── moderation/             # Punishments, vanish, live/offline invsee/endersee, command blocker, chat filter, whitelist+/maintenance
│   └── defensive/              # Scoped Anti-Freecam LOS, Paper Anti-Xray auditor, Anti-ESP visibility/ProtocolLib bridge, basic exploit guards
└── plugin                      # [meloncore-plugin] Bootstrap & dashboard wiring
    ├── MelonCorePlugin.java
    └── menu/                   # Central Player Dashboard, Staff Menu, Admin Dashboard
```

---

## 4. Error-Handling Strategy
1. **Fail-Closed on Security & Config Validation:** Permission checks, GUI click guards, and critical config validations fail closed.
2. **Fail-Safe on Optional Integrations:** Every integration bridge catches `Throwable` / `NoClassDefFoundError` at initialization boundaries and degrades cleanly with one structured warning log.
3. **Zero Silent Data Loss:** Disk IO errors never overwrite valid files; corrupted YAML is quarantined and logged; failed reloads roll back to the last known-good snapshot.
4. **Structured Logging:** Every error logs `[MelonCore/<module>]` with actionable operator guidance and zero secret/credential leakage.
