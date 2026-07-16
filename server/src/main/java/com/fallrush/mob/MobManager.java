package com.fallrush.mob;

import com.fallrush.config.FallRushConfig;
import com.fallrush.platform.PlatformManager;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Blaze;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Warden;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * Gestion des mobs de manche (section 6).
 *
 * <ul>
 *   <li>Positionnement : toujours sur un bloc solide de la plateforme du joueur,
 *       jamais dans le vide ni dans le trou central.</li>
 *   <li>Invulnerabilite : c'est le JOUEUR qui est invulnerable (section 6), pas
 *       les mobs — sauf pendant un gel (pause / /freezemob) ou ils passent
 *       IA off + invulnerables.</li>
 *   <li>Despawn au sol, limite globale, gel cumulable pause + freezemob.</li>
 * </ul>
 */
public final class MobManager {

    private final JavaPlugin plugin;
    private final FallRushConfig config;
    private final PlatformManager platforms;
    private final NamespacedKey roundMobKey;

    private Supplier<Player> playerSupplier = () -> null;
    private IntSupplier floorSupplier = () -> 0;
    private BooleanSupplier roundActive = () -> true;

    private final Set<LivingEntity> mobs = new HashSet<>();
    private final List<BukkitTask> staggerTasks = new ArrayList<>();

    private boolean pauseFrozen = false;
    private long freezeUntilMillis = 0L;

    private BukkitTask reconcileTask;

    public MobManager(JavaPlugin plugin, FallRushConfig config, PlatformManager platforms) {
        this.plugin = plugin;
        this.config = config;
        this.platforms = platforms;
        this.roundMobKey = new NamespacedKey(plugin, "round_mob");
    }

    public void setSuppliers(Supplier<Player> playerSupplier, IntSupplier floorSupplier,
                             BooleanSupplier roundActive) {
        this.playerSupplier = playerSupplier;
        this.floorSupplier = floorSupplier;
        this.roundActive = roundActive;
    }

    public NamespacedKey roundMobKey() {
        return roundMobKey;
    }

    public boolean isRoundMob(org.bukkit.entity.Entity e) {
        return e.getPersistentDataContainer().has(roundMobKey, PersistentDataType.BYTE);
    }

    public void start() {
        long t = config.mobGroundCheckTicks;
        reconcileTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::reconcile, t, t);
    }

    public void stop() {
        if (reconcileTask != null) reconcileTask.cancel();
    }

    public int count() {
        return mobs.size();
    }

    // --- Spawns (section 4/6) ---

    /** Creeper/Warden/Blaze : "sur le joueur" (snap au bloc solide). */
    public int spawnOnPlayer(MobType type, int qte, boolean stagger) {
        Player p = playerSupplier.get();
        if (p == null) return 0;
        int floor = floorSupplier.getAsInt();
        Location base = spawnLocationOnPlayer(p, floor);
        if (base == null) return 0;
        return spawnBatch(type, qte, stagger, () -> base.clone());
    }

    /** Zombie/Squelette : position aleatoire sur un bloc solide de la plateforme. */
    public int spawnRandomOnPlatform(MobType type, int qte) {
        int floor = floorSupplier.getAsInt();
        List<Location> stands = platforms.solidStands(floor);
        if (stands.isEmpty()) return 0;
        return spawnBatch(type, qte, false,
                () -> stands.get(ThreadLocalRandom.current().nextInt(stands.size())).clone());
    }

    private Location spawnLocationOnPlayer(Player p, int floor) {
        Location loc = p.getLocation();
        int y = platforms.solidYAt(floor, loc.getBlockX(), loc.getBlockZ());
        if (y < 0) {
            // Pas de bloc solide juste sous le joueur -> repli sur un bloc solide de la plateforme.
            Location alt = platforms.randomStandLocation(floor);
            return alt;
        }
        return new Location(p.getWorld(), loc.getBlockX() + 0.5, y, loc.getBlockZ() + 0.5);
    }

    private int spawnBatch(MobType type, int qte, boolean stagger, Supplier<Location> locSupplier) {
        int free = Math.max(0, config.mobGlobalLimit - mobs.size());
        int allowed = Math.min(Math.max(1, qte), free);
        if (allowed < Math.max(1, qte)) {
            plugin.getLogger().log(Level.WARNING,
                    "Limite globale de mobs atteinte (" + config.mobGlobalLimit + ") — "
                            + (Math.max(1, qte) - allowed) + " spawn(s) refuse(s).");
        }
        if (allowed <= 0) return 0;

        if (!stagger || allowed == 1 || config.mobSpawnStaggerTicks <= 0) {
            for (int i = 0; i < allowed; i++) spawnOne(type, locSupplier.get());
        } else {
            for (int i = 0; i < allowed; i++) {
                Location loc = locSupplier.get();
                staggerTasks.add(plugin.getServer().getScheduler().runTaskLater(plugin,
                        () -> spawnOne(type, loc), (long) i * config.mobSpawnStaggerTicks));
            }
        }
        return allowed;
    }

    private void spawnOne(MobType type, Location loc) {
        // Un spawn differe (stagger) peut arriver apres la fin de la manche : on l'ignore.
        if (!roundActive.getAsBoolean()) return;
        if (loc == null || loc.getWorld() == null) return;
        LivingEntity e = loc.getWorld().spawn(loc, type.clazz);
        e.getPersistentDataContainer().set(roundMobKey, PersistentDataType.BYTE, (byte) 1);
        e.setRemoveWhenFarAway(false);
        if (config.mobDisableLoot) {
            // Le loot est vide via EntityDeathEvent (listener) ; ici on evite le pickup.
            e.setCanPickupItems(false);
        }
        mobs.add(e);
        forceTarget(e);
        applyFreezeState(e, isFrozen());
    }

    private void forceTarget(LivingEntity e) {
        Player p = playerSupplier.get();
        if (p == null) return;
        // Warden/Blaze : cible forcee sur le joueur (section 6).
        if (e instanceof Warden w) {
            w.setTarget(p);
        } else if (e instanceof Blaze b) {
            b.setTarget(p);
        } else if (e instanceof Mob m) {
            m.setTarget(p);
        }
    }

    // --- Gel (pause + /freezemob, section 6) ---

    public void setPauseFrozen(boolean frozen) {
        this.pauseFrozen = frozen;
        reconcile();
    }

    /** /freezemob &lt;s&gt; : gele tous les mobs pendant s secondes (cumulable pause). */
    public void freeze(int seconds) {
        long until = System.currentTimeMillis() + Math.max(0, seconds) * 1000L;
        if (until > freezeUntilMillis) freezeUntilMillis = until;
        reconcile();
    }

    private boolean isFrozen() {
        return pauseFrozen || System.currentTimeMillis() < freezeUntilMillis;
    }

    private void applyFreezeState(LivingEntity e, boolean frozen) {
        if (!e.isValid()) return;
        e.setAI(!frozen);
        e.setInvulnerable(frozen);
    }

    // --- Cycle de vie ---

    /** /killmobs et nettoyage de fin de manche : supprime tous les mobs. Renvoie le nombre supprime. */
    public int killAll() {
        // Annule les spawns differes encore en attente (stagger).
        for (BukkitTask t : staggerTasks) {
            if (t != null) t.cancel();
        }
        staggerTasks.clear();
        int n = 0;
        for (LivingEntity e : mobs) {
            if (e != null && !e.isDead()) {
                e.remove();
                n++;
            }
        }
        mobs.clear();
        return n;
    }

    public void resetFreeze() {
        pauseFrozen = false;
        freezeUntilMillis = 0L;
    }

    /**
     * Reconciliation periodique : retire les mobs morts/invalides, despawn au sol
     * (section 6), applique l'etat de gel courant, re-force la cible.
     */
    private void reconcile() {
        boolean frozen = isFrozen();
        mobs.removeIf(e -> {
            if (e == null || e.isDead() || !e.isValid()) return true;
            // Despawn au sol : suppression silencieuse (section 6).
            if (e.getLocation().getY() <= config.groundY + 1.0) {
                e.remove();
                return true;
            }
            applyFreezeState(e, frozen);
            if (!frozen) forceTarget(e);
            return false;
        });
    }
}
