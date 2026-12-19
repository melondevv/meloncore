# MelonCore Developer API

MelonCore exposes a public Developer API in the `meloncore-api` Maven module under the package `dev.melondev.meloncore.api`. External plugins should depend **only** on `meloncore-api`; never reference implementation packages (`dev.melondev.meloncore.core.*`, `.modules.*`, `.integrations.*`, `.plugin.*`).

- **API version:** `1.0.0` (`MelonCoreAPI.API_VERSION`)
- **Maven coordinates:** `dev.melondev.meloncore:meloncore-api:1.0.0`
- **Compile/run Java:** 21
- **Server dependency:** Paper API `1.21.1+` (works on supported Paper, Purpur, and Folia versions; check `api.isFolia()` when scheduling)

## Versioning and stability policy (Semantic Versioning)

The public API follows Semantic Versioning (`MAJOR.MINOR.PATCH`):

| Change type | Version bump | Compatibility guarantee |
|---|---|---|
| Breaking change to a public interface, record component, event signature, or documented behavior | `MAJOR` | Not binary compatible with previous major; migration notes required |
| New method/service/event/model additively added | `MINOR` | Existing binaries continue to work; new methods on interfaces may have defaults or be additive |
| Bug fix or internal behavior change with no signature change | `PATCH` | Binary compatible |

Rules:

1. Interfaces under `dev.melondev.meloncore.api.*` are public and binary-compatible within a `MAJOR` version.
2. Implementation classes outside the API package are internal and may change at any time without notice.
3. Events under `dev.melondev.meloncore.api.event` are public; cancellable events implement Bukkit `Cancellable`.
4. `MelonCoreAPI.Holder` is internal bootstrap wiring. External plugins must use `MelonCoreAPI.get()` or `MelonCoreAPI.find()` and never call `Holder.register`/`Holder.unregister`.
5. Register your own plugin with `softdepend: [MelonCore]` (or `depend` if MelonCore is required). You may also obtain the API through Bukkit's `ServicesManager` for `MelonCoreAPI.class`, but `MelonCoreAPI.get()`/`find()` is the documented entry point.

## Obtaining the API

```java
import dev.melondev.meloncore.api.MelonCoreAPI;

// Optional-safe lookup (never throws)
MelonCoreAPI api = MelonCoreAPI.find().orElse(null);

// Required lookup (throws IllegalStateException if MelonCore is disabled/not loaded)
MelonCoreAPI required = MelonCoreAPI.get();
```

`MelonCoreAPI` interface methods:

| Method | Return | Description |
|---|---|---|
| `API_VERSION` | `String` (`"1.0.0"`) | Compile-time API version constant |
| `pluginVersion()` | `String` | Running MelonCore plugin version |
| `apiVersion()` | `String` | API version (defaults to `API_VERSION`) |
| `isFolia()` | `boolean` | Whether the server runs Folia |
| `modules()` | `Collection<MelonModuleInfo>` | All registered modules with live state |
| `module(String id)` | `Optional<MelonModuleInfo>` | Look up one module descriptor by ID |
| `service(Class<T> serviceType)` | `<T> Optional<T>` | Generic service lookup |
| `combat()` | `Optional<CombatService>` | Combat module service |
| `teleport()` | `Optional<TeleportService>` | Teleport module service |
| `kits()` | `Optional<KitService>` | Kits module service |
| `stats()` | `Optional<StatsService>` | Stats module service |
| `customContent()` | `Optional<CustomContentService>` | Custom content module service |
| `restrictions()` | `Optional<RestrictionService>` | Restrictions module service |
| `moderation()` | `Optional<ModerationService>` | Moderation module service |
| `worldRules()` | `Optional<WorldRuleService>` | SMP world rules service |

Optional services are present only when their module is enabled and registered. Always handle `Optional.empty()` gracefully.

## Module descriptors

`dev.melondev.meloncore.api.module.MelonModuleInfo` is an immutable record:

```java
public record MelonModuleInfo(
        String id,
        String displayName,
        String description,
        ModuleState state
)
```

`ModuleState` enum: `REGISTERED`, `LOADED`, `ENABLED`, `DISABLED`, `FAILED`.

```java
api.module("combat").ifPresent(info ->
        getLogger().info(info.id() + " [" + info.state() + "]: " + info.description()));
```

## Services

### `CombatService`

```java
boolean isInCombat(UUID playerId);
Optional<CombatTagSnapshot> getTag(UUID playerId);
void tag(UUID playerId, UUID opponentId, Duration duration, String reason);
void untag(UUID playerId);
boolean isPvpEnabled();
void setPvpEnabled(boolean enabled);
boolean isGraceActive();
long graceRemainingSeconds();
```

`CombatTagSnapshot` record: `(UUID playerId, UUID opponentId, Instant expiresAt, String reason)` with `isExpired(Instant now)` and `remainingSeconds(Instant now)`.

### `TeleportService`

```java
Collection<HomeRecord> homes(UUID playerId);
Optional<HomeRecord> home(UUID playerId, String name);
boolean setHome(UUID playerId, String name, Location location);
boolean deleteHome(UUID playerId, String name);
Collection<WarpRecord> warps();
Optional<WarpRecord> warp(String name);
Optional<Location> spawnLocation();
Optional<Location> lastLocation(UUID playerId);
CompletableFuture<Boolean> teleportSafe(Player player, Location target, String cause);
```

`HomeRecord` record: `(UUID owner, String name, String worldName, double x, double y, double z, float yaw, float pitch, Instant createdAt)`.
`WarpRecord` record: `(String name, String worldName, double x, double y, double z, float yaw, float pitch, String permission, String iconMaterial, Instant createdAt)`.

### `KitService`

```java
Collection<KitSummary> kits();
Optional<KitSummary> kit(String id);
Duration remainingCooldown(UUID playerId, String kitId);
boolean claimKit(Player player, String kitId);
void resetCooldown(UUID playerId, String kitId);
```

`KitSummary` record: `(String id, String displayName, String iconMaterial, Duration cooldown, boolean permissionRequired, int itemCount)`.

### `StatsService`

```java
PlayerStatsSnapshot snapshot(UUID playerId);
List<LeaderboardEntry> top(String metric, int limit);
Collection<AchievementRecord> achievements();
boolean hasAchievement(UUID playerId, String achievementId);
```

- `PlayerStatsSnapshot` record: `(UUID playerId, String lastKnownName, long kills, long deaths, long currentKillStreak, long bestKillStreak, long mobKills, long blocksBroken, long blocksPlaced, long playtimeSeconds, Set<String> unlockedAchievements)` with `kdr()`.
- `LeaderboardEntry` record: `(int rank, UUID playerId, String playerName, String metric, double value)`.
- `AchievementRecord` record: `(String id, String title, String description, String metric, long threshold, String iconMaterial)`.

### `CustomContentService`

```java
Set<String> customItemIds();
Optional<ItemStack> createCustomItem(String id, int amount);
Optional<String> identifyCustomItem(ItemStack item);
ItemStack createGoldenHead(int amount);
Set<String> altarIds();
boolean isOneCraftClaimed(String itemId);
```

### `RestrictionService`

```java
boolean isItemBanned(Material material);
OptionalInt itemLimit(Material material);
boolean isEnchantmentBanned(Enchantment enchantment);
OptionalInt enchantmentLimit(Enchantment enchantment);
boolean isAfk(UUID playerId);
void setAfk(Player player, boolean afk);
```

### `ModerationService`

```java
boolean isVanished(UUID playerId);
boolean isMuted(UUID playerId);
boolean isFrozen(UUID playerId);
Optional<PunishmentRecord> activeMute(UUID playerId);
Optional<PunishmentRecord> activeBan(UUID playerId);
List<PunishmentRecord> history(UUID playerId);
boolean isMaintenanceEnabled();
List<AuditEntry> recentAuditEntries(int limit);
```

- `PunishmentRecord` record: `(String id, Type type, UUID targetId, String targetName, UUID actorId, String actorName, String reason, Instant issuedAt, Instant expiresAt, boolean active, Instant revokedAt, String revokedBy)` with nested enum `Type { BAN, TEMPBAN, MUTE, TEMPMUTE, WARN, KICK }` and `isCurrentlyActive(Instant now)`.
- `AuditEntry` record: `(Instant timestamp, UUID actorId, String actorName, String module, String action, String target, String details)`.

### `WorldRuleService`

```java
boolean isDimensionAllowed(World.Environment environment);
boolean isGracePeriodActive();
long graceRemainingSeconds();
boolean isExplosionAllowed(String worldName, String explosionType);
```

## Events

All events extend `org.bukkit.event.Event` and provide standard `getHandlers()` / static `getHandlerList()`.

| Event | Cancellable | Key accessors | Notes |
|---|---|---|---|
| `MelonCombatTagEvent` | Yes | `getPlayer()`, `getOpponentId()`, `getDuration()`, `setDuration(Duration)`, `getReason()` | Fired when a player is combat-tagged; duration is mutable |
| `MelonTeleportEvent` | Yes | `getPlayer()`, `getFrom()`, `getDestination()`, `setDestination(Location)`, `getCause()` | Location accessors return defensive clones; destination is mutable |
| `MelonKitClaimEvent` | Yes | `getPlayer()`, `getKitId()` | Cancel to block a kit claim |
| `MelonRitualStartEvent` | Yes | `getPlayer()`, `getAltarId()`, `getLocation()` | Location accessor returns a clone |
| `MelonAchievementUnlockEvent` | No | `getPlayerId()`, `getAchievement()` | Fired when an achievement unlocks |
| `MelonPunishmentEvent` | Yes | `getRecord()` | Carries the `PunishmentRecord` for a moderation action |
| `MelonConfigReloadEvent` | No | `isSuccess()`, `getReloadedModules()`, `getErrors()` | Lists are immutable copies |

Always register listeners normally with `getServer().getPluginManager().registerEvents(listener, this)`.

## Threading and Folia rules for API consumers

- API calls that touch players, inventories, entities, or locations should run on the appropriate Folia entity/region thread. Service calls invoked from a player command or event are already on the correct thread; if you call from async code, schedule back appropriately in your own plugin.
- `TeleportService.teleportSafe` returns a `CompletableFuture<Boolean>` and uses asynchronous entity teleport internally. Do not assume the future callback runs on the entity thread; schedule entity/GUI work onto your own platform scheduler when needed.
- Do not call `Bukkit.getScheduler()` or `new BukkitRunnable()` if your plugin supports Folia. Use your own Folia-aware scheduler abstraction and check `api.isFolia()`.
- Services are optional: a disabled module yields `Optional.empty()`. Listeners are only fired by active modules.

## Compiling against the API

Install the API module locally (or depend on your internal Maven repository artifact), then declare it `provided`:

```bash
mvn -pl meloncore-api install
```

```xml
<dependency>
    <groupId>dev.melondev.meloncore</groupId>
    <artifactId>meloncore-api</artifactId>
    <version>1.0.0</version>
    <scope>provided</scope>
</dependency>
<dependency>
    <groupId>io.papermc.paper</groupId>
    <artifactId>paper-api</artifactId>
    <version>1.21.1-R0.1-SNAPSHOT</version>
    <scope>provided</scope>
</dependency>
```

In your plugin's `plugin.yml`, declare MelonCore as optional:

```yaml
softdepend: [MelonCore]
api-version: '1.21'
```

See [EXAMPLES.md](EXAMPLES.md) for complete compiling plugin examples.
