package com.fallrush;

import com.fallrush.combo.ComboManager;
import com.fallrush.command.CommandRouter;
import com.fallrush.config.FallRushConfig;
import com.fallrush.game.GameManager;
import com.fallrush.hud.HudChannel;
import com.fallrush.listener.GameListeners;
import com.fallrush.mob.MobManager;
import com.fallrush.notify.NotificationService;
import com.fallrush.persistence.DataStore;
import com.fallrush.platform.PlatformManager;
import com.fallrush.queue.ActionQueue;
import com.fallrush.score.ScoreManager;
import com.fallrush.time.TimerManager;
import com.fallrush.trap.PlayerEffects;
import com.fallrush.trap.TrapManager;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Point d'entree du plugin serveur FALL RUSH (Paper/Spigot).
 *
 * <p>Instancie et cable tous les managers, enregistre le canal HUD, les
 * listeners et le routeur de commandes.</p>
 */
public final class FallRushPlugin extends JavaPlugin {

    private GameManager game;
    private HudChannel hud;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        FallRushConfig config = new FallRushConfig(this);
        DataStore data = new DataStore(this);

        hud = new HudChannel(this);
        hud.register();

        PlatformManager platforms = new PlatformManager(this, config);
        ScoreManager score = new ScoreManager(config, data, hud);
        TimerManager timer = new TimerManager(config, data, hud);
        ComboManager combo = new ComboManager(config);
        ActionQueue queue = new ActionQueue(this, config);
        MobManager mobs = new MobManager(this, config, platforms);
        TrapManager traps = new TrapManager(this, config, platforms);
        PlayerEffects effects = new PlayerEffects(this, config);
        NotificationService notif = new NotificationService(config, hud);

        game = new GameManager(this, config, data, platforms, mobs, traps, effects,
                score, timer, combo, queue, hud, notif);
        game.enable();

        getServer().getPluginManager().registerEvents(new GameListeners(game, platforms), this);

        new CommandRouter(this, config, game).register();

        getLogger().info("FALL RUSH active. Joueur actif: "
                + (game.getActivePlayer() != null ? game.getActivePlayer().getName() : "aucun (voir /fallrush setplayer)"));
    }

    @Override
    public void onDisable() {
        if (game != null) game.disable();
        if (hud != null) hud.unregister();
        getLogger().info("FALL RUSH desactive.");
    }
}
