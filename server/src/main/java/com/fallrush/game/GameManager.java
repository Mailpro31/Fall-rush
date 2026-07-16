package com.fallrush.game;

import com.fallrush.combo.ComboManager;
import com.fallrush.config.FallRushConfig;
import com.fallrush.hud.HudChannel;
import com.fallrush.hud.Packets;
import com.fallrush.mob.MobManager;
import com.fallrush.notify.NotificationService;
import com.fallrush.persistence.DataStore;
import com.fallrush.platform.PlatformManager;
import com.fallrush.queue.ActionQueue;
import com.fallrush.score.ScoreManager;
import com.fallrush.time.TimerManager;
import com.fallrush.trap.PlayerEffects;
import com.fallrush.trap.TrapManager;
import com.fallrush.util.Colors;
import org.bukkit.Difficulty;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.FallingBlock;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.UUID;
import java.util.logging.Level;

/**
 * Boucle de jeu et machine a etats (section 2). Orchestre tous les managers.
 *
 * <p>Aucune exception ne doit interrompre la boucle (section 1) : les taches
 * periodiques encapsulent leur corps dans un try/catch.</p>
 */
public final class GameManager {

    private final JavaPlugin plugin;
    private final FallRushConfig config;
    private final DataStore data;

    private final PlatformManager platforms;
    private final MobManager mobs;
    private final TrapManager traps;
    private final PlayerEffects effects;
    private final ScoreManager score;
    private final TimerManager timer;
    private final ComboManager combo;
    private final ActionQueue queue;
    private final HudChannel hud;
    private final NotificationService notif;

    private GameState state = GameState.IDLE;
    private UUID activePlayerId;

    private int currentFloor = 0;
    private boolean firstContactDone = false;
    private boolean paused = false;
    private int endCountdownRemaining = -1;

    private BukkitTask secondTask;   // 1s : chrono, multi, decompte de fin
    private BukkitTask gameTick;     // detection (contact sol, etage)
    private BukkitTask safetyStart;  // 11.6
    private BukkitTask abandonTask;  // 11.5

    public GameManager(JavaPlugin plugin, FallRushConfig config, DataStore data,
                       PlatformManager platforms, MobManager mobs, TrapManager traps,
                       PlayerEffects effects, ScoreManager score, TimerManager timer,
                       ComboManager combo, ActionQueue queue, HudChannel hud,
                       NotificationService notif) {
        this.plugin = plugin;
        this.config = config;
        this.data = data;
        this.platforms = platforms;
        this.mobs = mobs;
        this.traps = traps;
        this.effects = effects;
        this.score = score;
        this.timer = timer;
        this.combo = combo;
        this.queue = queue;
        this.hud = hud;
        this.notif = notif;
    }

    // ------------------------------------------------------------------
    // Cycle plugin
    // ------------------------------------------------------------------

    public void enable() {
        this.activePlayerId = data.getActivePlayer();

        platforms.init();
        if (config.applyRecommendedGamerules) applyGamerules();

        mobs.setSuppliers(this::getActivePlayer, () -> currentFloor,
                () -> state == GameState.IN_PROGRESS);
        queue.setCanProcess(() -> state == GameState.IN_PROGRESS);
        queue.setRemoveBlockOp(this::doRemoveBlock);
        timer.setOnExpire(this::onVictory);

        queue.start();
        mobs.start();

        secondTask = runTimer(this::onSecond, 20L, 20L);
        gameTick = runTimer(this::onGameTick, 2L, 2L);

        // Etat initial du HUD.
        hud.sendState(Packets.CONFIG, Packets.config(
                config.notifMinDisplayMs, config.notifMaxDisplayMs,
                config.notifFadeInMs, config.notifFadeOutMs));
        Player p = getActivePlayer();
        if (p != null) {
            hud.setTarget(p);
            applySaturation(p);
        }
        score.pushAll();
        timer.reset();
        sendFloor();
        sendRoundState();
    }

    public void disable() {
        cancel(secondTask);
        cancel(gameTick);
        cancel(safetyStart);
        cancel(abandonTask);
        queue.stop();
        mobs.stop();
        mobs.killAll();
        traps.clearFire();
        effects.cancelJetpack();
    }

    private void applyGamerules() {
        World w = platforms.getWorld();
        if (w == null) return;
        w.setGameRule(GameRule.DO_MOB_SPAWNING, false);
        w.setGameRule(GameRule.DO_WEATHER_CYCLE, false);
        w.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
        w.setGameRule(GameRule.KEEP_INVENTORY, true);
        w.setGameRule(GameRule.DO_FIRE_TICK, false);      // le feu ne se propage pas / ne brule rien
        w.setGameRule(GameRule.MOB_GRIEFING, false);      // seuls TNT/removeblock cassent des blocs (11.7)
        w.setGameRule(GameRule.DO_IMMEDIATE_RESPAWN, true);
        if (w.getDifficulty() == Difficulty.PEACEFUL) {
            w.setDifficulty(Difficulty.NORMAL); // sinon les mobs hostiles disparaissent
        }
    }

    // ------------------------------------------------------------------
    // Joueur actif
    // ------------------------------------------------------------------

    public Player getActivePlayer() {
        if (activePlayerId == null) return null;
        return plugin.getServer().getPlayer(activePlayerId);
    }

    public UUID getActivePlayerId() {
        return activePlayerId;
    }

    public boolean isActivePlayer(Player p) {
        return p != null && activePlayerId != null && p.getUniqueId().equals(activePlayerId);
    }

    public void setActivePlayer(OfflinePlayer target) {
        this.activePlayerId = target.getUniqueId();
        data.setActivePlayer(target.getUniqueId(), target.getName());
        Player online = getActivePlayer();
        if (online != null) {
            hud.setTarget(online);
            applySaturation(online);
        }
    }

    private void applySaturation(Player p) {
        // Saturation infinie (section 2) : particules/icone off.
        p.addPotionEffect(new PotionEffect(PotionEffectType.SATURATION,
                Integer.MAX_VALUE, config.saturationAmplifier, false, false, false));
        p.setFoodLevel(20);
        p.setSaturation(20f);
    }

    // Appele par le listener a la connexion du joueur actif.
    public void onActivePlayerJoin(Player p) {
        hud.setTarget(p);
        applySaturation(p);
        // Reprise auto apres deconnexion (11.5).
        cancel(abandonTask);
        abandonTask = null;
        if (paused && state == GameState.IN_PROGRESS) {
            setPaused(false);
        }
    }

    // Appele par le listener a la deconnexion du joueur actif.
    public void onActivePlayerQuit(Player p) {
        hud.clearTarget();
        if (state == GameState.IN_PROGRESS && !paused) {
            setPaused(true); // pause automatique
        }
        // Abandon auto apres un delai (11.5).
        cancel(abandonTask);
        abandonTask = plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            plugin.getLogger().info("Joueur actif absent trop longtemps — abandon de la manche.");
            stop();
        }, (long) config.disconnectAbandonSeconds * 20L);
    }

    // ------------------------------------------------------------------
    // Commandes de manche
    // ------------------------------------------------------------------

    public GameState getState() { return state; }
    public boolean isPaused() { return paused; }
    public int getCurrentFloor() { return currentFloor; }

    /** /start (section 2). */
    public void start() {
        Player p = getActivePlayer();
        if (p == null) {
            plugin.getLogger().warning("/start impossible : aucun joueur actif en ligne (voir /fallrush setplayer).");
            return;
        }
        cancel(safetyStart);
        silentCleanup();               // repart d'un etat propre
        beginRound(true);              // avec cage d'attente
        notif.system("START", Colors.POSITIVE, "", Colors.OPAQUE, "", true);
    }

    /** /stop (section 2). */
    public void stop() {
        cancel(safetyStart);
        silentCleanup();
        state = GameState.IDLE;
        endCountdownRemaining = -1;
        sendRoundState();
    }

    /** /pause bascule (section 2). Effet uniquement en cours de manche. */
    public void togglePause() {
        if (state != GameState.IN_PROGRESS) return;
        setPaused(!paused);
    }

    private void setPaused(boolean value) {
        this.paused = value;
        timer.setPaused(value);
        mobs.setPauseFrozen(value);
        if (value) {
            queue.pause();
        } else {
            queue.resume();
        }
    }

    // ------------------------------------------------------------------
    // Deroulement d'une manche
    // ------------------------------------------------------------------

    private void beginRound(boolean withCage) {
        Player p = getActivePlayer();
        if (p == null) return;

        platforms.resetAll();
        combo.reset();
        queue.clear();
        firstContactDone = false;
        currentFloor = 0;
        mobs.resetFreeze();
        setPaused(false);

        state = GameState.PRE_ROUND;
        timer.reset();
        sendRoundState();
        sendFloor();

        if (withCage) {
            buildCage();
            p.teleport(platforms.cageCenter());
            applySaturation(p);
            // Bref temps d'attente en cage, puis largage sur la plateforme 1.
            plugin.getServer().getScheduler().runTaskLater(plugin, this::dropToPlatformOne, 20L);
        } else {
            dropToPlatformOne();
        }
    }

    private void dropToPlatformOne() {
        Player p = getActivePlayer();
        if (p == null || state != GameState.PRE_ROUND) return;
        removeCage();
        Location stand = platforms.randomStandLocation(0);
        if (stand != null) {
            // Largue 2 blocs au-dessus pour provoquer un vrai "contact au sol".
            p.teleport(stand.clone().add(0, 2, 0));
        }
        applySaturation(p);
        // Filet de securite : force le demarrage si le contact n'est jamais detecte (11.6).
        cancel(safetyStart);
        safetyStart = plugin.getServer().getScheduler().runTaskLater(plugin,
                this::forceStart, (long) config.safetyStartSeconds * 20L);
    }

    private void forceStart() {
        if (state != GameState.PRE_ROUND || firstContactDone) return;
        Player p = getActivePlayer();
        if (p == null) {
            // Joueur hors ligne : on repousse le demarrage force, le filet reste arme (11.5/11.6).
            cancel(safetyStart);
            safetyStart = plugin.getServer().getScheduler().runTaskLater(plugin,
                    this::forceStart, (long) config.safetyStartSeconds * 20L);
            return;
        }
        Location stand = platforms.randomStandLocation(0);
        if (stand != null) p.teleport(stand);
        onFirstContact();
    }

    private void onFirstContact() {
        if (firstContactDone || getActivePlayer() == null) return;
        firstContactDone = true;
        cancel(safetyStart);
        state = GameState.IN_PROGRESS;
        timer.startCountdown();
        sendRoundState();
        // Debut de manche (section 8) : Title GO !, pas de pseudo.
        notif.system("GO !", Colors.POSITIVE, "", Colors.OPAQUE, "entity.experience_orb.pickup", true);
    }

    /** Victoire : chrono = 0, joueur vivant (section 2). */
    private void onVictory() {
        if (state != GameState.IN_PROGRESS) return;
        state = GameState.ENDING;
        notif.system("VICTOIRE !", Colors.WIN_POSITIVE, "+1 WIN", Colors.BLUE,
                "entity.player.levelup", true);
        score.autoVictory();
        roundCleanup();
        startEndCountdown();
    }

    /** Defaite : contact avec le sol (section 2). */
    public void onDefeat() {
        if (state != GameState.IN_PROGRESS) return;
        state = GameState.ENDING;
        Player p = getActivePlayer();
        roundCleanup();
        score.autoDefeat();
        if (p != null) {
            p.teleport(platforms.groundCenter());
            p.setFireTicks(0);
        }
        notif.system("DEFAITE", Colors.NEGATIVE, "-1 WIN", Colors.SPECTATOR_TITLE,
                "entity.player.death", true);
        startEndCountdown();
    }

    private void startEndCountdown() {
        endCountdownRemaining = config.endCountdownSeconds;
        sendRoundState(); // timer de fin jaune (client)
    }

    private void relaunch() {
        endCountdownRemaining = -1;
        beginRound(false); // TP direct plateforme 1, sans cage
    }

    // ------------------------------------------------------------------
    // Nettoyage de fin de manche (section 2.7)
    // ------------------------------------------------------------------

    /** Nettoyage complet SANS impact sur le score (utilise par /start et /stop). */
    private void silentCleanup() {
        roundCleanup();
    }

    private void roundCleanup() {
        mobs.killAll();                 // A
        platforms.resetAll();           // B (incl. plateformes detruites)
        Player p = getActivePlayer();
        effects.removeSword(p);         // C
        effects.cancelJetpack();
        traps.clearFire();
        removeResidualEntities();       // D
        currentFloor = 0;               // E
        sendFloor();
        timer.reset();                  // F (gele a la valeur configuree)
        queue.clear();
        combo.reset();
        mobs.resetFreeze();
        // Le multiplicateur /multi n'est PAS reinitialise ici (section 2.7).
    }

    private void removeResidualEntities() {
        World w = platforms.getWorld();
        if (w == null) return;
        // Scope a la zone de la tour pour ne pas toucher d'entites sans rapport ailleurs.
        double midY = (config.groundY + config.topPlatformY()) / 2.0;
        Location center = new Location(w, config.centerX + 0.5, midY, config.centerZ + 0.5);
        double hx = config.outerRadius + 6.0;
        double hy = (config.topPlatformY() + config.cageHeightAbove - config.groundY) / 2.0 + 8.0;
        for (Entity e : w.getNearbyEntities(center, hx, hy, hx)) {
            if (e instanceof TNTPrimed || e instanceof Item || e instanceof FallingBlock) {
                e.remove();
            }
        }
    }

    // ------------------------------------------------------------------
    // Taches periodiques
    // ------------------------------------------------------------------

    private void onSecond() {
        // Le multiplicateur decompte en continu, y compris hors manche (section 4).
        score.tickMultiplier();

        // Le chrono ne tourne que si le joueur actif est en ligne : sinon la manche
        // ne peut ni etre perdue (pas de detection) ni etre gagnee (pas de +1 WIN fantome).
        boolean justEnded = false;
        if (state == GameState.IN_PROGRESS && getActivePlayer() != null) {
            justEnded = timer.onSecond(true);
        }

        // On saute le decompte de fin ce tick-ci si la victoire vient d'etre declenchee
        // (onVictory a deja bascule en ENDING pendant timer.onSecond), pour eviter un
        // decompte plus court d'1s que la voie defaite.
        if (!justEnded && state == GameState.ENDING && endCountdownRemaining >= 0) {
            endCountdownRemaining--;
            if (endCountdownRemaining <= 0) {
                relaunch();
            } else {
                sendRoundState();
            }
        }
    }

    private void onGameTick() {
        Player p = getActivePlayer();
        if (p == null) return;

        if (state == GameState.PRE_ROUND && !firstContactDone) {
            if (p.isOnGround() && platforms.isPlatformBlock(p.getLocation().getBlock().getRelative(0, -1, 0))) {
                onFirstContact();
            }
            return;
        }

        if (state == GameState.IN_PROGRESS) {
            if (config.playerInvulnerable) topHealth(p);

            // Suivi de l'etage courant (derniere plateforme valide quittee, section 5).
            if (p.isOnGround()) {
                var below = p.getLocation().getBlock().getRelative(0, -1, 0);
                if (platforms.isPlatformBlock(below)) {
                    int f = platforms.floorOf(p.getLocation().getY());
                    if (f != currentFloor) {
                        currentFloor = f;
                        sendFloor();
                    }
                }
            }

            // Detection de defaite : contact avec le sol (laine rouge).
            if (!paused && p.getLocation().getY() <= config.groundY + 1.5) {
                onDefeat();
            }
        }
    }

    private void topHealth(Player p) {
        var attr = p.getAttribute(Attribute.GENERIC_MAX_HEALTH);
        if (attr != null && p.getHealth() < attr.getValue()) {
            p.setHealth(attr.getValue());
        }
    }

    // ------------------------------------------------------------------
    // /removeblock (voie throttlee)
    // ------------------------------------------------------------------

    private void doRemoveBlock() {
        if (state != GameState.IN_PROGRESS) return;
        Player p = getActivePlayer();
        int excludeCell = -1;
        int playerFloor = -1;
        if (p != null) {
            playerFloor = currentFloor;
            excludeCell = platforms.cellUnder(p.getLocation());
        }
        platforms.removeRandomBlock(playerFloor, excludeCell);
        // Aucune notification (section 8).
    }

    // ------------------------------------------------------------------
    // Cage d'attente (barrieres invisibles)
    // ------------------------------------------------------------------

    private void buildCage() {
        World w = platforms.getWorld();
        if (w == null) return;
        Location c = platforms.cageCenter();
        int half = config.cageSize / 2;
        int baseX = c.getBlockX();
        int baseY = c.getBlockY();
        int baseZ = c.getBlockZ();
        // Sol plein (barrieres) + murs (le joueur est TP sur la plateforme 1 apres un court delai).
        for (int dx = -half; dx <= half; dx++) {
            for (int dz = -half; dz <= half; dz++) {
                w.getBlockAt(baseX + dx, baseY - 1, baseZ + dz).setType(Material.BARRIER, false);
                for (int dy = 0; dy < 3; dy++) {
                    boolean wall = Math.abs(dx) == half || Math.abs(dz) == half;
                    if (wall) w.getBlockAt(baseX + dx, baseY + dy, baseZ + dz).setType(Material.BARRIER, false);
                }
            }
        }
    }

    private void removeCage() {
        World w = platforms.getWorld();
        if (w == null) return;
        Location c = platforms.cageCenter();
        int half = config.cageSize / 2;
        int baseX = c.getBlockX();
        int baseY = c.getBlockY();
        int baseZ = c.getBlockZ();
        for (int dx = -half; dx <= half; dx++) {
            for (int dz = -half; dz <= half; dz++) {
                for (int dy = -1; dy < 3; dy++) {
                    var b = w.getBlockAt(baseX + dx, baseY + dy, baseZ + dz);
                    if (b.getType() == Material.BARRIER) b.setType(Material.AIR, false);
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // HUD helpers
    // ------------------------------------------------------------------

    private void sendFloor() {
        hud.sendState(Packets.FLOOR_UPDATE, Packets.floor(currentFloor, platforms.platformCount()));
    }

    private void sendRoundState() {
        byte s = switch (state) {
            case IDLE -> Packets.STATE_IDLE;
            case PRE_ROUND -> Packets.STATE_PRE_ROUND;
            case IN_PROGRESS -> Packets.STATE_IN_PROGRESS;
            case ENDING -> Packets.STATE_ENDING;
        };
        int next = (state == GameState.ENDING) ? endCountdownRemaining : -1;
        hud.sendState(Packets.ROUND_STATE, Packets.roundState(s, next));
    }

    // ------------------------------------------------------------------
    // Utilitaires
    // ------------------------------------------------------------------

    private BukkitTask runTimer(Runnable body, long delay, long period) {
        return plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            try {
                body.run();
            } catch (Exception e) {
                plugin.getLogger().log(Level.SEVERE, "Exception dans une tache FallRush", e);
            }
        }, delay, period);
    }

    private void cancel(BukkitTask task) {
        if (task != null) task.cancel();
    }

    /**
     * /addplatforme : +1 etage, plateforme cible reparee avant TP. Renvoie false
     * (aucun effet) si le joueur est deja au sommet.
     */
    public boolean addPlatform() {
        Player p = getActivePlayer();
        if (p == null) return false;
        int target = currentFloor + 1;
        if (target >= platforms.platformCount()) return false; // deja au sommet
        platforms.repairPlatform(target);
        Location stand = platforms.randomStandLocation(target);
        if (stand != null) p.teleport(stand);
        currentFloor = target;
        sendFloor();
        return true;
    }

    /** /removeplatforme : detruit la plateforme du joueur. Renvoie false si deja vide. */
    public boolean removeCurrentPlatform() {
        return platforms.destroyPlatform(currentFloor);
    }

    // Accesseurs pour les handlers de commande.
    public PlatformManager platforms() { return platforms; }
    public MobManager mobs() { return mobs; }
    public TrapManager traps() { return traps; }
    public PlayerEffects effects() { return effects; }
    public ScoreManager score() { return score; }
    public TimerManager timer() { return timer; }
    public ComboManager combo() { return combo; }
    public ActionQueue queue() { return queue; }
    public NotificationService notif() { return notif; }
}
