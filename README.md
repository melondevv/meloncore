# MelonCore

**Modular, Folia-native Minecraft SMP core plugin by [MelonDev.shop](https://melondev.shop).**

MelonCore is a single standalone plugin JAR for Paper, Purpur, and Folia servers. It provides a modular SMP rule set, teleportation, kits, combat tagging, player stats and achievements, custom content, item/enchantment restrictions, moderation tools, and scoped defensive checks — all stored in plain YAML with no database server and no mandatory external plugins.

- **Current version:** `1.0.0`
- **Developer API version:** `1.0.0` (`dev.melondev.meloncore.api`)
- **Main command:** `/melon` (alias `/mc`)
- **Repository:** `https://github.com/melondevv/meloncore`
- **Website:** `https://melondev.shop`

> **Licensing status:** MelonCore does not yet ship a final public license. Development builds are held under an All-Rights-Reserved source-available placeholder until the owner selects and approves a license. See [docs/LICENSE_OPTIONS.md](docs/LICENSE_OPTIONS.md). Do not redistribute public releases until the final license is approved.

---

## Build from source

Requirements: JDK 21 or newer (CI builds on JDK 21 and JDK 25) and Maven 3.9+.

```bash
mvn clean verify
```

The build compiles all modules with `--release 21` and packages one standalone shaded JAR:

```text
meloncore-plugin/target/MelonCore-1.0.0.jar
```

CI (`.github/workflows/ci.yml`) runs a Folia scheduler safety check (banning `Bukkit.getScheduler()` and `BukkitRunnable`), `mvn -B clean verify` on Java 21 and 25, and verifies `plugin.yml` metadata plus Java 21 bytecode.

### Project modules

| Maven module | Purpose |
|---|---|
| `meloncore-api` | Public Developer API only (`dev.melondev.meloncore.api.*`): services, events, immutable models, module descriptors |
| `meloncore-core` | Lifecycle, module manager, YAML storage engine, staged config reload, scheduler, permissions, messages, GUI engine, commands, audit log, backups, setup wizard |
| `meloncore-integrations` | Strictly isolated optional bridges (no mandatory dependencies) |
| `meloncore-modules` | Approved gameplay, moderation, custom-content, restrictions, and defensive modules |
| `meloncore-plugin` | Bootstrap entry point, `plugin.yml`, default resources, shaded standalone JAR |

---

## Installation (quick start)

1. Install Java 21 for Minecraft `1.21.x` servers, or Java 25 for `26.x` servers.
2. Place `MelonCore-1.0.0.jar` in your server's `plugins/` folder.
3. Start the server. MelonCore creates `plugins/MelonCore/` with `config.yml`, `messages.yml`, and per-module YAML configs.
4. Run `/melon setup` in-game as an administrator to review first-install options, then `/melon reload` after any manual YAML edits.

See [docs/guides/INSTALLATION.md](docs/guides/INSTALLATION.md) and [docs/guides/FIRST_INSTALL_SETUP.md](docs/guides/FIRST_INSTALL_SETUP.md).

---

## Compatibility

MelonCore is compiled to Java 21 bytecode (`--release 21`) against the Paper `1.21.1` API with Folia runtime detection (`PlatformScheduler`) and registry-based sound lookup. A single JAR runs on Java 21 through Java 25 and has been live-boot tested on Paper `1.21.1`, `1.21.11`, `26.4.1`, Purpur `1.21.11`, and Folia `1.21.11`, `26.3`.

| Platform | Supported versions | Required Java | Scheduling |
|---|---|---|---|
| **Paper** | `1.21.1`, `1.21.3`–`1.21.11` | Java 21 | Native region/entity/global/async `PlatformScheduler` |
| **Paper** | `26.1.1`, `26.1.2`, `26.2`, `26.3`, `26.4`, `26.4.1` | Java 25 | Native region/entity/global/async `PlatformScheduler` |
| **Purpur** | `1.21.1`, `1.21.3`–`1.21.11` | Java 21 | Paper API superset |
| **Purpur** | `26.1.2`, `26.2`, `26.3`, `26.4`, `26.4.1` | Java 25 | Paper API superset |
| **Folia** | `1.21.4`–`1.21.11` (published builds: `1.21.4`, `1.21.5`, `1.21.6`, `1.21.8`, `1.21.11`) | Java 21 | Mandatory Folia region/entity scheduling |
| **Folia** | `26.1.2`, `26.2`, `26.3` | Java 25 | Mandatory Folia region/entity scheduling |

**Not supported:** Spigot, CraftBukkit, Minecraft `1.21.2`, any nonexistent `1.26.x` version (Mojang uses `26.1`–`26.4.1`), Folia `1.21.1`/`1.21.3` (no official builds), and Folia `26.4`/`26.4.1` (not published at verification time). Full matrix: [docs/architecture/COMPATIBILITY_MATRIX.md](docs/architecture/COMPATIBILITY_MATRIX.md).

---

## Feature overview

- **YAML-only storage** — No SQLite, MySQL, or MongoDB. One YAML file per player keyed by UUID, atomic temp-file + fsync writes, `.bak` rotation, corrupted-file quarantine, and timestamped zip backups.
- **Folia-native scheduling** — Zero use of `Bukkit.getScheduler()` or `BukkitRunnable`. All work runs through a platform scheduler abstraction (global, region, entity, async) and asynchronous teleports.
- **Staged config reload** — Every YAML file is parsed and validated before any live state swaps. On any error the previous working configuration stays active and the exact file/key/reason is reported.
- **Strict-by-default permissions** — Bypass nodes are not granted by OP or a `*` wildcard unless `allow-op-bypass` is explicitly enabled. Console is allowed; bypass checks require explicit attachment.
- **Secure GUI engine** — Session-bound `InventoryHolder` identities, blocked drags/shift-clicks/number-key swaps/drop actions, live click-time permission revalidation, and confirmation dialogs for destructive actions.
- **SMP world rules** — World border, start/grace period, dimension allow-list, spawn/sleep/villager/explosion controls (module `smp-world`).
- **Teleport & homes** — Homes, TPA, RTP, warps, spawn, and `/back` with safe async teleports (module `teleport`).
- **Kits** — Cooldowns, safe item claiming, preview and edit GUIs (module `kits`).
- **Combat** — Combat tagging, logout handling, PvP toggle, shield/damage tweaks, newbie/naked protection (module `combat`).
- **Stats & achievements** — Per-player stats, configurable achievements, async leaderboards and GUI (module `stats`).
- **Custom content** — Custom items, recipes, one-craft items, altars, rituals, golden heads (module `custom-content`).
- **Restrictions** — Item, enchantment, and potion bans/limits, cooldowns, AFK, death effects, drop QoL (module `restrictions`).
- **Moderation** — Punishments, vanish, live/offline invsee/endersee, command blocker, chat filter, whitelist-plus/maintenance, audit log viewer (module `moderation`).
- **Scoped defensive checks** — Server-side line-of-sight Anti-Freecam, read-only Paper-native Anti-Xray auditor, native Paper visibility Anti-ESP (plus optional ProtocolLib bridge detection & `IndicatorMaskingConfig` hook), and basic exploit guards (module `defensive`). **MelonCore is not a full anti-cheat** and does not use raw Netty chunk codecs.
- **Optional integrations only** — LuckPerms, PlaceholderAPI, MiniPlaceholders, WorldGuard, WorldEdit, DiscordSRV, and ProtocolLib. Core functionality works with all of them absent.
- **Privacy-respecting defaults** — Anonymous bStats metrics and GitHub update checks are both disabled by default and never collect player data, IPs, or credentials.
- **Developer API** — Pure API module with service interfaces, immutable records, and cancellable Bukkit events under SemVer.

### Explicitly out of scope

MelonCore intentionally excludes **Teams, Alliances, Team Banks, Land Claims, Territory, Economy, Currency, and Player Shops**. Vault is not supported or integrated (no economy purpose). Do not expect these features in any module.

---

## Documentation

### User & administrator guides

- [Installation](docs/guides/INSTALLATION.md)
- [First-install setup wizard](docs/guides/FIRST_INSTALL_SETUP.md)
- [Configuration reference](docs/guides/CONFIGURATION.md)
- [Commands](docs/guides/COMMANDS.md)
- [Permissions](docs/guides/PERMISSIONS.md)
- [GUI guide](docs/guides/GUI_GUIDE.md)
- [Modules](docs/guides/MODULES.md)
- [Optional integrations](docs/guides/INTEGRATIONS.md)
- [Migration guide](docs/guides/MIGRATION_GUIDE.md)
- [Troubleshooting](docs/guides/TROUBLESHOOTING.md)

### Developer documentation

- [Developer API reference](docs/api/DEVELOPER_API.md)
- [Compiling API examples](docs/api/EXAMPLES.md)

### Project & policy documents

- [Architecture](docs/architecture/ARCHITECTURE.md)
- [Module contracts](docs/architecture/MODULE_CONTRACTS.md)
- [Compatibility matrix](docs/architecture/COMPATIBILITY_MATRIX.md)
- [Changelog](CHANGELOG.md)
- [Security policy](SECURITY.md)
- [Contributing](CONTRIBUTING.md)
- [License options (owner decision required)](docs/LICENSE_OPTIONS.md)

---

## License

No final license has been selected for public release. The repository currently carries an All-Rights-Reserved source-available placeholder (Decision DEC-007). The owner must choose and approve a license from [docs/LICENSE_OPTIONS.md](docs/LICENSE_OPTIONS.md) before public publication. None of the listed options are OSI-approved open source licenses, and this document is not legal advice.
