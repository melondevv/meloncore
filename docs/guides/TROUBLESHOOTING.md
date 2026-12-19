# Troubleshooting

This guide covers common installation, configuration, permission, GUI, and integration issues with MelonCore 1.0.0.

## Server will not start or the plugin fails to load

### `UnsupportedClassVersionError`

- MelonCore is compiled to Java 21 bytecode (`--release 21`) and requires **Java 21 or newer**.
- `1.21.x` servers require Java 21; `26.x` servers require Java 25.
- Update your server's Java runtime. Confirm with `java -version` for the exact JVM the server uses (start script may point to a different JVM than your shell).

### Plugin shows as incompatible (`api-version` / platform)

- MelonCore requires Paper, Purpur, or Folia. Spigot/CraftBukkit are unsupported.
- Supported versions: Paper/Purpur `1.21.1` and `1.21.3`–`1.21.11` or `26.1.1`–`26.4.1`; Folia `1.21.4`–`1.21.11` or `26.1.2`–`26.3`.
- `1.21.2` is not a Minecraft version, and `1.26.4` does not exist (use `26.4` / `26.4.1`).
- Folia `1.21.1`/`1.21.3` and `26.4`/`26.4.1` builds were not published at verification time and are not listed as supported.

### Fatal error initializing configuration files

The startup log reports the path and error. Typical causes:

- `plugins/MelonCore/` or `plugins/MelonCore/modules/` is not writable by the server process. Fix filesystem ownership/permissions.
- A file or directory conflicts with expected paths (for example a file named `modules` instead of a directory).
- Disk is full.

Check the log line beginning with `[MelonCore/Config]` / `[MelonCore] Fatal error initializing configuration files`.

## Reload fails (`Reload aborted due to validation errors`)

**Symptom:** `/melon reload` reports one or more errors and the old config remains active.

**Why:** Reload is staged and atomic. Any syntax error or validation failure aborts the entire reload; the previous working config is preserved.

**Fix:**
1. Read the error lines shown in chat/console (they include the file path and reason, such as `[config.yml] ...` or `[modules/combat.yml] ...`).
2. Correct the YAML. Watch for tabs, wrong indentation, missing colons, and non-boolean `enabled` values.
3. Check bounds: `storage.max-backups` must be 1–500; `storage.player-cache-limit` must be 64–50000.
4. Run `/melon reload` again.

**Corrupted YAML recovery:**
- Malformed files are quarantined to `<file>.broken-<timestamp>` (not deleted).
- If a valid `.bak` exists, the file can be restored from it automatically/at startup.
- To recover manually: stop the server, copy `<file>.bak` over `<file>`, restart, then `/melon reload`.

## Permissions do not work

### Admin/staff commands are denied for OP or `*`

- Permission nodes are explicit. Grant the exact node (for example `meloncore.reload` or `meloncore.admin.gui`) via your permissions plugin.
- `plugin.yml` declares OP defaults only for core staff/admin nodes; module permission families (for example `meloncore.mod.*`, `meloncore.world.*`) must be granted by your permissions plugin.

### Bypass node granted but still does not bypass

- Bypass checks use strict explicit attachment. OP status and wildcard `*` do **not** satisfy bypass nodes unless the module config has `allow-op-bypass: true`.
- Ensure the exact node is directly attached (for example `meloncore.combat.bypass`, `meloncore.cooldown.bypass`, `meloncore.restrictions.bypass.<name>`, `meloncore.defensive.freecam.bypass`), not only inherited via `*` or OP.
- Verify with your permissions plugin (for example LuckPerms) that the node is active for the player.
- Console is always allowed for bypass checks.

### Per-world permissions not matching

World-scoped permission override nodes are `baseNode + ".world." + worldName.toLowerCase()`. Ensure the world name is lowercase in the node.

## Menus and GUIs

### Menu does not open

- Check the required permission (`meloncore.menu.player` for the player dashboard, `meloncore.staff.gui` for staff, `meloncore.admin.gui` for admin, `meloncore.setup` for setup, `meloncore.admin.settings` for the editor).
- Player menus require a player sender, not console.
- If the module that owns a dashboard button is disabled, its button/action may be unavailable.

### Clicks do nothing / items bounce back / cursor items behave strangely

- This is expected security behavior: MelonCore menus are virtual inventories. Non-editable slots, drags, shift-clicks, number-key swaps, offhand swaps, and double-click collection are canceled to prevent item theft/duplication.
- If permission was removed while the menu was open, the next click fails permission revalidation and closes the menu.
- No item loss occurs; reopen the menu if the view desyncs.

### Settings Editor will not save a value

- Only scalar values (boolean, number, string) are editable in the menu. Lists/sections/complex values must be edited in `modules/<id>.yml`.
- Validation errors are shown in chat; the change is rejected and the previous value remains.
- Chat input prompts expire after 30 seconds or cancel on `cancel`.

## Storage, data, and backups

### Player data or stats not saving

- Check the server log for `[MelonCore/Storage]` warnings: disk full, permissions, or IO errors prevent writes.
- Player files are saved on quit and plugin disable; do not copy/delete `plugins/MelonCore/players/` while the server is running.
- Confirm `players/<uuid>.yml` filenames are UUIDs, not player names.

### A YAML file became `<name>.broken-<timestamp>`

- MelonCore detected malformed YAML and quarantined it to avoid overwriting/losing data.
- Restore from `<name>.bak` or fix the broken file manually while the server is stopped, then restart and `/melon reload`.

### Backup restore fails

- Only `.zip` files inside `plugins/MelonCore/backups/` are accepted by the backup manager.
- Archives containing path traversal entries are rejected by design.
- Create a manual backup (`/melon backup create`) before significant changes; keep off-server copies if disk failure matters.

## Folia-specific issues

- Cross-region or async mutations of entities/blocks can fail on Folia. MelonCore uses region/entity schedulers internally; third-party plugins that touch MelonCore-owned state from the wrong thread/region may still cause errors.
- If a custom plugin integration or build reports scheduler errors, confirm it does not call `Bukkit.getScheduler()` or use `BukkitRunnable`. MelonCore itself does not.
- Check you are on a published supported Folia version (`1.21.4`–`1.21.11` or `26.1.2`–`26.3`).

## Optional integrations not working

- Confirm the third-party plugin is installed, enabled, and compatible with your server platform/version.
- Restart the server after installing/updating an integration so the bridge initializes in the correct order.
- Check the startup log for one-time warning lines from the integration bridge.
- Remember absent integrations are safe: PlaceholderAPI/%meloncore_*% placeholders, DiscordSRV forwarding, ProtocolLib Anti-ESP stripping, WorldGuard/WorldEdit region helpers, and LuckPerms metadata are inactive until those plugins are installed.
- Vault is intentionally unsupported; do not install Vault expecting MelonCore to use it.

## Privacy-related questions

- **Metrics / bStats:** disabled by default (`metrics.enabled: false`, `metrics.bstats-id: 0`). No bStats instance is created unless both are enabled/configured.
- **Update checks:** disabled by default (`updates.check-enabled: false`). When enabled, one async request checks the public GitHub releases API for a newer version.
- **Generic PlaceholderAPI placeholders still parse:** if PlaceholderAPI is installed, outbound placeholders and message parsing are part of that optional integration; remove PlaceholderAPI if you do not want it.

## Getting diagnostic information

Collect these before asking for help:

1. MelonCore version (`/melon version`) and `/melon modules` output.
2. Server software and exact version (Paper/Purpur/Folia), plus `java -version`.
3. Relevant startup log lines with `[MelonCore` prefix (redact secrets and player personal data first).
4. A copy of the failing YAML snippet without sensitive values.
5. Steps to reproduce and whether it happens after `/melon reload` or only on restart.

Do not share `plugins/MelonCore/backups/` or player files publicly; they may contain operational or personal data.
