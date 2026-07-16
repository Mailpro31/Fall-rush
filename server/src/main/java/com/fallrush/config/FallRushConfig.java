package com.fallrush.config;

import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/**
 * Vue typee du config.yml. Rechargeable a chaud ({@link #reload()}).
 *
 * <p>Toutes les valeurs numeriques du cahier des charges sont des valeurs par
 * defaut configurables (section 1). Cette classe se contente de lire le
 * fichier ; les valeurs persistees a chaud (win, /time, joueur actif, multi)
 * sont gerees par le {@code DataStore}.</p>
 */
public final class FallRushConfig {

    private final JavaPlugin plugin;

    // Monde / geometrie
    public String worldName;
    public int centerX;
    public int centerZ;
    public int baseY;
    public int spacing;
    public int platformCount;
    public int innerRadius;
    public int outerRadius;
    public int groundY;
    public int groundPadRadius;
    public Material groundMaterial;
    public boolean forceLoadChunks;
    public List<Material> platformMaterials = new ArrayList<>();

    // Timer
    public int timerDefaultSeconds;
    public int safetyStartSeconds;

    // Cage
    public int cageHeightAbove;
    public int cageSize;
    public int cageHoleSize;

    // Win
    public int winDefaultObjective;
    public int winDefaultValue;

    // Round
    public int endCountdownSeconds;
    public int pauseReplayIntervalTicks;
    public int disconnectAbandonSeconds;

    // Player
    public int saturationAmplifier;
    public boolean playerInvulnerable;

    // removeblock
    public int removeBlockThrottleTicks;

    // fire
    public int fireDefaultSeconds;

    // jetpack
    public int jetpackDefaultBlocks;
    public int jetpackLevitationAmplifier;

    // mobs
    public int mobGlobalLimit;
    public int mobSpawnStaggerTicks;
    public int mobGroundCheckTicks;
    public boolean mobDisableLoot;

    // tnt
    public int tntFuseTicks;
    public int tntRingDistance;

    // combo
    public double comboWindowSeconds;
    public int comboMinDisplay;

    // notifications
    public int quantityBadgeMin;
    public int notifMinDisplayMs;
    public int notifMaxDisplayMs;
    public int notifFadeInMs;
    public int notifFadeOutMs;

    // misc
    public boolean applyRecommendedGamerules;

    public FallRushConfig(JavaPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        plugin.reloadConfig();
        FileConfiguration c = plugin.getConfig();

        worldName = c.getString("world.name", "world");
        centerX = c.getInt("world.center-x", 0);
        centerZ = c.getInt("world.center-z", 0);
        baseY = c.getInt("world.base-y", 100);
        spacing = Math.max(1, c.getInt("world.spacing", 5));
        platformCount = Math.max(1, c.getInt("world.platform-count", 5));
        innerRadius = c.getInt("world.inner-radius", 4);
        outerRadius = c.getInt("world.outer-radius", 11);
        groundY = c.getInt("world.ground-y", 64);
        groundPadRadius = c.getInt("world.ground-pad-radius", 26);
        groundMaterial = material(c.getString("world.ground-material", "RED_WOOL"), Material.RED_WOOL);
        forceLoadChunks = c.getBoolean("world.force-load-chunks", true);

        platformMaterials.clear();
        List<String> mats = c.getStringList("platform-materials");
        Material[] fallback = {
                Material.YELLOW_CONCRETE, Material.CYAN_CONCRETE, Material.LIME_CONCRETE,
                Material.PURPLE_CONCRETE, Material.WHITE_CONCRETE
        };
        for (int i = 0; i < platformCount; i++) {
            Material def = fallback[i % fallback.length];
            if (i < mats.size()) {
                platformMaterials.add(material(mats.get(i), def));
            } else {
                platformMaterials.add(def);
            }
        }

        timerDefaultSeconds = Math.max(1, c.getInt("timer.default-seconds", 180));
        safetyStartSeconds = Math.max(1, c.getInt("timer.safety-start-seconds", 5));

        cageHeightAbove = c.getInt("cage.height-above", 10);
        cageSize = c.getInt("cage.size", 5);
        cageHoleSize = c.getInt("cage.hole-size", 3);

        winDefaultObjective = c.getInt("win.default-objective", 10);
        winDefaultValue = c.getInt("win.default-value", 0);

        endCountdownSeconds = Math.max(1, c.getInt("round.end-countdown-seconds", 5));
        pauseReplayIntervalTicks = Math.max(1, c.getInt("round.pause-replay-interval-ticks", 10));
        disconnectAbandonSeconds = Math.max(1, c.getInt("round.disconnect-abandon-seconds", 300));

        saturationAmplifier = c.getInt("player.saturation-amplifier", 10);
        playerInvulnerable = c.getBoolean("player.invulnerable", true);

        removeBlockThrottleTicks = Math.max(1, c.getInt("removeblock.throttle-ticks", 6));

        fireDefaultSeconds = Math.max(1, c.getInt("fire.default-seconds", 6));

        jetpackDefaultBlocks = Math.max(1, c.getInt("jetpack.default-blocks", 8));
        jetpackLevitationAmplifier = c.getInt("jetpack.levitation-amplifier", 4);

        mobGlobalLimit = Math.max(1, c.getInt("mobs.global-limit", 50));
        mobSpawnStaggerTicks = Math.max(0, c.getInt("mobs.spawn-stagger-ticks", 2));
        mobGroundCheckTicks = Math.max(1, c.getInt("mobs.ground-check-ticks", 3));
        mobDisableLoot = c.getBoolean("mobs.disable-loot", true);

        tntFuseTicks = Math.max(1, c.getInt("tnt.fuse-ticks", 20));
        tntRingDistance = Math.max(1, c.getInt("tnt.ring-distance", 3));

        comboWindowSeconds = c.getDouble("combo.window-seconds", 2.5);
        comboMinDisplay = Math.max(2, c.getInt("combo.min-display", 2));

        quantityBadgeMin = Math.max(1, c.getInt("notifications.quantity-badge-min", 5));
        notifMinDisplayMs = c.getInt("notifications.min-display-ms", 1500);
        notifMaxDisplayMs = c.getInt("notifications.max-display-ms", 3000);
        notifFadeInMs = c.getInt("notifications.fade-in-ms", 100);
        notifFadeOutMs = c.getInt("notifications.fade-out-ms", 300);

        applyRecommendedGamerules = c.getBoolean("misc.apply-recommended-gamerules", true);
    }

    private Material material(String name, Material def) {
        if (name == null) return def;
        Material m = Material.matchMaterial(name.trim().toUpperCase());
        if (m == null) {
            plugin.getLogger().log(Level.WARNING, "Materiau inconnu dans la config: " + name + " -> " + def);
            return def;
        }
        return m;
    }

    /** Y de la plateforme d'indice donne (0 = plateforme 1, la plus basse). */
    public int platformY(int index) {
        return baseY + index * spacing;
    }

    /** Y du sommet de la tour (repere couronne). */
    public int topPlatformY() {
        return platformY(platformCount - 1);
    }
}
