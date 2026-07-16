package com.fallrush.persistence;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Persistance sur disque (section 9). Sauvegarde a chaque changement :
 * compteur de win (valeur + objectif), duree de chrono configuree via /time,
 * joueur actif designe, et le multiplicateur /multi actif.
 *
 * <p>Le compteur de WIN et le multi sont ainsi conserves meme si le joueur
 * quitte le serveur ou ferme completement le monde, et recharges tels quels a
 * la reconnexion, sans jamais repasser a 0 sauf commande admin explicite.</p>
 *
 * <p>L'etat des plateformes n'est volontairement PAS persiste (reset au
 * redemarrage).</p>
 */
public final class DataStore {

    private final JavaPlugin plugin;
    private final File file;
    private FileConfiguration data;

    public DataStore(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data.yml");
        load();
    }

    public void load() {
        if (!file.exists()) {
            plugin.getDataFolder().mkdirs();
            data = new YamlConfiguration();
        } else {
            data = YamlConfiguration.loadConfiguration(file);
        }
    }

    private synchronized void save() {
        try {
            data.save(file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Impossible d'ecrire data.yml", e);
        }
    }

    // --- Win ---
    public boolean hasWinValue() { return data.contains("win.value"); }
    public int getWinValue(int def) { return data.getInt("win.value", def); }
    public int getWinObjective(int def) { return data.getInt("win.objective", def); }

    public void setWin(int value, int objective) {
        data.set("win.value", value);
        data.set("win.objective", objective);
        save();
    }

    // --- Chrono par defaut (/time) ---
    public boolean hasTimer() { return data.contains("timer.default-seconds"); }
    public int getTimerSeconds(int def) { return data.getInt("timer.default-seconds", def); }
    public void setTimerSeconds(int seconds) {
        data.set("timer.default-seconds", seconds);
        save();
    }

    // --- Joueur actif ---
    public UUID getActivePlayer() {
        String s = data.getString("active-player.uuid", null);
        if (s == null) return null;
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public String getActivePlayerName() {
        return data.getString("active-player.name", null);
    }

    public void setActivePlayer(UUID uuid, String name) {
        data.set("active-player.uuid", uuid == null ? null : uuid.toString());
        data.set("active-player.name", name);
        save();
    }

    // --- Multiplicateur /multi (persiste comme le compteur de win, section 9) ---
    public int getMultiplier() { return data.getInt("multi.value", 0); }
    /** Secondes restantes ; -1 = infini ; 0 (avec value 0) = inactif. */
    public int getMultiplierRemaining() { return data.getInt("multi.remaining", 0); }
    public boolean isMultiplierInfinite() { return data.getBoolean("multi.infinite", false); }

    public void setMultiplier(int value, int remainingSeconds, boolean infinite) {
        data.set("multi.value", value);
        data.set("multi.remaining", remainingSeconds);
        data.set("multi.infinite", infinite);
        save();
    }

    public void clearMultiplier() {
        data.set("multi.value", 0);
        data.set("multi.remaining", 0);
        data.set("multi.infinite", false);
        save();
    }
}
