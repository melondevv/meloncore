package dev.melondev.meloncore.modules.customcontent;

import dev.melondev.meloncore.api.event.MelonRitualStartEvent;
import dev.melondev.meloncore.api.service.CustomContentService;
import dev.melondev.meloncore.core.config.ValidationResult;
import dev.melondev.meloncore.core.gui.ItemBuilder;
import dev.melondev.meloncore.core.module.MelonModule;
import dev.melondev.meloncore.core.module.ModuleContext;
import dev.melondev.meloncore.core.storage.YamlFileStore;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Custom content module providing PDC-tagged custom items, shaped/shapeless recipes, one-craft
 * unique items, region-scheduled altar rituals and PvP golden heads.
 */
public class CustomContentModule implements MelonModule, CustomContentService {

    public static final String MODULE_ID = "custom-content";

    private ModuleContext ctx;
    private volatile boolean enabled;
    private volatile CustomContentSettings settings = CustomContentSettings.defaults();

    private CustomItemRegistry itemRegistry;
    private CustomRecipeRegistry recipeRegistry;
    private OneCraftStore oneCraftStore;
    private AltarRegistry altarRegistry;
    private RitualManager ritualManager;
    private GoldenHeadManager goldenHeadManager;

    private final List<Listener> listeners = new ArrayList<>();
    private boolean commandsRegistered;

    @Override
    public String id() {
        return MODULE_ID;
    }

    @Override
    public String displayName() {
        return "Custom Content";
    }

    @Override
    public String description() {
        return "Custom items, crafting recipes, one-craft uniques, altars, rituals and golden heads";
    }

    @Override
    public void onLoad(ModuleContext ctx) {
        this.ctx = Objects.requireNonNull(ctx, "ctx");
    }

    @Override
    public void onEnable(ModuleContext ctx) {
        this.ctx = Objects.requireNonNull(ctx, "ctx");
        YamlConfiguration config = ctx.config();
        this.settings = CustomContentSettings.fromConfig(config == null ? new YamlConfiguration() : config);

        Path dataDir = ctx.dataDir();
        ensureDataDirectory(dataDir);
        Path itemsFile = dataDir.resolve("custom-items.yml");
        Path recipesFile = dataDir.resolve("recipes.yml");
        Path oneCraftFile = dataDir.resolve("one-craft.yml");
        Path altarsFile = dataDir.resolve("altars.yml");

        YamlFileStore storage = ctx.storage();
        Logger logger = resolveLogger();
        ensureDefaultDataFile(storage, itemsFile, "schema-version: 1\nitems: {}\n");
        ensureDefaultDataFile(storage, recipesFile, "schema-version: 1\nrecipes: {}\n");
        ensureDefaultDataFile(storage, oneCraftFile, "schema-version: 1\nclaims: {}\n");
        ensureDefaultDataFile(storage, altarsFile, "schema-version: 1\naltars: {}\n");

        this.itemRegistry = new CustomItemRegistry(storage, itemsFile, settings.maxCustomItemAmount(), logger);
        this.itemRegistry.load();

        this.recipeRegistry = new CustomRecipeRegistry(storage, recipesFile, itemRegistry, logger);
        this.recipeRegistry.reload(settings);

        this.oneCraftStore = new OneCraftStore(storage, oneCraftFile);
        this.oneCraftStore.load();

        this.altarRegistry = new AltarRegistry(storage, altarsFile, logger);
        this.altarRegistry.load();

        this.goldenHeadManager = new GoldenHeadManager(ctx.scheduler(), new GoldenHeadCooldowns(), settings);
        this.ritualManager = new RitualManager(
                ctx.scheduler(),
                settings.ritualParticleIntervalTicks(),
                this::refundRitual,
                this::completeRitual,
                this::renderRitualParticles
        );

        unregisterListeners();
        registerListeners();
        registerCommands();
        if (ctx.services() != null) {
            ctx.services().register(CustomContentService.class, this);
        }
        enabled = true;
        logger.info("[MelonCore/CustomContent] Loaded " + itemRegistry.ids().size() + " custom item(s), "
                + recipeRegistry.displayDefinitions().size() + " recipe(s), "
                + altarRegistry.ids().size() + " altar(s), "
                + oneCraftStore.claimedIds().size() + " claimed one-craft item(s).");
    }

    @Override
    public void onDisable() {
        enabled = false;
        if (ritualManager != null) {
            ritualManager.cancelAll("module disable", true);
        }
        if (recipeRegistry != null) {
            recipeRegistry.unregisterAll();
        }
        if (goldenHeadManager != null) {
            goldenHeadManager.clearAllCooldowns();
        }
        unregisterListeners();
        if (ctx != null && ctx.services() != null) {
            ctx.services().unregister(CustomContentService.class);
        }
    }

    @Override
    public ValidationResult validateConfig(YamlConfiguration candidate) {
        return CustomContentSettings.validate(candidate);
    }

    @Override
    public void onReload(YamlConfiguration validatedConfig) {
        if (ctx == null) {
            return;
        }
        YamlConfiguration source = validatedConfig != null ? validatedConfig : ctx.config();
        CustomContentSettings updated = CustomContentSettings.fromConfig(source == null ? new YamlConfiguration() : source);
        this.settings = updated;
        if (itemRegistry != null) {
            itemRegistry.setMaxAmount(updated.maxCustomItemAmount());
        }
        if (recipeRegistry != null) {
            recipeRegistry.reload(updated);
        }
        if (goldenHeadManager != null) {
            goldenHeadManager.updateSettings(updated);
        }
        if (ritualManager != null) {
            ritualManager.setParticleIntervalTicks(updated.ritualParticleIntervalTicks());
        }
    }

    // -------------------------------------------------------------------------
    // CustomContentService implementation
    // -------------------------------------------------------------------------

    @Override
    public Set<String> customItemIds() {
        return itemRegistry == null ? Set.of() : itemRegistry.ids();
    }

    @Override
    public Optional<ItemStack> createCustomItem(String id, int amount) {
        return itemRegistry == null ? Optional.empty() : itemRegistry.create(id, amount);
    }

    @Override
    public Optional<String> identifyCustomItem(ItemStack item) {
        return CustomItemRegistry.extractId(item);
    }

    @Override
    public ItemStack createGoldenHead(int amount) {
        return goldenHeadManager != null
                ? goldenHeadManager.createGoldenHead(amount)
                : GoldenHeadManager.createGoldenHeadStack(amount);
    }

    @Override
    public Set<String> altarIds() {
        return altarRegistry == null ? Set.of() : altarRegistry.ids();
    }

    @Override
    public boolean isOneCraftClaimed(String itemId) {
        return itemId != null && oneCraftStore != null && oneCraftStore.isClaimed(itemId);
    }

    // -------------------------------------------------------------------------
    // Internal accessors used by listeners, commands and menus
    // -------------------------------------------------------------------------

    public ModuleContext ctx() {
        return ctx;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public CustomContentSettings settings() {
        return settings;
    }

    public CustomItemRegistry itemRegistry() {
        return itemRegistry;
    }

    public CustomRecipeRegistry recipeRegistry() {
        return recipeRegistry;
    }

    public OneCraftStore oneCraftStore() {
        return oneCraftStore;
    }

    public AltarRegistry altarRegistry() {
        return altarRegistry;
    }

    public RitualManager ritualManager() {
        return ritualManager;
    }

    public GoldenHeadManager goldenHeadManager() {
        return goldenHeadManager;
    }

    // -------------------------------------------------------------------------
    // Altar ritual pipeline
    // -------------------------------------------------------------------------

    public boolean hasRitualPermission(Player player, AltarDefinition altar) {
        if (player == null || altar == null || ctx == null || ctx.permissions() == null) {
            return false;
        }
        if (!ctx.permissions().has(player, "meloncore.ritual.use")) {
            return false;
        }
        if (!altar.permission().isBlank()) {
            return ctx.permissions().has(player, altar.permission());
        }
        if (settings.requireSpecificRitualPermission()) {
            return ctx.permissions().has(player, "meloncore.ritual." + altar.id());
        }
        return true;
    }

    /**
     * Validates permissions, conflicts and exact ingredients before consuming anything, fires
     * the cancellable {@link MelonRitualStartEvent}, then consumes atomically and starts the
     * region-scheduled ritual.
     */
    public void tryStartRitual(Player player, AltarDefinition altar, Location blockLocation) {
        if (!enabled || player == null || altar == null || blockLocation == null || ritualManager == null) {
            return;
        }
        if (altar.ingredients().isEmpty()) {
            send(player, "<prefix><#FB7185>This altar has no configured ingredients yet. Ask an administrator to configure it.");
            return;
        }
        if (!hasRitualPermission(player, altar)) {
            send(player, "<prefix><#FB7185>You lack permission to use the <#E5E7EB>" + altar.id() + " <#FB7185>altar.");
            playErrorSound(player);
            return;
        }
        if (ritualManager.isActive(altar.id())) {
            send(player, "<prefix><#FBBF24>A ritual is already in progress at <#E5E7EB>" + altar.id() + "<#FBBF24>.");
            return;
        }
        if (ritualManager.hasActiveForPlayer(player.getUniqueId())) {
            send(player, "<prefix><#FBBF24>You are already participating in another ritual.");
            return;
        }

        Map<Material, Integer> required = IngredientVerifier.aggregate(altar.ingredients());
        Map<Material, Integer> available = IngredientVerifier.countStacks(player.getInventory().getContents());
        Map<Material, Integer> missing = IngredientVerifier.missing(available, required);
        if (!missing.isEmpty()) {
            StringBuilder text = new StringBuilder();
            for (Map.Entry<Material, Integer> entry : missing.entrySet()) {
                if (text.length() > 0) {
                    text.append(" <#9CA3AF>| ");
                }
                text.append("<#E5E7EB>").append(entry.getKey().name()).append(" <#FB7185>x").append(entry.getValue());
            }
            send(player, "<prefix><#FB7185>Missing ingredients: " + text);
            playErrorSound(player);
            return;
        }

        if (Bukkit.getServer() != null) {
            MelonRitualStartEvent startEvent = new MelonRitualStartEvent(player, altar.id(), blockLocation);
            Bukkit.getPluginManager().callEvent(startEvent);
            if (startEvent.isCancelled()) {
                return;
            }
        }

        Map<Material, Integer> consumed = IngredientVerifier.consume(player.getInventory(), required);
        if (consumed.isEmpty()) {
            send(player, "<prefix><#FB7185>Your inventory changed before the ritual could start.");
            return;
        }
        RitualSession session = ritualManager.start(player.getUniqueId(), altar, blockLocation, consumed);
        if (session == null) {
            refundRitual(player.getUniqueId(), consumed, blockLocation);
            send(player, "<prefix><#FBBF24>That altar is already busy.");
            return;
        }
        send(player, "<prefix><#5CE65C>Ritual started at <#E5E7EB>" + altar.id()
                + "<#5CE65C>. Hold your ground for <#E5E7EB>" + altar.durationSeconds() + "s<#5CE65C>.");
    }

    private void refundRitual(UUID playerId, Map<Material, Integer> items, Location location) {
        if (items == null || items.isEmpty()) {
            return;
        }
        List<ItemStack> stacks = toStacks(items);
        Player player = Bukkit.getPlayer(playerId);
        boolean pluginActive = ctx != null && ctx.plugin() != null && ctx.plugin().isEnabled();
        if (player != null && player.isOnline() && pluginActive && ctx.scheduler() != null) {
            dev.melondev.meloncore.core.scheduler.ScheduledHandle handle =
                    ctx.scheduler().runEntity(player, () -> deliverToPlayer(player, stacks, location),
                            () -> dropAtLocationSafe(stacks, location));
            if (handle != dev.melondev.meloncore.core.scheduler.ScheduledHandle.NOOP) {
                return;
            }
        }
        dropAtLocationSafe(stacks, location);
    }

    private void dropAtLocationSafe(List<ItemStack> stacks, Location location) {
        if (location == null || location.getWorld() == null) {
            return;
        }
        boolean pluginActive = ctx != null && ctx.plugin() != null && ctx.plugin().isEnabled();
        if (pluginActive && ctx.scheduler() != null) {
            ctx.scheduler().runRegion(location, () -> {
                World world = location.getWorld();
                if (world != null) {
                    for (ItemStack stack : stacks) {
                        world.dropItemNaturally(location, stack);
                    }
                }
            });
            return;
        }
        immediateRefund(null, stacks, location);
    }

    private void immediateRefund(Player player, List<ItemStack> stacks, Location fallback) {
        if (player != null && player.isOnline()) {
            try {
                Map<Integer, ItemStack> leftovers = player.getInventory().addItem(stacks.toArray(new ItemStack[0]));
                World world = player.getWorld();
                if (world != null) {
                    for (ItemStack leftover : leftovers.values()) {
                        world.dropItemNaturally(player.getLocation(), leftover);
                    }
                }
                return;
            } catch (Throwable ignored) {
                // Fall through to dropping at the altar location
            }
        }
        World world = fallback == null ? null : fallback.getWorld();
        if (world != null) {
            for (ItemStack stack : stacks) {
                world.dropItemNaturally(fallback, stack);
            }
        }
    }

    private void deliverToPlayer(Player player, List<ItemStack> stacks, Location fallback) {
        Map<Integer, ItemStack> leftovers = player.getInventory().addItem(stacks.toArray(new ItemStack[0]));
        if (leftovers.isEmpty()) {
            return;
        }
        World world = player.getWorld();
        if (world != null) {
            for (ItemStack leftover : leftovers.values()) {
                world.dropItemNaturally(player.getLocation(), leftover);
            }
        } else if (fallback != null && fallback.getWorld() != null) {
            for (ItemStack leftover : leftovers.values()) {
                fallback.getWorld().dropItemNaturally(fallback, leftover);
            }
        }
    }

    private static List<ItemStack> toStacks(Map<Material, Integer> items) {
        List<ItemStack> stacks = new ArrayList<>();
        for (Map.Entry<Material, Integer> entry : items.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null || entry.getValue() <= 0) {
                continue;
            }
            int remaining = entry.getValue();
            int maxStack = Math.max(1, Math.min(64, entry.getKey().getMaxStackSize()));
            while (remaining > 0) {
                int chunk = Math.min(maxStack, remaining);
                stacks.add(new ItemStack(entry.getKey(), chunk));
                remaining -= chunk;
            }
        }
        return stacks;
    }

    private void completeRitual(AltarDefinition altar, UUID playerId, Location location) {
        if (!enabled || altar == null || location == null) {
            return;
        }
        ItemStack reward = buildReward(altar);
        if (reward != null) {
            Player player = Bukkit.getPlayer(playerId);
            if (player != null && player.isOnline() && ctx != null && ctx.scheduler() != null) {
                ctx.scheduler().runEntity(player, () -> deliverToPlayer(player, List.of(reward), location));
            } else {
                dropAtLocation(location, reward);
            }
        }
        if (altar.broadcast() && settings.ritualBroadcast()) {
            broadcastRitualCompletion(altar, playerId, location);
        }
    }

    private ItemStack buildReward(AltarDefinition altar) {
        AltarDefinition.Reward reward = altar.reward();
        if (reward.isCustom()) {
            Optional<ItemStack> custom = itemRegistry == null
                    ? Optional.empty()
                    : itemRegistry.create(reward.customItemId(), reward.amount());
            if (custom.isEmpty()) {
                resolveLogger().warning("[MelonCore/CustomContent] Altar '" + altar.id()
                        + "' references unknown custom reward item '" + reward.customItemId() + "'.");
                return null;
            }
            return custom.get();
        }
        if (MaterialChecks.isAirLike(reward.material())) {
            return null;
        }
        return new ItemStack(reward.material(), Math.max(1, Math.min(64, reward.amount())));
    }

    private void dropAtLocation(Location location, ItemStack stack) {
        if (location == null || stack == null) {
            return;
        }
        if (ctx != null && ctx.scheduler() != null) {
            ctx.scheduler().runRegion(location, () -> {
                World world = location.getWorld();
                if (world != null) {
                    world.dropItemNaturally(location, stack);
                }
            });
            return;
        }
        World world = location.getWorld();
        if (world != null) {
            world.dropItemNaturally(location, stack);
        }
    }

    private void broadcastRitualCompletion(AltarDefinition altar, UUID playerId, Location location) {
        if (Bukkit.getServer() == null) {
            return;
        }
        Player completedBy = playerId == null ? null : Bukkit.getPlayer(playerId);
        String name = completedBy == null ? "A player" : completedBy.getName();
        Component message = parseComponent("<prefix><#5CE65C>Ritual complete! <#E5E7EB>" + name
                + " <#9CA3AF>completed the <#5CE65C>" + altar.id() + " <#9CA3AF>ritual.");
        World world = location.getWorld();
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (ctx != null && ctx.scheduler() != null) {
                ctx.scheduler().runEntity(online, () -> {
                    if (world != null && online.getWorld() != null && !online.getWorld().equals(world)) {
                        return;
                    }
                    online.sendMessage(message);
                    online.playSound(online.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.0f);
                });
            }
        }
    }

    private void renderRitualParticles(Location location, Color color, double progress) {
        if (location == null) {
            return;
        }
        World world = location.getWorld();
        if (world == null) {
            return;
        }
        Location center = location.clone().add(0.5, 1.0, 0.5);
        int points = 12;
        for (int i = 0; i < points; i++) {
            double angle = (Math.PI * 2.0 * i / points) + (progress * Math.PI * 4.0);
            double radius = 0.9;
            double y = Math.sin(progress * Math.PI * 6.0) * 0.25;
            Location point = center.clone().add(Math.cos(angle) * radius, y, Math.sin(angle) * radius);
            world.spawnParticle(Particle.DUST, point, 1, 0.0, 0.0, 0.0, 0.0,
                    new Particle.DustOptions(color == null ? Color.fromRGB(0x5CE65C) : color, 1.1f));
        }
        world.spawnParticle(Particle.END_ROD, center, 2, 0.25, 0.15, 0.25, 0.01);
    }

    // -------------------------------------------------------------------------
    // One-craft announcements and item delivery helpers
    // -------------------------------------------------------------------------

    public void handleOneCraftDenied(Player player, String oneCraftId) {
        if (player == null) {
            return;
        }
        send(player, "<prefix><#FB7185><#E5E7EB>" + oneCraftId + " <#FB7185>has already been crafted and cannot be crafted again.");
        playErrorSound(player);
    }

    public void announceOneCraftClaim(String oneCraftId, Player claimer) {
        CustomContentSettings active = settings;
        String titleText = (active.oneCraftTitle() == null ? CustomContentSettings.DEFAULT_TITLE : active.oneCraftTitle())
                .replace("<item>", oneCraftId);
        String subtitleText = (active.oneCraftSubtitle() == null ? CustomContentSettings.DEFAULT_SUBTITLE : active.oneCraftSubtitle())
                .replace("<item>", oneCraftId);
        Component title = parseComponent(titleText);
        Component subtitle = parseComponent(subtitleText);
        Title.Times times = Title.Times.times(Duration.ofMillis(250), Duration.ofSeconds(3), Duration.ofMillis(500));
        Sound sound = resolveSound(active.oneCraftSound());

        if (active.oneCraftBroadcast() && Bukkit.getServer() != null) {
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (ctx != null && ctx.scheduler() != null) {
                    ctx.scheduler().runEntity(online, () -> {
                        online.showTitle(Title.title(title, subtitle, times));
                        online.playSound(online.getLocation(), sound, 0.9f, 1.0f);
                    });
                }
            }
            return;
        }
        if (claimer != null && claimer.isOnline()) {
            claimer.showTitle(Title.title(title, subtitle, times));
            claimer.playSound(claimer.getLocation(), sound, 0.9f, 1.0f);
        }
    }

    public void giveOrDrop(Player target, ItemStack item) {
        if (target == null || item == null || MaterialChecks.isAirLike(item.getType())) {
            return;
        }
        boolean pluginActive = ctx != null && ctx.plugin() != null && ctx.plugin().isEnabled();
        if (pluginActive && ctx.scheduler() != null) {
            ctx.scheduler().runEntity(target, () -> deliverToPlayer(target, List.of(item.clone()), null));
        } else {
            deliverToPlayer(target, List.of(item.clone()), null);
        }
    }

    // -------------------------------------------------------------------------
    // Menus, messaging and audit helpers
    // -------------------------------------------------------------------------

    public void openItemsMenu(Player player) {
        if (!enabled || ctx == null || ctx.gui() == null) {
            send(player, "<prefix><#FB7185>The custom-content module is currently disabled.");
            return;
        }
        CustomItemsMenu menu = new CustomItemsMenu(ctx.messages(), ctx.gui(), "meloncore.custom.admin", this::buildMenuEntries);
        ctx.gui().open(player, menu);
    }

    public void openAltarsMenu(Player player) {
        if (!enabled || ctx == null || ctx.gui() == null) {
            send(player, "<prefix><#FB7185>The custom-content module is currently disabled.");
            return;
        }
        ctx.gui().open(player, new AltarsMenu(this));
    }

    private List<CustomItemsMenu.Entry> buildMenuEntries() {
        List<CustomItemsMenu.Entry> entries = new ArrayList<>();
        if (itemRegistry != null) {
            for (CustomItemDefinition definition : itemRegistry.definitions()) {
                ItemStack icon = itemRegistry.build(definition, 1).orElseGet(() ->
                        ItemBuilder.of(Material.PAPER).name(ctx.messages(), "<#E5E7EB>" + definition.id()).build());
                entries.add(new CustomItemsMenu.Entry("custom item " + definition.id(), icon, viewer -> {
                    Optional<ItemStack> copy = itemRegistry.create(definition.id(), 1);
                    if (copy.isPresent()) {
                        giveOrDrop(viewer, copy.get());
                        send(viewer, "<prefix><#5CE65C>Received one <#E5E7EB>" + definition.id() + "<#5CE65C>.");
                    }
                }));
            }
        }
        if (recipeRegistry != null) {
            for (CustomRecipeDefinition definition : recipeRegistry.displayDefinitions()) {
                entries.add(new CustomItemsMenu.Entry("recipe " + definition.id(), buildRecipeIcon(definition), null));
            }
        }
        return entries;
    }

    private ItemStack buildRecipeIcon(CustomRecipeDefinition definition) {
        ItemStack icon = null;
        if (definition.result().isCustom()) {
            if (itemRegistry != null) {
                icon = itemRegistry.create(definition.result().customItemId(), definition.result().amount()).orElse(null);
            }
        } else {
            icon = new ItemStack(definition.result().material(), Math.min(64, definition.result().amount()));
        }
        if (icon == null) {
            icon = ItemBuilder.of(Material.CRAFTING_TABLE)
                    .name(ctx.messages(), "<#5CE65C>Recipe: <#E5E7EB>" + definition.id())
                    .build();
        }
        ItemMeta meta = icon.getItemMeta();
        if (meta == null) {
            return icon;
        }
        List<Component> lore = new ArrayList<>();
        if (meta.lore() != null) {
            lore.addAll(meta.lore());
        }
        lore.add(parseComponent("<#9CA3AF>Recipe: <#E5E7EB>" + definition.id()));
        lore.add(parseComponent("<#9CA3AF>Type: <#E5E7EB>" + definition.type().name()
                + (definition.builtin() ? " <#9CA3AF>(classic)" : "")));
        if (definition.type() == CustomRecipeDefinition.RecipeType.SHAPED) {
            for (String row : definition.shape()) {
                lore.add(parseComponent("<#E5E7EB>  " + row));
            }
            for (Map.Entry<Character, Material> entry : definition.shapedIngredients().entrySet()) {
                lore.add(parseComponent("<#9CA3AF>  " + entry.getKey() + " <#E5E7EB>= " + entry.getValue().name()));
            }
        } else {
            for (CustomRecipeDefinition.Ingredient ingredient : definition.shapelessIngredients()) {
                lore.add(parseComponent("<#9CA3AF>  • <#E5E7EB>" + ingredient.material().name() + " x" + ingredient.amount()));
            }
        }
        if (definition.isOneCraft()) {
            lore.add(parseComponent("<#FBBF24>One-craft unique item (claimed once per server)"));
        }
        meta.lore(lore);
        icon.setItemMeta(meta);
        return icon;
    }

    public void send(CommandSender sender, String miniMessageText) {
        if (sender == null) {
            return;
        }
        if (ctx != null && ctx.messages() != null) {
            ctx.messages().sendRaw(sender, miniMessageText, Map.of());
        } else {
            sender.sendMessage(miniMessageText);
        }
    }

    public void audit(CommandSender sender, String action, String target, String details) {
        if (sender == null || ctx == null || ctx.auditLog() == null) {
            return;
        }
        UUID actorId = sender instanceof Player player ? player.getUniqueId() : null;
        ctx.auditLog().record(actorId, sender.getName(), MODULE_ID, action, target, details);
    }

    private Component parseComponent(String miniMessageText) {
        if (ctx != null && ctx.messages() != null) {
            return ctx.messages().parse(miniMessageText);
        }
        return MiniMessage.miniMessage().deserialize(miniMessageText)
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private void playErrorSound(Player player) {
        if (player != null && Bukkit.getServer() != null) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
        }
    }

    private Sound resolveSound(String raw) {
        if (raw == null || raw.isBlank()) {
            return Sound.UI_TOAST_CHALLENGE_COMPLETE;
        }
        String trimmed = raw.trim().toLowerCase(Locale.ROOT);
        NamespacedKey key = trimmed.contains(":")
                ? NamespacedKey.fromString(trimmed)
                : new NamespacedKey("minecraft", trimmed);
        if (key == null) {
            return Sound.UI_TOAST_CHALLENGE_COMPLETE;
        }
        Registry<Sound> registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.SOUND_EVENT);
        Sound sound = registry.get(key);
        return sound == null ? Sound.UI_TOAST_CHALLENGE_COMPLETE : sound;
    }

    // -------------------------------------------------------------------------
    // Lifecycle plumbing
    // -------------------------------------------------------------------------

    private void registerListeners() {
        List<Listener> created = List.of(
                new CustomCraftListener(this),
                new AltarListener(this),
                new GoldenHeadListener(this)
        );
        for (Listener listener : created) {
            ctx.registerListener(listener);
            listeners.add(listener);
        }
    }

    private void unregisterListeners() {
        for (Listener listener : listeners) {
            try {
                HandlerList.unregisterAll(listener);
            } catch (Throwable ignored) {
                // Best-effort cleanup
            }
        }
        listeners.clear();
    }

    private void registerCommands() {
        if (commandsRegistered || ctx == null || ctx.commands() == null) {
            return;
        }
        ctx.commands().registerSubCommand(new CustomCommand(this));
        ctx.commands().registerSubCommand(new AltarCommand(this));
        ctx.commands().registerStandalone(new RitualCommand(this));
        ctx.commands().registerStandalone(new GoldenHeadCommand(this));
        commandsRegistered = true;
    }

    private void ensureDataDirectory(Path dataDir) {
        try {
            Files.createDirectories(dataDir);
        } catch (IOException ex) {
            resolveLogger().warning("[MelonCore/CustomContent] Could not create data directory " + dataDir + ": " + ex.getMessage());
        }
    }

    private void ensureDefaultDataFile(YamlFileStore storage, Path file, String defaultContent) {
        if (Files.exists(file)) {
            return;
        }
        try {
            storage.saveStringAsync(file, defaultContent);
        } catch (RuntimeException ex) {
            resolveLogger().warning("[MelonCore/CustomContent] Could not initialize " + file.getFileName() + ": " + ex.getMessage());
        }
    }

    private Logger resolveLogger() {
        if (ctx != null && ctx.logger() != null) {
            return ctx.logger();
        }
        return Logger.getLogger("MelonCore-CustomContent");
    }
}
