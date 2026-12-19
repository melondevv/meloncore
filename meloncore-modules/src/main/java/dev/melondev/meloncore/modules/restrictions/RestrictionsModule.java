package dev.melondev.meloncore.modules.restrictions;

import dev.melondev.meloncore.api.service.RestrictionService;
import dev.melondev.meloncore.core.config.ValidationResult;
import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.module.MelonModule;
import dev.melondev.meloncore.core.module.ModuleContext;
import dev.melondev.meloncore.core.scheduler.ScheduledHandle;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Restrictions module: unified item/enchantment/potion policy engine, item cooldowns,
 * AFK detection &amp; protection, custom death messages/effects and drop/XP quality of life.
 */
public final class RestrictionsModule implements MelonModule, RestrictionService {

    public static final String ID = "restrictions";
    public static final String ADMIN_PERMISSION = "meloncore.restrictions.admin";
    public static final String AFK_PERMISSION = "meloncore.afk.use";

    private final AfkTracker afkTracker;
    private volatile RestrictionsConfig config = RestrictionsConfig.defaults();
    private volatile RestrictionsEngine engine = new RestrictionsEngine(config);
    private volatile ModuleContext ctx;
    private volatile boolean active;
    private volatile ScheduledHandle afkTask;
    private volatile ScheduledHandle auditTask;
    private boolean afkCommandRegistered;

    public RestrictionsModule() {
        this(System::currentTimeMillis);
    }

    RestrictionsModule(LongSupplier clock) {
        this.afkTracker = new AfkTracker(Objects.requireNonNull(clock, "clock"));
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String displayName() {
        return "Restrictions";
    }

    @Override
    public String description() {
        return "Item/enchant/potion policy engine, cooldowns, AFK protection, death messages, and drop QoL.";
    }

    @Override
    public void onEnable(ModuleContext context) {
        Objects.requireNonNull(context, "context");
        this.ctx = context;
        YamlConfiguration current = context.config();
        applyRuntime(RestrictionsConfig.from(current != null ? current : new YamlConfiguration()));
        this.active = true;

        context.registerListener(new ItemPolicyListener(this));
        context.registerListener(new CooldownListener(this));
        context.registerListener(new AfkListener(this));
        context.registerListener(new DeathListener(this));
        context.registerListener(new DropListener(this));

        context.services().register(RestrictionService.class, this);
        if (context.commands() != null) {
            context.commands().registerSubCommand(new RestrictCommand(this));
            if (!afkCommandRegistered) {
                context.commands().registerStandalone(new AfkCommand(this));
                afkCommandRegistered = true;
            }
        }
        startTasks();
    }

    @Override
    public void onDisable() {
        this.active = false;
        cancelTasks();
        afkTracker.clearAll();
        ModuleContext current = this.ctx;
        if (current != null) {
            if (current.services() != null) {
                current.services().unregister(RestrictionService.class);
            }
            if (current.commands() != null) {
                current.commands().unregisterSubCommand("restrict");
            }
        }
        this.ctx = null;
    }

    @Override
    public ValidationResult validateConfig(YamlConfiguration candidate) {
        return RestrictionsConfig.validate(candidate);
    }

    @Override
    public void onReload(YamlConfiguration validated) {
        if (validated == null) {
            return;
        }
        applyRuntime(RestrictionsConfig.from(validated));
        ModuleContext current = this.ctx;
        if (current != null && active) {
            if (current.services() != null) {
                current.services().register(RestrictionService.class, this);
            }
            startTasks();
        }
    }

    private void applyRuntime(RestrictionsConfig next) {
        this.config = next;
        this.engine = new RestrictionsEngine(next);
    }

    void applyUpdatedConfig() {
        ModuleContext current = this.ctx;
        if (current == null) {
            return;
        }
        YamlConfiguration yaml = current.config();
        applyRuntime(RestrictionsConfig.from(yaml != null ? yaml : new YamlConfiguration()));
        if (active) {
            startTasks();
        }
    }

    // ------------------------------------------------------------------
    // Scheduling
    // ------------------------------------------------------------------

    private synchronized void startTasks() {
        cancelTasks();
        ModuleContext current = this.ctx;
        if (current == null || current.scheduler() == null) {
            return;
        }
        RestrictionsConfig snapshot = this.config;
        if (snapshot.afk().enabled()) {
            long period = Math.max(1, snapshot.afk().checkIntervalSeconds()) * 20L;
            afkTask = current.track(current.scheduler().runGlobalTimer(this::sweepAfk, period, period));
        }
        if (snapshot.itemPolicy().enabled() && snapshot.itemPolicy().auditIntervalSeconds() > 0) {
            long period = snapshot.itemPolicy().auditIntervalSeconds() * 20L;
            auditTask = current.track(current.scheduler().runGlobalTimer(this::auditInventories, period, period));
        }
    }

    private synchronized void cancelTasks() {
        if (afkTask != null) {
            try {
                afkTask.cancel();
            } catch (Throwable ignored) {
                // Best-effort cancellation
            }
            afkTask = null;
        }
        if (auditTask != null) {
            try {
                auditTask.cancel();
            } catch (Throwable ignored) {
                // Best-effort cancellation
            }
            auditTask = null;
        }
    }

    private void sweepAfk() {
        ModuleContext current = this.ctx;
        if (!active || current == null) {
            return;
        }
        RestrictionsConfig snapshot = this.config;
        if (!snapshot.afk().enabled()) {
            return;
        }
        long timeoutMillis = snapshot.afk().timeoutSeconds() * 1000L;
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            if (afkTracker.isAfk(id) || !afkTracker.isExpired(id, timeoutMillis)) {
                continue;
            }
            try {
                current.scheduler().runEntity(player, () -> {
                    if (!active || !config.afk().enabled() || !player.isOnline()) {
                        return;
                    }
                    if (afkTracker.isAfk(id) || !afkTracker.isExpired(id, timeoutMillis)) {
                        return;
                    }
                    updateAfk(player, true, true);
                });
            } catch (Throwable ignored) {
                // Entity retired or scheduler rejected; retry next sweep
            }
        }
    }

    private void auditInventories() {
        ModuleContext current = this.ctx;
        if (!active || current == null || !config.itemPolicy().enabled()) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (bypasses(player)) {
                continue;
            }
            try {
                current.scheduler().runEntity(player, () -> {
                    if (active && player.isOnline() && !bypasses(player)) {
                        enforceInventory(player);
                    }
                });
            } catch (Throwable ignored) {
                // Retry next audit cycle
            }
        }
    }

    // ------------------------------------------------------------------
    // RestrictionService implementation
    // ------------------------------------------------------------------

    @Override
    public boolean isItemBanned(Material material) {
        return engine.isItemBanned(material);
    }

    @Override
    public OptionalInt itemLimit(Material material) {
        return engine.itemLimit(material);
    }

    @Override
    public boolean isEnchantmentBanned(org.bukkit.enchantments.Enchantment enchantment) {
        return engine.isEnchantmentBanned(enchantment);
    }

    @Override
    public OptionalInt enchantmentLimit(org.bukkit.enchantments.Enchantment enchantment) {
        return engine.enchantmentLimit(enchantment);
    }

    @Override
    public boolean isAfk(UUID playerId) {
        return afkTracker.isAfk(playerId);
    }

    @Override
    public void setAfk(Player player, boolean afk) {
        updateAfk(player, afk, true);
    }

    void toggleAfk(Player player) {
        if (player == null || !active || ctx == null) {
            return;
        }
        if (!config.afk().enabled()) {
            sendMessage(player, "afk-feature-disabled", Map.of());
            return;
        }
        updateAfk(player, !afkTracker.isAfk(player.getUniqueId()), true);
    }

    private void updateAfk(Player player, boolean afk, boolean notify) {
        if (player == null) {
            return;
        }
        UUID id = player.getUniqueId();
        String name = safeName(player);
        if (afk) {
            boolean changed = afkTracker.markAfk(id);
            if (changed && notify) {
                sendMessage(player, "afk-enabled", Map.of("player", name));
                broadcastIfAnnounce("afk-broadcast-enabled", name);
            }
        } else {
            boolean changed = afkTracker.clearAfk(id);
            afkTracker.recordActivity(id);
            if (changed && notify) {
                sendMessage(player, "afk-disabled", Map.of("player", name));
                broadcastIfAnnounce("afk-broadcast-disabled", name);
            }
        }
    }

    void onPlayerJoin(Player player) {
        if (player == null) {
            return;
        }
        afkTracker.recordActivity(player.getUniqueId());
        if (active && config.itemPolicy().enabled() && config.itemPolicy().enforceOnJoin()) {
            enforceInventory(player);
        }
    }

    void handlePlayerQuit(Player player) {
        if (player == null) {
            return;
        }
        afkTracker.clearPlayer(player.getUniqueId());
        for (Material material : config.cooldowns().ticks().keySet()) {
            try {
                player.setCooldown(material, 0);
            } catch (Throwable ignored) {
                // Vanilla cooldown storage is released with the player handle on quit
            }
        }
    }

    void recordActivity(Player player) {
        if (player == null) {
            return;
        }
        if (!config.afk().enabled()) {
            afkTracker.recordActivity(player.getUniqueId());
            return;
        }
        boolean wasAfk = afkTracker.recordActivityAndClear(player.getUniqueId());
        if (wasAfk) {
            String name = safeName(player);
            sendMessage(player, "afk-disabled", Map.of("player", name));
            broadcastIfAnnounce("afk-broadcast-disabled", name);
        }
    }

    // ------------------------------------------------------------------
    // Bypass & messaging helpers
    // ------------------------------------------------------------------

    public boolean bypasses(Player player) {
        return bypasses(player, null);
    }

    public boolean bypasses(Player player, Material material) {
        if (player == null) {
            return false;
        }
        ModuleContext current = this.ctx;
        if (current == null || current.permissions() == null) {
            return false;
        }
        RestrictionsConfig snapshot = this.config;
        boolean allowOp = snapshot.allowOpBypass();
        String node = snapshot.bypassPermission();
        if (current.permissions().hasExplicitBypass(player, node, allowOp)) {
            return true;
        }
        if (material != null) {
            String itemNode = node + "." + material.name().toLowerCase(Locale.ROOT);
            return current.permissions().hasExplicitBypass(player, itemNode, allowOp);
        }
        return false;
    }

    private void broadcastIfAnnounce(String key, String playerName) {
        if (!config.afk().announce()) {
            return;
        }
        String template = config.message(key, "");
        if (template == null || template.isEmpty()) {
            return;
        }
        Component component = render(template, Map.of("player", playerName == null ? "" : playerName));
        if (component == null) {
            return;
        }
        try {
            ModuleContext current = this.ctx;
            if (current != null && current.plugin() != null && current.plugin().getServer() != null) {
                current.plugin().getServer().sendMessage(component);
            }
        } catch (Throwable ignored) {
            // Broadcast is best-effort
        }
    }

    void sendMessage(CommandSender target, String key, Map<String, String> placeholders) {
        if (target == null) {
            return;
        }
        String template = config.message(key, null);
        if (template == null || template.isEmpty()) {
            return;
        }
        Component component = render(template, placeholders);
        if (component != null) {
            target.sendMessage(component);
        }
    }

    private Component render(String template, Map<String, String> placeholders) {
        ModuleContext current = this.ctx;
        if (current == null) {
            return null;
        }
        MessageService messages = current.messages();
        if (messages == null) {
            return null;
        }
        try {
            return messages.parse(template, placeholders == null ? Map.of() : placeholders);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String safeName(Player player) {
        String name = player.getName();
        return name == null ? "" : name;
    }

    static String prettyName(Material material) {
        if (material == null) {
            return "unknown";
        }
        return material.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    // ------------------------------------------------------------------
    // Inventory enforcement
    // ------------------------------------------------------------------

    /**
     * Sanitizes enchantments and per-stack amount limits across storage, armor and offhand.
     *
     * @return number of stacks changed.
     */
    int sanitizeInventory(PlayerInventory inventory) {
        return sanitizeInventory(inventory, this::sanitizeStack);
    }

    int sanitizeInventory(PlayerInventory inventory, java.util.function.Function<ItemStack, Boolean> stackSanitizer) {
        if (inventory == null || stackSanitizer == null) {
            return 0;
        }
        if (!config.enchantPolicy().enabled() && !config.itemPolicy().enabled()) {
            return 0;
        }
        int changed = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (Boolean.TRUE.equals(stackSanitizer.apply(stack))) {
                inventory.setItem(slot, stack);
                changed++;
            }
        }
        ItemStack[] armor = inventory.getArmorContents();
        if (armor != null) {
            boolean armorChanged = false;
            for (ItemStack stack : armor) {
                if (Boolean.TRUE.equals(stackSanitizer.apply(stack))) {
                    armorChanged = true;
                    changed++;
                }
            }
            if (armorChanged) {
                inventory.setArmorContents(armor);
            }
        }
        ItemStack offhand = inventory.getItemInOffHand();
        if (Boolean.TRUE.equals(stackSanitizer.apply(offhand))) {
            inventory.setItemInOffHand(offhand);
            changed++;
        }
        return changed;
    }

    boolean sanitizeStack(ItemStack stack) {
        if (stack == null) {
            return false;
        }
        Material type = stack.getType();
        if (type == null || type == Material.AIR) {
            return false;
        }
        boolean changed = false;
        if (config.enchantPolicy().enabled() && engine.sanitizeItem(stack)) {
            changed = true;
        }
        if (config.itemPolicy().enabled()) {
            OptionalInt limit = engine.itemLimit(type);
            if (limit.isPresent() && stack.getAmount() > limit.getAsInt()) {
                stack.setAmount(limit.getAsInt());
                changed = true;
            }
        }
        return changed;
    }

    void enforceInventory(Player player) {
        if (player == null || !active || bypasses(player)) {
            return;
        }
        RestrictionsConfig snapshot = this.config;
        RestrictionsEngine currentEngine = this.engine;
        if (!snapshot.itemPolicy().enabled() && !snapshot.enchantPolicy().enabled() && !snapshot.potionPolicy().enabled()) {
            return;
        }
        PlayerInventory inventory = player.getInventory();
        if (inventory == null) {
            return;
        }
        sanitizeInventory(inventory);

        if (snapshot.itemPolicy().banAction() != RestrictionsConfig.BanAction.BLOCK_ONLY) {
            for (int slot = 0; slot < 36; slot++) {
                ItemStack stack = inventory.getItem(slot);
                if (shouldConfiscate(player, stack, snapshot, currentEngine)) {
                    confiscateSlot(player, inventory, slot, stack, snapshot.itemPolicy().banAction());
                }
            }
            ItemStack[] armor = inventory.getArmorContents();
            if (armor != null) {
                boolean armorChanged = false;
                for (int i = 0; i < armor.length; i++) {
                    ItemStack stack = armor[i];
                    if (shouldConfiscate(player, stack, snapshot, currentEngine)) {
                        confiscateDropOrRemove(player, stack, snapshot.itemPolicy().banAction());
                        armor[i] = emptyStack();
                        armorChanged = true;
                    }
                }
                if (armorChanged) {
                    inventory.setArmorContents(armor);
                }
            }
            ItemStack offhand = inventory.getItemInOffHand();
            if (shouldConfiscate(player, offhand, snapshot, currentEngine)) {
                confiscateDropOrRemove(player, offhand, snapshot.itemPolicy().banAction());
                inventory.setItemInOffHand(emptyStack());
            }
        }

        if (snapshot.itemPolicy().enabled()) {
            for (Material material : snapshot.itemPolicy().limits().keySet()) {
                if (!bypasses(player, material)) {
                    enforceLimit(player, inventory, material);
                }
            }
        }
    }

    private boolean shouldConfiscate(Player player, ItemStack stack, RestrictionsConfig snapshot, RestrictionsEngine currentEngine) {
        if (stack == null) {
            return false;
        }
        Material type = stack.getType();
        if (type == null || type == Material.AIR) {
            return false;
        }
        if (bypasses(player, type)) {
            return false;
        }
        if (snapshot.itemPolicy().enabled() && currentEngine.isItemBanned(type)) {
            return true;
        }
        return snapshot.potionPolicy().enabled() && currentEngine.isPotionBanned(stack);
    }

    private void confiscateSlot(Player player, PlayerInventory inventory, int slot, ItemStack stack, RestrictionsConfig.BanAction action) {
        if (action == RestrictionsConfig.BanAction.BLOCK_ONLY) {
            return;
        }
        if (action == RestrictionsConfig.BanAction.DROP) {
            confiscateDropOrRemove(player, stack, action);
        } else {
            sendMessage(player, "item-removed", Map.of("item", prettyName(stack.getType())));
        }
        inventory.setItem(slot, emptyStack());
    }

    private void confiscateDropOrRemove(Player player, ItemStack stack, RestrictionsConfig.BanAction action) {
        if (action == RestrictionsConfig.BanAction.DROP) {
            try {
                World world = player.getWorld();
                if (world != null) {
                    world.dropItemNaturally(player.getLocation(), stack.clone());
                }
            } catch (Throwable ignored) {
                // Drop failure must not break cleanup
            }
            sendMessage(player, "item-dropped", Map.of("item", prettyName(stack.getType())));
        } else if (action == RestrictionsConfig.BanAction.REMOVE) {
            sendMessage(player, "item-removed", Map.of("item", prettyName(stack.getType())));
        }
    }

    private void enforceLimit(Player player, PlayerInventory inventory, Material material) {
        OptionalInt limitOpt = engine.itemLimit(material);
        if (limitOpt.isEmpty()) {
            return;
        }
        int limit = limitOpt.getAsInt();
        int total = countMaterial(player, material);
        int excess = total - limit;
        if (excess <= 0) {
            return;
        }
        boolean changed = false;
        for (int slot = 35; slot >= 0 && excess > 0; slot--) {
            ItemStack stack = inventory.getItem(slot);
            if (stack == null || stack.getType() != material) {
                continue;
            }
            int take = Math.min(excess, stack.getAmount());
            int remaining = stack.getAmount() - take;
            if (remaining <= 0) {
                inventory.setItem(slot, null);
            } else {
                stack.setAmount(remaining);
                inventory.setItem(slot, stack);
            }
            excess -= take;
            changed = true;
        }
        if (excess > 0) {
            ItemStack[] armor = inventory.getArmorContents();
            if (armor != null) {
                boolean armorChanged = false;
                for (int i = armor.length - 1; i >= 0 && excess > 0; i--) {
                    ItemStack stack = armor[i];
                    if (stack == null || stack.getType() != material) {
                        continue;
                    }
                    int take = Math.min(excess, stack.getAmount());
                    int remaining = stack.getAmount() - take;
                    if (remaining <= 0) {
                        armor[i] = emptyStack();
                    } else {
                        stack.setAmount(remaining);
                        armor[i] = stack;
                    }
                    excess -= take;
                    armorChanged = true;
                    changed = true;
                }
                if (armorChanged) {
                    inventory.setArmorContents(armor);
                }
            }
        }
        if (excess > 0) {
            ItemStack offhand = inventory.getItemInOffHand();
            if (offhand != null && offhand.getType() == material) {
                int take = Math.min(excess, offhand.getAmount());
                int remaining = offhand.getAmount() - take;
                if (remaining <= 0) {
                    inventory.setItemInOffHand(emptyStack());
                } else {
                    offhand.setAmount(remaining);
                    inventory.setItemInOffHand(offhand);
                }
                excess -= take;
                changed = true;
            }
        }
        if (changed) {
            sendMessage(player, "item-blocked", Map.of("item", prettyName(material)));
        }
    }

    int countMaterial(Player player, Material material) {
        if (player == null) {
            return 0;
        }
        PlayerInventory inventory = player.getInventory();
        if (inventory == null) {
            return 0;
        }
        ItemStack[] storage = inventory.getStorageContents();
        ItemStack[] armor = inventory.getArmorContents();
        return engine.countMaterial(
                material,
                storage == null ? List.of() : Arrays.asList(storage),
                armor == null ? List.of() : Arrays.asList(armor),
                inventory.getItemInOffHand()
        );
    }

    private static ItemStack emptyStack() {
        return new ItemStack(Material.AIR);
    }

    // ------------------------------------------------------------------
    // Banned item actions for listeners
    // ------------------------------------------------------------------

    void handleBannedPickup(Player player, Item itemEntity, Material material) {
        RestrictionsConfig.BanAction action = config.itemPolicy().banAction();
        if (action == RestrictionsConfig.BanAction.REMOVE) {
            try {
                itemEntity.remove();
            } catch (Throwable ignored) {
                // Entity already removed
            }
            sendMessage(player, "item-removed", Map.of("item", prettyName(material)));
        } else {
            sendMessage(player, "item-blocked", Map.of("item", prettyName(material)));
        }
    }

    void discardBannedFromHand(Player player, EquipmentSlot slot, ItemStack stack) {
        if (slot == null || stack == null) {
            return;
        }
        RestrictionsConfig.BanAction action = config.itemPolicy().banAction();
        Material material = stack.getType();
        if (action == RestrictionsConfig.BanAction.BLOCK_ONLY) {
            sendMessage(player, "item-blocked", Map.of("item", prettyName(material)));
            return;
        }
        PlayerInventory inventory = player.getInventory();
        if (inventory == null) {
            return;
        }
        if (slot == EquipmentSlot.HAND) {
            inventory.setItemInMainHand(emptyStack());
        } else if (slot == EquipmentSlot.OFF_HAND) {
            inventory.setItemInOffHand(emptyStack());
        } else {
            return;
        }
        if (action == RestrictionsConfig.BanAction.DROP) {
            try {
                World world = player.getWorld();
                if (world != null) {
                    world.dropItemNaturally(player.getLocation(), stack.clone());
                }
            } catch (Throwable ignored) {
                // Drop failure must not break restriction
            }
            sendMessage(player, "item-dropped", Map.of("item", prettyName(material)));
        } else {
            sendMessage(player, "item-removed", Map.of("item", prettyName(material)));
        }
    }

    void handleBannedCursor(Player player, ItemStack cursor, java.util.function.Consumer<ItemStack> cursorSetter) {
        if (cursor == null) {
            return;
        }
        RestrictionsConfig.BanAction action = config.itemPolicy().banAction();
        Material material = cursor.getType();
        if (action == RestrictionsConfig.BanAction.BLOCK_ONLY) {
            sendMessage(player, "item-blocked", Map.of("item", prettyName(material)));
            return;
        }
        cursorSetter.accept(emptyStack());
        try {
            player.setItemOnCursor(emptyStack());
        } catch (Throwable ignored) {
            // Best effort; the event cursor update still applies
        }
        if (action == RestrictionsConfig.BanAction.DROP) {
            try {
                World world = player.getWorld();
                if (world != null) {
                    world.dropItemNaturally(player.getLocation(), cursor.clone());
                }
            } catch (Throwable ignored) {
                // Drop failure must not break restriction
            }
            sendMessage(player, "item-dropped", Map.of("item", prettyName(material)));
        } else {
            sendMessage(player, "item-removed", Map.of("item", prettyName(material)));
        }
    }

    // ------------------------------------------------------------------
    // Brew duration overrides
    // ------------------------------------------------------------------

    ItemStack applyBrewDurationOverrides(ItemStack input) {
        if (input == null) {
            return null;
        }
        Map<String, Integer> overrides = config.potionPolicy().durationOverridesSeconds();
        if (overrides.isEmpty()) {
            return input;
        }
        if (!(input.getItemMeta() instanceof PotionMeta meta)) {
            return input;
        }
        PotionType base = meta.getBasePotionType();
        List<PotionEffect> baseEffects = new ArrayList<>();
        if (base != null) {
            try {
                List<PotionEffect> effects = base.getPotionEffects();
                if (effects != null) {
                    baseEffects.addAll(effects);
                }
            } catch (Throwable ignored) {
                // Registry unavailable; leave base untouched
            }
        }
        boolean baseOverridden = false;
        for (PotionEffect effect : baseEffects) {
            if (effect != null && effect.getType() != null
                    && overrides.containsKey(RestrictionsNames.keyOf(effect.getType()))) {
                baseOverridden = true;
                break;
            }
        }
        boolean changed = false;
        if (baseOverridden) {
            meta.setBasePotionType(PotionType.MUNDANE);
            for (PotionEffect effect : baseEffects) {
                if (effect == null || effect.getType() == null) {
                    continue;
                }
                Integer seconds = overrides.get(RestrictionsNames.keyOf(effect.getType()));
                int ticks = seconds != null ? seconds * 20 : effect.getDuration();
                meta.addCustomEffect(new PotionEffect(
                        effect.getType(), ticks, effect.getAmplifier(),
                        effect.isAmbient(), effect.hasParticles(), effect.hasIcon()), true);
            }
            changed = true;
        }
        List<PotionEffect> existingCustom = new ArrayList<>(meta.getCustomEffects());
        for (PotionEffect effect : existingCustom) {
            if (effect == null || effect.getType() == null) {
                continue;
            }
            Integer seconds = overrides.get(RestrictionsNames.keyOf(effect.getType()));
            if (seconds == null) {
                continue;
            }
            int ticks = seconds * 20;
            if (effect.getDuration() == ticks) {
                continue;
            }
            meta.addCustomEffect(new PotionEffect(
                    effect.getType(), ticks, effect.getAmplifier(),
                    effect.isAmbient(), effect.hasParticles(), effect.hasIcon()), true);
            changed = true;
        }
        if (changed) {
            input.setItemMeta(meta);
        }
        return input;
    }

    // ------------------------------------------------------------------
    // Death drops
    // ------------------------------------------------------------------

    void tagDeathDrops(Location deathLocation, List<ItemStack> drops) {
        if (deathLocation == null || drops == null || drops.isEmpty()) {
            return;
        }
        World world = deathLocation.getWorld();
        if (world == null) {
            return;
        }
        NamespacedKey tag = config.drops().deathDropTag();
        for (Entity entity : world.getNearbyEntities(deathLocation, 3.0, 3.0, 3.0)) {
            if (!(entity instanceof Item item) || !item.isValid()) {
                continue;
            }
            if (entity.getTicksLived() > 20) {
                continue;
            }
            ItemStack stack = item.getItemStack();
            if (stack == null) {
                continue;
            }
            boolean matched = false;
            for (ItemStack drop : drops) {
                if (drop != null && drop.isSimilar(stack)) {
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                continue;
            }
            try {
                item.getPersistentDataContainer().set(tag, PersistentDataType.BYTE, (byte) 1);
                item.setUnlimitedLifetime(true);
                item.setWillAge(false);
                item.setInvulnerable(true);
                item.setFireTicks(0);
            } catch (Throwable ignored) {
                // Tagging is best-effort
            }
            if (config.drops().glowCustomDrops() && hasCustomItemTag(stack)) {
                try {
                    item.setGlowing(true);
                } catch (Throwable ignored) {
                    // Glow is cosmetic
                }
            }
        }
    }

    boolean isImmortalDrop(Entity entity) {
        if (!(entity instanceof Item item)) {
            return false;
        }
        try {
            return item.getPersistentDataContainer().has(config.drops().deathDropTag());
        } catch (Throwable ignored) {
            return false;
        }
    }

    boolean hasCustomItemTag(ItemStack stack) {
        if (stack == null) {
            return false;
        }
        try {
            ItemMeta meta = stack.getItemMeta();
            return meta != null && meta.getPersistentDataContainer().has(config.drops().customItemTag());
        } catch (Throwable ignored) {
            return false;
        }
    }

    // ------------------------------------------------------------------
    // Package-private accessors
    // ------------------------------------------------------------------

    RestrictionsConfig config() {
        return config;
    }

    RestrictionsEngine engine() {
        return engine;
    }

    AfkTracker afkTracker() {
        return afkTracker;
    }

    MessageService messageService() {
        ModuleContext current = this.ctx;
        return current == null ? null : current.messages();
    }

    ModuleContext context() {
        return ctx;
    }

    boolean isActive() {
        return active;
    }
}
