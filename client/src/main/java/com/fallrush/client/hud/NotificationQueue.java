package com.fallrush.client.hud;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * File FIFO des notifications avec duree d'affichage dynamique (section 3).
 *
 * <ul>
 *   <li>Minimum 1.5s garanti a l'ecran.</li>
 *   <li>Maximum 3s si aucune autre notification n'est en file.</li>
 *   <li>Si une nouvelle arrive pendant l'affichage : la courante est coupee des
 *       que le minimum est atteint, puis la suivante s'affiche.</li>
 *   <li>Une notification prioritaire (debut/victoire/defaite) purge la file et
 *       s'affiche immediatement (section 8).</li>
 *   <li>Fade-in / fade-out configurables.</li>
 * </ul>
 *
 * <p>Le temps est mesure cote client (System.currentTimeMillis) : c'est un
 * detail de rendu, pas de la logique de jeu.</p>
 */
public final class NotificationQueue {

    private final Deque<Notif> pending = new ArrayDeque<>();
    private Notif current;
    private long startMillis;

    private int minMs = 1500;
    private int maxMs = 3000;
    private int fadeInMs = 100;
    private int fadeOutMs = 300;

    public void setTiming(int minMs, int maxMs, int fadeInMs, int fadeOutMs) {
        this.minMs = minMs;
        this.maxMs = maxMs;
        this.fadeInMs = fadeInMs;
        this.fadeOutMs = fadeOutMs;
    }

    public void enqueue(Notif n) {
        long now = System.currentTimeMillis();
        if (n.priority()) {
            pending.clear();
            current = n;
            startMillis = now;
            return;
        }
        if (current == null) {
            current = n;
            startMillis = now;
        } else {
            pending.addLast(n);
        }
    }

    public void reset() {
        pending.clear();
        current = null;
    }

    /** Fait avancer la file et renvoie la notification a afficher (ou null). */
    public Notif poll(long now) {
        if (current == null) {
            if (!pending.isEmpty()) {
                current = pending.poll();
                startMillis = now;
            }
            return current;
        }
        long shownFor = now - startMillis;
        long limit = pending.isEmpty() ? maxMs : minMs; // coupe au min si qqch attend
        if (shownFor >= limit) {
            current = pending.isEmpty() ? null : pending.poll();
            startMillis = now;
        }
        return current;
    }

    /** Opacite 0..1 de la notification courante (fade-in / fade-out). */
    public float alpha(long now) {
        if (current == null) return 0f;
        long elapsed = now - startMillis;
        long limit = pending.isEmpty() ? maxMs : minMs;
        if (elapsed < fadeInMs) {
            return clamp(elapsed / (float) Math.max(1, fadeInMs));
        }
        long remaining = limit - elapsed;
        if (remaining < fadeOutMs) {
            return clamp(remaining / (float) Math.max(1, fadeOutMs));
        }
        return 1f;
    }

    private float clamp(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }
}
