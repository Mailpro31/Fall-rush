package com.fallrush.score;

import com.fallrush.config.FallRushConfig;
import com.fallrush.hud.HudChannel;
import com.fallrush.hud.Packets;
import com.fallrush.persistence.DataStore;
import com.fallrush.util.Colors;

/**
 * Compteur de win, objectif et multiplicateur /multi (sections 3, 4, 9).
 *
 * <p>Tout est persiste a chaque changement (le compteur de WIN ne repasse jamais
 * a 0 sauf commande admin ; le multi survit a la fin de manche et n'est stoppe
 * que par expiration de sa duree ou /clearmulti).</p>
 */
public final class ScoreManager {

    private final FallRushConfig config;
    private final DataStore data;
    private final HudChannel hud;

    private int value;
    private int objective;

    // Multiplicateur additif.
    private int multiplier;        // 0 = inactif
    private int multiRemaining;    // secondes restantes (si non infini)
    private boolean multiInfinite;

    public ScoreManager(FallRushConfig config, DataStore data, HudChannel hud) {
        this.config = config;
        this.data = data;
        this.hud = hud;
        load();
    }

    private void load() {
        value = data.getWinValue(config.winDefaultValue);
        objective = data.getWinObjective(config.winDefaultObjective);
        multiplier = data.getMultiplier();
        multiRemaining = data.getMultiplierRemaining();
        multiInfinite = data.isMultiplierInfinite();
        if (multiInfinite) multiRemaining = 0;
    }

    /** Renvoie l'etat complet au HUD (appele au demarrage / resync). */
    public void pushAll() {
        pushWin();
        pushMulti();
    }

    // --- Win ---

    public int getValue() { return value; }
    public int getObjective() { return objective; }

    public void setObjective(int obj) {
        objective = obj;
        persistWin();
        pushWin();
    }

    /** /addwin [n] : +n * multiplicateur actif. */
    public void addWin(int n) {
        value += n * effectiveMultiplier();
        persistWin();
        pushWin();
    }

    /** /removewin [n] : -n * multiplicateur actif (peut devenir negatif). */
    public void removeWin(int n) {
        value -= n * effectiveMultiplier();
        persistWin();
        pushWin();
    }

    /** +1 automatique de victoire (jamais multiplie, section 4). */
    public void autoVictory() {
        value += 1;
        persistWin();
        pushWin();
    }

    /** -1 automatique de defaite (jamais multiplie, section 4). */
    public void autoDefeat() {
        value -= 1;
        persistWin();
        pushWin();
    }

    /** Reset admin (9.4) : ramene le score a la valeur par defaut. */
    public void resetWin() {
        value = config.winDefaultValue;
        persistWin();
        pushWin();
    }

    private void persistWin() {
        data.setWin(value, objective);
    }

    private void pushWin() {
        int color = value < 0 ? Colors.WIN_NEGATIVE : value > 0 ? Colors.WIN_POSITIVE : Colors.WIN_ZERO;
        hud.sendState(Packets.WIN_UPDATE, Packets.win(value, objective, color));
    }

    // --- Multiplicateur ---

    public boolean isMultiplierActive() { return multiplier > 0; }
    public int getMultiplier() { return multiplier; }
    public boolean isMultiplierInfinite() { return multiInfinite; }
    public int getMultiplierRemaining() { return multiRemaining; }

    public int effectiveMultiplier() {
        return multiplier > 0 ? multiplier : 1;
    }

    /**
     * /multi &lt;mult&gt; [duree_s] : le multiplicateur s'additionne au precedent,
     * la duree s'additionne aussi. duree 0 (ou omis) = permanent (infini).
     */
    public void addMultiplier(int add, int durationSeconds) {
        if (multiplier <= 0) {
            multiplier = add;
            multiInfinite = (durationSeconds <= 0);
            multiRemaining = multiInfinite ? 0 : durationSeconds;
        } else {
            multiplier += add;
            if (durationSeconds <= 0) {
                multiInfinite = true;
                multiRemaining = 0;
            } else if (!multiInfinite) {
                multiRemaining += durationSeconds;
            }
            // (si deja infini, ajouter une duree finie le laisse infini)
        }
        persistMulti();
        pushMulti();
    }

    /** /clearmulti : retour a x1, timer annule. */
    public void clearMultiplier() {
        multiplier = 0;
        multiRemaining = 0;
        multiInfinite = false;
        data.clearMultiplier();
        pushMulti();
    }

    /** Decompte 1s du timer de multi (appele chaque seconde). */
    public void tickMultiplier() {
        if (multiplier <= 0 || multiInfinite) return;
        multiRemaining--;
        if (multiRemaining <= 0) {
            clearMultiplier();
        } else {
            persistMulti();
            pushMulti();
        }
    }

    private void persistMulti() {
        data.setMultiplier(multiplier, multiRemaining, multiInfinite);
    }

    private void pushMulti() {
        byte state;
        int seconds;
        if (multiplier <= 0) {
            state = Packets.MULTI_NONE;
            seconds = 0;
        } else if (multiInfinite) {
            state = Packets.MULTI_INFINITE;
            seconds = 0;
        } else {
            state = Packets.MULTI_TIMED;
            seconds = multiRemaining;
        }
        hud.sendState(Packets.MULTI_UPDATE, Packets.multi(multiplier, state, seconds));
    }
}
