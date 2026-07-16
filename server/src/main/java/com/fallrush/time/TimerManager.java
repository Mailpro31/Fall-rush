package com.fallrush.time;

import com.fallrush.config.FallRushConfig;
import com.fallrush.hud.HudChannel;
import com.fallrush.hud.Packets;
import com.fallrush.persistence.DataStore;

/**
 * Chrono de manche (sections 2, 3, 4). Format M:SS cote client.
 *
 * <ul>
 *   <li>Gele avant le 1er contact au sol (affiche gris).</li>
 *   <li>Decompte -1s/s reel une fois demarre et hors pause.</li>
 *   <li>Duree par defaut fixee par /time, persistee (nouvelle valeur permanente).</li>
 * </ul>
 */
public final class TimerManager {

    private final FallRushConfig config;
    private final DataStore data;
    private final HudChannel hud;

    private int defaultSeconds;
    private int current;
    private boolean frozen = true;
    private boolean paused = false;

    private Runnable onExpire = () -> {};

    public TimerManager(FallRushConfig config, DataStore data, HudChannel hud) {
        this.config = config;
        this.data = data;
        this.hud = hud;
        this.defaultSeconds = data.getTimerSeconds(config.timerDefaultSeconds);
        this.current = defaultSeconds;
    }

    public void setOnExpire(Runnable onExpire) {
        this.onExpire = onExpire;
    }

    public int getDefaultSeconds() { return defaultSeconds; }
    public int getCurrent() { return current; }
    public boolean isFrozen() { return frozen; }

    /** /time &lt;s&gt; : nouvelle duree par defaut permanente (persistee). */
    public void setDefaultSeconds(int seconds) {
        this.defaultSeconds = Math.max(1, seconds);
        data.setTimerSeconds(this.defaultSeconds);
        // Reflete immediatement si la manche n'a pas encore demarre (chrono gele).
        if (frozen) {
            current = defaultSeconds;
        }
        push();
    }

    /** Remise a la valeur configuree, gele (fin de manche, section 2.7 F). */
    public void reset() {
        current = defaultSeconds;
        frozen = true;
        paused = false;
        push();
    }

    /** Passage effectif au decompte (1er contact au sol). */
    public void startCountdown() {
        frozen = false;
        push();
    }

    public void setPaused(boolean paused) {
        this.paused = paused;
        push();
    }

    /**
     * Cadence 1s. Decompte uniquement si la manche tourne (IN_PROGRESS, non gele,
     * non en pause). Renvoie true si le chrono vient d'atteindre 0.
     */
    public boolean onSecond(boolean inProgress) {
        boolean running = inProgress && !frozen && !paused;
        if (!running) {
            return false;
        }
        current--;
        if (current <= 0) {
            current = 0;
            push();
            onExpire.run();
            return true;
        }
        push();
        return false;
    }

    public void push() {
        hud.sendState(Packets.TIMER_UPDATE, Packets.timer(current, frozen, paused));
    }
}
