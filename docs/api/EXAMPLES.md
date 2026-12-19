# Developer API Examples

These examples compile against `meloncore-api:1.0.0` and `paper-api:1.21.1-R0.1-SNAPSHOT` on Java 21 (`--release 21`). They use only documented public API types (`dev.melondev.meloncore.api.*`).

## Example plugin setup

### `plugin.yml`

```yaml
name: MelonCoreExample
version: '1.0.0'
main: dev.melondev.example.ExamplePlugin
api-version: '1.21'
softdepend: [MelonCore]
commands:
  examplekit:
    description: Claim the starter kit through the MelonCore API
    usage: /examplekit
    permission: example.kit
  examplehome:
    description: Set or teleport to a home through the MelonCore API
    usage: /examplehome [name] [set]
    permission: example.home
```

### `ExamplePlugin.java`

```java
package dev.melondev.example;

import dev.melondev.meloncore.api.MelonCoreAPI;
import org.bukkit.plugin.java.JavaPlugin;

public final class ExamplePlugin extends JavaPlugin {

    private MelonCoreAPI api;

    @Override
    public void onEnable() {
        this.api = MelonCoreAPI.find().orElse(null);
        if (this.api == null) {
            getLogger().warning("MelonCore is not installed or not loaded; examples disabled.");
            return;
        }

        getLogger().info("Connected to MelonCore " + api.pluginVersion()
                + " (API " + api.apiVersion() + ", Folia=" + api.isFolia() + ")");

        getServer().getPluginManager().registerEvents(new ExampleListener(), this);
        if (getCommand("examplekit") != null) {
            getCommand("examplekit").setExecutor(new ExampleKitCommand(this));
        }
        if (getCommand("examplehome") != null) {
            getCommand("examplehome").setExecutor(new ExampleHomeCommand(this));
        }
    }

    public MelonCoreAPI api() {
        return api;
    }
}
```

## Example 1: Listen to API events

`ExampleListener.java` listens to combat tagging, teleports, kit claims, rituals, achievements, punishments, and config reloads.

```java
package dev.melondev.example;

import dev.melondev.meloncore.api.event.MelonAchievementUnlockEvent;
import dev.melondev.meloncore.api.event.MelonCombatTagEvent;
import dev.melondev.meloncore.api.event.MelonConfigReloadEvent;
import dev.melondev.meloncore.api.event.MelonKitClaimEvent;
import dev.melondev.meloncore.api.event.MelonPunishmentEvent;
import dev.melondev.meloncore.api.event.MelonRitualStartEvent;
import dev.melondev.meloncore.api.event.MelonTeleportEvent;
import dev.melondev.meloncore.api.model.AchievementRecord;
import dev.melondev.meloncore.api.model.PunishmentRecord;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.time.Duration;

public final class ExampleListener implements Listener {

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onCombatTag(MelonCombatTagEvent event) {
        // Extend custom-tagged fights by 5 seconds, capped at 30 seconds.
        if ("crystal-pvp".equals(event.getReason())) {
            Duration extended = event.getDuration().plusSeconds(5);
            if (extended.compareTo(Duration.ofSeconds(30)) > 0) {
                extended = Duration.ofSeconds(30);
            }
            event.setDuration(extended);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(MelonTeleportEvent event) {
        // Block non-staff teleports into a world named "arena" when teleporting via a warp.
        if ("warp".equals(event.getCause())
                && !event.getPlayer().hasPermission("example.teleport.arena")
                && event.getDestination().getWorld() != null
                && "arena".equals(event.getDestination().getWorld().getName())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onKitClaim(MelonKitClaimEvent event) {
        // Prevent players without permission from claiming a vip kit.
        if ("vip".equalsIgnoreCase(event.getKitId())
                && !event.getPlayer().hasPermission("example.kit.vip")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onRitualStart(MelonRitualStartEvent event) {
        // Example: cancel a ritual if it starts in a world named "creative".
        if ("creative".equals(event.getLocation().getWorld().getName())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onAchievementUnlock(MelonAchievementUnlockEvent event) {
        AchievementRecord achievement = event.getAchievement();
        event.getPlayerId(); // UUID of the player who unlocked it
        // Your own announcement/logging logic here using achievement.id()/title().
    }

    @EventHandler(ignoreCancelled = true)
    public void onPunishment(MelonPunishmentEvent event) {
        PunishmentRecord record = event.getRecord();
        if (record.type() == PunishmentRecord.Type.BAN && record.targetId() != null) {
            // Your own external notification logic here.
        }
    }

    @EventHandler
    public void onConfigReload(MelonConfigReloadEvent event) {
        if (!event.isSuccess()) {
            // event.getErrors() contains the validation errors; previous config stayed active.
        }
    }
}
```

## Example 2: Use kits, combat, stats, and moderation services

`ExampleKitCommand.java` claims a kit with cooldown checks and reads combat/stats/moderation state.

```java
package dev.melondev.example;

import dev.melondev.meloncore.api.MelonCoreAPI;
import dev.melondev.meloncore.api.model.PlayerStatsSnapshot;
import dev.melondev.meloncore.api.service.CombatService;
import dev.melondev.meloncore.api.service.KitService;
import dev.melondev.meloncore.api.service.StatsService;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;

public final class ExampleKitCommand implements CommandExecutor {

    private final ExamplePlugin plugin;

    public ExampleKitCommand(ExamplePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Player only.");
            return true;
        }

        MelonCoreAPI api = plugin.api();
        if (api == null) {
            player.sendMessage("MelonCore is not available.");
            return true;
        }

        // Combat tagging check via CombatService (optional because the combat module can be disabled)
        CombatService combat = api.combat().orElse(null);
        if (combat != null && combat.isInCombat(player.getUniqueId())) {
            player.sendMessage("You cannot claim a kit while in combat.");
            return true;
        }

        // Kit claim via KitService
        KitService kits = api.kits().orElse(null);
        if (kits == null) {
            player.sendMessage("The kits module is not enabled.");
            return true;
        }

        String kitId = "starter";
        Duration remaining = kits.remainingCooldown(player.getUniqueId(), kitId);
        if (!remaining.isZero()) {
            player.sendMessage("Starter kit cooldown: " + remaining.toSeconds() + "s");
            return true;
        }

        boolean claimed = kits.claimKit(player, kitId);
        player.sendMessage(claimed ? "Starter kit claimed!" : "Could not claim kit (missing permission or full inventory).");

        // Stats snapshot via StatsService
        StatsService stats = api.stats().orElse(null);
        if (stats != null) {
            PlayerStatsSnapshot snapshot = stats.snapshot(player.getUniqueId());
            player.sendMessage("K/D: " + snapshot.kills() + "/" + snapshot.deaths()
                    + " (KDR " + String.format("%.2f", snapshot.kdr()) + ")");
        }

        // Moderation checks
        api.moderation().ifPresent(moderation -> {
            if (moderation.isMuted(player.getUniqueId())) {
                player.sendMessage("Note: you are currently muted.");
            }
        });

        return true;
    }
}
```

## Example 3: Homes and safe teleports with `TeleportService`

This command lists/sets a home and teleports using the API. It runs from a player command, so it is on the player's entity thread.

```java
package dev.melondev.example;

import dev.melondev.meloncore.api.MelonCoreAPI;
import dev.melondev.meloncore.api.model.HomeRecord;
import dev.melondev.meloncore.api.service.TeleportService;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

public final class ExampleHomeCommand implements CommandExecutor {

    private final ExamplePlugin plugin;

    public ExampleHomeCommand(ExamplePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Player only.");
            return true;
        }

        MelonCoreAPI api = plugin.api();
        if (api == null) {
            player.sendMessage("MelonCore is not available.");
            return true;
        }

        TeleportService teleport = api.teleport().orElse(null);
        if (teleport == null) {
            player.sendMessage("The teleport module is not enabled.");
            return true;
        }

        String name = args.length > 0 ? args[0].toLowerCase() : "home";

        if (args.length >= 2 && "set".equalsIgnoreCase(args[1])) {
            Location loc = player.getLocation();
            boolean saved = teleport.setHome(player.getUniqueId(), name, loc);
            player.sendMessage(saved ? "Home '" + name + "' saved." : "Could not save home.");
            return true;
        }

        HomeRecord home = teleport.home(player.getUniqueId(), name).orElse(null);
        if (home == null) {
            player.sendMessage("Home '" + name + "' does not exist.");
            return true;
        }

        Location target;
        if (home.worldName().equals(player.getWorld().getName())) {
            target = new Location(player.getWorld(), home.x(), home.y(), home.z(), home.yaw(), home.pitch());
        } else {
            target = teleport.spawnLocation().orElse(player.getLocation());
        }

        teleport.teleportSafe(player, target, "example-home").thenAccept(success ->
                plugin.getLogger().info("Teleport result for " + player.getName() + ": " + success));

        return true;
    }
}
```

Register the command in `ExamplePlugin#onEnable()`:

```java
if (getCommand("examplehome") != null) {
    getCommand("examplehome").setExecutor(new ExampleHomeCommand(this));
}
```

## Example 4: Custom items, golden heads, and restrictions

```java
import dev.melondev.meloncore.api.MelonCoreAPI;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Optional;
import java.util.OptionalInt;

public final class ExampleItems {

    public static void giveExampleItems(Player player) {
        MelonCoreAPI api = MelonCoreAPI.get();

        // Custom content (module must be enabled)
        api.customContent().ifPresent(content -> {
            Optional<ItemStack> custom = content.createCustomItem("example-blade", 1);
            custom.ifPresent(item -> player.getInventory().addItem(item));

            ItemStack goldenHead = content.createGoldenHead(1);
            player.getInventory().addItem(goldenHead);

            // Identify a custom item
            Optional<String> id = content.identifyCustomItem(goldenHead);
            if (id.isPresent()) {
                player.sendMessage("Item id: " + id.get());
            }
        });

        // Restrictions (module must be enabled)
        api.restrictions().ifPresent(restrictions -> {
            if (restrictions.isItemBanned(Material.DIAMOND_SWORD)) {
                player.sendMessage("Diamond swords are restricted.");
            }
            OptionalInt limit = restrictions.itemLimit(Material.ENDER_PEARL);
            if (limit.isPresent()) {
                player.sendMessage("Ender pearl limit: " + limit.getAsInt());
            }
            if (restrictions.isEnchantmentBanned(Enchantment.SHARPNESS)) {
                player.sendMessage("Sharpness is restricted.");
            }
            if (restrictions.isAfk(player.getUniqueId())) {
                player.sendMessage("You are currently AFK.");
            }
            restrictions.setAfk(player, false);
        });
    }
}
```

## Example 5: World rules and audit log

```java
import dev.melondev.meloncore.api.MelonCoreAPI;
import dev.melondev.meloncore.api.model.AuditEntry;
import dev.melondev.meloncore.api.service.ModerationService;
import dev.melondev.meloncore.api.service.WorldRuleService;
import org.bukkit.World;

import java.util.List;

public final class ExampleRules {

    public static void printStatus() {
        MelonCoreAPI api = MelonCoreAPI.get();

        WorldRuleService rules = api.worldRules().orElse(null);
        if (rules != null) {
            boolean netherAllowed = rules.isDimensionAllowed(World.Environment.NETHER);
            boolean grace = rules.isGracePeriodActive();
            long graceSeconds = rules.graceRemainingSeconds();
            boolean tntAllowed = rules.isExplosionAllowed("world", "tnt");
            System.out.println("nether=" + netherAllowed + " grace=" + grace + "s=" + graceSeconds + " tnt=" + tntAllowed);
        }

        ModerationService moderation = api.moderation().orElse(null);
        if (moderation != null && moderation.isMaintenanceEnabled()) {
            List<AuditEntry> recent = moderation.recentAuditEntries(20);
            for (AuditEntry entry : recent) {
                System.out.println(entry.timestamp() + " | " + entry.actorName() + " | "
                        + entry.module() + "/" + entry.action() + " -> " + entry.target());
            }
        }
    }
}
```

## Example 6: Generic service lookup and module state

```java
import dev.melondev.meloncore.api.MelonCoreAPI;
import dev.melondev.meloncore.api.module.MelonModuleInfo;
import dev.melondev.meloncore.api.module.ModuleState;
import dev.melondev.meloncore.api.service.CombatService;

public final class ExampleModuleCheck {

    public static boolean combatReady() {
        MelonCoreAPI api = MelonCoreAPI.find().orElse(null);
        if (api == null) {
            return false;
        }

        boolean enabled = api.module("combat")
                .map(MelonModuleInfo::state)
                .map(state -> state == ModuleState.ENABLED)
                .orElse(false);

        return enabled && api.service(CombatService.class).isPresent();
    }
}
```

## Compiling the examples

Install the local API artifact, then include it as `provided`:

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

Notes:

- All service calls are optional-safe through `Optional`; a disabled module returns `Optional.empty()`.
- Do not call Bukkit inventory/entity APIs from async callbacks (for example inside `teleportSafe(...).thenAccept(...)`); schedule back onto your Folia-aware scheduler first.
- See [DEVELOPER_API.md](DEVELOPER_API.md) for exact signatures and the SemVer stability policy.
