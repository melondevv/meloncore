# Installation Guide

This guide covers installing MelonCore `1.0.0` on Paper, Purpur, or Folia.

## 1. Requirements

| Requirement | Details |
|---|---|
| Server software | Paper, Purpur, or Folia (Spigot/CraftBukkit are **not** supported) |
| Minecraft version | Paper/Purpur `1.21.1`–`1.21.11` or `26.1.1`–`26.4.1`; Folia `1.21.4`–`1.21.11` or `26.1.2`–`26.3` |
| Java | Java 21 for `1.21.x` servers; Java 25 for `26.x` servers (runs on Java 21–25) |
| External plugins | None required. All integrations are optional |
| Database | None. MelonCore is YAML-only |

> Minecraft `1.21.2` is not a supported Paper/Purpur/Folia target. Minecraft moved from `1.21.11` to calendar versioning (`26.1` → `26.4.1`); there is no `1.26.4`.

Check the full verified matrix at [docs/architecture/COMPATIBILITY_MATRIX.md](../architecture/COMPATIBILITY_MATRIX.md).

## 2. Build or obtain the JAR

### Build from source

Requires JDK 21 or 25 and Maven 3.9+.

```bash
git clone https://github.com/melondevv/meloncore.git
cd meloncore
mvn clean verify
```

The standalone shaded JAR is produced at:

```text
meloncore-plugin/target/MelonCore-1.0.0.jar
```

Only this JAR is installed on the server. Do not copy the individual module JARs from `meloncore-api/target`, `meloncore-core/target`, and similar folders — they are already shaded into the plugin JAR.

> Licensing note: a final public license has not yet been approved. See [docs/LICENSE_OPTIONS.md](../LICENSE_OPTIONS.md).

## 3. Install the plugin

1. Stop the server (or prepare for a restart).
2. Place `MelonCore-1.0.0.jar` in the server's `plugins/` directory.
3. Start the server.
4. Confirm the startup log includes a line similar to:

   ```text
   [MelonCore] v1.0.0 enabled in <n>ms (platform=Paper/Purpur|Folia, modules=<n>).
   ```

5. On first start MelonCore creates `plugins/MelonCore/`:

   ```text
   plugins/MelonCore/
   ├── config.yml              # Global settings and opt-in toggles
   ├── messages.yml            # English MiniMessage strings and theme tokens
   ├── modules/                # One YAML file per enabled module (<id>.yml)
   ├── players/                # Per-player data keyed by UUID (<uuid>.yml)
   ├── data/                   # Shared module state (warps, kits, altars, punishments, ...)
   ├── backups/                # Timestamped zip backups
   └── logs/                   # Daily audit logs and migration logs
   ```

## 4. First-run setup

Join the server as an operator or administrator and run:

```text
/melon setup
```

The interactive wizard lets you toggle core defaults (combat module, defensive module, optional update checks, opt-in anonymous metrics) and mark setup complete. See [FIRST_INSTALL_SETUP.md](FIRST_INSTALL_SETUP.md).

Open the player dashboard with `/melon` or `/mc`. Administrators can inspect modules with `/melon modules` and validate/reload configuration with `/melon reload`.

## 5. Verify defaults

Open `plugins/MelonCore/config.yml`. Important defaults:

```yaml
updates:
  check-enabled: false    # GitHub release check disabled by default
metrics:
  enabled: false          # Anonymous bStats telemetry disabled by default
  bstats-id: 0
```

No outbound connections are required for any MelonCore feature. Leave both disabled if you do not want them.

## 6. Optional integrations

Place any of these plugins in `plugins/` if you want the corresponding optional bridge. MelonCore works normally without them:

- LuckPerms
- PlaceholderAPI
- MiniPlaceholders
- WorldGuard
- WorldEdit
- DiscordSRV
- ProtocolLib

Vault is intentionally not supported. See [INTEGRATIONS.md](INTEGRATIONS.md).

## 7. Permissions

Grant only the permissions you want. By default:

- `meloncore.use` and `meloncore.menu.player` are granted to all players.
- Administrative/staff permissions (`meloncore.reload`, `meloncore.setup`, `meloncore.backup`, `meloncore.admin.gui`, `meloncore.staff.gui`, `meloncore.admin.settings`, `meloncore.audit.view`) default to OP.
- Bypass permissions (`meloncore.cooldown.bypass`, `meloncore.combat.bypass`, `meloncore.defensive.*.bypass`, `meloncore.restrictions.bypass.*`) default to `false` and are **not** satisfied by OP or `*` unless the exact node is explicitly attached.

See [PERMISSIONS.md](PERMISSIONS.md).

## 8. Updating MelonCore

1. Back up `plugins/MelonCore/` (or run `/melon backup`).
2. Stop the server.
3. Replace the old `MelonCore-*.jar` with the new one.
4. Start the server. Schema migration runs with a pre-migration backup when required.
5. Review the log and run `/melon reload` only after confirming no startup errors.

## 9. Uninstalling

MelonCore does not add database tables or external services. To remove it:

1. Stop the server and remove `MelonCore-*.jar` from `plugins/`.
2. Optionally keep `plugins/MelonCore/` for data or delete it to remove all configuration/player data/backups/logs.

Do not delete `plugins/MelonCore/` while the server is running.
