# First-Install Setup

After installing `MelonCore-1.0.0.jar` and starting the server, complete the first-run setup so your server starts from deliberate defaults.

## 1. Run the setup wizard

Join as a player with `meloncore.setup` (OP by default) and run:

```text
/melon setup
```

The setup wizard is a 4-row inventory menu. It reads the current values from `plugins/MelonCore/config.yml` and the module configs, and saves changes immediately through the validated config manager.

| Slot | Item | Action |
|---|---|---|
| 10 | Diamond Sword | Toggle the `combat` module (`combat.enabled`) |
| 12 | Shield | Toggle the `defensive` module (`defensive.enabled`) |
| 14 | Bell | Toggle the optional GitHub update checker (`updates.check-enabled`) |
| 16 | Book | Toggle opt-in anonymous bStats metrics (`metrics.enabled`) |
| 22 | Emerald Block | Complete setup — sets `setup.completed: true` |
| 31 | Barrier/close button | Close the wizard without completing |

Every toggle is recorded to the staff audit log with actor, timestamp, and new value. You can reopen the wizard at any time with `/melon setup`; completing it only sets `setup.completed: true` and does not lock future changes.

## 2. Recommended first-run defaults

| Setting | Default | Recommendation |
|---|---|---|
| `setup.completed` | `false` | Set to `true` via the emerald block or by leaving it for later |
| `updates.check-enabled` | `false` | Keep `false` unless you want an async GitHub release check on startup |
| `metrics.enabled` | `false` | Keep `false` unless you explicitly want anonymous bStats statistics |
| `metrics.bstats-id` | `0` | Leave `0` unless a valid bStats plugin ID is configured |
| `storage.max-backups` | `10` | Range 1–500; adjust to your backup policy |
| `storage.player-cache-limit` | `500` | Range 64–50000; raise only if you have many concurrent players and sufficient RAM |
| Module `enabled` flags | `true` when the module YAML is created | Disable modules you do not want before opening the server |

## 3. Review module configs

Each module has its own file at `plugins/MelonCore/modules/<module-id>.yml`:

```text
smp-world.yml  teleport.yml  kits.yml  combat.yml  stats.yml
custom-content.yml  restrictions.yml  moderation.yml  defensive.yml
```

Every module config contains at least:

```yaml
schema-version: 1
enabled: true
```

Set `enabled: false` to disable a module and prevent its commands/listeners from activating on the next start or reload.

## 4. Check permissions

Default behavior after install:

- All players: `meloncore.use`, `meloncore.menu.player`
- OP/staff: `meloncore.staff.gui`, `meloncore.admin.gui`, `meloncore.admin.settings`, `meloncore.reload`, `meloncore.setup`, `meloncore.backup`, `meloncore.audit.view`
- Not granted automatically: all bypass nodes (`meloncore.cooldown.bypass`, `meloncore.combat.bypass`, `meloncore.defensive.freecam.bypass`, `meloncore.restrictions.bypass.*`, etc.)

Grant nodes explicitly through your permissions plugin. See [PERMISSIONS.md](PERMISSIONS.md).

## 5. Validate your configuration

After manual edits to any YAML file, run:

```text
/melon reload
```

MelonCore stages and validates all global and module YAML files before swapping live state. If any file fails validation, the reload is rejected, the previous config stays active, and every error (file/key/reason) is shown to you. Malformed YAML files are quarantined to `<file>.broken-<timestamp>` rather than deleted, and `.bak` copies are used for recovery.

## 6. Optional: create a backup

Create a manual timestamped backup of `plugins/MelonCore/` at any time:

```text
/melon backup create
/melon backup list
```

Backups are written to `plugins/MelonCore/backups/` and pruned to `storage.max-backups`. See [TROUBLESHOOTING.md](TROUBLESHOOTING.md) for restore guidance.

## 7. Next steps

- Customize messages in `plugins/MelonCore/messages.yml` (MiniMessage format; theme tokens `<#1B1F24>`, `<#5CE65C>`, `<#34D399>`, `<#FB7185>`, `<#E5E7EB>`, `<#9CA3AF>`).
- Review each module's config in [CONFIGURATION.md](CONFIGURATION.md).
- Open `/melon admin` / `/melon staff` for dashboards (requires their permissions). See [GUI_GUIDE.md](GUI_GUIDE.md).
- Read [MODULES.md](MODULES.md) for what each module does and does not cover.
