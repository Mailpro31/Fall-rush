package com.fallrush.trap;

import com.fallrush.config.FallRushConfig;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

/**
 * Effets appliques au joueur (section 4) : /jetpack (levitation sur N blocs) et
 * /givesword (epee Recul I, une seule a la fois).
 */
public final class PlayerEffects {

    private final JavaPlugin plugin;
    private final FallRushConfig config;
    private final NamespacedKey swordKey;

    private BukkitTask jetpackTask;

    public PlayerEffects(JavaPlugin plugin, FallRushConfig config) {
        this.plugin = plugin;
        this.config = config;
        this.swordKey = new NamespacedKey(plugin, "fallrush_sword");
    }

    // --- /givesword (section 4, 11.9-4 : une seule epee a la fois) ---

    public boolean hasSword(Player player) {
        for (ItemStack it : player.getInventory().getContents()) {
            if (isSword(it)) return true;
        }
        return false;
    }

    public boolean giveSword(Player player) {
        if (hasSword(player)) return false; // pas de cumul
        ItemStack sword = new ItemStack(org.bukkit.Material.IRON_SWORD);
        ItemMeta meta = sword.getItemMeta();
        meta.addEnchant(Enchantment.KNOCKBACK, 1, true);
        meta.getPersistentDataContainer().set(swordKey, PersistentDataType.BYTE, (byte) 1);
        meta.setUnbreakable(true);
        sword.setItemMeta(meta);
        player.getInventory().addItem(sword);
        return true;
    }

    /** Retire l'epee FallRush de l'inventaire (fin de manche, section 2.7 C). */
    public void removeSword(Player player) {
        if (player == null) return;
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            if (isSword(contents[i])) {
                player.getInventory().setItem(i, null);
            }
        }
    }

    private boolean isSword(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return false;
        return it.getItemMeta().getPersistentDataContainer().has(swordKey, PersistentDataType.BYTE);
    }

    // --- /jetpack (section 4) ---

    /**
     * Levitation : le joueur s'eleve progressivement sur {@code blocks} blocs ;
     * l'effet est retire des que la distance verticale parcourue atteint N.
     */
    public void jetpack(Player player, int blocks) {
        cancelJetpack();
        int n = blocks > 0 ? blocks : config.jetpackDefaultBlocks;
        final double startY = player.getLocation().getY();
        // Duree de securite si la montee est genee (plafond...).
        int safetyTicks = Math.max(40, n * 20);
        player.addPotionEffect(new PotionEffect(
                PotionEffectType.LEVITATION, safetyTicks, config.jetpackLevitationAmplifier, false, false, false));

        final int[] elapsed = {0};
        jetpackTask = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            elapsed[0]++;
            boolean reached = (player.getLocation().getY() - startY) >= n;
            if (reached || elapsed[0] >= safetyTicks || !player.isOnline()) {
                player.removePotionEffect(PotionEffectType.LEVITATION);
                cancelJetpack();
            }
        }, 1L, 1L);
    }

    public void cancelJetpack() {
        if (jetpackTask != null) {
            jetpackTask.cancel();
            jetpackTask = null;
        }
    }
}
