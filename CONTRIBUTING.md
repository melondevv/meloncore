# Contributing to MelonCore

Thanks for helping improve MelonCore. Please read this guide and the architecture contracts before opening a pull request.

## Ground rules

- **Folia is mandatory.** Never call `Bukkit.getScheduler()` or `new BukkitRunnable()`. Use `PlatformScheduler` (`runGlobal`, `runRegion`, `runEntity`, `runAsync`) and `Entity#teleportAsync`. CI enforces this with a static check.
- **No mutating Bukkit API on async threads.** Async work is limited to YAML disk I/O, leaderboard sorting, safe RTP coordinate pre-checks, and opt-in HTTP checks. Serialize snapshots on the owning thread first.
- **YAML only.** All persistence goes through `YamlFileStore` / `PlayerDataRepository`. Never synchronously call `FileConfiguration#save` on server or region threads. Do not add SQLite, MySQL, MongoDB, or other database dependencies.
- **Permissions are strict by default.** Route every command and GUI action through `PermissionService`. Bypass permissions must use `hasExplicitBypass(player, node, allowOpBypass)` and default to `false`.
- **Audit staff actions.** Administrative mutations must record an entry through `AuditLogService`.
- **Clean up state.** Cancel tracked `ScheduledHandle`s, unregister listeners, clear per-player maps on quit, and flush pending data in `onDisable()`.
- **No excluded features.** Teams, Alliances, Team Banks, Land Claims, Territory, Economy, Currency, Player Shops, and Vault integration are out of scope.
- **Clean-room originality.** Do not copy code, structures, or configuration strings from other projects.
- **No mandatory dependencies.** Third-party plugins belong in `meloncore-integrations` behind isolated, absent-safe bridges. Vault is excluded.

## Development setup

Requirements:

- JDK 21 or JDK 25
- Maven 3.9+

```bash
mvn clean verify
```

The reactor builds `meloncore-api`, `meloncore-core`, `meloncore-integrations`, `meloncore-modules`, and `meloncore-plugin`, runs JUnit 5 tests, and produces the standalone JAR at:

```text
meloncore-plugin/target/MelonCore-1.0.0.jar
```

Useful targeted commands:

```bash
mvn -pl meloncore-api test
mvn -pl meloncore-core test
mvn -pl meloncore-modules test
```

## Module contract requirements

Every module implements `dev.melondev.meloncore.core.module.MelonModule`:

- `String id()` — lowercase kebab-case
- `String displayName()`
- `void onLoad(ModuleContext ctx)`
- `void onEnable(ModuleContext ctx)`
- `void onDisable()`
- `ValidationResult validateConfig(YamlConfiguration candidate)`
- `void onReload(YamlConfiguration validated)`

All required tests must cover:

1. Config validation: valid config, malformed values, bounds clamping, rollback safety.
2. Core domain logic: state transitions, cooldowns, expiry, permissions, explicit non-OP bypass.
3. Abuse/security edge cases: invalid arguments, unauthorized actions, concurrent access, quit cleanup.

Compilation must be clean on Java 21 (`--release 21`), and `mvn clean verify` must pass.

See [docs/architecture/MODULE_CONTRACTS.md](docs/architecture/MODULE_CONTRACTS.md) and [docs/architecture/ARCHITECTURE.md](docs/architecture/ARCHITECTURE.md).

## API compatibility

Changes under `dev.melondev.meloncore.api.*` are governed by Semantic Versioning:

- Breaking changes require a major version bump.
- Additive, backwards-compatible changes require a minor bump.
- Bug fixes require a patch bump.
- Internal packages (`dev.melondev.meloncore.core.*`, `.modules.*`, `.integrations.*`, `.plugin.*`) are never exposed in API signatures.

See [docs/api/DEVELOPER_API.md](docs/api/DEVELOPER_API.md).

## Pull request process

1. Branch from `main` using a descriptive branch such as `feat/...`, `fix/...`, `docs/...`, `qa/...`, or `release/...`.
2. Keep changes scoped to your task or module; do not edit unrelated files.
3. Add or update tests and documentation as part of the same pull request.
4. Run `mvn clean verify` locally before pushing.
5. Describe the change, platform/JDK tested, and any migration or permission impact in the PR description.
6. Wait for CI and review before merging. `main` should remain protected.

## Documentation

- Keep commands, permissions, config keys, and API signatures exact.
- Do not claim unsupported platforms/versions or unimplemented features.
- State limitations honestly (YAML-only, scoped defensive checks, excluded features).
- Never include secrets, private keys, `.env` values, or real player data in docs or examples.

## Reporting security issues

Do not open public issues for vulnerabilities. Follow [SECURITY.md](SECURITY.md).

## License

The project has no final public license yet. By contributing, you agree that your contributions may be distributed under the license the owner selects and approves from [docs/LICENSE_OPTIONS.md](docs/LICENSE_OPTIONS.md). Do not add third-party code unless its license is compatible with the selected project license and clearly attributed.
