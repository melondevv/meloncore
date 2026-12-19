# MelonCore — Persistent Task Board, Decision Log & Risk Register

## 1. Phase Status
| Phase | Status | Owner / Approver |
|---|---|---|
| Phase 0 — Access & Discovery | **DONE** | Gemini Neon |
| Phase 1 — Full 3-Reference Audit | **DONE** (9/9 team audit reports completed) | Teams 1–8 |
| Phase 2 — Feature Approval Gate | **APPROVED** (`approval IS YES`, 2026-12-18) | Owner |
| Phase 3 — Architecture & Contracts | **DONE** (PR #1 merged) | Gemini Neon |
| Phase 4 — Foundation | **DONE** (PR #2 merged; JDK 21 & 25 verified) | Team 1, 3, 5 |
| Phase 5 — Parallel Module Implementation | **DONE** (12/12 workers across 8 teams) | Teams 2, 3, 4, 6, 8 |
| Phase 6 — Integration & Standalone Packaging | **DONE** (PR #3 opened; 9/9 modules wired) | Gemini Neon |
| Phase 7 — Independent Audits & Remediation | **DONE** (`QA-01`, `QA-02`, `QA-03` audited; all Blockers/Highs fixed + regression tests; 133/133 tests pass on JDK 21 & 25) | Team 7 + Gemini Neon |
| Phase 8 — Release Candidate & Live Server Verification | **DONE** (6/6 live servers PASS with 0 errors: Paper 1.21.1/1.21.11/26.4.1, Purpur 1.21.11, Folia 1.21.11/26.3) | Team 7 + Team 8 + Gemini Neon |
| Phase 9 — Owner Release Sign-Off | **AWAITING OWNER APPROVAL** | Owner |

## 2. Decision Log
- **DEC-001:** Multi-module Maven reactor (`meloncore-api`, `meloncore-core`, `meloncore-integrations`, `meloncore-modules`, `meloncore-plugin`) assembled into one standalone shaded JAR (`MelonCore-1.0.0.jar`).
- **DEC-002:** Target bytecode Java 21 (`--release 21`, `major version: 65`), verified on Temurin JDK 21 and JDK 25.
- **DEC-003:** Verified version matrix: Paper/Purpur `1.21.1–1.21.11` & `26.1.1–26.4.1`; Folia `1.21.4–1.21.11` & `26.1.2–26.3`.
- **DEC-004:** Vault removed (no economy); 7 optional integrations retained (LuckPerms, PlaceholderAPI, MiniPlaceholders, WorldGuard, WorldEdit, DiscordSRV, ProtocolLib).
- **DEC-005:** Scoped honest defensive protections: server-side LOS Anti-Freecam, read-only Paper Anti-Xray auditor, native Paper entity visibility Anti-ESP + optional ProtocolLib detection hook; zero brittle raw Netty chunk codecs.
- **DEC-006:** Strict exclusions enforced: zero Teams, Alliances, Team Banks, Land Claims, Territory, Economy, Currency, or Player Shops.
- **DEC-007:** Licensing held as All-Rights-Reserved Source-Available placeholder pending owner choice from `docs/LICENSE_OPTIONS.md` before public release.

## 3. Completed Task Board

| Task ID | Phase | Team | Scope | Status |
|---|---|---|---|---|
| `AUD-01`..`AUD-08` | P1 | Teams 1–8 | Full 3-reference bytecode/source audit (9 workers) | **DONE** |
| `ARCH-01` | P3 | Team 1 | Architecture, Module Contracts, Compatibility Matrix (PR #1) | **DONE** |
| `FND-01` | P4 | Team 1, 3, 5 | Foundation API, Core, Storage, Scheduler, GUI, CI (PR #2) | **DONE** |
| `MOD-01`..`MOD-10`, `DOC-01` | P5 | Teams 2, 3, 4, 6, 8 | 9 modules, 7 integrations, dashboards, 17 docs (12 workers) | **DONE** |
| `INT-01` | P6 | Gemini Neon | Wiring `ModuleCatalog`, `MelonCorePlugin`, `plugin.yml`, standalone JAR (PR #3) | **DONE** |
| `QA-01`..`QA-03` | P7 | Team 7 | Independent Security, Folia/Perf, API/Compat/Docs audits + remediation & benchmarks | **DONE** |
| `RC-01` | P8 | Team 7 + 8 | 6-server RC verification (`paper-1.21.1/1.21.11/26.4.1`, `purpur-1.21.11`, `folia-1.21.11/26.3`) | **DONE** |
