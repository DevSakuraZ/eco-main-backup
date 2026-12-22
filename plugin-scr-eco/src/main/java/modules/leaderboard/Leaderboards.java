import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction;
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry.Builder;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.io.BufferedReader;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Statistic;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

final class Leaderboards implements CommandExecutor, Listener {
   private static final int PAGE_SIZE = 10;
   private static final int LEGACY_PAGE_SIZE = 45;
   private static final long SCORE_CACHE_NANOS = 60000000000L;
   private static final List<Material> BLOCK_MATERIALS = Arrays.stream(Material.values())
      .filter(var0 -> !var0.isLegacy() && !var0.isAir() && var0.isBlock())
      .toList();
   private static final List<Material> BLOCK_ITEM_MATERIALS = BLOCK_MATERIALS.stream().filter(Material::isItem).toList();
   private static final Set<String> BLOCK_MATERIAL_KEYS = BLOCK_MATERIALS.stream()
      .map(var0 -> var0.getKey().toString())
      .collect(Collectors.toUnmodifiableSet());
   private static final Set<String> BLOCK_ITEM_MATERIAL_KEYS = BLOCK_ITEM_MATERIALS.stream()
      .map(var0 -> var0.getKey().toString())
      .collect(Collectors.toUnmodifiableSet());
   private static final List<Leaderboards.Metric> LEGACY_CATEGORIES = List.of(
      Leaderboards.Metric.MONEY,
      Leaderboards.Metric.SHARDS,
      Leaderboards.Metric.KILLS,
      Leaderboards.Metric.DEATHS,
      Leaderboards.Metric.PLAYTIME,
      Leaderboards.Metric.BLOCKS_PLACED,
      Leaderboards.Metric.BLOCKS_BROKEN,
      Leaderboards.Metric.MOBS_KILLED,
      Leaderboards.Metric.MONEY_MADE
   );
   private static final List<String> LEGACY_CATEGORY_LORE = List.of(
      "&#888888Click to view Money leaderboard",
      "&#888888Click to view Shards leaderboard",
      "&#888888Click to view Kills leaderboard",
      "&#888888Click to view Deaths leaderboard",
      "&#888888Click to view Playtime leaderboard",
      "&#888888Click to view Blocks Placed leaderboard",
      "&#888888Click to view Blocks Broken leaderboard",
      "&#888888Click to view Mobs Killed leaderboard",
      "&#888888Click to view Money Made On /sell leaderboard"
   );
   private final IceCurrencies plugin;
   private final Map<Leaderboards.Metric, Leaderboards.ScoreCache> leaderboardScoreCache = new EnumMap<>(Leaderboards.Metric.class);
   private final Map<Leaderboards.Metric, Set<UUID>> pendingLeaderboardViewers = new EnumMap<>(Leaderboards.Metric.class);
   private final Set<CommandSender> pendingBalanceTopSenders = new LinkedHashSet<>();
   private boolean placeholderRefreshRunning;
   private volatile Map<String, String> topPlaceholders = Map.of();
   private volatile Map<UUID, Map<String, String>> playerPlaceholders = Map.of();
   private volatile Map<UUID, LeaderboardStatsJson.PlayerStats> playerStatSnapshots = Map.of();
   private volatile Set<UUID> unreadablePlayerStatSnapshots = Set.of();
   private volatile boolean playerStatsReady;

   Leaderboards(IceCurrencies var1) {
      this.plugin = var1;
   }

   private String text(String var1, String var2) {
      return this.plugin.getConfig().getString("leaderboard.dialog." + var1, var2);
   }

   private String metricLabel(Leaderboards.Metric var1) {
      return this.plugin.getConfig().getString("leaderboard.dialog.metrics." + var1.name().toLowerCase(Locale.ROOT), var1.label);
   }

   private Component component(String var1, NamedTextColor var2) {
      return LegacyComponentSerializer.legacySection().deserialize(CurrencyMessages.colors(var1)).colorIfAbsent(var2);
   }

   private Component component(String var1) {
      return LegacyComponentSerializer.legacySection().deserialize(CurrencyMessages.colors(var1));
   }

   void start() {
      this.migrateLegacyCategoryItems();
      this.plugin.getServer().getPluginManager().registerEvents(this, this.plugin.suite());
      this.refreshPlaceholders();
      long refreshTicks = this.plugin.getConfig().getLong("leaderboard.refresh-ticks", 1200L);
      refreshTicks = Math.max(1200L, Math.min(refreshTicks, 6000L));
      this.plugin.getServer().getScheduler().runTaskTimer(
         this.plugin.suite(), this::refreshPlaceholders, refreshTicks, refreshTicks
      );
   }

   private void migrateLegacyCategoryItems() {
      FileConfiguration var1 = this.plugin.getConfig();
      String var2 = "legacy-gui.screens.categories.items.";
      boolean var3 = var1.getInt(var2 + "7.slot", -1) == 20
         && "IRON_NUGGET".equalsIgnoreCase(var1.getString(var2 + "7.material", "").strip())
         && "&fTop Money Made (/sell)".equalsIgnoreCase(var1.getString(var2 + "7.name", "").strip());
      if (var3) {
         this.setLegacyCategoryItem(var1, 7, 20, "ZOMBIE_HEAD", "&fMobs Kill Leaderboard");
         this.setLegacyCategoryItem(var1, 8, 21, "IRON_NUGGET", "&fMoney Made On /sell");
      }

      boolean var4 = this.replaceTestCategoryLore(var1);
      if (!var3 && !var4) {
         return;
      }

      YamlConfiguration var5 = this.plugin.loadModuleConfiguration("Leaderboard");
      if (var3) {
         this.setLegacyCategoryItem(var5, 7, 20, "ZOMBIE_HEAD", "&fMobs Kill Leaderboard");
         this.setLegacyCategoryItem(var5, 8, 21, "IRON_NUGGET", "&fMoney Made On /sell");
      }

      this.replaceTestCategoryLore(var5);
      this.plugin.saveModuleConfiguration("Leaderboard", var5);
      this.plugin.getLogger().info("Updated legacy leaderboard category item settings.");
   }

   private boolean replaceTestCategoryLore(FileConfiguration var1) {
      boolean var2 = false;
      String var3 = "legacy-gui.screens.categories.items.";
      for (int var4 = 0; var4 < LEGACY_CATEGORY_LORE.size(); var4++) {
         String var5 = var3 + var4 + ".lore";
         List<String> var6 = var1.getStringList(var5);
         if (var6.size() == 1 && var6.get(0).strip().equalsIgnoreCase("test")) {
            var1.set(var5, List.of(LEGACY_CATEGORY_LORE.get(var4)));
            var2 = true;
         }
      }

      return var2;
   }

   private void setLegacyCategoryItem(FileConfiguration var1, int var2, int var3, String var4, String var5) {
      String var6 = "legacy-gui.screens.categories.items." + var2 + ".";
      var1.set(var6 + "slot", var3);
      var1.set(var6 + "material", var4);
      var1.set(var6 + "name", var5);
   }

   String topPlaceholder(String var1) {
      return this.topPlaceholders.getOrDefault(var1, "");
   }

   String playerPlaceholder(String var1, UUID var2) {
      return this.playerPlaceholders.getOrDefault(var2, Map.of()).getOrDefault(var1, "");
   }

   String playerStatPlaceholder(String var1, UUID var2) {
      if (!this.playerStatsReady) {
         return "";
      } else {
         LeaderboardStatsJson.PlayerStats var3 = this.playerStatSnapshots.get(var2);
         if (var3 == null) {
            return this.unreadablePlayerStatSnapshots.contains(var2) ? "" : "0";
         } else {
            return LeaderboardStatsJson.placeholderValue(var3, var1);
         }
      }
   }

   void sendBalanceTop(CommandSender var1) {
      Leaderboards.ScoreCache var2 = this.leaderboardScoreCache.get(Leaderboards.Metric.MONEY);
      if (var2 != null && var2.expiresAtNanos() > System.nanoTime()) {
         this.sendBalanceTop(var1, var2.scores());
      } else {
         this.pendingBalanceTopSenders.add(var1);
         var1.sendMessage(this.baltopMessage("loading", "&7Loading the balance leaderboard..."));
         if (!this.placeholderRefreshRunning) {
            this.refreshPlaceholders();
         }
      }
   }

   private void sendBalanceTop(CommandSender var1, List<Leaderboards.Score> var2) {
      var1.sendMessage(this.baltopMessage("header", "&8&m----- &6Top 10 Balances &8&m-----"));
      if (var2.isEmpty()) {
         var1.sendMessage(this.baltopMessage("empty", "&7No balance data is available yet."));
      } else {
         String var3 = this.plugin.getConfig().getString("messages.baltop.entry", "&e#{rank} &f{player} &8» &a${balance}");

         for (int var4 = 0; var4 < Math.min(10, var2.size()); var4++) {
            Leaderboards.Score var5 = (Leaderboards.Score)var2.get(var4);
            String var6 = var3.replace("{rank}", Integer.toString(var4 + 1))
               .replace("{player}", var5.name())
               .replace("{balance}", CompactAmount.format(var5.value()));
            var1.sendMessage(CurrencyMessages.colors(var6));
         }
      }
   }

   private String baltopMessage(String var1, String var2) {
      return CurrencyMessages.colors(this.plugin.getConfig().getString("messages.baltop." + var1, var2));
   }

   void refreshPlaceholders() {
      if (!this.placeholderRefreshRunning) {
         this.placeholderRefreshRunning = true;
         Map var1 = this.plugin.leaderboardBalances(0);
         Map var2 = this.plugin.leaderboardBalances(1);
         Map var3 = this.plugin.leaderboardMoneyMade();
         HashMap var4 = new HashMap();

         for (Player var6 : this.plugin.getServer().getOnlinePlayers()) {
            LeaderboardStatsJson.PlayerStats var7 = new LeaderboardStatsJson.PlayerStats(
               var6.getStatistic(Statistic.PLAYER_KILLS),
               var6.getStatistic(Statistic.DEATHS),
               var6.getStatistic(Statistic.PLAY_ONE_MINUTE),
               var6.getStatistic(Statistic.MOB_KILLS),
               this.sumStatistic(var6, Statistic.USE_ITEM, true),
               this.sumStatistic(var6, Statistic.MINE_BLOCK, false)
            );
            var4.put(var6.getUniqueId(), new Leaderboards.OnlinePlaceholderSnapshot(var6.getName(), var7));
         }

         List var8 = this.plugin.getServer().getWorlds().stream().map(var0 -> var0.getWorldFolder().toPath()).distinct().toList();
         Path var9 = this.plugin.getServer().getWorldContainer().toPath();
         Path var10 = var9.resolve("usercache.json");
         this.plugin.getServer().getScheduler().runTaskAsynchronously(this.plugin.suite(), () -> {
            try {
               Leaderboards.PlaceholderRefreshResult var8x = this.computeLeaderboardScores(var8, var9, var10, var4, var1, var2, var3);
               if (this.plugin.suite().isEnabled()) {
                  this.plugin.getServer().getScheduler().runTask(this.plugin.suite(), () -> this.completePlaceholderRefresh(var8x));
               }
            } catch (IOException | JsonParseException var9x) {
               if (this.plugin.suite().isEnabled()) {
                  this.plugin.getServer().getScheduler().runTask(this.plugin.suite(), () -> {
                     this.placeholderRefreshRunning = false;
                     this.plugin.getLogger().log(Level.SEVERE, "Could not refresh leaderboard scores; previous values are being preserved.", var9x);
                     this.failPendingLeaderboardViewers();
                  });
               }
            }
         });
      }
   }

   private Leaderboards.PlaceholderRefreshResult computeLeaderboardScores(
      List<Path> var1,
      Path var2,
      Path var3,
      Map<UUID, Leaderboards.OnlinePlaceholderSnapshot> var4,
      Map<UUID, BigDecimal> var5,
      Map<UUID, BigDecimal> var6,
      Map<UUID, BigDecimal> var7
   ) throws IOException {
      List<Path> var8 = LeaderboardStatsFiles.discoverWorldFolders(var1, var2);
      Map<UUID, String> var9 = readCachedPlayerNames(var3);
      var4.forEach((var1x, var2x) -> var9.put(var1x, var2x.name()));
      Map<UUID, Path> var10 = LeaderboardStatsFiles.findStatsFiles(var8);
      LinkedHashSet<UUID> var11 = new LinkedHashSet<>(var10.keySet());
      var11.addAll(var5.keySet());
      var11.addAll(var6.keySet());
      var11.addAll(var7.keySet());
      var11.addAll(var4.keySet());
      ArrayList<Leaderboards.PlaceholderPlayer> var12 = new ArrayList<>();
      ArrayList<String> var13 = new ArrayList<>();

      for (UUID var15 : var11) {
         String var16 = (String)var9.get(var15);
         if (var16 != null && !var16.isBlank()) {
            Leaderboards.OnlinePlaceholderSnapshot var17 = (Leaderboards.OnlinePlaceholderSnapshot)var4.get(var15);
            long var18 = lastPlayedTime(var8, var15);
            var12.add(new Leaderboards.PlaceholderPlayer(var15, var16, var17 != null, var18, var17 == null ? null : var17.stats()));
         }
      }

      List<Leaderboards.PlaceholderPlayer> var31 = LeaderboardPlayerSelection.uniqueByName(
         var12,
         Leaderboards.PlaceholderPlayer::id,
         Leaderboards.PlaceholderPlayer::name,
         Leaderboards.PlaceholderPlayer::online,
         Leaderboards.PlaceholderPlayer::lastPlayed
      );
      EnumMap<Leaderboards.Metric, List<Leaderboards.Score>> var32 = new EnumMap<>(Leaderboards.Metric.class);
      HashMap<UUID, LeaderboardStatsJson.PlayerStats> var33 = new HashMap<>();
      HashSet<UUID> var34 = new HashSet<>();

      label90:
      for (Leaderboards.Metric var21 : Leaderboards.Metric.values()) {
         Map<UUID, BigDecimal> var22 = switch (var21) {
            case MONEY -> var5;
            case SHARDS -> var6;
            case MONEY_MADE -> var7;
            default -> Map.of();
         };
         ArrayList<Leaderboards.Score> var23 = new ArrayList<>();
         Iterator<Leaderboards.PlaceholderPlayer> var24 = var31.iterator();

         while (true) {
            Leaderboards.PlaceholderPlayer var25;
            BigDecimal var26;
            while (true) {
               if (!var24.hasNext()) {
                  var23.sort(Comparator.comparing(Leaderboards.Score::value).reversed().thenComparing(Leaderboards.Score::name, String.CASE_INSENSITIVE_ORDER));
                  var32.put(var21, List.copyOf(var23));
                  continue label90;
               }

               var25 = (Leaderboards.PlaceholderPlayer)var24.next();
               if ((var21 == Leaderboards.Metric.MONEY || var21 == Leaderboards.Metric.SHARDS)
                  && (CompactAmount.isInfiniteBalance(var5.get(var25.id()))
                     || CompactAmount.isInfiniteBalance(var6.get(var25.id())))) {
                  continue;
               }

               if (var22.containsKey(var25.id())) {
                  var26 = (BigDecimal)var22.get(var25.id());
                  break;
               }

               if (var21 != Leaderboards.Metric.MONEY && var21 != Leaderboards.Metric.SHARDS && var21 != Leaderboards.Metric.MONEY_MADE) {
                  LeaderboardStatsJson.PlayerStats var27 = (LeaderboardStatsJson.PlayerStats)var33.get(var25.id());
                  if (var27 == null && !var34.contains(var25.id())) {
                     var27 = var25.liveStats();
                     if (var27 == null) {
                        Path var28 = (Path)var10.get(var25.id());
                        if (var28 == null) {
                           continue;
                        }

                        try {
                           var27 = LeaderboardStatsJson.playerStats(var28, BLOCK_ITEM_MATERIAL_KEYS, BLOCK_MATERIAL_KEYS);
                        } catch (IOException | JsonParseException | ArithmeticException var30) {
                           var34.add(var25.id());
                           if (var13.size() < 20) {
                              var13.add(var25.id() + ": " + Objects.toString(var30.getMessage(), var30.getClass().getSimpleName()));
                           }
                           continue;
                        }
                     }

                     var33.put(var25.id(), var27);
                  }

                  if (var34.contains(var25.id())) {
                     continue;
                  }

                  var27 = (LeaderboardStatsJson.PlayerStats)var33.get(var25.id());
                  var26 = statistic(var27, var21);
                  break;
               }

               var26 = BigDecimal.ZERO;
               break;
            }

            if (var26.signum() > 0) {
               var23.add(new Leaderboards.Score(var25.id(), var25.name(), var26));
            }
         }
      }

      return new Leaderboards.PlaceholderRefreshResult(Map.copyOf(var32), Map.copyOf(var33), Set.copyOf(var34), List.copyOf(var13));
   }

   static Map<UUID, String> readCachedPlayerNames(Path var0) throws IOException {
      if (!Files.isRegularFile(var0)) {
         return new HashMap<>();
      }

      try (BufferedReader var1 = Files.newBufferedReader(var0, StandardCharsets.UTF_8)) {
         JsonElement var2 = JsonParser.parseReader(var1);
         if (!var2.isJsonArray()) {
            throw new JsonParseException("Player cache root must be an array.");
         }

         HashMap var3 = new HashMap();

         for (JsonElement var5 : var2.getAsJsonArray()) {
            if (var5.isJsonObject()) {
               JsonElement var6 = var5.getAsJsonObject().get("uuid");
               JsonElement var7 = var5.getAsJsonObject().get("name");
               if (var6 != null && var7 != null && var6.isJsonPrimitive() && var7.isJsonPrimitive()) {
                  try {
                     var3.putIfAbsent(UUID.fromString(var6.getAsString()), var7.getAsString());
                  } catch (IllegalArgumentException var10) {
                  }
               }
            }
         }

         return var3;
      }
   }

   private static long lastPlayedTime(List<Path> var0, UUID var1) {
      long var2 = 0L;

      for (Path var5 : var0) {
         for (Path var7 : List.of(var5.resolve("players").resolve("data").resolve(var1 + ".dat"), var5.resolve("playerdata").resolve(var1 + ".dat"))) {
            try {
               if (Files.isRegularFile(var7)) {
                  var2 = Math.max(var2, Files.getLastModifiedTime(var7).toMillis());
               }
            } catch (IOException var9) {
            }
         }
      }

      return var2;
   }

   private static BigDecimal statistic(LeaderboardStatsJson.PlayerStats var0, Leaderboards.Metric var1) {
      return BigDecimal.valueOf(switch (var1) {
         case KILLS -> var0.kills();
         case DEATHS -> var0.deaths();
         case PLAYTIME -> var0.playtime();
         case BLOCKS_PLACED -> var0.blocksPlaced();
         case BLOCKS_BROKEN -> var0.blocksBroken();
         case MOBS_KILLED -> var0.mobsKilled();
         default -> 0L;
      });
   }

   private void completePlaceholderRefresh(Leaderboards.PlaceholderRefreshResult var1) {
      this.placeholderRefreshRunning = false;

      for (Leaderboards.Metric var5 : Leaderboards.Metric.values()) {
         this.leaderboardScoreCache.put(var5, new Leaderboards.ScoreCache(var1.scores().getOrDefault(var5, List.of()), System.nanoTime() + 60000000000L));
      }

      HashMap<String, String> var14 = new HashMap<>();
      HashMap<UUID, Map<String, String>> var15 = new HashMap<>();

      for (Leaderboards.Metric var18 : List.of(
         Leaderboards.Metric.MONEY,
         Leaderboards.Metric.SHARDS,
         Leaderboards.Metric.KILLS,
         Leaderboards.Metric.DEATHS,
         Leaderboards.Metric.PLAYTIME,
         Leaderboards.Metric.BLOCKS_PLACED,
         Leaderboards.Metric.BLOCKS_BROKEN,
         Leaderboards.Metric.MOBS_KILLED,
         Leaderboards.Metric.MONEY_MADE
      )) {
         String var6 = this.placeholderKey(var18);
         String var7 = CurrencyMessages.colors(this.plugin.getConfig().getString("leaderboard.placeholders.empty", "--------"));
         fillMissingTopRows(var14, var6, var7);
         List<Leaderboards.Score> var8 = var1.scores().getOrDefault(var18, List.of());

         for (int var9 = 0; var9 < var8.size(); var9++) {
            Leaderboards.Score var10 = var8.get(var9);
            String var11 = this.formatStanding(var9 + 1, var10.name(), var10.value(), var18);
            if (var9 < 10) {
               var14.put("top_" + var6 + "_" + (var9 + 1), var11);
            }

            var15.computeIfAbsent(var10.id(), var0 -> new HashMap<>()).put("player_" + var6, var11);
         }
      }

      HashMap<UUID, Map<String, String>> var17 = new HashMap<>();
      var15.forEach((var1x, var2) -> var17.put(var1x, Map.copyOf(var2)));
      this.topPlaceholders = Map.copyOf(var14);
      this.playerPlaceholders = Map.copyOf(var17);
      this.playerStatSnapshots = var1.playerStats();
      this.unreadablePlayerStatSnapshots = var1.unreadableStats();
      this.playerStatsReady = true;
      if (!var1.errors().isEmpty()) {
         this.plugin
            .getLogger()
            .warning("Skipped unreadable player statistics while refreshing leaderboard placeholders. First errors: " + String.join("; ", var1.errors()));
      }

      for (Leaderboards.Metric var25 : Leaderboards.Metric.values()) {
         Set<UUID> var26 = this.pendingLeaderboardViewers.remove(var25);
         if (var26 != null) {
            List<Leaderboards.Score> var27 = var1.scores().getOrDefault(var25, List.of());

            for (UUID var12 : var26) {
               Player var13 = this.plugin.getServer().getPlayer(var12);
               if (var13 != null) {
                  this.openTopTenWithScores(var13, var25, var27);
               }
            }
         }
      }

      for (CommandSender var22 : List.copyOf(this.pendingBalanceTopSenders)) {
         if (!(var22 instanceof Player var24 && !var24.isOnline())) {
            this.sendBalanceTop(var22, var1.scores().getOrDefault(Leaderboards.Metric.MONEY, List.of()));
         }
      }

      this.pendingBalanceTopSenders.clear();
   }

   private void failPendingLeaderboardViewers() {
      for (Set<UUID> var2 : this.pendingLeaderboardViewers.values()) {
         for (UUID var4 : var2) {
            Player var5 = this.plugin.getServer().getPlayer(var4);
            if (var5 != null) {
               var5.sendMessage(this.component(this.text("load-failed", "&cCould not load this leaderboard."), NamedTextColor.RED));
            }
         }
      }

      this.pendingLeaderboardViewers.clear();

      for (CommandSender var7 : this.pendingBalanceTopSenders) {
         if (!(var7 instanceof Player var8 && !var8.isOnline())) {
            var7.sendMessage(this.baltopMessage("load-failed", "&cCould not load the balance leaderboard."));
         }
      }

      this.pendingBalanceTopSenders.clear();
   }

   static void fillMissingTopRows(Map<String, String> var0, String var1, String var2) {
      for (int var3 = 1; var3 <= 10; var3++) {
         var0.put("top_" + var1 + "_" + var3, var2);
      }
   }

   private String placeholderKey(Leaderboards.Metric var1) {
      return switch (var1) {
         case MONEY -> "money";
         case SHARDS -> "shard";
         case KILLS -> "kill";
         case DEATHS -> "death";
         case PLAYTIME -> "playtime";
         case BLOCKS_PLACED -> "blockplace";
         case BLOCKS_BROKEN -> "blockbroken";
         case MOBS_KILLED -> "mobkill";
         case MONEY_MADE -> "moneymade";
         default -> throw new IllegalArgumentException("Metric has no leaderboard placeholder: " + var1);
      };
   }

   private String formatStanding(int var1, String var2, BigDecimal var3, Leaderboards.Metric var4) {
      String var5 = switch (var4) {
         case MONEY, MONEY_MADE -> CompactAmount.format(var3);
         case SHARDS -> CompactAmount.format(var3);
         default -> CompactAmount.formatWhole(var3);
         case PLAYTIME -> this.formatPlaytime(var3.longValue());
      };
      String var6 = this.placeholderKey(var4);

      String var7 = switch (var4) {
         case MONEY, MONEY_MADE -> "&#00fbff#{rank} {player} &#545454| &#00fbff$ {value}";
         case SHARDS -> "&#00fbff#{rank} {player} &#545454| &#00fbff✦{value}";
         case KILLS -> "&#00fbff#{rank} {player} &#545454| &#00fbff\ud83d\udde1{value}";
         case DEATHS -> "&#00fbff#{rank} {player} &#545454| &#00fbff☠{value}";
         case PLAYTIME -> "&#00fbff#{rank} {player} &#545454| &#00fbff⌚{value}";
         case BLOCKS_PLACED -> "&#00fbff#{rank} {player} &#545454| &#00fbffBlocks Placed: {value}";
         case BLOCKS_BROKEN -> "&#00fbff#{rank} {player} &#545454| &#00fbffBlocks Broken: {value}";
         case MOBS_KILLED -> "&#00fbff#{rank} {player} &#545454| &#00fbffMob Kills: {value}";
         default -> "#" + var1 + " " + var2 + " " + var5;
      };
      String var8 = this.plugin.getConfig().getString("leaderboard.placeholders." + var6 + ".format", var7);
      return formatLine(var8, var1, var2, var5);
   }

   static String formatLine(String var0, int var1, String var2, String var3) {
      return CurrencyMessages.colors(var0.replace("{rank}", Integer.toString(var1)).replace("{player}", var2).replace("{value}", var3));
   }

   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var2.getName().equalsIgnoreCase("baltop")) {
         if (var4.length != 0) {
            var1.sendMessage(this.baltopMessage("usage", "&cUsage: /baltop"));
         } else {
            this.sendBalanceTop(var1);
         }

         return true;
      } else if (var4.length != 0) {
         var1.sendMessage(CurrencyMessages.colors(this.text("usage", "&cUsage: /leaderboards")));
         return true;
      } else if (var1 instanceof Player var5) {
         this.openCategories(var5);
         return true;
      } else {
         var1.sendMessage(CurrencyMessages.colors(this.text("player-only", "&cOnly players can open the leaderboard.")));
         return true;
      }
   }

   private ActionButton button(Player var1, String var2, NamedTextColor var3, Runnable var4) {
      return OrderDialogs.button(var1, var2, var3, var1x -> var4.run());
   }

   private void show(Player var1, String var2, List<DialogBody> var3, List<ActionButton> var4) {
      DialogBase var5 = DialogBase.builder(this.component(var2, NamedTextColor.WHITE))
         .pause(false)
         .body(var3)
         .canCloseWithEscape(true)
         .afterAction(DialogAfterAction.NONE)
         .build();
      var1.showDialog(Dialog.create(var2x -> ((Builder)var2x.empty()).base(var5).type(DialogType.multiAction(var4).columns(2).build())));
   }

   private void openCategories(Player var1) {
      if (!DialogClientSupport.supportsNativeDialogs(var1)) {
         ArrayList var7 = new ArrayList();

         for (Leaderboards.Metric var10 : LEGACY_CATEGORIES) {
            var7.add(
               DialogInventoryFallback.Button.action(
                  var10.icon, this.component(this.metricLabel(var10), NamedTextColor.WHITE), List.of(), (var2x, var3) -> this.openTopTen(var2x, var10)
               )
            );
         }

         DialogInventoryFallback.forPlayer(var1)
            .open(
               var1,
               this.component(this.text("title", "Leaderboard"), NamedTextColor.WHITE),
               List.of(this.component(this.text("choose-category", "Choose a leaderboard category."), NamedTextColor.GRAY)),
               var7,
               this.plugin.getConfig(),
               "categories"
            );
      } else {
         ArrayList var2 = new ArrayList();

         for (Leaderboards.Metric var6 : Leaderboards.Metric.values()) {
            var2.add(this.button(var1, this.metricLabel(var6), NamedTextColor.WHITE, () -> this.openTopTen(var1, var6)));
         }

         var2.add(this.button(var1, this.text("back", "Back"), NamedTextColor.GRAY, () -> SuitePauseMenu.showMainMenu(this.plugin.suite(), var1)));
         List var8 = List.of(DialogBody.plainMessage(this.component(this.text("choose-category", "Choose a leaderboard category."), NamedTextColor.GRAY)));
         this.show(var1, this.text("title", "Leaderboard"), var8, var2);
      }
   }

   private void openTopTen(Player var1, Leaderboards.Metric var2) {
      this.requestLeaderboardScores(var1, var2);
   }

   private void openTopTenWithScores(Player var1, Leaderboards.Metric var2, List<Leaderboards.Score> var3) {
      if (!DialogClientSupport.supportsNativeDialogs(var1)) {
         this.openLegacyLeaderboard(var1, var2, var3, 0);
      } else {
         List var4 = this.scoreBody(var3, var2, 0, Math.min(10, var3.size()));
         ArrayList var5 = new ArrayList();
         if (!var3.isEmpty()) {
            var5.add(this.button(var1, this.text("view-full", "View Full Leaderboard"), NamedTextColor.WHITE, () -> this.openTopHundred(var1, var2, var3, 0)));
         }

         var5.add(this.button(var1, this.text("back", "Back"), NamedTextColor.GRAY, () -> this.openCategories(var1)));
         this.show(var1, this.text("top-ten-title", "Top 10 - {metric}").replace("{metric}", this.metricLabel(var2)), var4, var5);
      }
   }

   private void requestLeaderboardScores(Player var1, Leaderboards.Metric var2) {
      Leaderboards.ScoreCache var3 = this.leaderboardScoreCache.get(var2);
      if (var3 != null && var3.expiresAtNanos() > System.nanoTime()) {
         this.openTopTenWithScores(var1, var2, var3.scores());
      } else {
         this.pendingLeaderboardViewers.computeIfAbsent(var2, var0 -> new LinkedHashSet<>()).add(var1.getUniqueId());
         var1.sendMessage(this.component(this.text("loading", "&7Loading leaderboard..."), NamedTextColor.GRAY));
         if (!this.placeholderRefreshRunning) {
            this.refreshPlaceholders();
         }
      }
   }

   private void openTopHundred(Player var1, Leaderboards.Metric var2, List<Leaderboards.Score> var3, int var4) {
      if (!DialogClientSupport.supportsNativeDialogs(var1)) {
         this.openLegacyLeaderboard(var1, var2, var3, var4);
      } else {
         int var5 = Math.min(100, var3.size());
         int var6 = Math.max(1, (var5 + 10 - 1) / 10);
         int var7 = Math.max(0, Math.min(var4, var6 - 1));
         int var8 = var7 * 10;
         int var9 = Math.min(var5, var8 + 10);
         List var10 = this.scoreBody(var3, var2, var8, var9);
         ArrayList var11 = new ArrayList();
         if (var7 > 0) {
            var11.add(this.button(var1, this.text("previous-page", "Previous Page"), NamedTextColor.WHITE, () -> {
               IceMenuSounds.page(var1);
               this.openTopHundred(var1, var2, var3, var7 - 1);
            }));
         }

         if (var7 + 1 < var6) {
            var11.add(this.button(var1, this.text("next-page", "Next Page"), NamedTextColor.WHITE, () -> {
               IceMenuSounds.page(var1);
               this.openTopHundred(var1, var2, var3, var7 + 1);
            }));
         }

         var11.add(this.button(var1, this.text("close", "Close"), NamedTextColor.GRAY, var1::closeDialog));
         this.show(
            var1,
            this.text("top-hundred-title", "Top 100 - {metric} ({page}/{pages})")
               .replace("{metric}", this.metricLabel(var2))
               .replace("{page}", String.valueOf(var7 + 1))
               .replace("{pages}", String.valueOf(var6)),
            var10,
            var11
         );
      }
   }

   private void openLegacyLeaderboard(Player var1, Leaderboards.Metric var2, List<Leaderboards.Score> var3, int var4) {
      String var5 = "legacy-gui.screens.top-hundred";
      int var6 = this.plugin.getConfig().getInt(var5 + ".size-gui", this.plugin.getConfig().getInt("legacy-gui.defaults.size-gui", 54));
      if (var6 >= 9 && var6 <= 54 && var6 % 9 == 0) {
         int var7 = this.plugin.getConfig().getInt(var5 + ".previous.slot", this.plugin.getConfig().getInt("legacy-gui.defaults.previous.slot", 45));
         int var8 = this.plugin.getConfig().getInt(var5 + ".player.slot", 49);
         int var9 = this.plugin.getConfig().getInt(var5 + ".next.slot", this.plugin.getConfig().getInt("legacy-gui.defaults.next.slot", 53));
         if (var7 >= 0 && var7 < var6 && var8 >= 0 && var8 < var6 && var9 >= 0 && var9 < var6 && var7 != var8 && var7 != var9 && var8 != var9) {
            List<Integer> var10 = this.plugin.getConfig().getIntegerList(var5 + ".content-slots");
            if (var10.isEmpty()) {
               var10 = this.plugin.getConfig().getIntegerList("legacy-gui.defaults.content-slots");
            }

            if (var10.isEmpty()) {
               var10 = new ArrayList();

               for (int var11 = 0; var11 < var6 - 9; var11++) {
                  var10.add(var11);
               }
            }

            if (var10.isEmpty()) {
               throw new IllegalStateException("Legacy leaderboard content slots must not be empty.");
            }

            HashSet<Integer> var19 = new HashSet<>();

            for (int var13 : var10) {
               if (var13 < 0 || var13 >= var6 || var13 == var7 || var13 == var8 || var13 == var9 || !var19.add(var13)) {
                  throw new IllegalStateException("Invalid or duplicate legacy leaderboard content slot: " + var13);
               }
            }

            List<Integer> var20 = List.copyOf(var10);
            List<Leaderboards.Score> var21 = List.copyOf(var3);
            int var14 = Math.min(100, var21.size());
            int var15 = Math.max(1, (var14 + var20.size() - 1) / var20.size());
            int var16 = Math.max(0, Math.min(var4, var15 - 1));
            Leaderboards.LegacyBoardMenu var17 = new Leaderboards.LegacyBoardMenu(var2, var21, var16, var15, var7, var8, var9, var20);
            String var18 = this.legacyBoardTitle(var2, var16, var15);
            var17.inventory = Bukkit.createInventory(var17, var6, this.component(var18));
            this.renderLegacyLeaderboard(var1, var17, var16);
         } else {
            throw new IllegalStateException("Invalid legacy leaderboard page-button slots.");
         }
      } else {
         throw new IllegalStateException("Invalid legacy leaderboard inventory size: " + var6);
      }
   }

   private String legacyBoardTitle(Leaderboards.Metric var1, int var2, int var3) {
      return this.boardText(var1, "title", this.metricLabel(var1) + " - {page}/{pages}")
         .replace("{metric}", this.metricLabel(var1))
         .replace("{page}", String.valueOf(var2 + 1))
         .replace("{pages}", String.valueOf(var3));
   }

   private void renderLegacyLeaderboard(Player var1, Leaderboards.LegacyBoardMenu var2, int var3) {
      int var4 = Math.min(100, var2.scores.size());
      int var5 = Math.max(1, (var4 + var2.contentSlots.size() - 1) / var2.contentSlots.size());
      int var6 = Math.max(0, Math.min(var3, var5 - 1));
      var2.page = var6;
      var2.inventory.clear();
      int var7 = var6 * var2.contentSlots.size();
      int var8 = Math.min(var4, var7 + var2.contentSlots.size());

      for (int var9 = var7; var9 < var8; var9++) {
         var2.inventory.setItem(var2.contentSlots.get(var9 - var7), this.leaderboardHead(var2.metric, var2.scores.get(var9), var9 + 1));
      }

      var2.inventory.setItem(var2.previousSlot, this.legacyPageButton("previous", var6 + 1, var5));
      var2.inventory.setItem(var2.nextSlot, this.legacyPageButton("next", var6 + 1, var5));

      for (int var11 = 0; var11 < var2.scores.size(); var11++) {
         Leaderboards.Score var10 = var2.scores.get(var11);
         if (var10.id().equals(var1.getUniqueId())) {
            var2.inventory.setItem(var2.playerSlot, this.leaderboardHead(var2.metric, var10, var11 + 1));
            break;
         }
      }

      String var12 = this.legacyBoardTitle(var2.metric, var6, var5);
      if (var1.getOpenInventory().getTopInventory() == var2.inventory) {
         var1.getOpenInventory().setTitle(LegacyComponentSerializer.legacySection().serialize(this.component(var12)));
      } else {
         var1.openInventory(var2.inventory);
      }
   }

   private ItemStack leaderboardHead(Leaderboards.Metric var1, Leaderboards.Score var2, int var3) {
      ItemStack var4 = new ItemStack(Material.PLAYER_HEAD);
      SkullMeta var5 = (SkullMeta)var4.getItemMeta();
      var5.setOwningPlayer(this.plugin.getServer().getOfflinePlayer(var2.id()));
      var5.displayName(this.component(this.applyBoardTokens(this.boardText(var1, "item-name", "{player}"), var3, var2, var1), NamedTextColor.WHITE));
      ArrayList var6 = new ArrayList();

      for (String var8 : this.boardLore(var1)) {
         String var9 = this.applyBoardTokens(var8, var3, var2, var1);

         for (String var11 : SuiteText.lines(var9)) {
            var6.add(this.component(var11, NamedTextColor.WHITE));
         }
      }

      if (!var6.isEmpty()) {
         var5.lore(var6);
      }

      var4.setItemMeta(var5);
      return var4;
   }

   private String boardText(Leaderboards.Metric var1, String var2, String var3) {
      String var4 = this.plugin.getConfig().getString("leaderboard.legacy.metrics." + var1.name().toLowerCase(Locale.ROOT) + "." + var2);
      return var4 == null ? var3 : var4;
   }

   private List<String> boardLore(Leaderboards.Metric var1) {
      String var2 = "leaderboard.legacy.metrics." + var1.name().toLowerCase(Locale.ROOT) + ".lore";
      Object var3 = this.plugin.getConfig().get(var2);
      if (var3 instanceof String var9) {
         return List.of(var9);
      } else if (var3 instanceof List var4) {
         ArrayList var5 = new ArrayList();

         for (Object var7 : var4) {
            if (var7 instanceof String var8) {
               var5.add(var8);
            }
         }

         return List.copyOf(var5);
      } else {
         return List.of(this.metricLabel(var1) + ": {value} (#{rank})");
      }
   }

   private String boardValue(Leaderboards.Score var1, Leaderboards.Metric var2) {
      return switch (var2) {
         case MONEY, SHARDS, MONEY_MADE -> CompactAmount.format(var1.value());
         default -> CompactAmount.formatWhole(var1.value());
         case PLAYTIME -> this.formatPlaytime(var1.value().longValue());
      };
   }

   private String applyBoardTokens(String var1, int var2, Leaderboards.Score var3, Leaderboards.Metric var4) {
      return var1.replace("{player}", Objects.toString(var3.name(), this.text("unknown-player", "Unknown")))
         .replace("{rank}", String.valueOf(var2))
         .replace("{value}", this.boardValue(var3, var4))
         .replace("{metric}", this.metricLabel(var4));
   }

   private ItemStack legacyPageButton(String var1, int var2, int var3) {
      String var4 = "legacy-gui.screens.top-hundred." + var1;
      String var5 = "legacy-gui.defaults." + var1;
      String var6 = var1.equals("previous") ? "Previous Page" : "Next Page";
      Material var7 = Material.matchMaterial(
         this.plugin.getConfig().getString(var4 + ".material", this.plugin.getConfig().getString(var5 + ".material", "ARROW"))
      );
      if (var7 == null) {
         throw new IllegalStateException("Invalid legacy leaderboard button material: " + var1);
      }

      ItemStack var8 = new ItemStack(var7);
      ItemMeta var9 = var8.getItemMeta();
      String var10 = this.plugin.getConfig().getString(var4 + ".name", this.plugin.getConfig().getString(var5 + ".name", var6));
      var9.displayName(this.component(var10.replace("{page}", String.valueOf(var2)).replace("{pages}", String.valueOf(var3)), NamedTextColor.WHITE));
      List<String> var11 = this.plugin.getConfig().getStringList(var4 + ".lore");
      if (var11.isEmpty()) {
         var11 = this.plugin.getConfig().getStringList(var5 + ".lore");
      }

      ArrayList<Component> var12 = new ArrayList<>();

      for (String var14 : var11) {
         String var15 = var14.replace("{page}", String.valueOf(var2)).replace("{pages}", String.valueOf(var3));

         for (String var17 : SuiteText.lines(var15)) {
            var12.add(this.component(var17, NamedTextColor.WHITE));
         }
      }

      if (!var12.isEmpty()) {
         var9.lore(var12);
      }

      var8.setItemMeta(var9);
      return var8;
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   private void onLegacyBoardClick(InventoryClickEvent var1) {
      Inventory var2 = var1.getView().getTopInventory();
      if (var2.getHolder() instanceof Leaderboards.LegacyBoardMenu var3) {
         var1.setCancelled(true);
         if (var1.getWhoClicked() instanceof Player var6 && var1.getRawSlot() >= 0 && var1.getRawSlot() < var2.getSize()) {
            if (var1.getRawSlot() == var3.previousSlot && var3.page > 0) {
               IceMenuSounds.page(var6);
               this.renderLegacyLeaderboard(var6, var3, var3.page - 1);
            } else if (var1.getRawSlot() == var3.nextSlot && var3.page + 1 < var3.pages) {
               IceMenuSounds.page(var6);
               this.renderLegacyLeaderboard(var6, var3, var3.page + 1);
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   private void onLegacyBoardDrag(InventoryDragEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof Leaderboards.LegacyBoardMenu) {
         var1.setCancelled(true);
      }
   }

   private List<DialogBody> scoreBody(List<Leaderboards.Score> var1, Leaderboards.Metric var2, int var3, int var4) {
      if (var1.isEmpty()) {
         return List.of(DialogBody.plainMessage(this.component(this.text("empty", "No recorded stats yet."), NamedTextColor.GRAY)));
      }

      ArrayList var5 = new ArrayList();

      for (int var6 = var3; var6 < var4; var6++) {
         Leaderboards.Score var7 = (Leaderboards.Score)var1.get(var6);
         ItemStack var8 = new ItemStack(Material.PLAYER_HEAD);
         SkullMeta var9 = (SkullMeta)var8.getItemMeta();
         var9.setOwningPlayer(this.plugin.getServer().getOfflinePlayer(var7.id()));
         var8.setItemMeta(var9);
         Component var10 = this.scoreLine(var6 + 1, var7, var2);
         var5.add(DialogBody.item(var8).showTooltip(false).showDecorations(false).width(16).height(16).description(DialogBody.plainMessage(var10)).build());
      }

      return var5;
   }

   private Component scoreLine(int var1, Leaderboards.Score var2, Leaderboards.Metric var3) {
      String var4 = this.text("score-line", "&e#{rank} &f{player}&f{separator}{value}")
         .replace("{rank}", String.valueOf(var1))
         .replace("{player}", Objects.toString(var2.name(), this.text("unknown-player", "Unknown")))
         .replace("{separator}", this.text("score-separator", " - "))
         .replace("{value}", this.format(var2.value(), var3));
      return this.component(var4, NamedTextColor.WHITE);
   }

   private long sumStatistic(Player var1, Statistic var2, boolean var3) {
      long var4 = 0L;

      for (Material var7 : var3 ? BLOCK_ITEM_MATERIALS : BLOCK_MATERIALS) {
         var4 += var1.getStatistic(var2, var7);
      }

      return var4;
   }

   private String format(BigDecimal var1, Leaderboards.Metric var2) {
      String var3 = switch (var2) {
         case MONEY, MONEY_MADE -> "money";
         case SHARDS -> "shards";
         default -> "count";
         case PLAYTIME -> "playtime";
      };

      String var4 = switch (var2) {
         case MONEY, SHARDS, MONEY_MADE -> CompactAmount.format(var1);
         default -> CompactAmount.formatWhole(var1);
         case PLAYTIME -> this.formatPlaytime(var1.longValue());
      };
      return this.text("value-formats." + var3, "{value}").replace("{value}", var4);
   }

   private String formatPlaytime(long var1) {
      long var3 = Math.max(0L, var1) / 1200L;
      long var5 = var3 / 1440L;
      long var7 = var3 % 1440L / 60L;
      long var9 = var3 % 60L;
      return var5 > 0L
         ? this.text("playtime.days-hours", "{days}d {hours}h").replace("{days}", String.valueOf(var5)).replace("{hours}", String.valueOf(var7))
         : this.text("playtime.hours-minutes", "{hours}h {minutes}m").replace("{hours}", String.valueOf(var7)).replace("{minutes}", String.valueOf(var9));
   }

   private static final class LegacyBoardMenu implements InventoryHolder {
      final Leaderboards.Metric metric;
      final List<Leaderboards.Score> scores;
      int page;
      final int pages;
      final int previousSlot;
      final int playerSlot;
      final int nextSlot;
      final List<Integer> contentSlots;
      private Inventory inventory;

      LegacyBoardMenu(Leaderboards.Metric var1, List<Leaderboards.Score> var2, int var3, int var4, int var5, int var6, int var7, List<Integer> var8) {
         this.metric = var1;
         this.scores = var2;
         this.page = var3;
         this.pages = var4;
         this.previousSlot = var5;
         this.playerSlot = var6;
         this.nextSlot = var7;
         this.contentSlots = var8;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private enum Metric {
      MONEY("Money", Material.EMERALD),
      SHARDS("Shards", Material.AMETHYST_SHARD),
      KILLS("Kills", Material.DIAMOND_SWORD),
      DEATHS("Deaths", Material.SKELETON_SKULL),
      PLAYTIME("Playtime", Material.CLOCK),
      BLOCKS_PLACED("Blocks Placed", Material.STONE),
      BLOCKS_BROKEN("Blocks Broken", Material.COBBLESTONE),
      MOBS_KILLED("Mobs Killed", Material.ZOMBIE_HEAD),
      MONEY_MADE("Money Made", Material.IRON_NUGGET);

      final String label;
      final Material icon;

      Metric(String nullxx, Material nullxxx) {
         this.label = nullxx;
         this.icon = nullxxx;
      }
   }

   private record OnlinePlaceholderSnapshot(String name, LeaderboardStatsJson.PlayerStats stats) {
   }

   private record PlaceholderPlayer(UUID id, String name, boolean online, long lastPlayed, LeaderboardStatsJson.PlayerStats liveStats) {
   }

   private record PlaceholderRefreshResult(
      Map<Leaderboards.Metric, List<Leaderboards.Score>> scores,
      Map<UUID, LeaderboardStatsJson.PlayerStats> playerStats,
      Set<UUID> unreadableStats,
      List<String> errors
   ) {
   }

   private record Score(UUID id, String name, BigDecimal value) {
   }

   private record ScoreCache(List<Leaderboards.Score> scores, long expiresAtNanos) {
   }
}
