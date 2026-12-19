package dev.melondev.meloncore.api.service;

import org.bukkit.World;

public interface WorldRuleService {

    boolean isDimensionAllowed(World.Environment environment);

    boolean isGracePeriodActive();

    long graceRemainingSeconds();

    boolean isExplosionAllowed(String worldName, String explosionType);
}
