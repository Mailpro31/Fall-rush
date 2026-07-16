package com.fallrush.command;

import com.fallrush.config.FallRushConfig;
import com.fallrush.game.GameManager;
import com.fallrush.game.GameState;
import com.fallrush.mob.MobType;
import com.fallrush.notify.Action;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Dispatcher unique de toutes les commandes (section 4).
 *
 * <p>Les commandes de gameplay passent par la file FIFO (section 11.1) et ne
 * s'executent qu'en IN_PROGRESS (11.8) ; elles ne notifient que si elles
 * produisent un effet reel (section 8). Les commandes de score/manche
 * (start/stop/pause/multi/clearmulti/compteur/time) s'executent directement et
 * a tout moment.</p>
 */
public final class CommandRouter implements CommandExecutor, TabCompleter {

    private final JavaPlugin plugin;
    private final FallRushConfig config;
    private final GameManager game;

    /** Commandes de gameplay (soumises a IN_PROGRESS + file FIFO). */
    private static final Set<String> GAMEPLAY = Set.of(
            "spawncreeper", "spawnzombie", "spawnskeleton", "spawnwarden", "spawnblaze",
            "spawncobweb", "spawntnt", "removeblock", "addblock", "ice", "fire",
            "givesword", "jetpack", "addplatforme", "removeplatforme", "repairall",
            "killmobs", "freezemob");

    public CommandRouter(JavaPlugin plugin, FallRushConfig config, GameManager game) {
        this.plugin = plugin;
        this.config = config;
        this.game = game;
    }

    /** Enregistre le routeur comme executeur de toutes les commandes du plugin.yml. */
    public void register() {
        List<String> all = Arrays.asList(
                "compteurwin", "addwin", "removewin", "multi", "clearmulti",
                "start", "stop", "pause", "time",
                "spawncreeper", "spawnzombie", "spawnskeleton", "spawnwarden", "spawnblaze",
                "spawncobweb", "spawntnt", "removeblock", "addblock", "ice", "fire",
                "givesword", "jetpack", "addplatforme", "removeplatforme", "repairall",
                "killmobs", "freezemob", "crplugin", "fallrush");
        for (String name : all) {
            var cmd = plugin.getCommand(name);
            if (cmd != null) {
                cmd.setExecutor(this);
                cmd.setTabCompleter(this);
            } else {
                plugin.getLogger().warning("Commande absente du plugin.yml: " + name);
            }
        }
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        String name = command.getName().toLowerCase();

        // Gating gameplay : hors IN_PROGRESS -> ignore silencieusement (log, 11.8).
        if (GAMEPLAY.contains(name) && game.getState() != GameState.IN_PROGRESS) {
            plugin.getLogger().fine("Commande gameplay ignoree hors IN_PROGRESS: " + name);
            return true;
        }

        try {
            dispatch(name, sender, args);
        } catch (Exception e) {
            plugin.getLogger().severe("Erreur dans la commande /" + name + ": " + e.getMessage());
        }
        return true;
    }

    private void dispatch(String name, CommandSender sender, String[] args) {
        switch (name) {
            // --- Score / compteur ---
            case "compteurwin" -> game.score().setObjective(parseInt(args, 0, config.winDefaultObjective, Integer.MIN_VALUE));
            case "addwin" -> game.score().addWin(parseInt(args, 0, 1, 1));
            case "removewin" -> game.score().removeWin(parseInt(args, 0, 1, 1));
            case "multi" -> handleMulti(sender, args);
            case "clearmulti" -> game.score().clearMultiplier();
            case "time" -> game.timer().setDefaultSeconds(parseInt(args, 0, config.timerDefaultSeconds, 1));

            // --- Manche ---
            case "start" -> game.start();
            case "stop" -> game.stop();
            case "pause" -> game.togglePause();

            // --- Gameplay pilote par les spectateurs ---
            case "spawncreeper" -> onSpawnOnPlayer(args, MobType.CREEPER, Action.CREEPER, true);
            case "spawnblaze" -> onSpawnOnPlayer(args, MobType.BLAZE, Action.BLAZE, true);
            case "spawnwarden" -> onSpawnOnPlayer(args, MobType.WARDEN, Action.WARDEN, false);
            case "spawnzombie" -> onSpawnOnPlatform(args, MobType.ZOMBIE, Action.ZOMBIE);
            case "spawnskeleton" -> onSpawnOnPlatform(args, MobType.SKELETON, Action.SQUELETTE);
            case "spawncobweb" -> onCobweb(args);
            case "spawntnt" -> onTnt(args);
            case "removeblock" -> game.queue().enqueueRemoveBlock();
            case "addblock" -> onAddBlock(args);
            case "ice" -> onIce(args);
            case "fire" -> onFire(args);
            case "givesword" -> onGiveSword(args);
            case "jetpack" -> onJetpack(args);
            case "addplatforme" -> onAddPlatform(args);
            case "removeplatforme" -> onRemovePlatform(args);
            case "repairall" -> onRepairAll();
            case "killmobs" -> onKillMobs();
            case "freezemob" -> onFreezeMob(args);

            // --- Admin / info ---
            case "crplugin" -> printHelp(sender);
            case "fallrush" -> handleAdmin(sender, args);

            default -> plugin.getLogger().warning("Commande non geree: " + name);
        }
    }

    // ------------------------------------------------------------------
    // Handlers gameplay (enfiles dans la FIFO)
    // ------------------------------------------------------------------

    private void onSpawnOnPlayer(String[] args, MobType type, Action action, boolean stagger) {
        String spec = spec(args);
        int qte = parseInt(args, 1, 1, 1);
        game.queue().enqueue(() -> {
            int spawned = game.mobs().spawnOnPlayer(type, qte, stagger);
            notifySpectator(spec, action, spawned);
        });
    }

    private void onSpawnOnPlatform(String[] args, MobType type, Action action) {
        String spec = spec(args);
        int qte = parseInt(args, 1, 1, 1);
        game.queue().enqueue(() -> {
            int spawned = game.mobs().spawnRandomOnPlatform(type, qte);
            notifySpectator(spec, action, spawned);
        });
    }

    private void onCobweb(String[] args) {
        String spec = spec(args);
        game.queue().enqueue(() -> {
            Player p = game.getActivePlayer();
            boolean ok = p != null && game.traps().spawnCobweb(p);
            notifySpectator(spec, Action.TOILE, ok ? 1 : 0);
        });
    }

    private void onTnt(String[] args) {
        String spec = spec(args);
        int qte = parseInt(args, 1, 1, 1);
        game.queue().enqueue(() -> {
            Player p = game.getActivePlayer();
            if (p == null) return;
            int n = game.traps().spawnTnt(p, qte);
            notifySpectator(spec, Action.TNT, n);
        });
    }

    private void onAddBlock(String[] args) {
        String spec = spec(args);
        game.queue().enqueue(() -> {
            boolean ok = game.platforms().addRandomBlock(game.getCurrentFloor());
            notifySpectator(spec, Action.ADD_BLOCK, ok ? 1 : 0);
        });
    }

    private void onIce(String[] args) {
        String spec = spec(args);
        boolean all = args.length >= 2 && args[1].equalsIgnoreCase("all");
        game.queue().enqueue(() -> {
            if (all) game.platforms().setIceAll();
            else game.platforms().setIce(game.getCurrentFloor());
            notifySpectator(spec, Action.ICE, 1);
        });
    }

    private void onFire(String[] args) {
        String spec = spec(args);
        int duree = parseInt(args, 1, config.fireDefaultSeconds, 1);
        game.queue().enqueue(() -> {
            game.traps().fire(duree);
            notifySpectator(spec, Action.FIRE, 1);
        });
    }

    private void onGiveSword(String[] args) {
        String spec = spec(args);
        game.queue().enqueue(() -> {
            Player p = game.getActivePlayer();
            boolean gave = p != null && game.effects().giveSword(p);
            notifySpectator(spec, Action.SWORD, gave ? 1 : 0);
        });
    }

    private void onJetpack(String[] args) {
        String spec = spec(args);
        int blocs = parseInt(args, 1, config.jetpackDefaultBlocks, 1);
        game.queue().enqueue(() -> {
            Player p = game.getActivePlayer();
            if (p == null) return;
            game.effects().jetpack(p, blocs);
            notifySpectator(spec, Action.JETPACK, 1);
        });
    }

    private void onAddPlatform(String[] args) {
        String spec = spec(args);
        game.queue().enqueue(() -> {
            boolean ok = game.addPlatform();
            notifySpectator(spec, Action.PLATFORM_ADD, ok ? 1 : 0);
        });
    }

    private void onRemovePlatform(String[] args) {
        String spec = spec(args);
        game.queue().enqueue(() -> {
            boolean ok = game.removeCurrentPlatform();
            notifySpectator(spec, Action.PLATFORM_REMOVE, ok ? 1 : 0);
        });
    }

    private void onRepairAll() {
        game.queue().enqueue(() -> {
            boolean degraded = game.platforms().isAnyDegraded();
            game.platforms().repairAll();
            if (degraded) game.notif().systemAction(Action.REPAIR_ALL);
        });
    }

    private void onKillMobs() {
        game.queue().enqueue(() -> {
            int n = game.mobs().killAll();
            if (n > 0) game.notif().systemAction(Action.KILL_MOBS);
        });
    }

    private void onFreezeMob(String[] args) {
        int seconds = parseInt(args, 0, 5, 1);
        game.queue().enqueue(() -> {
            game.mobs().freeze(seconds);
            game.notif().systemAction(Action.FREEZE);
        });
    }

    // ------------------------------------------------------------------
    // /multi et administration
    // ------------------------------------------------------------------

    private void handleMulti(CommandSender sender, String[] args) {
        if (args.length < 1) {
            sender.sendMessage(ChatColor.RED + "Usage: /multi <multiplicateur> [duree_s]");
            return;
        }
        int mult = parseInt(args, 0, 0, 1);
        if (mult <= 0) {
            sender.sendMessage(ChatColor.RED + "Le multiplicateur doit etre >= 1.");
            return;
        }
        int duree = parseInt(args, 1, 0, 0); // 0 = infini
        game.score().addMultiplier(mult, duree);
    }

    private void handleAdmin(CommandSender sender, String[] args) {
        if (args.length < 1) {
            sender.sendMessage(ChatColor.YELLOW + "/fallrush <setplayer|resetwin|reload|status>");
            return;
        }
        switch (args[0].toLowerCase()) {
            case "setplayer" -> {
                if (args.length < 2) {
                    sender.sendMessage(ChatColor.RED + "Usage: /fallrush setplayer <pseudo>");
                    return;
                }
                OfflinePlayer target = resolvePlayer(args[1]);
                game.setActivePlayer(target);
                sender.sendMessage(ChatColor.GREEN + "Joueur actif = " + target.getName());
            }
            case "resetwin" -> {
                game.score().resetWin();
                sender.sendMessage(ChatColor.GREEN + "Compteur de win reinitialise.");
            }
            case "reload" -> {
                config.reload();
                sender.sendMessage(ChatColor.GREEN + "Config rechargee (la geometrie de la tour requiert un redemarrage).");
            }
            case "status" -> {
                sender.sendMessage(ChatColor.AQUA + "FallRush — etat: " + ChatColor.WHITE + game.getState()
                        + (game.isPaused() ? " (PAUSE)" : ""));
                Player p = game.getActivePlayer();
                sender.sendMessage(ChatColor.AQUA + "Joueur actif: " + ChatColor.WHITE
                        + (p != null ? p.getName() + " (en ligne)" : "hors ligne/aucun"));
                sender.sendMessage(ChatColor.AQUA + "Etage: " + ChatColor.WHITE + game.getCurrentFloor()
                        + "  Win: " + game.score().getValue() + "/" + game.score().getObjective()
                        + "  Chrono: " + game.timer().getCurrent() + "s"
                        + "  Mobs: " + game.mobs().count());
            }
            default -> sender.sendMessage(ChatColor.RED + "Sous-commande inconnue.");
        }
    }

    @SuppressWarnings("deprecation")
    private OfflinePlayer resolvePlayer(String nameOrId) {
        Player online = Bukkit.getPlayerExact(nameOrId);
        if (online != null) return online;
        return Bukkit.getOfflinePlayer(nameOrId);
    }

    // ------------------------------------------------------------------
    // /crplugin — description des commandes (section 4)
    // ------------------------------------------------------------------

    private void printHelp(CommandSender s) {
        s.sendMessage(ChatColor.GOLD + "===== FALL RUSH — commandes =====");
        s.sendMessage(ChatColor.YELLOW + "[Score] " + ChatColor.GRAY
                + "/compteurwin <v>, /addwin [n], /removewin [n], /multi <m> [s], /clearmulti");
        s.sendMessage(ChatColor.YELLOW + "[Manche] " + ChatColor.GRAY
                + "/start, /stop, /pause, /time <s>");
        s.sendMessage(ChatColor.YELLOW + "[Mobs] " + ChatColor.GRAY
                + "/spawncreeper, /spawnzombie, /spawnskeleton, /spawnwarden, /spawnblaze <spec> [qte]");
        s.sendMessage(ChatColor.YELLOW + "[Pieges] " + ChatColor.GRAY
                + "/spawncobweb, /spawntnt [qte], /removeblock, /addblock, /ice [all], /fire [duree]");
        s.sendMessage(ChatColor.YELLOW + "[Aides] " + ChatColor.GRAY
                + "/givesword, /jetpack [blocs], /addplatforme, /repairall");
        s.sendMessage(ChatColor.YELLOW + "[Nuisances] " + ChatColor.GRAY
                + "/removeplatforme, /killmobs, /freezemob <s>");
        s.sendMessage(ChatColor.YELLOW + "[Admin] " + ChatColor.GRAY
                + "/fallrush <setplayer|resetwin|reload|status>");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Notifie un spectateur si l'action a produit un effet (quantite > 0). */
    private void notifySpectator(String spec, Action action, int quantity) {
        if (quantity <= 0) return;
        int comboCount = game.combo().register(spec, action);
        game.notif().spectator(spec, action, quantity, comboCount);
    }

    private String spec(String[] args) {
        return args.length >= 1 && !args[0].isBlank() ? args[0] : "Spectateur";
    }

    private int parseInt(String[] args, int index, int def, int min) {
        if (args.length <= index) return def;
        try {
            return Math.max(min, Integer.parseInt(args[index].trim()));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        if (command.getName().equalsIgnoreCase("fallrush") && args.length == 1) {
            return List.of("setplayer", "resetwin", "reload", "status");
        }
        if (command.getName().equalsIgnoreCase("ice") && args.length == 2) {
            return List.of("all");
        }
        return List.of();
    }
}
