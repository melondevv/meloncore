package dev.melondev.meloncore.api;

import dev.melondev.meloncore.api.module.MelonModuleInfo;
import dev.melondev.meloncore.api.service.CombatService;
import dev.melondev.meloncore.api.service.CustomContentService;
import dev.melondev.meloncore.api.service.KitService;
import dev.melondev.meloncore.api.service.ModerationService;
import dev.melondev.meloncore.api.service.RestrictionService;
import dev.melondev.meloncore.api.service.StatsService;
import dev.melondev.meloncore.api.service.TeleportService;
import dev.melondev.meloncore.api.service.WorldRuleService;

import java.util.Collection;
import java.util.Objects;
import java.util.Optional;

/**
 * Public entry point for the MelonCore Developer API.
 * <p>
 * Follows Semantic Versioning ({@link #API_VERSION}). External plugins should obtain
 * this instance via {@link #get()} or Bukkit's {@code ServicesManager} and never depend
 * on internal implementation classes outside {@code dev.melondev.meloncore.api.*}.
 */
public interface MelonCoreAPI {

    String API_VERSION = "1.0.0";

    final class Holder {
        private static volatile MelonCoreAPI instance;

        private Holder() {}

        public static void register(MelonCoreAPI api) {
            instance = Objects.requireNonNull(api, "api");
        }

        public static void unregister(MelonCoreAPI api) {
            if (instance == api) {
                instance = null;
            }
        }
    }

    static MelonCoreAPI get() {
        MelonCoreAPI api = Holder.instance;
        if (api == null) {
            throw new IllegalStateException("MelonCore API is not currently registered (plugin disabled or not loaded).");
        }
        return api;
    }

    static Optional<MelonCoreAPI> find() {
        return Optional.ofNullable(Holder.instance);
    }

    String pluginVersion();

    default String apiVersion() {
        return API_VERSION;
    }

    boolean isFolia();

    Collection<MelonModuleInfo> modules();

    Optional<MelonModuleInfo> module(String id);

    <T> Optional<T> service(Class<T> serviceType);

    Optional<CombatService> combat();

    Optional<TeleportService> teleport();

    Optional<KitService> kits();

    Optional<StatsService> stats();

    Optional<CustomContentService> customContent();

    Optional<RestrictionService> restrictions();

    Optional<ModerationService> moderation();

    Optional<WorldRuleService> worldRules();
}
