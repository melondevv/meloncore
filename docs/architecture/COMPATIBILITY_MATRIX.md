# MelonCore — Verified Platform & Compatibility Matrix

*Live-verified against PaperMC Fill v3 (`fill.papermc.io/v3`) and PurpurMC API v2 (`api.purpurmc.org/v2`) on 2026-12-18.*

## 1. Important Version Numbering Clarification
- Minecraft transitioned from **`1.21.11`** directly to calendar-based releases (**`26.1` → `26.4.1`**). No `1.26.4` release exists.
- **`1.21.x`** servers require **Java 21**.
- **`26.x`** servers require **Java 25**.
- MelonCore is compiled to **Java 21 bytecode (`--release 21`)** so a single standalone JAR loads on both Java 21 (`1.21.x`) and Java 25 (`26.x`) runtimes.

## 2. Supported Matrix

| Platform | Verified Versions | Required Java | API Baseline | Folia Scheduling | Verification Status |
|---|---|---|---|---|---|
| **Paper** | `1.21.1`, `1.21.3`–`1.21.11` | Java 21 | Paper API `1.21.1+` | Native `PlatformScheduler` | Live boot test scheduled in Phase 8 (`1.21.1`, `1.21.11`) |
| **Paper** | `26.1.1`, `26.1.2`, `26.2`, `26.3`, `26.4`, `26.4.1` | Java 25 | Paper API `1.21+` forward-compat | Native `PlatformScheduler` | Live boot test scheduled in Phase 8 (`26.4.1` on JDK 25) |
| **Purpur** | `1.21.1`, `1.21.3`–`1.21.11` | Java 21 | Paper API superset | Native `PlatformScheduler` | Live boot test scheduled in Phase 8 (`1.21.11`) |
| **Purpur** | `26.1.2`, `26.2`, `26.3`, `26.4`, `26.4.1` | Java 25 | Paper API superset | Native `PlatformScheduler` | Compatible with Paper `26.x` API |
| **Folia** | `1.21.4`, `1.21.5`, `1.21.6`, `1.21.8`, `1.21.11` | Java 21 | Paper/Folia API | Mandatory region/entity/global/async | Live boot test scheduled in Phase 8 (`1.21.11` on JDK 21) |
| **Folia** | `26.1.2`, `26.2`, `26.3` | Java 25 | Paper/Folia API | Mandatory region/entity/global/async | Live boot test scheduled in Phase 8 (`26.3` on JDK 25) |

## 3. Explicitly Unsupported / Nonexistent Targets
- **Minecraft `1.26.4`:** Does not exist (Mojang uses `26.4` / `26.4.1`).
- **Folia `1.21.1` / `1.21.3`:** No official Folia builds published on Fill v3.
- **Folia `26.4` / `26.4.1`:** Not yet published on Fill v3 as of 2026-12-18.
- **Spigot / CraftBukkit:** Unsupported (MelonCore uses Paper Adventure/MiniMessage, async teleport, and Folia-safe APIs).

## 4. Optional Integrations Compatibility

| Integration | Status | Purpose in MelonCore | Safe Absent Behavior |
|---|---|---|---|
| **LuckPerms** | Optional (Supported) | Group/prefix/suffix metadata, explicit node inspection | Native Bukkit/Paper `Permissible` fallback |
| **PlaceholderAPI** | Optional (Supported) | Outbound `%meloncore_*%` placeholders (stats, combat, AFK, homes, grace) + inbound parsing | Raw/internal placeholders only |
| **MiniPlaceholders** | Optional (Supported) | Native MiniMessage `<meloncore_*>` tag expansion | Standard MiniMessage without external tags |
| **WorldGuard** | Optional (Supported) | Combat region barriers, RTP/home/altar region checks | Region checks skipped safely |
| **WorldEdit** | Optional (Supported) | Region/selection helper for admin altar/world-border workflows | Manual coordinate input works normally |
| **DiscordSRV** | Optional (Supported) | Optional staff audit, moderation alerts, ritual/grace announcements | Local logs & in-game notifications only |
| **ProtocolLib** | Optional (Supported) | Optional Anti-ESP metadata/indicator stripping (health/equipment lore/durability) | Native Paper entity hiding & server-side checks only |
| **Vault** | **Removed (Owner Approved)** | No non-economy purpose (economy excluded; LuckPerms handles permissions/meta) | N/A |
