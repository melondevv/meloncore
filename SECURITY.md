# Security Policy

MelonCore is an SMP core plugin that handles player data, inventories, homes, punishments, and staff actions. We take responsible disclosure and secure defaults seriously.

## Supported versions

| Version | Supported |
|---|---|
| `1.0.x` | Yes |
| Older or unreleased builds | No |

Only the latest `1.0.x` release receives security fixes.

## Reporting a vulnerability

- **Do not** open a public GitHub issue for security vulnerabilities.
- Report privately through GitHub's **Security → Report a vulnerability** advisory flow for `https://github.com/melondevv/meloncore`.
- Include the MelonCore version, server platform and version (Paper/Purpur/Folia), Java version, reproduction steps, and impact.
- Do not include real player personal data, server credentials, SSH keys, API keys, database dumps, or `.env` files in reports or screenshots.

Please allow reasonable time for triage and a coordinated fix before any public disclosure. We will confirm receipt, ask for clarification if needed, and credit reporters who wish to be named.

## Security model and defaults

- **YAML-only storage:** No database driver or external database service is used. All data stays in `plugins/MelonCore/` on the server filesystem.
- **Atomic writes:** Config and player data writes use a temporary file, `FileChannel.force(true)`, and atomic rename with `.bak` rotation. Corrupted YAML is quarantined to `<file>.broken-<timestamp>`, never silently deleted.
- **Staged reload rollback:** Invalid YAML or failed validation aborts the reload and preserves the previously active configuration.
- **Strict permissions:** Bypass permissions default to `false` and require an explicit permission attachment. OP and wildcard `*` do not grant bypass checks unless `allow-op-bypass` is explicitly enabled in the relevant module config.
- **GUI safety:** Menus are bound to session and viewer UUIDs through `MelonMenuHolder`. Clicks, drags, shift-clicks, number-key swaps, offhand swaps, double-click collection, and drops are canceled by default. Permissions are revalidated live on every click. Destructive actions require a confirmation menu.
- **Audit logging:** Administrative and staff actions are appended to `logs/audit-YYYY-MM-DD.log` with bounded, sanitized fields.
- **Backups:** Zip backups are created under `backups/`; restore operations reject path traversal entries (`zip-slip`) and create a pre-restore snapshot first.
- **Privacy:** Anonymous metrics (`metrics.enabled`) and update checks (`updates.check-enabled`) are **disabled by default**. Neither is required for any feature. When explicitly enabled, bStats sends anonymous plugin statistics and the update checker reads the public GitHub releases API; no player data, IP addresses, or credentials are transmitted by MelonCore.
- **Optional integrations:** LuckPerms, PlaceholderAPI, MiniPlaceholders, WorldGuard, WorldEdit, DiscordSRV, and ProtocolLib are optional. Integration failures are caught at boundaries and degrade safely without breaking core features.

## Honest scope of defensive protections

The `defensive` module provides **scoped deterrents, not a full anti-cheat suite**:

- **Anti-Freecam:** server-side line-of-sight checks for suspicious camera angles, with configurable alerts and bypass nodes.
- **Anti-Xray:** a Paper-native auditor/helper that reviews server configuration; it does not replace proper Paper Anti-Xray configuration.
- **Anti-ESP:** native Paper entity visibility handling (hiding spectators and invisible players/entities) plus an optional ProtocolLib detection bridge & `IndicatorMaskingConfig` service hook. It does not modify chunk packets or use raw Netty codecs.
- **Basic exploit guards:** defensive checks for common abuse patterns.

Do not represent MelonCore as a complete anti-cheat or as stopping all cheats.

## Out-of-scope reports

- Vulnerabilities in Paper, Purpur, Folia, Java, LuckPerms, or other third-party plugins. Report those to their maintainers.
- Issues requiring an already-compromised server, console access, or malicious plugin/filesystem access.
- Configurations that explicitly disable safety features (for example enabling `allow-op-bypass` or granting bypass nodes broadly).
- Social engineering, denial of service from intentionally extreme server load, or feature requests.

## Server owner checklist

1. Restrict filesystem access to `plugins/MelonCore/` (player data, backups, logs, and `config.yml` may contain sensitive operational data).
2. Keep `metrics.enabled: false` and `updates.check-enabled: false` unless you explicitly want them.
3. Review who holds `meloncore.admin.*`, `meloncore.audit.view`, `meloncore.defensive.admin`, and moderation nodes; avoid granting `*` blindly.
4. Do not grant bypass permissions to players who should follow normal gameplay rules.
5. Keep Java and your server platform up to date.
6. Store backups off-server if data loss would be serious; copies in `backups/` share the same disk as live data.
