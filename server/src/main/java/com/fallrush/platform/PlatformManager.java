package com.fallrush.platform;

import com.fallrush.config.FallRushConfig;
import com.fallrush.util.Geometry;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Gestion des 5 plateformes circulaires (sections 5 et 10).
 *
 * <p>Suivi par ecarts (deltas) plutot que copie complete : pour chaque
 * plateforme on ne garde que la presence de chaque cellule du disque, le
 * drapeau "glacee" et le drapeau "feu". Le suivi est actif sur les 5
 * plateformes en permanence car /removeblock peut degrader n'importe
 * laquelle (section 5).</p>
 */
public final class PlatformManager {

    /** Materiau de la glace (/ice) : packed ice, jamais fondu par le feu (11.9-3). */
    public static final Material ICE_MATERIAL = Material.PACKED_ICE;

    private final JavaPlugin plugin;
    private final FallRushConfig config;

    private final List<Geometry.Offset> cells;
    private final Map<Long, Integer> cellIndex = new HashMap<>();

    private World world;

    // Etat par plateforme (deltas).
    private boolean[][] present;   // [plateforme][cellule] : bloc present ?
    private boolean[] ice;         // plateforme glacee ?
    private boolean[] fire;        // feu actif sur la plateforme ?

    public PlatformManager(JavaPlugin plugin, FallRushConfig config) {
        this.plugin = plugin;
        this.config = config;
        this.cells = Geometry.disk(config.innerRadius, config.outerRadius);
        for (int i = 0; i < cells.size(); i++) {
            Geometry.Offset o = cells.get(i);
            cellIndex.put(key(o.dx(), o.dz()), i);
        }
        this.present = new boolean[config.platformCount][cells.size()];
        this.ice = new boolean[config.platformCount];
        this.fire = new boolean[config.platformCount];
    }

    private static long key(int dx, int dz) {
        return (((long) dx) << 32) ^ (dz & 0xffffffffL);
    }

    public int cellCount() {
        return cells.size();
    }

    public World getWorld() {
        return world;
    }

    // --- Initialisation monde ---

    /** Resout le monde, force-load les chunks, construit sol + plateformes. */
    public boolean init() {
        world = plugin.getServer().getWorld(config.worldName);
        if (world == null) {
            plugin.getLogger().severe("Monde introuvable: " + config.worldName + " — la tour ne peut pas etre generee.");
            return false;
        }
        if (config.forceLoadChunks) {
            forceLoadChunks();
        }
        buildGroundPad();
        buildAll();
        return true;
    }

    private void forceLoadChunks() {
        int maxR = Math.max(config.outerRadius, config.groundPadRadius) + 1;
        int minChunkX = (config.centerX - maxR) >> 4;
        int maxChunkX = (config.centerX + maxR) >> 4;
        int minChunkZ = (config.centerZ - maxR) >> 4;
        int maxChunkZ = (config.centerZ + maxR) >> 4;
        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                world.getChunkAt(cx, cz).setForceLoaded(true);
            }
        }
    }

    private void buildGroundPad() {
        int r = config.groundPadRadius;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                Block b = world.getBlockAt(config.centerX + dx, config.groundY, config.centerZ + dz);
                if (b.getType() != config.groundMaterial) {
                    b.setType(config.groundMaterial, false);
                }
            }
        }
    }

    // --- Construction / reinitialisation ---

    /** (Re)construit toutes les plateformes a l'etat vierge. */
    public void buildAll() {
        for (int i = 0; i < config.platformCount; i++) {
            repairPlatform(i);
        }
    }

    /**
     * Reinitialisation integrale (fin de manche, section 2.7 B/D) : restaure tous
     * les blocs, retire glace et feu, et nettoie la couche superieure (toiles,
     * feu). Idempotente.
     */
    public void resetAll() {
        for (int i = 0; i < config.platformCount; i++) {
            repairPlatform(i);
        }
    }

    /** Répare intégralement une plateforme (blocs, glace, feu, couche supérieure). */
    public void repairPlatform(int i) {
        if (world == null || i < 0 || i >= config.platformCount) return;
        Material base = config.platformMaterials.get(i);
        int y = config.platformY(i);
        for (int c = 0; c < cells.size(); c++) {
            Geometry.Offset o = cells.get(c);
            Block b = world.getBlockAt(config.centerX + o.dx(), y, config.centerZ + o.dz());
            if (b.getType() != base) b.setType(base, false);
            present[i][c] = true;
            // Nettoyage couche superieure (toiles / feu residuels).
            Block above = world.getBlockAt(config.centerX + o.dx(), y + 1, config.centerZ + o.dz());
            Material am = above.getType();
            if (am == Material.FIRE || am == Material.SOUL_FIRE || am == Material.COBWEB) {
                above.setType(Material.AIR, false);
            }
        }
        ice[i] = false;
        fire[i] = false;
    }

    public void repairAll() {
        resetAll();
    }

    // --- Etage courant (section 5) ---

    /** Indice de plateforme (0 = plateforme 1) le plus proche du Y donne, borne. */
    public int floorOf(double y) {
        int idx = (int) Math.round((y - 1 - config.baseY) / (double) config.spacing);
        return Math.max(0, Math.min(config.platformCount - 1, idx));
    }

    public int platformCount() {
        return config.platformCount;
    }

    /** Cellule (indice) sous les pieds du joueur, ou -1 hors disque. */
    public int cellUnder(Location loc) {
        int dx = loc.getBlockX() - config.centerX;
        int dz = loc.getBlockZ() - config.centerZ;
        Integer idx = cellIndex.get(key(dx, dz));
        return idx == null ? -1 : idx;
    }

    // --- /removeblock (sections 4, 5, 10) ---

    /**
     * Retire 1 bloc d'une plateforme aleatoire de la tour. Si la plateforme
     * tiree est celle du joueur, la cellule sous ses pieds est exclue.
     *
     * @param playerFloor plateforme courante du joueur (ou -1)
     * @param excludeCell cellule sous les pieds a exclure (ou -1)
     * @return true si un bloc a ete retire
     */
    public boolean removeRandomBlock(int playerFloor, int excludeCell) {
        if (world == null) return false;
        int target = ThreadLocalRandom.current().nextInt(config.platformCount);
        int exclude = (target == playerFloor) ? excludeCell : -1;
        List<Integer> candidates = new ArrayList<>();
        for (int c = 0; c < cells.size(); c++) {
            if (present[target][c] && c != exclude) candidates.add(c);
        }
        if (candidates.isEmpty()) return false; // plateforme deja vide -> nouveau tirage au prochain appel
        int c = candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
        setCellAir(target, c);
        return true;
    }

    // --- /addblock (section 4) ---

    /** Restaure 1 bloc manquant aleatoire de la plateforme donnee. */
    public boolean addRandomBlock(int floor) {
        if (world == null || floor < 0 || floor >= config.platformCount) return false;
        List<Integer> missing = new ArrayList<>();
        for (int c = 0; c < cells.size(); c++) {
            if (!present[floor][c]) missing.add(c);
        }
        if (missing.isEmpty()) return false; // deja intacte
        int c = missing.get(ThreadLocalRandom.current().nextInt(missing.size()));
        restoreCell(floor, c);
        return true;
    }

    // --- /ice (section 4) ---

    public void setIce(int floor) {
        applyIce(floor);
    }

    public void setIceAll() {
        for (int i = 0; i < config.platformCount; i++) applyIce(i);
    }

    private void applyIce(int floor) {
        if (world == null || floor < 0 || floor >= config.platformCount) return;
        ice[floor] = true;
        int y = config.platformY(floor);
        for (int c = 0; c < cells.size(); c++) {
            if (!present[floor][c]) continue;
            Geometry.Offset o = cells.get(c);
            world.getBlockAt(config.centerX + o.dx(), y, config.centerZ + o.dz()).setType(ICE_MATERIAL, false);
        }
    }

    public boolean isIce(int floor) {
        return floor >= 0 && floor < config.platformCount && ice[floor];
    }

    // --- /fire (section 4) : ambiance uniquement, ne detruit rien ---

    public void applyFireAll() {
        for (int i = 0; i < config.platformCount; i++) applyFire(i);
    }

    private void applyFire(int floor) {
        if (world == null) return;
        fire[floor] = true;
        int y = config.platformY(floor);
        for (int c = 0; c < cells.size(); c++) {
            if (!present[floor][c]) continue;
            Geometry.Offset o = cells.get(c);
            Block above = world.getBlockAt(config.centerX + o.dx(), y + 1, config.centerZ + o.dz());
            if (above.getType() == Material.AIR) above.setType(Material.FIRE, false);
        }
    }

    public void clearFireAll() {
        if (world == null) return;
        for (int i = 0; i < config.platformCount; i++) {
            if (!fire[i]) continue;
            fire[i] = false;
            int y = config.platformY(i);
            for (Geometry.Offset o : cells) {
                Block above = world.getBlockAt(config.centerX + o.dx(), y + 1, config.centerZ + o.dz());
                if (above.getType() == Material.FIRE || above.getType() == Material.SOUL_FIRE) {
                    above.setType(Material.AIR, false);
                }
            }
        }
    }

    public boolean isFireActive() {
        for (boolean f : fire) if (f) return true;
        return false;
    }

    // --- /addplatforme et /removeplatforme (section 4) ---

    /** Detruit integralement la plateforme (tous les blocs) — chute libre. */
    public boolean destroyPlatform(int floor) {
        if (world == null || floor < 0 || floor >= config.platformCount) return false;
        boolean removedAny = false;
        for (int c = 0; c < cells.size(); c++) {
            if (present[floor][c]) {
                setCellAir(floor, c);
                removedAny = true;
            }
        }
        fire[floor] = false;
        ice[floor] = false;
        return removedAny;
    }

    /** Une plateforme est-elle degradee (bloc manquant, glace ou feu) ? */
    public boolean isAnyDegraded() {
        for (int i = 0; i < config.platformCount; i++) {
            if (ice[i] || fire[i]) return true;
            for (int c = 0; c < cells.size(); c++) {
                if (!present[i][c]) return true;
            }
        }
        return false;
    }

    // --- Positions de spawn / TP ---

    /** Un emplacement (bloc solide present) aleatoire ou se tenir sur la plateforme. */
    public Location randomStandLocation(int floor) {
        if (world == null) return null;
        List<Integer> candidates = new ArrayList<>();
        for (int c = 0; c < cells.size(); c++) if (present[floor][c]) candidates.add(c);
        int y = config.platformY(floor);
        if (candidates.isEmpty()) {
            return new Location(world, config.centerX + 0.5, y + 1, config.centerZ + 0.5);
        }
        Geometry.Offset o = cells.get(candidates.get(ThreadLocalRandom.current().nextInt(candidates.size())));
        return new Location(world, config.centerX + o.dx() + 0.5, y + 1, config.centerZ + o.dz() + 0.5);
    }

    /** Emplacement du centre au-dessus de la plateforme 1 (cage d'attente). */
    public Location cageCenter() {
        int y = config.platformY(0) + config.cageHeightAbove;
        return new Location(world, config.centerX + 0.5, y, config.centerZ + 0.5);
    }

    /** Emplacement au sol (centre du tapis de laine rouge) pour la defaite. */
    public Location groundCenter() {
        return new Location(world, config.centerX + 0.5, config.groundY + 1, config.centerZ + 0.5);
    }

    /** Tous les emplacements solides d'une plateforme (pour Zombie/Squelette). */
    public List<Location> solidStands(int floor) {
        List<Location> out = new ArrayList<>();
        int y = config.platformY(floor);
        for (int c = 0; c < cells.size(); c++) {
            if (!present[floor][c]) continue;
            Geometry.Offset o = cells.get(c);
            out.add(new Location(world, config.centerX + o.dx() + 0.5, y + 1, config.centerZ + o.dz() + 0.5));
        }
        return out;
    }

    /** Snap vertical : Y du bloc solide de la plateforme sous (x,z), ou -1. */
    public int solidYAt(int floor, int blockX, int blockZ) {
        int c = cellIndex.getOrDefault(key(blockX - config.centerX, blockZ - config.centerZ), -1);
        if (c < 0 || !present[floor][c]) return -1;
        return config.platformY(floor) + 1;
    }

    // --- Helpers internes ---

    private void setCellAir(int floor, int c) {
        present[floor][c] = false;
        Geometry.Offset o = cells.get(c);
        world.getBlockAt(config.centerX + o.dx(), config.platformY(floor), config.centerZ + o.dz())
                .setType(Material.AIR, false);
    }

    private void restoreCell(int floor, int c) {
        present[floor][c] = true;
        Geometry.Offset o = cells.get(c);
        Material m = ice[floor] ? ICE_MATERIAL : config.platformMaterials.get(floor);
        world.getBlockAt(config.centerX + o.dx(), config.platformY(floor), config.centerZ + o.dz())
                .setType(m, false);
    }

    /** Le bloc donne appartient-il au sol protege (laine rouge) ? */
    public boolean isGround(Block b) {
        return b.getWorld().equals(world)
                && b.getY() == config.groundY
                && b.getType() == config.groundMaterial;
    }

    /** Le bloc donne appartient-il a une plateforme (a son niveau Y) ? */
    public boolean isPlatformBlock(Block b) {
        if (!b.getWorld().equals(world)) return false;
        for (int i = 0; i < config.platformCount; i++) {
            if (b.getY() == config.platformY(i)) {
                return cellIndex.containsKey(key(b.getX() - config.centerX, b.getZ() - config.centerZ));
            }
        }
        return false;
    }

    /** Marque une cellule comme manquante suite a une explosion (sans repositionner). */
    public void markMissing(Block b) {
        for (int i = 0; i < config.platformCount; i++) {
            if (b.getY() == config.platformY(i)) {
                Integer c = cellIndex.get(key(b.getX() - config.centerX, b.getZ() - config.centerZ));
                if (c != null && present[i][c]) {
                    present[i][c] = false;
                }
                return;
            }
        }
    }
}
