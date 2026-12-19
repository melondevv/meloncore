package dev.melondev.meloncore.modules.kits;

import dev.melondev.meloncore.api.event.MelonKitClaimEvent;
import dev.melondev.meloncore.api.model.KitSummary;
import dev.melondev.meloncore.api.service.KitService;
import dev.melondev.meloncore.core.config.ValidationResult;
import dev.melondev.meloncore.core.gui.ConfirmMenu;
import dev.melondev.meloncore.core.gui.MelonMenu;
import dev.melondev.meloncore.core.gui.StorageMenu;
import dev.melondev.meloncore.core.module.MelonModule;
import dev.melondev.meloncore.core.module.ModuleContext;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Kits module: YAML-persisted kit templates, persistent per-player cooldowns,
 * safe overflow-aware claiming, starter kit on first join, commands, and GUIs.
 */
public final class KitsModule implements MelonModule, KitService {

    public static final String MODULE_ID = "kits";
    public static final String ADMIN_PERMISSION = "meloncore.kit.admin";
    public static final String ALL_PERMISSION = "meloncore.kit.all";
    public static final String KIT_PERMISSION_PREFIX = "meloncore.kit.";
    public static final String COOLDOWN_BYPASS_PERMISSION = "meloncore.kit.cooldown.bypass";

    private static final Set<String> RESERVED_IDS = Set.of(
            "gui", "create", "edit", "delete", "give", "reset", "help", "list"
    );

    private ModuleContext ctx;
    private KitRepository repository;
    private KitCooldownStore cooldownStore;
    private volatile KitSettings settings = KitSettings.defaults();
    private volatile boolean active;
    private boolean commandRegistered;

    @Override
    public String id() {
        return MODULE_ID;
    }

    @Override
    public String displayName() {
        return "Kits";
    }

    @Override
    public String description() {
        return "Claimable kits with persistent cooldowns, preview/edit GUIs, and safe overflow handling";
    }

    @Override
    public void onLoad(ModuleContext ctx) {
        this.ctx = Objects.requireNonNull(ctx, "ctx");
    }

    @Override
    public void onEnable(ModuleContext ctx) {
        this.ctx = Objects.requireNonNull(ctx, "ctx");
        this.settings = KitSettings.parse(ctx.config());
        Path kitsPath = ctx.dataDir().resolve("kits.yml");
        this.repository = new KitRepository(kitsPath, ctx.storage(), ctx.logger());
        this.repository.load(settings, true);
        bindCooldownStore(new KitCooldownStore(ctx.playerData()));
        this.active = true;

        ctx.services().register(KitService.class, this);
        ctx.registerListener(new KitJoinListener());
        if (!commandRegistered) {
            ctx.commands().registerStandalone(new KitCommand(this));
            commandRegistered = true;
        }
        ctx.logger().info("[Kits] Loaded " + repository.count() + " kit(s) from data/kits.yml.");
    }

    @Override
    public void onDisable() {
        active = false;
        if (ctx != null) {
            ctx.services().unregister(KitService.class);
            if (repository != null) {
                ctx.storage().awaitPath(repository.path(), 2, TimeUnit.SECONDS);
            }
        }
    }

    @Override
    public ValidationResult validateConfig(YamlConfiguration candidate) {
        ValidationResult result = ValidationResult.ok();
        if (candidate == null) {
            return result.error("Configuration is null.");
        }

        if (candidate.contains("enabled") && !(candidate.get("enabled") instanceof Boolean)) {
            result.error("Key 'enabled' must be a boolean (true/false).");
        }
        if (candidate.contains("schema-version")) {
            Long version = asIntegral(candidate.get("schema-version"));
            if (version == null || version < 1L) {
                result.error("Key 'schema-version' must be an integer >= 1.");
            }
        }

        validateSection(candidate, "settings", result);
        validateSection(candidate, "defaults", result);
        validateSection(candidate, "limits", result);

        if (candidate.contains("settings.overflow-mode")) {
            Object raw = candidate.get("settings.overflow-mode");
            if (!(raw instanceof String text) || OverflowMode.parse(text).isEmpty()) {
                result.error("settings.overflow-mode must be DROP_AT_FEET or REJECT_IF_FULL.");
            }
        }
        if (candidate.contains("settings.starter-kit-on-first-join")
                && !(candidate.get("settings.starter-kit-on-first-join") instanceof Boolean)) {
            result.error("settings.starter-kit-on-first-join must be a boolean (true/false).");
        }
        if (candidate.contains("settings.starter-kit")) {
            Object raw = candidate.get("settings.starter-kit");
            if (!(raw instanceof String text) || KitId.normalize(text).isEmpty()) {
                result.error("settings.starter-kit must be a valid kit id.");
            }
        }

        if (candidate.contains("defaults.icon")) {
            Object raw = candidate.get("defaults.icon");
            if (!(raw instanceof String text) || !text.trim().matches("[A-Za-z0-9_]+")) {
                result.error("defaults.icon must be a valid material name (letters, digits, underscore).");
            }
        }
        validateLongRange(candidate, "defaults.cooldown-seconds", 0L,
                KitSettings.MAX_COOLDOWN_SECONDS, result);
        if (candidate.contains("defaults.permission-required")
                && !(candidate.get("defaults.permission-required") instanceof Boolean)) {
            result.error("defaults.permission-required must be a boolean (true/false).");
        }

        validateIntRange(candidate, "limits.max-items-per-kit", 1, KitSettings.MAX_ITEMS_CAP, result);
        validateIntRange(candidate, "limits.max-kits", 1, KitSettings.MAX_KITS_CAP, result);
        return result;
    }

    @Override
    public void onReload(YamlConfiguration validated) {
        if (validated != null) {
            this.settings = KitSettings.parse(validated);
        }
    }

    // ------------------------------------------------------------------
    // KitService API
    // ------------------------------------------------------------------

    @Override
    public Collection<KitSummary> kits() {
        KitRepository repo = repository;
        if (repo == null) {
            return List.of();
        }
        List<KitSummary> summaries = new ArrayList<>();
        for (KitDefinition definition : repo.all()) {
            summaries.add(definition.toSummary());
        }
        return List.copyOf(summaries);
    }

    @Override
    public Optional<KitSummary> kit(String id) {
        return definition(id).map(KitDefinition::toSummary);
    }

    @Override
    public Duration remainingCooldown(UUID playerId, String kitId) {
        if (playerId == null || cooldownStore == null) {
            return Duration.ZERO;
        }
        return cooldownStore.remaining(playerId, kitId);
    }

    @Override
    public boolean claimKit(Player player, String kitId) {
        if (player == null || !active || repository == null || cooldownStore == null) {
            return false;
        }
        Optional<String> normalized = KitId.normalize(kitId);
        if (normalized.isEmpty()) {
            sendRaw(player, "<prefix><#FB7185>Unknown kit <#E5E7EB><kit><#FB7185>.",
                    "kit", String.valueOf(kitId));
            return false;
        }
        Optional<KitDefinition> kit = repository.find(normalized.get());
        if (kit.isEmpty()) {
            sendRaw(player, "<prefix><#FB7185>Unknown kit <#E5E7EB><kit><#FB7185>.",
                    "kit", normalized.get());
            return false;
        }
        return claim(player, kit.get(), true);
    }

    @Override
    public void resetCooldown(UUID playerId, String kitId) {
        if (playerId == null || cooldownStore == null) {
            return;
        }
        if (isResetAllToken(kitId)) {
            cooldownStore.clearAllCooldowns(playerId);
        } else {
            cooldownStore.clearCooldown(playerId, kitId);
        }
    }

    // ------------------------------------------------------------------
    // Module-facing operations (commands, menus, listeners)
    // ------------------------------------------------------------------

    ModuleContext context() {
        return ctx;
    }

    void bindCooldownStore(KitCooldownStore store) {
        this.cooldownStore = Objects.requireNonNull(store, "store");
    }

    public boolean isActive() {
        return active;
    }

    public KitSettings settings() {
        return settings;
    }

    public Optional<KitDefinition> definition(String rawId) {
        KitRepository repo = repository;
        return repo == null ? Optional.empty() : repo.find(rawId);
    }

    public List<KitDefinition> allDefinitions() {
        KitRepository repo = repository;
        return repo == null ? List.of() : repo.all();
    }

    public boolean hasAdminPermission(CommandSender sender) {
        return sender != null && ctx != null && ctx.permissions().has(sender, ADMIN_PERMISSION);
    }

    public Material resolveIcon(String iconMaterial) {
        Material material = null;
        try {
            material = Material.matchMaterial(iconMaterial == null ? "" : iconMaterial);
        } catch (RuntimeException ignored) {
            // Fall through to default icon
        }
        if (material == null || material.isAir() || !material.isItem()) {
            return Material.CHEST;
        }
        return material;
    }

    public void openKitsMenu(Player player) {
        if (player == null || !active || ctx == null) {
            return;
        }
        ctx.gui().open(player, new KitsMenu(ctx.messages(), ctx.gui(), this));
    }

    public void openPreviewMenu(Player player, String kitId) {
        if (player == null || !active || ctx == null) {
            return;
        }
        Optional<KitDefinition> definition = definition(kitId);
        if (definition.isEmpty()) {
            sendRaw(player, "<prefix><#FB7185>Unknown kit <#E5E7EB><kit><#FB7185>.",
                    "kit", String.valueOf(kitId));
            return;
        }
        ctx.gui().open(player, new KitPreviewMenu(ctx.messages(), ctx.gui(), this, definition.get()));
    }

    public void openEditor(Player player, String kitId) {
        if (player == null || !active || ctx == null) {
            return;
        }
        Optional<KitDefinition> definition = definition(kitId);
        if (definition.isEmpty()) {
            sendRaw(player, "<prefix><#FB7185>Unknown kit <#E5E7EB><kit><#FB7185>.",
                    "kit", String.valueOf(kitId));
            return;
        }
        KitDefinition kit = definition.get();
        StorageMenu menu = new StorageMenu(
                ctx.messages().parse("<#1B1F24>Edit Kit: <#5CE65C>" + kit.id()),
                ADMIN_PERMISSION,
                ctx.messages(),
                kit.items(),
                saved -> saveKitItems(player, kit.id(), saved),
                () -> {}
        );
        ctx.gui().open(player, menu);
    }

    public void openDeleteConfirm(Player player, String kitId) {
        if (player == null || !active || ctx == null) {
            return;
        }
        Optional<KitDefinition> definition = definition(kitId);
        if (definition.isEmpty()) {
            sendRaw(player, "<prefix><#FB7185>Unknown kit <#E5E7EB><kit><#FB7185>.",
                    "kit", String.valueOf(kitId));
            return;
        }
        KitDefinition kit = definition.get();
        ConfirmMenu menu = new ConfirmMenu(
                ctx.messages(),
                ADMIN_PERMISSION,
                "Delete Kit " + kit.id(),
                List.of(
                        "Kit: " + kit.id(),
                        "Items: " + kit.itemCount(),
                        "This cannot be undone."
                ),
                () -> {
                    if (deleteKit(player, kit.id())) {
                        openKitsMenu(player);
                    }
                },
                () -> openKitsMenu(player)
        );
        ctx.gui().open(player, menu);
    }

    public boolean createKit(CommandSender actor, String rawId, String optionalIcon) {
        if (actor == null || !active || repository == null || ctx == null) {
            return false;
        }
        Optional<String> normalized = KitId.normalize(rawId);
        if (normalized.isEmpty()) {
            sendRaw(actor, "<prefix><#FB7185>Invalid kit id. Use letters, numbers, and dashes (max 32 characters).");
            return false;
        }
        String id = normalized.get();
        if (RESERVED_IDS.contains(id)) {
            sendRaw(actor, "<prefix><#FB7185>'<#E5E7EB><kit><#FB7185>' is a reserved command name. Choose another kit id.",
                    "kit", id);
            return false;
        }
        if (repository.exists(id)) {
            sendRaw(actor, "<prefix><#FB7185>Kit <#E5E7EB><kit><#FB7185> already exists.",
                    "kit", id);
            return false;
        }
        KitSettings current = this.settings;
        if (repository.count() >= current.maxKits()) {
            sendRaw(actor, "<prefix><#FB7185>Maximum kit limit (<#E5E7EB><limit><#FB7185>) reached.",
                    "limit", String.valueOf(current.maxKits()));
            return false;
        }

        String icon;
        if (optionalIcon == null || optionalIcon.isBlank()) {
            icon = current.defaultIcon();
        } else {
            icon = optionalIcon.trim().toUpperCase(Locale.ROOT);
        }
        if (!icon.matches("[A-Z0-9_]+")) {
            sendRaw(actor, "<prefix><#FB7185>Invalid icon material: <#E5E7EB><icon>",
                    "icon", optionalIcon == null ? "" : optionalIcon);
            return false;
        }
        Material material = Material.matchMaterial(icon);
        if (material == null || material.isAir() || !material.isItem()) {
            sendRaw(actor, "<prefix><#FB7185>Invalid icon material: <#E5E7EB><icon>",
                    "icon", icon);
            return false;
        }

        KitDefinition definition = new KitDefinition(
                id,
                KitDefinition.defaultDisplayName(id),
                icon,
                current.defaultCooldownSeconds(),
                current.defaultPermissionRequired(),
                List.of()
        );
        repository.put(definition);
        repository.save();
        audit(actor, "create", id, "icon=" + icon + ", cooldown=" + definition.cooldownSeconds() + "s");
        sendRaw(actor, "<prefix><#5CE65C>Created kit <#E5E7EB><kit><#5CE65C>. Use <#5CE65C>/kit edit <kit><#5CE65C> to add items.",
                "kit", id);
        return true;
    }

    public boolean deleteKit(CommandSender actor, String rawId) {
        if (actor == null || !active || repository == null || ctx == null) {
            return false;
        }
        Optional<KitDefinition> definition = repository.find(rawId);
        if (definition.isEmpty()) {
            sendRaw(actor, "<prefix><#FB7185>Unknown kit <#E5E7EB><kit><#FB7185>.",
                    "kit", String.valueOf(rawId));
            return false;
        }
        String id = definition.get().id();
        if (!repository.remove(id)) {
            return false;
        }
        repository.save();
        audit(actor, "delete", id, "removed kit");
        sendRaw(actor, "<prefix><#5CE65C>Deleted kit <#E5E7EB><kit><#5CE65C>.", "kit", id);
        return true;
    }

    public boolean saveKitItems(Player actor, String kitId, List<ItemStack> items) {
        if (actor == null || !active || repository == null || ctx == null) {
            return false;
        }
        Optional<KitDefinition> existing = repository.find(kitId);
        if (existing.isEmpty()) {
            sendRaw(actor, "<prefix><#FB7185>Unknown kit <#E5E7EB><kit><#FB7185>.",
                    "kit", String.valueOf(kitId));
            return false;
        }
        int limit = settings.maxItemsPerKit();
        List<ItemStack> accepted = new ArrayList<>();
        if (items != null) {
            for (ItemStack item : items) {
                if (item != null && !item.getType().isAir() && accepted.size() < limit) {
                    accepted.add(item.clone());
                }
            }
        }
        KitDefinition updated = existing.get().withItems(accepted);
        repository.put(updated);
        repository.save();
        audit(actor, "edit", updated.id(), "items=" + accepted.size());
        sendRaw(actor, "<prefix><#5CE65C>Saved kit <#E5E7EB><kit><#5CE65C> (<#E5E7EB><count><#5CE65C> item(s)).",
                "kit", updated.id(), "count", String.valueOf(accepted.size()));
        return true;
    }

    public boolean giveKit(CommandSender actor, Player target, String kitId) {
        if (actor == null || target == null || !active || repository == null || ctx == null) {
            return false;
        }
        Optional<KitDefinition> definition = repository.find(kitId);
        if (definition.isEmpty()) {
            sendRaw(actor, "<prefix><#FB7185>Unknown kit <#E5E7EB><kit><#FB7185>.",
                    "kit", String.valueOf(kitId));
            return false;
        }
        KitDefinition kit = definition.get();
        List<ItemStack> items = kit.items();
        if (items.isEmpty()) {
            sendRaw(actor, "<prefix><#FB7185>Kit <#E5E7EB><kit><#FB7185> has no items configured.",
                    "kit", kit.id());
            return false;
        }
        ctx.scheduler().runEntity(target, () -> {
            if (!active || !target.isOnline()) {
                return;
            }
            deliverItems(target, items);
            sendRaw(target, "<prefix><#5CE65C>You received kit <#E5E7EB><kit><#5CE65C>.",
                    "kit", kit.id());
        });
        audit(actor, "give", target.getName(), "kit=" + kit.id() + ", items=" + items.size());
        sendRaw(actor, "<prefix><#5CE65C>Gave kit <#E5E7EB><kit><#5CE65C> to <#E5E7EB><player><#5CE65C>.",
                "kit", kit.id(), "player", target.getName());
        return true;
    }

    public boolean resetFor(CommandSender actor, UUID targetId, String targetName, String rawKit) {
        if (actor == null || targetId == null || !active || ctx == null) {
            return false;
        }
        String label;
        if (isResetAllToken(rawKit)) {
            resetCooldown(targetId, "*");
            label = "all";
        } else {
            Optional<KitDefinition> definition = definition(rawKit);
            if (definition.isEmpty()) {
                sendRaw(actor, "<prefix><#FB7185>Unknown kit <#E5E7EB><kit><#FB7185>.",
                        "kit", String.valueOf(rawKit));
                return false;
            }
            label = definition.get().id();
            resetCooldown(targetId, label);
        }
        audit(actor, "reset", targetName == null ? targetId.toString() : targetName, "kit=" + label);
        sendRaw(actor, "<prefix><#5CE65C>Reset <#E5E7EB><kit><#5CE65C> cooldown for <#E5E7EB><player><#5CE65C>.",
                "kit", label, "player", targetName == null ? targetId.toString() : targetName);
        return true;
    }

    // ------------------------------------------------------------------
    // Claim pipeline
    // ------------------------------------------------------------------

    private boolean claim(Player player, KitDefinition kit, boolean announce) {
        if (kit.permissionRequired() && !hasKitPermission(player, kit)) {
            if (announce) {
                sendRaw(player, "<prefix><#FB7185>You lack permission to claim <#E5E7EB><kit><#FB7185>.",
                        "kit", kit.id());
            }
            MelonMenu.playErrorSound(player);
            return false;
        }

        Duration cooldown = kit.cooldown();
        boolean bypassCooldown = ctx.permissions().hasExplicitBypass(
                player, COOLDOWN_BYPASS_PERMISSION, false);
        if (!cooldown.isZero() && !bypassCooldown) {
            Duration remaining = cooldownStore.remaining(player.getUniqueId(), kit.id());
            if (!remaining.isZero()) {
                if (announce) {
                    sendRaw(player,
                            "<prefix><#FBBF24>Kit <#E5E7EB><kit> <#FBBF24>is on cooldown for <#5CE65C><time><#FBBF24>.",
                            "kit", kit.id(), "time", formatDuration(remaining));
                }
                MelonMenu.playErrorSound(player);
                return false;
            }
        }

        List<ItemStack> items = kit.items();
        if (items.isEmpty()) {
            if (announce) {
                sendRaw(player, "<prefix><#FB7185>Kit <#E5E7EB><kit><#FB7185> has no items configured.",
                        "kit", kit.id());
            }
            MelonMenu.playErrorSound(player);
            return false;
        }

        if (!fireClaimEvent(player, kit.id())) {
            if (announce) {
                sendRaw(player, "<prefix><#FB7185>Kit claim <#E5E7EB><kit><#FB7185> was cancelled.",
                        "kit", kit.id());
            }
            return false;
        }

        if (settings.overflowMode() == OverflowMode.REJECT_IF_FULL) {
            KitOverflowCalculator.Result plan = planDelivery(player, items);
            if (!plan.fitsAll()) {
                if (announce) {
                    sendRaw(player,
                            "<prefix><#FB7185>Not enough inventory space to claim <#E5E7EB><kit><#FB7185>. Clear some slots and try again.",
                            "kit", kit.id());
                }
                MelonMenu.playErrorSound(player);
                return false;
            }
        }

        boolean dropped = deliverItems(player, items);
        if (!cooldown.isZero()) {
            cooldownStore.setCooldown(player.getUniqueId(), kit.id(), cooldown);
        }

        if (announce) {
            if (dropped) {
                sendRaw(player,
                        "<prefix><#5CE65C>Claimed kit <#E5E7EB><kit><#5CE65C>. Overflow items were dropped at your feet.",
                        "kit", kit.id());
            } else {
                sendRaw(player, "<prefix><#5CE65C>Claimed kit <#E5E7EB><kit><#5CE65C>.",
                        "kit", kit.id());
            }
            MelonMenu.playSuccessSound(player);
        }
        return true;
    }

    private boolean hasKitPermission(Player player, KitDefinition kit) {
        return ctx.permissions().has(player, kit.permissionNode())
                || ctx.permissions().has(player, ALL_PERMISSION);
    }

    private boolean fireClaimEvent(Player player, String kitId) {
        try {
            if (Bukkit.getServer() == null || Bukkit.getPluginManager() == null) {
                return true;
            }
            MelonKitClaimEvent event = new MelonKitClaimEvent(player, kitId);
            Bukkit.getPluginManager().callEvent(event);
            return !event.isCancelled();
        } catch (Throwable ex) {
            if (ctx != null && ctx.logger() != null) {
                ctx.logger().warning("[Kits] Failed to dispatch MelonKitClaimEvent: " + ex.getMessage());
            }
            return true;
        }
    }

    /**
     * Adds items to the target inventory and drops any overflow safely at their feet.
     * Returns true when at least one stack had to be dropped.
     */
    private boolean deliverItems(Player target, List<ItemStack> items) {
        ItemStack[] array = new ItemStack[items.size()];
        for (int i = 0; i < items.size(); i++) {
            array[i] = items.get(i).clone();
        }
        Map<Integer, ItemStack> leftover = target.getInventory().addItem(array);
        boolean dropped = false;
        if (leftover != null && !leftover.isEmpty()) {
            for (ItemStack stack : leftover.values()) {
                if (stack != null && !stack.getType().isAir()) {
                    target.getWorld().dropItemNaturally(target.getLocation(), stack.clone());
                    dropped = true;
                }
            }
        }
        return dropped;
    }

    private KitOverflowCalculator.Result planDelivery(Player player, List<ItemStack> incoming) {
        ItemStack[] storage = player.getInventory().getStorageContents();
        List<KitOverflowCalculator.Slot> slots = new ArrayList<>(storage.length);
        for (ItemStack stack : storage) {
            if (stack == null || stack.getType().isAir()) {
                slots.add(new KitOverflowCalculator.Slot(null, 0, 64));
            } else {
                slots.add(new KitOverflowCalculator.Slot(stackKey(stack), stack.getAmount(), stackMax(stack)));
            }
        }
        List<KitOverflowCalculator.Stack> planned = new ArrayList<>(incoming.size());
        for (ItemStack stack : incoming) {
            if (stack == null || stack.getType().isAir()) {
                continue;
            }
            planned.add(new KitOverflowCalculator.Stack(stackKey(stack), stack.getAmount(), stackMax(stack)));
        }
        return KitOverflowCalculator.plan(slots, storage.length, planned);
    }

    private static int stackMax(ItemStack stack) {
        int max = stack.getMaxStackSize();
        return Math.max(1, Math.min(64, max));
    }

    private static String stackKey(ItemStack stack) {
        try {
            Map<String, Object> serialized = stack.serialize();
            serialized.remove("amount");
            return serialized.toString();
        } catch (RuntimeException ex) {
            return stack.getType().name();
        }
    }

    // ------------------------------------------------------------------
    // First-join starter kit
    // ------------------------------------------------------------------

    private void grantStarter(Player player) {
        if (!active || player == null || !player.isOnline() || cooldownStore == null || repository == null) {
            return;
        }
        KitSettings current = settings;
        if (!current.starterKitOnFirstJoin()) {
            return;
        }
        UUID playerId = player.getUniqueId();
        if (cooldownStore.isStarterClaimed(playerId)) {
            return;
        }
        Optional<KitDefinition> starter = repository.find(current.starterKitId());
        if (starter.isEmpty()) {
            return;
        }
        if (claim(player, starter.get(), true)) {
            cooldownStore.markStarterClaimed(playerId);
        }
    }

    private final class KitJoinListener implements Listener {
        @EventHandler(priority = EventPriority.MONITOR)
        public void onPlayerJoin(PlayerJoinEvent event) {
            if (!active) {
                return;
            }
            Player player = event.getPlayer();
            if (ctx != null && ctx.scheduler() != null) {
                ctx.scheduler().runEntity(player, () -> grantStarter(player));
            } else {
                grantStarter(player);
            }
        }
    }

    // ------------------------------------------------------------------
    // Validation & formatting helpers
    // ------------------------------------------------------------------

    static boolean isResetAllToken(String rawKit) {
        if (rawKit == null || rawKit.isBlank()) {
            return true;
        }
        String trimmed = rawKit.trim();
        return "*".equals(trimmed) || "all".equalsIgnoreCase(trimmed);
    }

    public static String formatDuration(Duration duration) {
        if (duration == null || duration.isZero() || duration.isNegative()) {
            return "0s";
        }
        long totalSeconds = Math.max(1L, (duration.toMillis() + 999L) / 1000L);
        long days = totalSeconds / 86_400L;
        long remainder = totalSeconds % 86_400L;
        long hours = remainder / 3_600L;
        remainder %= 3_600L;
        long minutes = remainder / 60L;
        long seconds = remainder % 60L;
        StringBuilder builder = new StringBuilder();
        if (days > 0L) {
            builder.append(days).append("d ");
        }
        if (hours > 0L) {
            builder.append(hours).append("h ");
        }
        if (minutes > 0L) {
            builder.append(minutes).append("m ");
        }
        if (seconds > 0L && days == 0L) {
            builder.append(seconds).append("s");
        }
        String formatted = builder.toString().trim();
        return formatted.isEmpty() ? "0s" : formatted;
    }

    private void audit(CommandSender actor, String action, String target, String details) {
        if (ctx == null || ctx.auditLog() == null) {
            return;
        }
        UUID actorId = actor instanceof Player player ? player.getUniqueId() : null;
        String actorName = actor == null ? "console" : actor.getName();
        ctx.auditLog().record(actorId, actorName, MODULE_ID, action, target, details);
    }

    private void sendRaw(CommandSender target, String miniMessage, String... keyValues) {
        if (ctx == null || ctx.messages() == null || target == null) {
            return;
        }
        if (keyValues == null || keyValues.length == 0) {
            ctx.messages().sendRaw(target, miniMessage, Map.of());
            return;
        }
        Map<String, String> placeholders = new java.util.LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            placeholders.put(keyValues[i], keyValues[i + 1] == null ? "" : keyValues[i + 1]);
        }
        ctx.messages().sendRaw(target, miniMessage, placeholders);
    }

    private static void validateSection(YamlConfiguration candidate, String section, ValidationResult result) {
        if (candidate.contains(section) && !candidate.isConfigurationSection(section)) {
            result.error(section + " must be a YAML mapping/section.");
        }
    }

    private static void validateLongRange(
            YamlConfiguration candidate, String path, long min, long max, ValidationResult result) {
        if (!candidate.contains(path)) {
            return;
        }
        Long value = asIntegral(candidate.get(path));
        if (value == null) {
            result.error(path + " must be an integer.");
            return;
        }
        if (value < min || value > max) {
            result.error(path + " must be between " + min + " and " + max + ".");
        }
    }

    private static void validateIntRange(
            YamlConfiguration candidate, String path, int min, int max, ValidationResult result) {
        if (!candidate.contains(path)) {
            return;
        }
        Long value = asIntegral(candidate.get(path));
        if (value == null) {
            result.error(path + " must be an integer.");
            return;
        }
        if (value < min || value > max) {
            result.error(path + " must be between " + min + " and " + max + ".");
        }
    }

    private static Long asIntegral(Object raw) {
        if (raw instanceof Integer || raw instanceof Long || raw instanceof Short || raw instanceof Byte) {
            return ((Number) raw).longValue();
        }
        return null;
    }
}
