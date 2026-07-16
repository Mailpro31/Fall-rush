package com.fallrush.trap;

import com.fallrush.config.FallRushConfig;
import com.fallrush.platform.PlatformManager;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Pieges d'ambiance sur le monde (section 4/6) : TNT, toile, feu.
 *
 * <p>Aucun de ces effets n'est letal pour le joueur (invulnerabilite,
 * section 6). Le feu ne detruit rien et ne fait pas fondre la glace (11.9-3) ;
 * la TNT convertit les blocs de plateforme touches en blocs manquants (gere par
 * l'ExplosionListener) sans jamais entamer le sol protege.</p>
 */
public final class TrapManager {

    private final JavaPlugin plugin;
    private final FallRushConfig config;
    private final PlatformManager platforms;

    private BukkitTask fireTask;

    public TrapManager(JavaPlugin plugin, FallRushConfig config, PlatformManager platforms) {
        this.plugin = plugin;
        this.config = config;
        this.platforms = platforms;
    }

    // --- /spawncobweb (section 4) ---

    /** Toile sous les pieds du joueur, uniquement si un bloc solide est dessous. */
    public boolean spawnCobweb(Player player) {
        Block feet = player.getLocation().getBlock();
        Block below = feet.getRelative(0, -1, 0);
        if (!below.getType().isSolid()) return false;
        if (feet.getType() != Material.AIR) return false;
        feet.setType(Material.COBWEB, false);
        return true;
    }

    // --- /spawntnt (section 4) ---

    /**
     * 1 TNT toujours sur le joueur (snap bloc solide) + (qte-1) TNT a
     * {@code ring-distance} blocs, reparties a angles egaux. Fuse 1s.
     */
    public int spawnTnt(Player player, int qte) {
        World world = player.getWorld();
        int floor = platforms.floorOf(player.getLocation().getY());
        int n = Math.max(1, qte);

        // TNT centrale sur le joueur.
        primeAt(world, player.getLocation());

        // Anneau de TNT supplementaires.
        int extra = n - 1;
        for (int i = 0; i < extra; i++) {
            double angle = (2 * Math.PI * i) / extra;
            double x = player.getLocation().getX() + config.tntRingDistance * Math.cos(angle);
            double z = player.getLocation().getZ() + config.tntRingDistance * Math.sin(angle);
            int y = platforms.solidYAt(floor, (int) Math.floor(x), (int) Math.floor(z));
            Location loc = (y >= 0)
                    ? new Location(world, x, y, z)
                    : player.getLocation().clone().add(Math.cos(angle), 0, Math.sin(angle));
            primeAt(world, loc);
        }
        return n;
    }

    private void primeAt(World world, Location loc) {
        TNTPrimed tnt = world.spawn(loc, TNTPrimed.class);
        tnt.setFuseTicks(config.tntFuseTicks);
    }

    // --- /fire (section 4) : ambiance, ne detruit rien ---

    /** Feu sur toutes les plateformes pendant {@code seconds}, puis extinction. */
    public void fire(int seconds) {
        cancelFireTask();
        platforms.applyFireAll();
        int dur = seconds > 0 ? seconds : config.fireDefaultSeconds;
        fireTask = plugin.getServer().getScheduler().runTaskLater(plugin, this::clearFire, (long) dur * 20L);
    }

    public void clearFire() {
        cancelFireTask();
        platforms.clearFireAll();
    }

    private void cancelFireTask() {
        if (fireTask != null) {
            fireTask.cancel();
            fireTask = null;
        }
    }
}
