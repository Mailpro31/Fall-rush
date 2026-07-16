package com.fallrush.queue;

import com.fallrush.config.FallRushConfig;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;

/**
 * File d'attente FIFO thread-safe des commandes de gameplay (sections 11.1, 5).
 *
 * <ul>
 *   <li>File principale : toutes les actions de gameplay (hors /removeblock),
 *       traitees en continu (une salve par tick) tant que la manche est en
 *       cours et non en pause.</li>
 *   <li>Rejeu post-pause : les actions accumulees pendant la pause sont
 *       rejouees une toutes les {@code pause-replay-interval-ticks} (0.5s).</li>
 *   <li>/removeblock : voie throttlee dediee, -1 bloc max toutes les
 *       {@code removeblock.throttle-ticks} (0.3s). Les rafales excedentaires
 *       sont mises en file (compteur), jamais perdues.</li>
 * </ul>
 *
 * <p>Toutes les actions s'executent sur le thread principal (planificateur
 * Bukkit).</p>
 */
public final class ActionQueue {

    private final JavaPlugin plugin;
    private final FallRushConfig config;

    private final ConcurrentLinkedQueue<Runnable> main = new ConcurrentLinkedQueue<>();
    private final AtomicInteger pendingRemoveBlocks = new AtomicInteger(0);

    private volatile boolean paused = false;

    // Rejeu lent du backlog accumule pendant la pause.
    private int replayBudget = 0;
    private int replayCooldown = 0;

    // Voie /removeblock.
    private Runnable removeBlockOp = () -> {};
    private BooleanSupplier canProcess = () -> false;

    private BukkitTask mainTask;
    private BukkitTask removeBlockTask;

    // Journalisation des plafonds (11.1).
    private static final int SOFT_CAP = 512;
    private int lastLoggedCap = 0;

    public ActionQueue(JavaPlugin plugin, FallRushConfig config) {
        this.plugin = plugin;
        this.config = config;
    }

    public void setRemoveBlockOp(Runnable op) {
        this.removeBlockOp = op;
    }

    /** Predicat "la manche accepte-t-elle du gameplay" (IN_PROGRESS). */
    public void setCanProcess(BooleanSupplier canProcess) {
        this.canProcess = canProcess;
    }

    public void start() {
        mainTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tickMain, 1L, 1L);
        long t = config.removeBlockThrottleTicks;
        removeBlockTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tickRemoveBlock, t, t);
    }

    public void stop() {
        if (mainTask != null) mainTask.cancel();
        if (removeBlockTask != null) removeBlockTask.cancel();
    }

    // --- Enfilement ---

    /** Ajoute une action de gameplay a la file principale. */
    public void enqueue(Runnable action) {
        main.add(action);
        int size = main.size();
        if (size >= SOFT_CAP && size / SOFT_CAP != lastLoggedCap) {
            lastLoggedCap = size / SOFT_CAP;
            plugin.getLogger().log(Level.WARNING,
                    "File de gameplay volumineuse (" + size + " actions en attente) — traitement continu, rien n'est perdu.");
        }
    }

    /** Ajoute une demande de retrait de bloc (voie throttlee dediee). */
    public void enqueueRemoveBlock() {
        pendingRemoveBlocks.incrementAndGet();
    }

    // --- Pause / reprise (section 2) ---

    public void pause() {
        paused = true;
    }

    /** Reprise : le backlog present maintenant sera rejoue lentement (0.5s / action). */
    public void resume() {
        paused = false;
        replayBudget = main.size();
        replayCooldown = 0;
    }

    /** Purge integrale (fin de manche / nettoyage). */
    public void clear() {
        main.clear();
        pendingRemoveBlocks.set(0);
        replayBudget = 0;
        replayCooldown = 0;
        lastLoggedCap = 0;
    }

    public int size() {
        return main.size() + pendingRemoveBlocks.get();
    }

    // --- Boucles ---

    private void tickMain() {
        if (paused || !canProcess.getAsBoolean()) return;

        if (replayBudget > 0) {
            // Rejeu lent du backlog : une action par intervalle.
            if (replayCooldown > 0) {
                replayCooldown--;
                return;
            }
            Runnable action = main.poll();
            if (action != null) {
                runSafely(action);
                replayBudget--;
                replayCooldown = Math.max(0, config.pauseReplayIntervalTicks - 1);
            } else {
                replayBudget = 0;
            }
            return;
        }

        // Regime normal : on vide la salve du tick.
        Runnable action;
        while ((action = main.poll()) != null) {
            runSafely(action);
        }
    }

    private void tickRemoveBlock() {
        if (paused || !canProcess.getAsBoolean()) return;
        if (pendingRemoveBlocks.get() <= 0) return;
        pendingRemoveBlocks.decrementAndGet();
        runSafely(removeBlockOp);
    }

    private void runSafely(Runnable action) {
        try {
            action.run();
        } catch (Exception e) {
            // 11.4 : jamais d'interruption de la boucle globale.
            plugin.getLogger().log(Level.SEVERE, "Exception dans une action de gameplay", e);
        }
    }
}
