package com.fallrush.notify;

import com.fallrush.config.FallRushConfig;
import com.fallrush.hud.HudChannel;
import com.fallrush.hud.Packets;
import com.fallrush.util.Colors;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;

/**
 * Construit et emet les notifications Title/Subtitle (section 8) vers le
 * client via le canal HUD, et joue le son correspondant cote serveur (fonctionne
 * meme sans le mod). Le rendu, la duree dynamique et la file FIFO sont geres
 * par le client (section 3) ; le serveur envoie juste le contenu.
 */
public final class NotificationService {

    private final FallRushConfig config;
    private final HudChannel hud;

    public NotificationService(FallRushConfig config, HudChannel hud) {
        this.config = config;
        this.hud = hud;
    }

    /**
     * Notification declenchee par un spectateur (section 8, format general).
     * Title = pseudo (orange). Subtitle = action [+ " xN"] [+ " / combo xN"].
     *
     * @param quantity   quantite spawnee (badge "xN" si >= seuil configure)
     * @param comboCount combo courant (affiche si >= seuil, N>=2)
     */
    public void spectator(String pseudo, Action action, int quantity, int comboCount) {
        StringBuilder sub = new StringBuilder(action.subtitle);
        if (quantity >= config.quantityBadgeMin) {
            sub.append(" x").append(quantity);
        }
        if (comboCount >= config.comboMinDisplay) {
            sub.append(" / combo x").append(comboCount);
        }
        int color = action.positive ? Colors.POSITIVE : Colors.NEGATIVE;
        hud.sendTransient(Packets.notification(
                pseudo, Colors.SPECTATOR_TITLE,
                sub.toString(), color,
                false, false));
        playSound(action.sound);
    }

    /**
     * Notification systeme sans pseudo pour les commandes de service qui
     * produisent tout de meme un Subtitle (/repairall, /killmobs, /freezemob).
     */
    public void systemAction(Action action) {
        int color = action.positive ? Colors.POSITIVE : Colors.NEGATIVE;
        hud.sendTransient(Packets.notification(
                "", Colors.OPAQUE,
                action.subtitle, color,
                true, false));
        playSound(action.sound);
    }

    /** Notification systeme generique (debut de manche, victoire, defaite). */
    public void system(String title, int titleColor, String subtitle, int subtitleColor,
                        String soundKey, boolean priority) {
        hud.sendTransient(Packets.notification(
                title, titleColor,
                subtitle, subtitleColor,
                true, priority));
        playSound(soundKey);
    }

    private void playSound(String key) {
        Player target = hud.getTarget();
        if (target == null || !target.isOnline() || key == null || key.isEmpty()) return;
        Location loc = target.getLocation();
        try {
            target.playSound(loc, key, SoundCategory.MASTER, 1.0f, 1.0f);
        } catch (Exception ignored) {
            // Cle de son inconnue -> ignore silencieusement (indicatif, section 8).
        }
    }
}
