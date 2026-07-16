package com.fallrush.hud;

import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.jetbrains.annotations.NotNull;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Canal de plugin-messaging {@code fallrush:hud} (section 3).
 *
 * <p>Le serveur pousse les paquets d'etat vers le joueur actif. Les paquets
 * d'etat (floor, win, multi, timer, round-state, config) sont mis en cache
 * pour permettre une resynchronisation complete a la reconnexion ou quand le
 * client envoie un message de handshake. Les notifications sont transitoires
 * et ne sont pas remises en cache.</p>
 */
public final class HudChannel implements PluginMessageListener {

    private final JavaPlugin plugin;
    private Player target;

    /** Dernier paquet envoye par type, pour la resync (ordre d'insertion conserve). */
    private final Map<Byte, byte[]> cache = new LinkedHashMap<>();

    public HudChannel(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void register() {
        plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, Packets.CHANNEL);
        // Canal entrant : le client peut demander une resync (n'importe quel message).
        plugin.getServer().getMessenger().registerIncomingPluginChannel(plugin, Packets.CHANNEL, this);
    }

    public void unregister() {
        plugin.getServer().getMessenger().unregisterOutgoingPluginChannel(plugin, Packets.CHANNEL);
        plugin.getServer().getMessenger().unregisterIncomingPluginChannel(plugin, Packets.CHANNEL, this);
    }

    /** Definit le joueur actif cible et lui renvoie l'etat complet. */
    public void setTarget(Player player) {
        this.target = player;
        resync();
    }

    public void clearTarget() {
        this.target = null;
    }

    public Player getTarget() {
        return target;
    }

    private boolean targetOnline() {
        return target != null && target.isOnline();
    }

    /** Envoi + mise en cache d'un paquet d'etat (resynchronisable). */
    public void sendState(byte type, byte[] packet) {
        cache.put(type, packet);
        if (targetOnline()) {
            target.sendPluginMessage(plugin, Packets.CHANNEL, packet);
        }
    }

    /** Envoi d'un paquet transitoire (non mis en cache) — les notifications. */
    public void sendTransient(byte[] packet) {
        if (targetOnline()) {
            target.sendPluginMessage(plugin, Packets.CHANNEL, packet);
        }
    }

    /** Renvoie tout l'etat connu au joueur cible (reconnexion / handshake). */
    public void resync() {
        if (!targetOnline()) return;
        for (byte[] packet : cache.values()) {
            target.sendPluginMessage(plugin, Packets.CHANNEL, packet);
        }
    }

    // Canal entrant : le client signale sa presence -> resync complete.
    @Override
    public void onPluginMessageReceived(@NotNull String channel, @NotNull Player player,
                                        @NotNull byte[] message) {
        if (!Packets.CHANNEL.equals(channel)) return;
        if (target != null && player.getUniqueId().equals(target.getUniqueId())) {
            resync();
        }
    }
}
