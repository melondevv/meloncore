# MelonCore 1.0.0 — Final Release Candidate Audit & Benchmark Report (Phase 7 & 8)

**Date:** 2026-12-18  
**Chief Orchestrator:** Gemini Neon  
**Independent Review Team:** Team 7 (`QA-01` Security, `QA-02` Folia/Concurrency/Perf, `QA-03` API/Compat/Docs)  
**Artifact:** `meloncore-plugin/target/MelonCore-1.0.0.jar` (Java 21 bytecode, `major version: 65`, standalone shaded JAR)

---

## 1. Automated Test Suite Summary (JDK 21 & JDK 25)

| Module | Test Suite | JDK 21 (Temurin 21.0.13.1) | JDK 25 (Temurin 25.0.5.1) |
|---|---|---:|---:|
| `meloncore-core` | Storage, Config Rollback, Permissions, GUI Security, Audit, Lifecycle | **13 / 13 PASS** | **13 / 13 PASS** |
| `meloncore-integrations` | Absent-safe Isolation & Placeholder Resolution (7 Bridges, Zero Vault) | **6 / 6 PASS** | **6 / 6 PASS** |
| `meloncore-modules` | All 9 Modules + Phase 7 Regressions + Measured Benchmarks | **108 / 108 PASS** | **108 / 108 PASS** |
| `meloncore-plugin` | Player/Staff/Admin Dashboard Separation & Config Fallback | **6 / 6 PASS** | **6 / 6 PASS** |
| **Total** | **Full Reactor Suite** | **133 / 133 PASS (0 fail)** | **133 / 133 PASS (0 fail)** |

---

## 2. Live Server Verification Matrix (Phase 8 Release Candidate)

Every server below was booted cleanly from a fresh directory with only `MelonCore-1.0.0.jar` installed, executing real console commands (`melon version`, `melon modules`, `melon reload`, `melon backup create`, `melon backup list`, `melon defensive status`, `melon defensive xray-status`, `melon smp start 5`, `melon smp stopgrace`, `pvp toggle`, `stop`):

| Platform & Version | Java Runtime | Booted | Modules Enabled | Configs Generated | Live Reload | Backup Created | MelonCore Errors | Clean Shutdown |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| **Paper 1.21.1** | Temurin JDK 21 | PASS | **9 / 9** | 11 module YAMLs + global + messages | PASS | PASS | **0** | PASS |
| **Paper 1.21.11** | Temurin JDK 21 | PASS | **9 / 9** | 11 module YAMLs + global + messages | PASS | PASS | **0** | PASS |
| **Purpur 1.21.11** | Temurin JDK 21 | PASS | **9 / 9** | 11 module YAMLs + global + messages | PASS | PASS | **0** | PASS |
| **Folia 1.21.11** | Temurin JDK 21 | PASS | **9 / 9** | 11 module YAMLs + global + messages | PASS | PASS | **0** | PASS |
| **Paper 26.4.1** | Temurin JDK 25 | PASS | **9 / 9** | 11 module YAMLs + global + messages | PASS | PASS | **0** | PASS |
| **Folia 26.3** | Temurin JDK 25 | PASS | **9 / 9** | 11 module YAMLs + global + messages | PASS | PASS | **0** | PASS |

---

## 3. Measured Performance Benchmarks (Real Hardware Runs)

**Environment:** macOS 26.6 (`arm64` Apple Silicon), Temurin JDK 21.0.13.1 & Temurin JDK 25.0.5.1  
**Harness:** `MelonCoreBenchmarkAndRegressionTest.benchmarkMajorModulesMeasuredLatencyAndThroughput`

| Benchmark Workload | Iterations | JDK 21 Measured | JDK 25 Measured | Budget | Status |
|---|---:|---:|---:|---:|---|
| Explicit non-OP permission bypass check (`PermissionService`) | 50,000 | **2.60 µs/op** | **2.75 µs/op** | < 50 µs | PASS |
| Combat namespace-stripped command filter (`CombatRestrictions`) | 50,000 | **0.40 µs/op** | **0.82 µs/op** | < 50 µs | PASS |
| Defensive BreachSwap + SeedCommandFilter combined | 50,000 | **0.51 µs/op** | **0.69 µs/op** | < 50 µs | PASS |
| Anti-Alt salted HMAC-SHA256 IP hashing (`AntiAltService`) | 5,000 | **11.31 µs/op** | **6.19 µs/op** | < 50 µs | PASS |
| Atomic YAML async player writes (temp + `fsync` + `.bak` + atomic rename) | 200 files | **778.96 ms (257 files/s)** | **735.36 ms (272 files/s)** | Async off-tick | PASS |

---

## 4. Independent Phase 7 Audit Findings & Remediations

| Audit ID | Finding | Severity | Status & Verification |
|---|---|---|---|
| `QA-02 BLK-01` | `updateModuleSetting` async write raced immediate `stagedReload` | BLOCKER | **FIXED** (`ConfigManager` awaits path write fence before `stagedReload` & on setting update) + Regression test passing |
| `QA-02 BLK-02` | `PlayerDataRepository.saveAndEvict` race with immediate reload + quit handler ordering | BLOCKER | **FIXED** (linearizable enqueue-then-evict + `awaitPath` on load + `EventPriority.MONITOR` quit listener + thread-safe `read()`) + Regression test passing |
| `QA-03 B-01` | `RestrictionsConfig` called `Sound.valueOf` (binary incompatible on 1.21.11+ interface `Sound`) | BLOCKER | **FIXED** (`Registry.SOUNDS` + reflective static field fallback; `javap` verified **0 `Sound.valueOf` references**) + Regression test passing |
| `QA-01 H-01` | `StorageMenu` kit editor allowed extracting pre-populated template clones | HIGH | **FIXED** (template-safe mode in `StorageMenu` + `GuiEngine` click/shift/drag guards) + Regression test passing |
| `QA-01 H-02` | `InspectMenu` full-snapshot overwrite risk on concurrent target inventory edits | HIGH | **FIXED** (delta-slot application on target entity thread + auto-close on disconnect) |
| `QA-01 H-03` | Maintenance/Whitelist+ join checks used wildcard-allowing `has()` and let maintenance bypass skip Whitelist+ | HIGH | **FIXED** (strict `hasExplicitBypass(..., false)` independently for both + `meloncore.mod.whitelist.bypass` declared `default: false`) |
| `QA-01 M-01/M-02` | `GuiEngine.onDrag` missing session/permission checks; `AuditLogMenu` unescaped MiniMessage tags | MEDIUM | **FIXED** (`GuiEngine.onDrag` enforces full session/viewer/permission parity; `AuditLogMenu` escapes all fields with `MiniMessage.escapeTags`) |
| `QA-02 H1/H4/H6-H12/H15` | `PlatformScheduler` one-shot handle leak; `PlayerDataRepository` recursive CHM eviction; global-thread stats flush; cross-region Folia mutations in Kits/Moderation/CustomContent/Defensive/DropListener | HIGH | **FIXED** (one-shot auto-pruning, LRU eviction outside `computeIfAbsent`, async stats flush, `runEntity`/`runRegion` dispatch, `Bukkit.isOwnedByCurrentRegion` checks) |
| `QA-03 H-01..H-04` | `plugin.yml` permission drift; inert `storage.player-cache-limit`; overclaimed ProtocolLib/integration docs | HIGH | **FIXED** (all nodes declared in `plugin.yml`, `player-cache-limit` wired on load & reload, docs aligned 100% with verified code) |

---

## 5. Known Limitations (Honest Disclosure)
1. **Multi-player live client sessions:** Headless server boot tests verified startup, Folia scheduling, all 9 modules, config reload, backups, and console commands across 6 real servers, but live multi-client interactive PvP/GUI gameplay sessions were not executed in this headless environment.
2. **Optional third-party plugins:** All 7 optional bridges (`LuckPerms`, `PlaceholderAPI`, `MiniPlaceholders`, `WorldGuard`, `WorldEdit`, `DiscordSRV`, `ProtocolLib`) are verified compile-clean and absent-safe at runtime; live boot tests with those 7 external plugins installed simultaneously were not run in this environment.
3. **Dynamic command unregistration on module toggle:** Disabling a module via `/melon reload` disables its behavior immediately, while its standalone top-level command label remains visible in Bukkit's command map until restart.
4. **ProtocolLib scope:** The built-in `ProtocolLibBridge` provides reflective presence/version status (`ProtocolLibStatus`) alongside `IndicatorMaskingConfig` for extensions; MelonCore's active Anti-ESP uses native Paper entity hiding (`hidePlayer`/`hideEntity`) and does not rewrite chunk or entity packets.
5. **License pending owner approval:** No `LICENSE` file has been published yet; review `docs/LICENSE_OPTIONS.md` and confirm the chosen license before public release.
6. **GitHub branch protection:** `main` branch protection is currently disabled on GitHub (`melondevv/meloncore`); enabling a branch protection ruleset is recommended prior to public distribution.
