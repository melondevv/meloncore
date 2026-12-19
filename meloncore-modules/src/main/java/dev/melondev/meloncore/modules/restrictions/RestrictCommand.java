package dev.melondev.meloncore.modules.restrictions;

import dev.melondev.meloncore.core.command.MelonSubCommand;
import dev.melondev.meloncore.core.config.ValidationResult;
import dev.melondev.meloncore.core.module.ModuleContext;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Administrative {@code /melon restrict} subcommand for live restriction management and audit logging.
 */
final class RestrictCommand implements MelonSubCommand {

    private static final String LIMITS_PATH = "item-policy.limits";
    private static final String CAPS_PATH = "enchantments.max-levels";

    private final RestrictionsModule module;

    RestrictCommand(RestrictionsModule module) {
        this.module = module;
    }

    @Override
    public String name() {
        return "restrict";
    }

    @Override
    public List<String> aliases() {
        return List.of("restrictions");
    }

    @Override
    public String description() {
        return "Manage item bans, stack limits, enchantment caps, and view restriction settings";
    }

    @Override
    public String usage() {
        return "/melon restrict <banitem|unbanitem|limit|enchantcap|list>";
    }

    @Override
    public String permission() {
        return RestrictionsModule.ADMIN_PERMISSION;
    }

    @Override
    public void execute(CommandSender sender, String label, String[] args) {
        if (args.length == 0) {
            sendUsage(sender);
            return;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "banitem" -> handleBanItem(sender, args);
            case "unbanitem" -> handleUnbanItem(sender, args);
            case "limit" -> handleLimit(sender, args);
            case "enchantcap" -> handleEnchantCap(sender, args);
            case "list" -> handleList(sender);
            default -> sendUsage(sender);
        }
    }

    private void sendUsage(CommandSender sender) {
        module.sendMessage(sender, "admin.usage", Map.of("usage", usage()));
    }

    private void handleBanItem(CommandSender sender, String[] args) {
        ModuleContext context = module.context();
        if (context == null) {
            return;
        }
        if (args.length < 2) {
            sendUsage(sender);
            return;
        }
        Material material = RestrictionsNames.matchMaterial(args[1]);
        if (material == null) {
            module.sendMessage(sender, "admin.unknown-material", Map.of("value", args[1]));
            return;
        }
        List<String> current = new ArrayList<>(context.config().getStringList("item-policy.banned-items"));
        for (String entry : current) {
            if (RestrictionsNames.matchMaterial(entry) == material) {
                module.sendMessage(sender, "admin.already", Map.of("target", material.name().toLowerCase(Locale.ROOT)));
                return;
            }
        }
        current.add(material.name().toLowerCase(Locale.ROOT));
        persist(sender, "item-policy.banned-items", current, "banitem",
                material.name().toLowerCase(Locale.ROOT), "added to banned-items");
    }

    private void handleUnbanItem(CommandSender sender, String[] args) {
        ModuleContext context = module.context();
        if (context == null) {
            return;
        }
        if (args.length < 2) {
            sendUsage(sender);
            return;
        }
        Material material = RestrictionsNames.matchMaterial(args[1]);
        if (material == null) {
            module.sendMessage(sender, "admin.unknown-material", Map.of("value", args[1]));
            return;
        }
        List<String> current = new ArrayList<>(context.config().getStringList("item-policy.banned-items"));
        boolean removed = current.removeIf(entry -> RestrictionsNames.matchMaterial(entry) == material);
        if (!removed) {
            module.sendMessage(sender, "admin.not-found",
                    Map.of("target", material.name().toLowerCase(Locale.ROOT)));
            return;
        }
        persist(sender, "item-policy.banned-items", current, "unbanitem",
                material.name().toLowerCase(Locale.ROOT), "removed from banned-items");
    }

    private void handleLimit(CommandSender sender, String[] args) {
        ModuleContext context = module.context();
        if (context == null) {
            return;
        }
        if (args.length < 3) {
            sendUsage(sender);
            return;
        }
        Material material = RestrictionsNames.matchMaterial(args[1]);
        if (material == null) {
            module.sendMessage(sender, "admin.unknown-material", Map.of("value", args[1]));
            return;
        }
        String existingKey = findSectionKey(context, LIMITS_PATH, material);
        String key = existingKey != null ? existingKey : material.name().toLowerCase(Locale.ROOT);
        String valueArg = args[2];
        if (isOff(valueArg)) {
            if (existingKey == null) {
                module.sendMessage(sender, "admin.not-found",
                        Map.of("target", material.name().toLowerCase(Locale.ROOT)));
                return;
            }
            persist(sender, LIMITS_PATH + "." + key, null, "limit",
                    material.name().toLowerCase(Locale.ROOT), "limit removed");
            return;
        }
        int limit;
        try {
            limit = Integer.parseInt(valueArg);
        } catch (NumberFormatException ex) {
            module.sendMessage(sender, "admin.invalid-value", Map.of("value", valueArg));
            return;
        }
        if (limit < 1 || limit > 2304) {
            module.sendMessage(sender, "admin.invalid-value", Map.of("value", valueArg));
            return;
        }
        persist(sender, LIMITS_PATH + "." + key, limit, "limit",
                material.name().toLowerCase(Locale.ROOT), "limit set to " + limit);
    }

    private void handleEnchantCap(CommandSender sender, String[] args) {
        ModuleContext context = module.context();
        if (context == null) {
            return;
        }
        if (args.length < 3) {
            sendUsage(sender);
            return;
        }
        String normalized = RestrictionsNames.normalizeKey(args[1]);
        if (!RestrictionsNames.isValidEnchantment(normalized)) {
            module.sendMessage(sender, "admin.unknown-enchant", Map.of("value", args[1]));
            return;
        }
        String existingKey = findEnchantKey(context, normalized);
        String key = existingKey;
        if (key == null) {
            NamespacedKey namespaced = NamespacedKey.fromString(normalized);
            key = namespaced != null ? namespaced.getKey() : args[1].trim().toLowerCase(Locale.ROOT);
        }
        String target = normalized.contains(":") ? normalized.substring(normalized.indexOf(':') + 1) : normalized;
        String valueArg = args[2];
        if (isOff(valueArg)) {
            if (existingKey == null) {
                module.sendMessage(sender, "admin.not-found", Map.of("target", target));
                return;
            }
            persist(sender, CAPS_PATH + "." + key, null, "enchantcap", normalized, "cap removed");
            return;
        }
        int level;
        try {
            level = Integer.parseInt(valueArg);
        } catch (NumberFormatException ex) {
            module.sendMessage(sender, "admin.invalid-value", Map.of("value", valueArg));
            return;
        }
        if (level < 1 || level > 127) {
            module.sendMessage(sender, "admin.invalid-value", Map.of("value", valueArg));
            return;
        }
        persist(sender, CAPS_PATH + "." + key, level, "enchantcap", normalized, "cap set to " + level);
    }

    private void handleList(CommandSender sender) {
        RestrictionsConfig cfg = module.config();
        String items = cfg.itemPolicy().bannedItems().stream()
                .map(material -> material.name().toLowerCase(Locale.ROOT))
                .sorted()
                .collect(Collectors.joining(", "));
        if (items.isEmpty()) {
            items = "none";
        }
        String limits = cfg.itemPolicy().limits().entrySet().stream()
                .sorted(Map.Entry.comparingByKey((a, b) -> a.name().compareTo(b.name())))
                .map(entry -> entry.getKey().name().toLowerCase(Locale.ROOT) + "=" + entry.getValue())
                .collect(Collectors.joining(", "));
        if (limits.isEmpty()) {
            limits = "none";
        }
        String bannedEnchants = cfg.enchantPolicy().bannedKeys().stream()
                .map(RestrictCommand::stripNamespace)
                .sorted()
                .collect(Collectors.joining(", "));
        if (bannedEnchants.isEmpty()) {
            bannedEnchants = "none";
        }
        String caps = cfg.enchantPolicy().maxLevels().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> stripNamespace(entry.getKey()) + "=" + entry.getValue())
                .collect(Collectors.joining(", "));
        if (caps.isEmpty()) {
            caps = "none";
        }
        String potions = cfg.potionPolicy().bannedTypes().stream()
                .map(type -> type.name().toLowerCase(Locale.ROOT))
                .sorted()
                .collect(Collectors.joining(", "));
        if (potions.isEmpty()) {
            potions = "none";
        }
        String effects = cfg.potionPolicy().bannedEffectKeys().stream()
                .map(RestrictCommand::stripNamespace)
                .sorted()
                .collect(Collectors.joining(", "));
        if (effects.isEmpty()) {
            effects = "none";
        }
        String cooldowns = cfg.cooldowns().ticks().entrySet().stream()
                .sorted(Map.Entry.comparingByKey((a, b) -> a.name().compareTo(b.name())))
                .map(entry -> entry.getKey().name().toLowerCase(Locale.ROOT) + "=" + formatSeconds(entry.getValue()))
                .collect(Collectors.joining(", "));
        if (cooldowns.isEmpty()) {
            cooldowns = "none";
        }
        module.sendMessage(sender, "admin.list-header", Map.of());
        module.sendMessage(sender, "admin.list-items", Map.of("items", items));
        module.sendMessage(sender, "admin.list-limits", Map.of("limits", limits));
        module.sendMessage(sender, "admin.list-enchants", Map.of("enchants", bannedEnchants, "caps", caps));
        module.sendMessage(sender, "admin.list-potions", Map.of(
                "potions", potions,
                "effects", effects,
                "tier", String.valueOf(cfg.potionPolicy().banTierTwo())
        ));
        module.sendMessage(sender, "admin.list-cooldowns", Map.of("cooldowns", cooldowns));
        module.sendMessage(sender, "admin.list-afk", Map.of(
                "enabled", String.valueOf(cfg.afk().enabled()),
                "timeout", String.valueOf(cfg.afk().timeoutSeconds())
        ));
    }

    private void persist(CommandSender sender, String key, Object value, String action,
                         String auditTarget, String details) {
        ModuleContext context = module.context();
        if (context == null) {
            return;
        }
        if (context.configManager() == null) {
            module.sendMessage(sender, "admin.error", Map.of("error", "config manager unavailable"));
            return;
        }
        ValidationResult result = context.configManager().updateModuleSetting(RestrictionsModule.ID, key, value);
        if (!result.isValid()) {
            module.sendMessage(sender, "admin.error", Map.of("error", String.join("; ", result.errors())));
            return;
        }
        module.applyUpdatedConfig();
        if (context.auditLog() != null) {
            UUID actorId = sender instanceof Player player ? player.getUniqueId() : null;
            context.auditLog().record(actorId, sender.getName(), RestrictionsModule.ID, action, auditTarget, details);
        }
        module.sendMessage(sender, "admin.updated", Map.of(
                "action", action,
                "target", auditTarget,
                "value", value == null ? "none" : String.valueOf(value)
        ));
    }

    private static String findSectionKey(ModuleContext context, String path, Material material) {
        ConfigurationSection section = context.config().getConfigurationSection(path);
        if (section == null) {
            return null;
        }
        for (String key : section.getKeys(false)) {
            if (RestrictionsNames.matchMaterial(key) == material) {
                return key;
            }
        }
        return null;
    }

    private static String findEnchantKey(ModuleContext context, String normalizedKey) {
        ConfigurationSection section = context.config().getConfigurationSection(CAPS_PATH);
        if (section == null) {
            return null;
        }
        for (String key : section.getKeys(false)) {
            if (RestrictionsNames.normalizeKey(key).equals(normalizedKey)) {
                return key;
            }
        }
        return null;
    }

    private static boolean isOff(String value) {
        return "off".equalsIgnoreCase(value) || "remove".equalsIgnoreCase(value) || "none".equalsIgnoreCase(value);
    }

    private static String stripNamespace(String key) {
        if (key == null) {
            return "";
        }
        int colon = key.indexOf(':');
        return colon >= 0 ? key.substring(colon + 1) : key;
    }

    private static String formatSeconds(long ticks) {
        double seconds = ticks / 20.0;
        if (seconds == Math.rint(seconds)) {
            return String.valueOf((long) seconds);
        }
        return String.valueOf(seconds);
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return List.of("banitem", "unbanitem", "limit", "enchantcap", "list");
        }
        if (args.length == 2) {
            return switch (args[0].toLowerCase(Locale.ROOT)) {
                case "banitem", "unbanitem", "limit" -> materialNames();
                case "enchantcap" -> RestrictionsNames.knownEnchantmentNames().stream().sorted().toList();
                default -> List.of();
            };
        }
        if (args.length == 3) {
            return switch (args[0].toLowerCase(Locale.ROOT)) {
                case "limit" -> List.of("16", "32", "64", "off");
                case "enchantcap" -> List.of("1", "2", "3", "4", "5", "off");
                default -> List.of();
            };
        }
        return List.of();
    }

    private static List<String> materialNames() {
        List<String> names = new ArrayList<>();
        for (Material material : Material.values()) {
            if (!material.isLegacy()) {
                names.add(material.name().toLowerCase(Locale.ROOT));
            }
        }
        return names;
    }
}
