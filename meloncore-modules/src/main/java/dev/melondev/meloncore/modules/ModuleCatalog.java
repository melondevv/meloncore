package dev.melondev.meloncore.modules;

import dev.melondev.meloncore.core.module.MelonModule;
import dev.melondev.meloncore.modules.combat.CombatModule;
import dev.melondev.meloncore.modules.customcontent.CustomContentModule;
import dev.melondev.meloncore.modules.defensive.DefensiveModule;
import dev.melondev.meloncore.modules.kits.KitsModule;
import dev.melondev.meloncore.modules.moderation.ModerationModule;
import dev.melondev.meloncore.modules.restrictions.RestrictionsModule;
import dev.melondev.meloncore.modules.smpworld.SmpWorldModule;
import dev.melondev.meloncore.modules.stats.StatsModule;
import dev.melondev.meloncore.modules.teleport.TeleportModule;

import java.util.List;

/**
 * Central catalog registering all 9 approved MelonCore modules in deterministic order.
 */
public final class ModuleCatalog {

    private ModuleCatalog() {}

    public static List<MelonModule> createDefaultModules() {
        return List.of(
                new SmpWorldModule(),
                new CombatModule(),
                new TeleportModule(),
                new KitsModule(),
                new StatsModule(),
                new CustomContentModule(),
                new RestrictionsModule(),
                new ModerationModule(),
                new DefensiveModule()
        );
    }
}
