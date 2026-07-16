package com.fallrush.listener;

import com.fallrush.game.GameManager;
import com.fallrush.game.GameState;
import com.fallrush.platform.PlatformManager;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Iterator;

/**
 * Listeners transverses (sections 1, 6).
 *
 * <ul>
 *   <li>Invulnerabilite totale du joueur : degats mis a 0 (le recul, le flash
 *       rouge et le son subsistent), la barre de vie reste pleine.</li>
 *   <li>Sol protege (laine rouge) : jamais detruit par une explosion.</li>
 *   <li>Blocs de plateforme touches par une TNT -> blocs manquants.</li>
 *   <li>Le feu ne brule rien (degats de feu annules pour les mobs de manche).</li>
 *   <li>Connexion / deconnexion du joueur actif (Saturation, pause/abandon).</li>
 * </ul>
 */
public final class GameListeners implements Listener {

    private final GameManager game;
    private final PlatformManager platforms;

    public GameListeners(GameManager game, PlatformManager platforms) {
        this.game = game;
        this.platforms = platforms;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        if (game.isActivePlayer(e.getPlayer())) {
            game.onActivePlayerJoin(e.getPlayer());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        if (game.isActivePlayer(e.getPlayer())) {
            game.onActivePlayerQuit(e.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        // Joueur actif : jamais de perte de PV (section 6). On garde recul/flash/son.
        if (e.getEntity() instanceof Player p && game.isActivePlayer(p)) {
            e.setDamage(0.0);
            return;
        }
        // Le feu ne brule rien : degats de feu annules pour les mobs de manche.
        if (game.mobs().isRoundMob(e.getEntity())) {
            switch (e.getCause()) {
                case FIRE, FIRE_TICK, LAVA, HOT_FLOOR -> e.setCancelled(true);
                default -> { }
            }
        }
    }

    @EventHandler
    public void onFood(FoodLevelChangeEvent e) {
        if (e.getEntity() instanceof Player p && game.isActivePlayer(p)) {
            e.setCancelled(true); // Saturation infinie (section 2)
            p.setFoodLevel(20);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        // Protege le sol, convertit les blocs de plateforme en blocs manquants (section 6).
        Iterator<Block> it = e.blockList().iterator();
        while (it.hasNext()) {
            Block b = it.next();
            if (platforms.isGround(b)) {
                it.remove(); // sol indestructible
            } else if (platforms.isPlatformBlock(b)) {
                platforms.markMissing(b);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent e) {
        // Le joueur ne casse aucun bloc pendant le jeu (seules les commandes modifient la tour).
        if (game.getState() != GameState.IDLE && game.isActivePlayer(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent e) {
        if (game.getState() != GameState.IDLE && game.isActivePlayer(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        e.setCancelled(true); // rien ne brule (section 4 /fire)
    }

    @EventHandler(ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        // Le feu de /fire est pose par le plugin ; on empeche toute autre propagation.
        if (e.getCause() == BlockIgniteEvent.IgniteCause.SPREAD) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onMobDeath(EntityDeathEvent e) {
        if (game.mobs().isRoundMob(e.getEntity())) {
            e.getDrops().clear();
            e.setDroppedExp(0);
        }
    }
}
