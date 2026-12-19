# MelonCore — Persistent Task Board, Decision Log & Risk Register

## 1. Phase Status
| Phase | Status | Owner / Approver |
|---|---|---|
| Phase 0 — Access & Discovery | **DONE** | Gemini Neon |
| Phase 1 — Full 3-Reference Audit | **DONE** (8/9 team reports delivered; Team 4 security report finalizing) | Teams 1–8 |
| Phase 2 — Feature Approval Gate | **APPROVED** (`approval IS YES`, 2026-12-18) | Owner |
| Phase 3 — Architecture & Contracts | **IN PROGRESS** | Gemini Neon |
| Phase 4 — Foundation | PENDING | Team 1, Team 3, Team 5 |
| Phase 5 — Parallel Module Implementation | PENDING | Teams 2, 3, 4, 6, 8 |
| Phase 6 — Integration & Standalone Packaging | PENDING | Gemini Neon |
| Phase 7 — Independent Audits (Security, Perf, Folia, Compat, Docs) | PENDING | Team 7 + Team 4 + Team 6 |
| Phase 8 — Release Candidate & Live Server Verification | PENDING | Team 7 + Team 8 + Gemini Neon |
| Phase 9 — Owner Release Sign-Off | BLOCKED UNTIL OWNER APPROVAL | Owner |

## 2. Decision Log
- **DEC-001:** Multi-module Maven reactor (`meloncore-api`, `meloncore-core`, `meloncore-integrations`, `meloncore-modules`, `meloncore-plugin`) assembled into one standalone shaded JAR (`MelonCore-1.0.0.jar`).
- **DEC-002:** Target bytecode Java 21 (`--release 21`), runtime verified on Java 21 and Java 25.
- **DEC-003:** Verified version matrix: Paper/Purpur `1.21.1–1.21.11` & `26.1.1–26.4.1`; Folia `1.21.4–1.21.11` & `26.1.2–26.3`.
- **DEC-004:** Vault removed (no economy); 7 optional integrations retained (LuckPerms, PlaceholderAPI, MiniPlaceholders, WorldGuard, WorldEdit, DiscordSRV, ProtocolLib).
- **DEC-005:** Scoped honest defensive protections: server-side LOS Anti-Freecam, Paper-native Anti-Xray auditor/helper, native Paper visibility + optional ProtocolLib metadata stripping Anti-ESP; zero brittle raw Netty chunk codecs.
- **DEC-006:** Strict exclusions enforced: zero Teams, Alliances, Team Banks, Land Claims, Territory, Economy, Currency, or Player Shops.
- **DEC-007:** Licensing held as All-Rights-Reserved Source-Available placeholder during development; final license selection presented to owner in Phase 9.

## 3. Active Task Board

| Task ID | Phase | Team | Scope | Branch | Status |
|---|---|---|---|---|---|
| `ARCH-01` | P3 | Team 1 | Architecture, Module Contracts, Compatibility Matrix, Task Board | `docs/phase3-architecture` | IN_PROGRESS |
| `FND-01` | P4 | Team 1 + 5 + 3 | Maven reactor, `meloncore-api`, `meloncore-core` (storage, config, scheduler, GUI, commands, permissions, audit, wizard), `meloncore-plugin` bootstrap, CI | `feat/phase4-foundation` | PENDING |
| `MOD-01` | P5 | Team 2 | `smp-world` module (SMP start/grace/border, dimensions, spawn, gamerules, sleep, villagers, explosions) | `feat/mod-smp-world` | PENDING |
| `MOD-02` | P5 | Team 2 | `teleport` module (Homes, TPA, RTP, Warps, Spawn, Back + GUIs) | `feat/mod-teleport` | PENDING |
| `MOD-03` | P5 | Team 2 | `kits` module (Kits, cooldowns, safe claim, preview & edit GUIs) | `feat/mod-kits` | PENDING |
| `MOD-04` | P5 | Team 2 | `combat` module (Combat tagging, logout punish, restrictions, PvP toggle, shield/damage tweaks, newbie/naked prot) | `feat/mod-combat` | PENDING |
| `MOD-05` | P5 | Team 2 | `stats` module (UUID player stats, configurable achievements, async leaderboards + GUI) | `feat/mod-stats` | PENDING |
| `MOD-06` | P5 | Team 2 | `custom-content` module (Custom items, recipes, one-craft items, altars, rituals, golden heads + GUIs) | `feat/mod-custom-content` | PENDING |
| `MOD-07` | P5 | Team 2 | `restrictions` module (ItemPolicy engine, item/enchant/potion limits & bans, item cooldowns, AFK, death effects, drop/XP QoL) | `feat/mod-restrictions` | PENDING |
| `MOD-08` | P5 | Team 4 | `moderation` + `defensive` modules (Punishments, vanish, invsee/endersee, cmd blocker, chat filter, whitelist+/maintenance, audit log viewer, scoped Anti-Freecam/Anti-Xray/Anti-ESP, exploit guards) | `feat/mod-security-moderation` | PENDING |
| `MOD-09` | P5 | Team 6 | `meloncore-integrations` (7 isolated optional bridges + absent/present tests) | `feat/integrations` | PENDING |
| `MOD-10` | P5 | Team 3 | Central Player Dashboard, Staff Menu, Admin Dashboard, In-Game YAML Settings Editor, Setup Wizard UI | `feat/gui-dashboards` | PENDING |
| `DOC-01` | P5 | Team 8 | Full user, admin, config, commands, permissions, GUI, integration, API docs, changelog, migration guide, security policy, contributing | `docs/public-release-docs` | PENDING |
| `INT-01` | P6 | Gemini Neon | Module integration, standalone shaded JAR verification, cross-module integration tests | `feat/phase6-integration` | PENDING |
| `QA-01` | P7 | Team 7 | Independent security, performance benchmark, Folia, compatibility, storage integrity & API audits | `qa/phase7-audits` | PENDING |
| `RC-01` | P8 | Team 7 + 8 | Live Paper 1.21.1 / 1.21.11 / 26.4.1 & Folia 1.21.11 / 26.3 server boot & feature verification | `release/1.0.0-rc1` | PENDING |

## 4. Risk Register
| ID | Risk | Severity | Mitigation |
|---|---|---|---|
| R-01 | Folia cross-region entity/block mutation crash | High | Mandatory `PlatformScheduler`, static check banning `Bukkit.getScheduler()`/`BukkitRunnable`, live Folia 1.21.11 + 26.3 boot tests |
| R-02 | API drift between Paper `1.21.1` and `26.4.1` | High | Compile against `1.21.1-R0.1-SNAPSHOT` (`--release 21`), use modern Paper Registry APIs, avoid deprecated enums and NMS internals, live-test on both `1.21.1` and `26.4.1` |
| R-03 | YAML data corruption during concurrent saves or shutdown | High | Serialized per-player async write queue, atomic temp-write + fsync + move, `.bak` rotation, `.broken` quarantine, concurrency & crash-recovery unit tests |
| R-04 | GUI item duplication or permission bypass | Critical | Strict `InventoryHolder` sessions, global drag/shift/number-key/drop cancel guard, live click-time permission revalidation, abuse-case test suite |
| R-05 | Unprotected `main` branch on GitHub | Medium | All dev work on isolated branches merged via PRs; recommend owner enable GitHub branch protection ruleset |
