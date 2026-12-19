package dev.melondev.meloncore.modules.restrictions;

import dev.melondev.meloncore.core.config.ValidationResult;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.potion.PotionType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Immutable, validated snapshot of {@code modules/restrictions.yml}.
 */
public final class RestrictionsConfig {

    public static final String DEFAULT_BYPASS_PERMISSION = "meloncore.restrictions.bypass";
    public static final String DEFAULT_DEATH_DROP_TAG = "meloncore:death_drop";
    public static final String DEFAULT_CUSTOM_ITEM_TAG = "meloncore:custom_item";
    public static final String DEFAULT_HIDDEN_NAME = "Someone";

    public enum BanAction {
        REMOVE,
        DROP,
        BLOCK_ONLY
    }

    public record ItemPolicy(
            boolean enabled,
            Set<Material> bannedItems,
            BanAction banAction,
            Map<Material, Integer> limits,
            boolean enforceOnJoin,
            int auditIntervalSeconds
    ) {}

    public record EnchantPolicy(
            boolean enabled,
            Set<String> bannedKeys,
            Map<String, Integer> maxLevels
    ) {}

    public record PotionPolicy(
            boolean enabled,
            Set<PotionType> bannedTypes,
            Set<String> bannedEffectKeys,
            boolean banTierTwo,
            boolean applyToTippedArrows,
            Map<String, Integer> durationOverridesSeconds
    ) {}

    public record CooldownSettings(
            boolean enabled,
            Map<Material, Long> ticks
    ) {}

    public record AfkSettings(
            boolean enabled,
            int timeoutSeconds,
            int checkIntervalSeconds,
            boolean announce,
            boolean protectionEnabled,
            boolean protectFromPlayers,
            boolean protectFromMobs
    ) {}

    public record DeathSettings(
            boolean enabled,
            boolean customMessages,
            Map<String, String> messages,
            boolean hideInvisibleNames,
            String hiddenName,
            boolean soundEnabled,
            Sound sound,
            float soundVolume,
            float soundPitch,
            boolean particleEnabled,
            Particle particle,
            int particleCount
    ) {}

    public record DropSettings(
            boolean itemClumpEnabled,
            double itemClumpRadius,
            int itemClumpMaxStack,
            boolean xpClumpEnabled,
            double xpClumpRadius,
            boolean immortalDeathDrops,
            NamespacedKey deathDropTag,
            boolean glowCustomDrops,
            NamespacedKey customItemTag
    ) {}

    private static final Map<String, String> DEFAULT_MESSAGES;
    private static final Map<String, String> DEFAULT_DEATH_MESSAGES;

    static {
        Map<String, String> messages = new LinkedHashMap<>();
        messages.put("afk-enabled", "<prefix><#9CA3AF>You are now AFK.");
        messages.put("afk-disabled", "<prefix><#5CE65C>You are no longer AFK.");
        messages.put("afk-broadcast-enabled", "<prefix><#FBBF24><player> <#9CA3AF>is now AFK.");
        messages.put("afk-broadcast-disabled", "<prefix><#5CE65C><player> <#9CA3AF>is no longer AFK.");
        messages.put("afk-feature-disabled", "<prefix><#FB7185>AFK detection is currently disabled.");
        messages.put("cooldown", "<prefix><#FB7185>Please wait <#5CE65C><seconds>s <#FB7185>before using <#E5E7EB><item><#FB7185> again.");
        messages.put("item-blocked", "<prefix><#FB7185>That item is restricted: <#E5E7EB><item><#FB7185>.");
        messages.put("item-removed", "<prefix><#FB7185>Restricted item removed: <#E5E7EB><item><#FB7185>.");
        messages.put("item-dropped", "<prefix><#FBBF24>Restricted item dropped: <#E5E7EB><item><#FBBF24>.");
        messages.put("enchant-blocked", "<prefix><#FB7185>That enchantment is restricted.");
        messages.put("potion-blocked", "<prefix><#FB7185>That potion is restricted: <#E5E7EB><item><#FB7185>.");
        messages.put("admin.usage", "<prefix><#FB7185>Usage: <#E5E7EB><usage>");
        messages.put("admin.list-header", "<prefix><#5CE65C><bold>Restrictions Summary</bold>");
        messages.put("admin.list-items", "<#9CA3AF>Banned items: <#E5E7EB><items>");
        messages.put("admin.list-limits", "<#9CA3AF>Item limits: <#E5E7EB><limits>");
        messages.put("admin.list-enchants", "<#9CA3AF>Banned enchants: <#E5E7EB><enchants> <#9CA3AF>| Caps: <#E5E7EB><caps>");
        messages.put("admin.list-potions", "<#9CA3AF>Banned potions: <#E5E7EB><potions> <#9CA3AF>| Effects: <#E5E7EB><effects> <#9CA3AF>| Tier-II ban: <#E5E7EB><tier>");
        messages.put("admin.list-cooldowns", "<#9CA3AF>Cooldowns: <#E5E7EB><cooldowns>");
        messages.put("admin.list-afk", "<#9CA3AF>AFK enabled: <#E5E7EB><enabled> <#9CA3AF>| Timeout: <#E5E7EB><timeout>s");
        messages.put("admin.updated", "<prefix><#5CE65C>Updated <#E5E7EB><action> <#9CA3AF>for <#E5E7EB><target><#5CE65C>.");
        messages.put("admin.already", "<prefix><#FBBF24>Already configured: <#E5E7EB><target>");
        messages.put("admin.not-found", "<prefix><#FB7185>No matching entry was found for <#E5E7EB><target><#FB7185>.");
        messages.put("admin.unknown-material", "<prefix><#FB7185>Unknown material: <#E5E7EB><value>");
        messages.put("admin.unknown-enchant", "<prefix><#FB7185>Unknown enchantment: <#E5E7EB><value>");
        messages.put("admin.invalid-value", "<prefix><#FB7185>Invalid value: <#E5E7EB><value>");
        messages.put("admin.error", "<prefix><#FB7185>Configuration error: <#E5E7EB><error>");
        DEFAULT_MESSAGES = Collections.unmodifiableMap(messages);

        Map<String, String> death = new LinkedHashMap<>();
        death.put("default", "<#E5E7EB><victim> <#9CA3AF>died.");
        death.put("by-player", "<#E5E7EB><victim> <#9CA3AF>was slain by <#FB7185><attacker> <#9CA3AF>using <#E5E7EB><weapon><#9CA3AF>.");
        death.put("by-mob", "<#E5E7EB><victim> <#9CA3AF>was slain by <#FBBF24><attacker><#9CA3AF>.");
        death.put("environmental", "<#E5E7EB><victim> <#9CA3AF>perished (<#9CA3AF><cause><#9CA3AF>).");
        DEFAULT_DEATH_MESSAGES = Collections.unmodifiableMap(death);
    }

    private final boolean allowOpBypass;
    private final String bypassPermission;
    private final ItemPolicy itemPolicy;
    private final EnchantPolicy enchantPolicy;
    private final PotionPolicy potionPolicy;
    private final CooldownSettings cooldowns;
    private final AfkSettings afk;
    private final DeathSettings deaths;
    private final DropSettings drops;
    private final Map<String, String> messages;

    private RestrictionsConfig(
            boolean allowOpBypass,
            String bypassPermission,
            ItemPolicy itemPolicy,
            EnchantPolicy enchantPolicy,
            PotionPolicy potionPolicy,
            CooldownSettings cooldowns,
            AfkSettings afk,
            DeathSettings deaths,
            DropSettings drops,
            Map<String, String> messages
    ) {
        this.allowOpBypass = allowOpBypass;
        this.bypassPermission = bypassPermission;
        this.itemPolicy = itemPolicy;
        this.enchantPolicy = enchantPolicy;
        this.potionPolicy = potionPolicy;
        this.cooldowns = cooldowns;
        this.afk = afk;
        this.deaths = deaths;
        this.drops = drops;
        this.messages = Collections.unmodifiableMap(new LinkedHashMap<>(messages));
    }

    public static RestrictionsConfig defaults() {
        return from(new YamlConfiguration());
    }

    public boolean allowOpBypass() {
        return allowOpBypass;
    }

    public String bypassPermission() {
        return bypassPermission;
    }

    public ItemPolicy itemPolicy() {
        return itemPolicy;
    }

    public EnchantPolicy enchantPolicy() {
        return enchantPolicy;
    }

    public PotionPolicy potionPolicy() {
        return potionPolicy;
    }

    public CooldownSettings cooldowns() {
        return cooldowns;
    }

    public AfkSettings afk() {
        return afk;
    }

    public DeathSettings deaths() {
        return deaths;
    }

    public DropSettings drops() {
        return drops;
    }

    public Map<String, String> messages() {
        return messages;
    }

    public String message(String key, String fallback) {
        String value = messages.get(key);
        if (value != null) {
            return value;
        }
        return fallback != null ? fallback : DEFAULT_MESSAGES.get(key);
    }

    public String deathMessage(String category, String fallback) {
        String value = deaths.messages().get(category);
        if (value != null) {
            return value;
        }
        return deaths.messages().getOrDefault("default", fallback != null ? fallback : DEFAULT_DEATH_MESSAGES.get("default"));
    }

    // ------------------------------------------------------------------
    // Parsing
    // ------------------------------------------------------------------

    public static RestrictionsConfig from(YamlConfiguration yaml) {
        YamlConfiguration y = yaml == null ? new YamlConfiguration() : yaml;

        boolean allowOpBypass = bool(y, "bypass.allow-op-bypass", false);
        String bypassPermission = string(y, "bypass.permission", DEFAULT_BYPASS_PERMISSION);
        if (bypassPermission.isBlank()) {
            bypassPermission = DEFAULT_BYPASS_PERMISSION;
        }

        Set<Material> bannedItems = EnumSet.noneOf(Material.class);
        for (String raw : stringList(y, "item-policy.banned-items")) {
            Material material = RestrictionsNames.matchMaterial(raw);
            if (material != null) {
                bannedItems.add(material);
            }
        }
        Map<Material, Integer> itemLimits = new EnumMap<>(Material.class);
        ConfigurationSection limitSection = y.getConfigurationSection("item-policy.limits");
        if (limitSection != null) {
            for (String key : limitSection.getKeys(false)) {
                Material material = RestrictionsNames.matchMaterial(key);
                Object raw = limitSection.get(key);
                if (material != null && raw instanceof Number number && number.intValue() > 0) {
                    itemLimits.put(material, number.intValue());
                }
            }
        }
        BanAction action = parseBanAction(string(y, "item-policy.ban-action", "REMOVE"));
        ItemPolicy itemPolicy = new ItemPolicy(
                bool(y, "item-policy.enabled", true),
                Collections.unmodifiableSet(EnumSet.copyOf(bannedItems.isEmpty() ? EnumSet.noneOf(Material.class) : bannedItems)),
                action,
                Collections.unmodifiableMap(itemLimits),
                bool(y, "item-policy.enforce-on-join", true),
                intValue(y, "item-policy.audit-interval-seconds", 60)
        );

        Set<String> bannedEnchants = new LinkedHashSet<>();
        for (String raw : stringList(y, "enchantments.banned")) {
            String normalized = RestrictionsNames.normalizeKey(raw);
            if (!normalized.isEmpty()) {
                bannedEnchants.add(normalized);
            }
        }
        Map<String, Integer> enchantCaps = new LinkedHashMap<>();
        ConfigurationSection capSection = y.getConfigurationSection("enchantments.max-levels");
        if (capSection != null) {
            for (String key : capSection.getKeys(false)) {
                String normalized = RestrictionsNames.normalizeKey(key);
                Object raw = capSection.get(key);
                if (!normalized.isEmpty() && raw instanceof Number number && number.intValue() > 0) {
                    enchantCaps.put(normalized, number.intValue());
                }
            }
        }
        EnchantPolicy enchantPolicy = new EnchantPolicy(
                bool(y, "enchantments.enabled", true),
                Collections.unmodifiableSet(bannedEnchants),
                Collections.unmodifiableMap(enchantCaps)
        );

        Set<PotionType> bannedPotionTypes = EnumSet.noneOf(PotionType.class);
        for (String raw : stringList(y, "potions.banned-types")) {
            PotionType type = RestrictionsNames.parsePotionType(raw);
            if (type != null) {
                bannedPotionTypes.add(type);
            }
        }
        Set<String> bannedEffects = new LinkedHashSet<>();
        for (String raw : stringList(y, "potions.banned-effects")) {
            String normalized = RestrictionsNames.normalizeKey(raw);
            if (!normalized.isEmpty()) {
                bannedEffects.add(normalized);
            }
        }
        Map<String, Integer> durationOverrides = new LinkedHashMap<>();
        ConfigurationSection durationSection = y.getConfigurationSection("potions.duration-overrides");
        if (durationSection != null) {
            for (String key : durationSection.getKeys(false)) {
                String normalized = RestrictionsNames.normalizeKey(key);
                Object raw = durationSection.get(key);
                if (!normalized.isEmpty() && raw instanceof Number number && number.intValue() > 0) {
                    durationOverrides.put(normalized, number.intValue());
                }
            }
        }
        PotionPolicy potionPolicy = new PotionPolicy(
                bool(y, "potions.enabled", true),
                Collections.unmodifiableSet(bannedPotionTypes),
                Collections.unmodifiableSet(bannedEffects),
                bool(y, "potions.ban-tier-two", false),
                bool(y, "potions.apply-to-tipped-arrows", true),
                Collections.unmodifiableMap(durationOverrides)
        );

        Map<Material, Long> cooldownTicks = new EnumMap<>(Material.class);
        ConfigurationSection cooldownSection = y.getConfigurationSection("cooldowns.items");
        if (cooldownSection != null) {
            for (String key : cooldownSection.getKeys(false)) {
                Material material = RestrictionsNames.matchMaterial(key);
                Object raw = cooldownSection.get(key);
                if (material != null && raw instanceof Number number && number.doubleValue() > 0) {
                    long ticks = Math.max(1L, Math.round(number.doubleValue() * 20.0));
                    cooldownTicks.put(material, ticks);
                }
            }
        }
        CooldownSettings cooldowns = new CooldownSettings(
                bool(y, "cooldowns.enabled", true),
                Collections.unmodifiableMap(cooldownTicks)
        );

        AfkSettings afk = new AfkSettings(
                bool(y, "afk.enabled", true),
                intValue(y, "afk.timeout-seconds", 300),
                intValue(y, "afk.check-interval-seconds", 10),
                bool(y, "afk.announce", false),
                bool(y, "afk.protection.enabled", true),
                bool(y, "afk.protection.block-player-attacks", true),
                bool(y, "afk.protection.block-mob-attacks", true)
        );

        Map<String, String> deathMessages = new LinkedHashMap<>(DEFAULT_DEATH_MESSAGES);
        ConfigurationSection deathMessageSection = y.getConfigurationSection("deaths.messages");
        if (deathMessageSection != null) {
            for (String key : deathMessageSection.getKeys(false)) {
                Object raw = deathMessageSection.get(key);
                if (raw instanceof String value) {
                    deathMessages.put(key, value);
                }
            }
        }
        Sound sound = parseSound(string(y, "deaths.sound.name", "ENTITY_PLAYER_DEATH"));
        Particle particle = parseParticle(string(y, "deaths.particle.type", "SOUL"));
        String hiddenName = string(y, "deaths.hidden-name", DEFAULT_HIDDEN_NAME);
        if (hiddenName.isBlank()) {
            hiddenName = DEFAULT_HIDDEN_NAME;
        }
        DeathSettings deaths = new DeathSettings(
                bool(y, "deaths.enabled", true),
                bool(y, "deaths.custom-messages", true),
                Collections.unmodifiableMap(deathMessages),
                bool(y, "deaths.hide-invisible-names", true),
                hiddenName,
                bool(y, "deaths.sound.enabled", true),
                sound,
                (float) doubleValue(y, "deaths.sound.volume", 1.0),
                (float) doubleValue(y, "deaths.sound.pitch", 1.0),
                bool(y, "deaths.particle.enabled", true),
                particle,
                intValue(y, "deaths.particle.count", 20)
        );

        DropSettings drops = new DropSettings(
                bool(y, "drops.item-clump.enabled", true),
                doubleValue(y, "drops.item-clump.radius", 1.5),
                intValue(y, "drops.item-clump.max-stack-size", 0),
                bool(y, "drops.xp-clump.enabled", true),
                doubleValue(y, "drops.xp-clump.radius", 2.0),
                bool(y, "drops.immortal-death-drops.enabled", true),
                parseKey(string(y, "drops.immortal-death-drops.tag", DEFAULT_DEATH_DROP_TAG),
                        keyOrFallback(DEFAULT_DEATH_DROP_TAG)),
                bool(y, "drops.glow-custom-drops.enabled", true),
                parseKey(string(y, "drops.glow-custom-drops.custom-item-key", DEFAULT_CUSTOM_ITEM_TAG),
                        keyOrFallback(DEFAULT_CUSTOM_ITEM_TAG))
        );

        Map<String, String> messages = new LinkedHashMap<>(DEFAULT_MESSAGES);
        ConfigurationSection messageSection = y.getConfigurationSection("messages");
        if (messageSection != null) {
            collectMessages(messageSection, "", messages);
        }

        return new RestrictionsConfig(
                allowOpBypass,
                bypassPermission,
                itemPolicy,
                enchantPolicy,
                potionPolicy,
                cooldowns,
                afk,
                deaths,
                drops,
                messages
        );
    }

    private static void collectMessages(ConfigurationSection section, String prefix, Map<String, String> out) {
        for (String key : section.getKeys(false)) {
            String path = prefix.isEmpty() ? key : prefix + "." + key;
            Object raw = section.get(key);
            if (raw instanceof ConfigurationSection child) {
                collectMessages(child, path, out);
            } else if (raw instanceof String value) {
                out.put(path, value);
            }
        }
    }

    private static BanAction parseBanAction(String raw) {
        if (raw == null) {
            return BanAction.REMOVE;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        try {
            return BanAction.valueOf(normalized);
        } catch (IllegalArgumentException unknown) {
            return BanAction.REMOVE;
        }
    }

    private static Sound parseSound(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim().toLowerCase(Locale.ROOT);
        String keyPath = trimmed.contains(":") ? trimmed.substring(trimmed.indexOf(':') + 1) : trimmed;
        String dotted = keyPath.replace('_', '.');
        try {
            NamespacedKey dottedKey = NamespacedKey.minecraft(dotted);
            Sound found = org.bukkit.Registry.SOUNDS.get(dottedKey);
            if (found != null) {
                return found;
            }
            NamespacedKey rawKey = NamespacedKey.minecraft(keyPath);
            Sound byRaw = org.bukkit.Registry.SOUNDS.get(rawKey);
            if (byRaw != null) {
                return byRaw;
            }
        } catch (Throwable ignored) {
            // Fall through to static field lookup when RegistryAccess is unavailable (e.g., unit tests)
        }
        String fieldName = RestrictionsNames.enumName(raw);
        if (!fieldName.isEmpty()) {
            try {
                Object val = Sound.class.getField(fieldName).get(null);
                if (val instanceof Sound s) {
                    return s;
                }
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private static Particle parseParticle(String raw) {
        String normalized = RestrictionsNames.enumName(raw);
        if (normalized.isEmpty()) {
            return null;
        }
        try {
            return Particle.valueOf(normalized);
        } catch (Throwable unknown) {
            return null;
        }
    }

    private static NamespacedKey parseKey(String raw, NamespacedKey fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if (!normalized.contains(":")) {
            normalized = "meloncore:" + normalized;
        }
        NamespacedKey key = NamespacedKey.fromString(normalized);
        return key != null ? key : fallback;
    }

    private static NamespacedKey keyOrFallback(String raw) {
        NamespacedKey key = NamespacedKey.fromString(raw);
        if (key == null) {
            throw new IllegalStateException("Invalid built-in key: " + raw);
        }
        return key;
    }

    private static boolean bool(YamlConfiguration y, String path, boolean fallback) {
        Object raw = y.get(path);
        return raw instanceof Boolean value ? value : fallback;
    }

    private static int intValue(YamlConfiguration y, String path, int fallback) {
        Object raw = y.get(path);
        return raw instanceof Number number ? number.intValue() : fallback;
    }

    private static double doubleValue(YamlConfiguration y, String path, double fallback) {
        Object raw = y.get(path);
        return raw instanceof Number number ? number.doubleValue() : fallback;
    }

    private static String string(YamlConfiguration y, String path, String fallback) {
        Object raw = y.get(path);
        return raw instanceof String value ? value : fallback;
    }

    private static List<String> stringList(YamlConfiguration y, String path) {
        Object raw = y.get(path);
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (Object element : list) {
            if (element instanceof String value) {
                result.add(value);
            }
        }
        return result;
    }

    // ------------------------------------------------------------------
    // Validation
    // ------------------------------------------------------------------

    public static ValidationResult validate(YamlConfiguration yaml) {
        ValidationResult result = ValidationResult.ok();
        if (yaml == null) {
            return result.error("Configuration cannot be null.");
        }

        if (yaml.contains("enabled") && !(yaml.get("enabled") instanceof Boolean)) {
            result.error("enabled must be true or false.");
        }
        if (yaml.contains("schema-version")) {
            checkInteger(yaml, "schema-version", 1, Integer.MAX_VALUE, result);
        }

        validateBoolean(yaml, "bypass.allow-op-bypass", result);
        if (yaml.contains("bypass.permission")) {
            Object raw = yaml.get("bypass.permission");
            if (!(raw instanceof String value) || value.isBlank()) {
                result.error("bypass.permission must be a non-empty string.");
            }
        }

        validateBoolean(yaml, "item-policy.enabled", result);
        validateBoolean(yaml, "item-policy.enforce-on-join", result);
        if (yaml.contains("item-policy.ban-action")) {
            Object raw = yaml.get("item-policy.ban-action");
            if (!(raw instanceof String value)) {
                result.error("item-policy.ban-action must be REMOVE, DROP, or BLOCK_ONLY.");
            } else {
                String normalized = value.trim().toUpperCase(Locale.ROOT).replace('-', '_');
                if (!normalized.equals("REMOVE") && !normalized.equals("DROP") && !normalized.equals("BLOCK_ONLY")) {
                    result.error("item-policy.ban-action must be REMOVE, DROP, or BLOCK_ONLY (found '" + value + "').");
                }
            }
        }
        validateMaterialList(yaml, "item-policy.banned-items", result);
        validateMaterialNumberSection(yaml, "item-policy.limits", 1, 2304, result);
        checkInteger(yaml, "item-policy.audit-interval-seconds", 0, 3600, result);

        validateBoolean(yaml, "enchantments.enabled", result);
        validateEnchantList(yaml, "enchantments.banned", result);
        validateEnchantLevelSection(yaml, "enchantments.max-levels", result);

        validateBoolean(yaml, "potions.enabled", result);
        validateBoolean(yaml, "potions.ban-tier-two", result);
        validateBoolean(yaml, "potions.apply-to-tipped-arrows", result);
        validatePotionTypeList(yaml, "potions.banned-types", result);
        validateEffectList(yaml, "potions.banned-effects", result);
        validateEffectDurationSection(yaml, "potions.duration-overrides", result);

        validateBoolean(yaml, "cooldowns.enabled", result);
        validateCooldownSection(yaml, "cooldowns.items", result);

        validateBoolean(yaml, "afk.enabled", result);
        validateBoolean(yaml, "afk.announce", result);
        validateBoolean(yaml, "afk.protection.enabled", result);
        validateBoolean(yaml, "afk.protection.block-player-attacks", result);
        validateBoolean(yaml, "afk.protection.block-mob-attacks", result);
        checkInteger(yaml, "afk.timeout-seconds", 5, 86400, result);
        checkInteger(yaml, "afk.check-interval-seconds", 1, 300, result);

        validateBoolean(yaml, "deaths.enabled", result);
        validateBoolean(yaml, "deaths.custom-messages", result);
        validateBoolean(yaml, "deaths.hide-invisible-names", result);
        validateBoolean(yaml, "deaths.sound.enabled", result);
        validateBoolean(yaml, "deaths.particle.enabled", result);
        validateStringMap(yaml, "deaths.messages", result);
        validateHiddenName(yaml, "deaths.hidden-name", result);
        validateSoundName(yaml, "deaths.sound.name", result);
        validateParticleName(yaml, "deaths.particle.type", result);
        checkDouble(yaml, "deaths.sound.volume", 0.0, 5.0, result);
        checkDouble(yaml, "deaths.sound.pitch", 0.5, 2.0, result);
        checkInteger(yaml, "deaths.particle.count", 1, 200, result);

        validateBoolean(yaml, "drops.item-clump.enabled", result);
        validateBoolean(yaml, "drops.xp-clump.enabled", result);
        validateBoolean(yaml, "drops.immortal-death-drops.enabled", result);
        validateBoolean(yaml, "drops.glow-custom-drops.enabled", result);
        checkDouble(yaml, "drops.item-clump.radius", 0.25, 8.0, result);
        checkDouble(yaml, "drops.xp-clump.radius", 0.25, 8.0, result);
        checkInteger(yaml, "drops.item-clump.max-stack-size", 0, 64, result);
        validateNamespacedKey(yaml, "drops.immortal-death-drops.tag", result);
        validateNamespacedKey(yaml, "drops.glow-custom-drops.custom-item-key", result);

        validateStringMap(yaml, "messages", result);

        return result;
    }

    private static void validateBoolean(YamlConfiguration y, String path, ValidationResult r) {
        if (y.contains(path) && !(y.get(path) instanceof Boolean)) {
            r.error(path + " must be true or false.");
        }
    }

    private static void validateStringMap(YamlConfiguration y, String path, ValidationResult r) {
        if (!y.contains(path)) {
            return;
        }
        Object raw = y.get(path);
        if (!(raw instanceof ConfigurationSection section)) {
            r.error(path + " must be a map of message strings.");
            return;
        }
        validateStringMapSection(section, path, r);
    }

    private static void validateStringMapSection(ConfigurationSection section, String path, ValidationResult r) {
        for (String key : section.getKeys(false)) {
            String childPath = path + "." + key;
            Object value = section.get(key);
            if (value instanceof ConfigurationSection child) {
                validateStringMapSection(child, childPath, r);
            } else if (!(value instanceof String)) {
                r.error(childPath + " must be a string.");
            }
        }
    }

    private static void validateMaterialList(YamlConfiguration y, String path, ValidationResult r) {
        if (!y.contains(path)) {
            return;
        }
        Object raw = y.get(path);
        if (!(raw instanceof List<?> list)) {
            r.error(path + " must be a list of material names.");
            return;
        }
        for (Object element : list) {
            if (!(element instanceof String name) || RestrictionsNames.matchMaterial(name) == null) {
                r.error(path + " contains an unknown material: '" + element + "'.");
            }
        }
    }

    private static void validateEnchantList(YamlConfiguration y, String path, ValidationResult r) {
        if (!y.contains(path)) {
            return;
        }
        Object raw = y.get(path);
        if (!(raw instanceof List<?> list)) {
            r.error(path + " must be a list of enchantment names.");
            return;
        }
        for (Object element : list) {
            if (!(element instanceof String name)) {
                r.error(path + " contains a non-string enchantment entry.");
                continue;
            }
            String normalized = RestrictionsNames.normalizeKey(name);
            if (!RestrictionsNames.isValidEnchantment(normalized)) {
                r.error(path + " contains an unknown enchantment: '" + name + "'.");
            }
        }
    }

    private static void validatePotionTypeList(YamlConfiguration y, String path, ValidationResult r) {
        if (!y.contains(path)) {
            return;
        }
        Object raw = y.get(path);
        if (!(raw instanceof List<?> list)) {
            r.error(path + " must be a list of potion types.");
            return;
        }
        for (Object element : list) {
            if (!(element instanceof String name) || RestrictionsNames.parsePotionType(name) == null) {
                r.error(path + " contains an unknown potion type: '" + element + "'.");
            }
        }
    }

    private static void validateEffectList(YamlConfiguration y, String path, ValidationResult r) {
        if (!y.contains(path)) {
            return;
        }
        Object raw = y.get(path);
        if (!(raw instanceof List<?> list)) {
            r.error(path + " must be a list of potion effect names.");
            return;
        }
        for (Object element : list) {
            if (!(element instanceof String name)) {
                r.error(path + " contains a non-string effect entry.");
                continue;
            }
            String normalized = RestrictionsNames.normalizeKey(name);
            if (!RestrictionsNames.isValidEffectKey(normalized)) {
                r.error(path + " contains an unknown potion effect: '" + name + "'.");
            }
        }
    }

    private static void validateMaterialNumberSection(YamlConfiguration y, String path, int min, int max, ValidationResult r) {
        ConfigurationSection section = mapSection(y, path, r);
        if (section == null) {
            return;
        }
        for (String key : section.getKeys(false)) {
            String childPath = path + "." + key;
            if (RestrictionsNames.matchMaterial(key) == null) {
                r.error(childPath + " has an unknown material key: '" + key + "'.");
            }
            Object raw = section.get(key);
            if (!(raw instanceof Number number)) {
                r.error(childPath + " must be a number.");
                continue;
            }
            double value = number.doubleValue();
            if (value != Math.rint(value)) {
                r.error(childPath + " must be an integer.");
                continue;
            }
            if (value < min || value > max) {
                r.error(childPath + " must be between " + min + " and " + max + ".");
            }
        }
    }

    private static void validateEnchantLevelSection(YamlConfiguration y, String path, ValidationResult r) {
        ConfigurationSection section = mapSection(y, path, r);
        if (section == null) {
            return;
        }
        for (String key : section.getKeys(false)) {
            String childPath = path + "." + key;
            String normalized = RestrictionsNames.normalizeKey(key);
            if (!RestrictionsNames.isValidEnchantment(normalized)) {
                r.error(childPath + " has an unknown enchantment key: '" + key + "'.");
            }
            Object raw = section.get(key);
            if (!(raw instanceof Number number)) {
                r.error(childPath + " must be a number.");
                continue;
            }
            double value = number.doubleValue();
            if (value != Math.rint(value)) {
                r.error(childPath + " must be an integer.");
                continue;
            }
            if (value < 1 || value > 127) {
                r.error(childPath + " must be between 1 and 127.");
            }
        }
    }

    private static void validateEffectDurationSection(YamlConfiguration y, String path, ValidationResult r) {
        ConfigurationSection section = mapSection(y, path, r);
        if (section == null) {
            return;
        }
        for (String key : section.getKeys(false)) {
            String childPath = path + "." + key;
            String normalized = RestrictionsNames.normalizeKey(key);
            if (!RestrictionsNames.isValidEffectKey(normalized)) {
                r.error(childPath + " has an unknown potion effect key: '" + key + "'.");
            }
            Object raw = section.get(key);
            if (!(raw instanceof Number number)) {
                r.error(childPath + " must be a number of seconds.");
                continue;
            }
            double value = number.doubleValue();
            if (value != Math.rint(value)) {
                r.error(childPath + " must be an integer number of seconds.");
                continue;
            }
            if (value < 1 || value > 3600) {
                r.error(childPath + " must be between 1 and 3600 seconds.");
            }
        }
    }

    private static void validateCooldownSection(YamlConfiguration y, String path, ValidationResult r) {
        ConfigurationSection section = mapSection(y, path, r);
        if (section == null) {
            return;
        }
        for (String key : section.getKeys(false)) {
            String childPath = path + "." + key;
            if (RestrictionsNames.matchMaterial(key) == null) {
                r.error(childPath + " has an unknown material key: '" + key + "'.");
            }
            Object raw = section.get(key);
            if (!(raw instanceof Number number)) {
                r.error(childPath + " must be a number of seconds.");
                continue;
            }
            double value = number.doubleValue();
            if (value <= 0 || value > 3600) {
                r.error(childPath + " must be greater than 0 and at most 3600 seconds.");
            }
        }
    }

    private static void validateSoundName(YamlConfiguration y, String path, ValidationResult r) {
        if (!y.contains(path)) {
            return;
        }
        Object raw = y.get(path);
        if (!(raw instanceof String value) || value.isBlank()) {
            r.error(path + " must be a sound name.");
            return;
        }
        if (parseSound(value) == null) {
            r.error(path + " is not a known sound: '" + value + "'.");
        }
    }

    private static void validateParticleName(YamlConfiguration y, String path, ValidationResult r) {
        if (!y.contains(path)) {
            return;
        }
        Object raw = y.get(path);
        if (!(raw instanceof String value)) {
            r.error(path + " must be a particle name.");
            return;
        }
        if (parseParticle(value) == null) {
            r.error(path + " is not a known particle: '" + value + "'.");
        }
    }

    private static void validateHiddenName(YamlConfiguration y, String path, ValidationResult r) {
        if (!y.contains(path)) {
            return;
        }
        Object raw = y.get(path);
        if (!(raw instanceof String value) || value.isBlank()) {
            r.error(path + " must be a non-empty string.");
        }
    }

    private static void validateNamespacedKey(YamlConfiguration y, String path, ValidationResult r) {
        if (!y.contains(path)) {
            return;
        }
        Object raw = y.get(path);
        if (!(raw instanceof String value) || value.isBlank()) {
            r.error(path + " must be a namespaced key string.");
            return;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (!normalized.contains(":")) {
            normalized = "meloncore:" + normalized;
        }
        if (NamespacedKey.fromString(normalized) == null) {
            r.error(path + " is not a valid namespaced key: '" + value + "'.");
        }
    }

    private static ConfigurationSection mapSection(YamlConfiguration y, String path, ValidationResult r) {
        if (!y.contains(path)) {
            return null;
        }
        Object raw = y.get(path);
        if (!(raw instanceof ConfigurationSection section)) {
            r.error(path + " must be a map.");
            return null;
        }
        return section;
    }

    private static void checkInteger(YamlConfiguration y, String path, int min, int max, ValidationResult r) {
        if (!y.contains(path)) {
            return;
        }
        Object raw = y.get(path);
        if (!(raw instanceof Number number)) {
            r.error(path + " must be a number.");
            return;
        }
        double value = number.doubleValue();
        if (value != Math.rint(value)) {
            r.error(path + " must be an integer.");
            return;
        }
        if (value < min || value > max) {
            r.error(path + " must be between " + min + " and " + max + ".");
        }
    }

    private static void checkDouble(YamlConfiguration y, String path, double min, double max, ValidationResult r) {
        if (!y.contains(path)) {
            return;
        }
        Object raw = y.get(path);
        if (!(raw instanceof Number number)) {
            r.error(path + " must be a number.");
            return;
        }
        double value = number.doubleValue();
        if (value < min || value > max) {
            r.error(path + " must be between " + min + " and " + max + ".");
        }
    }
}
