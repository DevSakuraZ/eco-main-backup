import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventException;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

public final class SakuraZRanks extends SakuraZSuiteModule implements Listener {
   private static final int GUI_RANK_SLOTS = 45;
   private static final int MAX_GUI_PAGE = 1000;
   private static final String DEFAULT_RANK_SUFFIX = "<sprite:\"minecraft:items\":\"minecraft:item/diamond_sword\">";
   private static final Pattern HEX_COLOR = Pattern.compile("&#([A-Fa-f0-9]{6})");
   private static final Pattern NAME_COLOR_TOKEN = Pattern.compile(
      "(?i)(?:&#([0-9a-f]{6})|§x§([0-9a-f])§([0-9a-f])§([0-9a-f])§([0-9a-f])§([0-9a-f])§([0-9a-f])|[&§]([0-9a-fr]))"
   );
   private static final int[] LEGACY_NAME_COLORS = new int[]{
      0, 170, 43520, 43690, 11141120, 11141290, 16755200, 11184810, 5592405, 5592575, 5635925, 5636095, 16733525, 16733695, 16777045, 16777215
   };
   private final Map<UUID, Set<String>> playerRanks = new ConcurrentHashMap<>();
   private final Map<UUID, RankLeasePolicy.Lease> temporaryRanks = new ConcurrentHashMap<>();
   private final Map<UUID, PermissionAttachment> attachments = new ConcurrentHashMap<>();
   private volatile Map<String, SakuraZRanks.RankDefinition> ranks = Map.of();
   private volatile String defaultRankId;
   private BukkitTask defaultRankCheckTask;
   private BukkitTask temporaryRankCheckTask;
   private RankExpansion expansion;
   private final Listener essentialsChatListener = new Listener() {};

   public SakuraZRanks(SakuraZSuite var1) {
      super(var1, "SakuraZRanks");
   }

   @Override
   public void onEnable() {
      this.saveDefaultConfig();
      File var1 = new File(this.getDataFolder(), "config.yml");
      boolean var2 = addDefaultRankConfigIfMissing(this.getConfig());
      var2 |= addMissingRankStackSettings(this.getConfig());
      var2 |= addMissingRankNameColors(this.getConfig());
      var2 |= addMissingRankSuffixes(this.getConfig());
      var2 |= migrateStaffPermissions(this.getConfig());
      if (var2) {
         try {
            this.getConfig().save(var1);
         } catch (IOException var7) {
            throw new IllegalStateException("Could not update config.yml with the default rank.", var7);
         }

         this.getLogger().info("Added missing rank configuration defaults to config.yml.");
      }

      Map var3 = this.parseRanks(this.getConfig());
      permissionOptions(this.getConfig());
      this.defaultRankId = parseDefaultRank(this.getConfig(), var3);
      this.ranks = var3;
      this.loadPlayerRanks();
      this.loadTemporaryRanks();

      try {
         this.normalizePlayerAssignments(this.ranks, this.defaultRankId);
      } catch (IOException var6) {
         throw new IllegalStateException("Could not normalize player rank assignments.", var6);
      }

      this.expireTemporaryRanks();
      this.getServer().getPluginManager().registerEvents(this, this.suite);
      this.registerEssentialsChatIntegration();

      for (Player var5 : this.getServer().getOnlinePlayers()) {
         this.applyDefaultRankIfMissing(var5);
      }

      this.defaultRankCheckTask = this.getServer().getScheduler().runTaskTimer(this.suite, this::checkOnlinePlayersForDefaultRank, 20L, 1200L);
      this.temporaryRankCheckTask = this.getServer().getScheduler().runTaskTimer(this.suite, this::expireTemporaryRanks, 20L, 20L);
      if (this.getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
         this.expansion = new RankExpansion(this);
         if (!this.expansion.register()) {
            this.expansion = null;
            this.getLogger().warning("Could not register PlaceholderAPI placeholders for SakuraZRanks.");
         } else {
            this.getLogger().info("Registered SakuraZRanks rank placeholders, including the version-aware suffix.");
         }
      } else {
         this.getLogger().warning("PlaceholderAPI is not installed; rank prefixes cannot be displayed in TAB or chat.");
      }
   }

   private static boolean migrateStaffPermissions(FileConfiguration config) {
      boolean changed = false;
      List<String> configured = new ArrayList<>(permissionOptions(config));
      changed |= configured.removeIf(permission -> permission.equalsIgnoreCase("staff.unban")
         || permission.equalsIgnoreCase("staff.unmute"));
      if (configured.stream().noneMatch(permission -> permission.equalsIgnoreCase("staff.warn"))) {
         configured.add("staff.warn");
         changed = true;
      }
      if (changed) {
         config.set("permission-editor.permissions", configured);
      }

      ConfigurationSection ranks = config.getConfigurationSection("ranks");
      if (ranks == null) {
         return changed;
      }
      for (String rankId : ranks.getKeys(false)) {
         ConfigurationSection rank = ranks.getConfigurationSection(rankId);
         if (rank == null) {
            continue;
         }
         List<String> permissions = new ArrayList<>(rank.getStringList("permissions"));
         boolean hadUnban = permissions.removeIf(permission -> permission.equalsIgnoreCase("staff.unban"));
         boolean hadUnmute = permissions.removeIf(permission -> permission.equalsIgnoreCase("staff.unmute"));
         if (hadUnban && permissions.stream().noneMatch(permission -> permission.equalsIgnoreCase("staff.ban"))) {
            permissions.add("staff.ban");
         }
         if (hadUnmute && permissions.stream().noneMatch(permission -> permission.equalsIgnoreCase("staff.mute"))) {
            permissions.add("staff.mute");
         }
         if (hadUnban || hadUnmute) {
            rank.set("permissions", permissions);
            changed = true;
         }
      }
      return changed;
   }

   @Override
   public void onDisable() {
      if (this.defaultRankCheckTask != null) {
         this.defaultRankCheckTask.cancel();
      }

      this.defaultRankCheckTask = null;
      if (this.temporaryRankCheckTask != null) {
         this.temporaryRankCheckTask.cancel();
      }

      this.temporaryRankCheckTask = null;

      for (Player var2 : this.getServer().getOnlinePlayers()) {
         this.removeRankPermissions(var2);
      }

      if (this.expansion != null) {
         this.expansion.unregister();
      }
   }

   public synchronized void managerReload() throws IOException, InvalidConfigurationException {
      YamlConfiguration var1 = new YamlConfiguration();
      File var2 = new File(this.getDataFolder(), "config.yml");
      var1.load(var2);
      SuiteText.expandNewlines(var1);
      boolean var3 = addDefaultRankConfigIfMissing(var1);
      var3 |= addMissingRankStackSettings(var1);
      var3 |= addMissingRankNameColors(var1);
      var3 |= addMissingRankSuffixes(var1);
      if (var3) {
         var1.save(var2);
         this.getLogger().info("Added missing rank configuration defaults to config.yml.");
      }

      Map var4 = this.parseRanks(var1);
      permissionOptions(var1);
      String var5 = parseDefaultRank(var1, var4);
      this.normalizePlayerAssignments(var4, var5);
      this.reloadConfig();
      this.ranks = var4;
      this.defaultRankId = var5;

      for (Player var7 : this.getServer().getOnlinePlayers()) {
         this.applyDefaultRankIfMissing(var7);
      }
   }

   @Override
   void reloadModuleConfig() {
      try {
         this.managerReload();
      } catch (IOException | InvalidConfigurationException var2) {
         throw new IllegalStateException("Could not reload SakuraZRanks config.yml; the current settings remain active.", var2);
      }
   }

   public synchronized List<SakuraZRanks.RankDefinition> managerRanks() {
      return sortRanks(this.ranks.values());
   }

   public synchronized List<String> managerRankPermissionOptions(String var1) {
      SakuraZRanks.RankDefinition var2 = this.ranks.get(normalizeRankId(var1));
      if (var2 == null) {
         throw new IllegalArgumentException("Unknown SakuraZ rank: " + var1);
      } else {
         return mergePermissionOptions(permissionOptions(this.getConfig()), var2.permissions());
      }
   }

   public synchronized void registerPermissionOption(String var1) {
      String var2 = normalizePermission(var1);
      File var3 = new File(this.getDataFolder(), "config.yml");
      this.loadModuleConfiguration("Ranks");
      YamlConfiguration var4 = new YamlConfiguration();

      try {
         var4.load(var3);
         List<String> var5 = permissionOptions(var4);
         if (!var5.stream().anyMatch(var1x -> var1x.equalsIgnoreCase(var2))) {
            ArrayList<String> var6 = new ArrayList<>(var5);
            var6.add(var2);
            var4.set("permission-editor.permissions", var6);
            this.saveCandidateConfig(var3, var4);
            if (this.isEnabled()) {
               this.reloadConfig();
            }
         }
      } catch (IOException | InvalidConfigurationException var7) {
         throw new IllegalStateException("Could not register permission " + var2 + " in Ranks config.", var7);
      }
   }

   public synchronized void managerSetRankPermission(String var1, String var2, boolean var3) throws IOException, InvalidConfigurationException {
      this.updateRankPermission(var1, var2, var3);
   }

   public synchronized boolean managerToggleRankPermission(String var1, String var2) throws IOException, InvalidConfigurationException {
      return this.updateRankPermission(var1, var2, null);
   }

   private boolean updateRankPermission(String var1, String var2, Boolean var3) throws IOException, InvalidConfigurationException {
      String var4 = normalizeRankId(var1);
      String var5 = normalizePermission(var2);
      File var6 = new File(this.getDataFolder(), "config.yml");
      YamlConfiguration var7 = new YamlConfiguration();
      var7.load(var6);
      Map<String, SakuraZRanks.RankDefinition> var8 = this.parseRanks(var7);
      SakuraZRanks.RankDefinition var9 = (SakuraZRanks.RankDefinition)var8.get(var4);
      if (var9 == null) {
         throw new IllegalArgumentException("Unknown SakuraZ rank: " + var1);
      }

      List<String> var10 = permissionOptions(var7);
      if (mergePermissionOptions(var10, var9.permissions()).stream().noneMatch(var1x -> var1x.equalsIgnoreCase(var5))) {
         throw new IllegalArgumentException("Permission is not configured for the rank manager: " + var2);
      }

      boolean var11 = var9.permissions().stream().anyMatch(var1x -> var1x.equalsIgnoreCase(var5));
      boolean var12 = var3 == null ? !var11 : var3;
      if (var11 == var12) {
         this.publishRankPermissionConfig(var8, parseDefaultRank(var7, var8));
         return var12;
      }

      String var13 = findConfiguredRankId(var7, var4);
      String var14 = "ranks." + var13 + ".permissions";
      var7.set(var14, updatePermissionList(var9.permissions(), var5, var12));
      if (var10.stream().noneMatch(var1x -> var1x.equalsIgnoreCase(var5))) {
         ArrayList<String> var15 = new ArrayList<>(var10);
         var15.add(var5);
         var7.set("permission-editor.permissions", var15);
      }

      Map<String, SakuraZRanks.RankDefinition> var17 = this.parseRanks(var7);
      String var16 = parseDefaultRank(var7, var17);
      this.saveCandidateConfig(var6, var7);
      this.publishRankPermissionConfig(var17, var16);
      return var12;
   }

   private void publishRankPermissionConfig(Map<String, SakuraZRanks.RankDefinition> var1, String var2) {
      this.reloadConfig();
      this.ranks = var1;
      this.defaultRankId = var2;

      for (Player var4 : this.getServer().getOnlinePlayers()) {
         this.applyRankPermissions(var4);
      }
   }

   public String managerAssignedRank(UUID var1) {
      SakuraZRanks.RankDefinition var2 = this.rankFor(var1);
      return var2 == null ? null : var2.id();
   }

   public List<String> managerAssignedRanks(UUID var1) {
      return this.assignedRankDefinitions(var1).stream().map(SakuraZRanks.RankDefinition::id).toList();
   }

   public synchronized void managerAssignRank(UUID var1, String var2) throws IOException {
      String var3 = normalizeRankId(var2);
      SakuraZRanks.RankDefinition var4 = this.ranks.get(var3);
      if (var4 == null) {
         throw new IllegalArgumentException("Unknown SakuraZ rank: " + var2);
      }

      Set var5 = this.playerRanks.get(var1);
      RankLeasePolicy.Lease var6 = this.temporaryRanks.get(var1);
      Set var7 = var6 == null ? (var5 == null ? Set.of() : var5) : var6.previousRankIds();
      Set var8 = RankAssignmentPolicy.assign(var7, var4, this.ranks);
      if (!var8.equals(var5) || var6 != null) {
         this.playerRanks.put(var1, var8);
         this.temporaryRanks.remove(var1);
         this.saveRankState(var1, var5, var6);
         this.refreshOnlineRanks(var1);
      }
   }

   public synchronized void managerAssignTemporaryRank(UUID var1, String var2, long var3) throws IOException {
      String var5 = normalizeRankId(var2);
      SakuraZRanks.RankDefinition var6 = this.ranks.get(var5);
      if (var6 == null) {
         throw new IllegalArgumentException("Unknown SakuraZ rank: " + var2);
      }

      if (var3 <= 0L) {
         throw new IllegalArgumentException("Temporary rank duration must be positive.");
      }

      long var7;
      try {
         var7 = Math.addExact(System.currentTimeMillis(), Math.multiplyExact(var3, 1000L));
      } catch (ArithmeticException var13) {
         throw new IllegalArgumentException("Temporary rank duration is too large.", var13);
      }

      Set var9 = this.playerRanks.get(var1);
      RankLeasePolicy.Lease var10 = this.temporaryRanks.get(var1);
      Set var11 = var10 == null ? (var9 == null ? Set.of() : var9) : var10.previousRankIds();
      Set var12 = RankAssignmentPolicy.assign(var9 == null ? Set.of() : var9, var6, this.ranks);
      this.playerRanks.put(var1, var12);
      this.temporaryRanks.put(var1, new RankLeasePolicy.Lease(var5, var7, var11));
      this.saveRankState(var1, var9, var10);
      this.refreshOnlineRanks(var1);
   }

   public synchronized boolean managerHasRank(String var1) {
      return var1 != null && this.ranks.containsKey(normalizeRankId(var1));
   }

   public synchronized boolean managerRemoveRank(UUID var1, String var2) throws IOException {
      String var3 = normalizeRankId(var2);
      Set var4 = this.playerRanks.get(var1);
      if (var4 != null && var4.contains(var3)) {
         RankLeasePolicy.Lease var5 = this.temporaryRanks.get(var1);
         if (var5 != null && var5.rankId().equals(var3)) {
            Set var8 = RankLeasePolicy.restore(var5, var4, this.defaultRankId);
            if (var8.isEmpty()) {
               this.playerRanks.remove(var1);
            } else {
               this.playerRanks.put(var1, var8);
            }

            this.temporaryRanks.remove(var1);
         } else {
            LinkedHashSet var6 = new LinkedHashSet(var4);
            var6.remove(var3);
            if (var6.isEmpty() && this.defaultRankId != null) {
               var6.add(this.defaultRankId);
            }

            this.playerRanks.put(var1, Set.copyOf(var6));
            if (var5 != null && var5.previousRankIds().contains(var3)) {
               LinkedHashSet var7 = new LinkedHashSet<>(var5.previousRankIds());
               var7.remove(var3);
               this.temporaryRanks.put(var1, new RankLeasePolicy.Lease(var5.rankId(), var5.expiresAtMillis(), var7));
            }
         }

         this.saveRankState(var1, var4, var5);
         this.refreshOnlineRanks(var1);
         return true;
      } else {
         return false;
      }
   }

   public synchronized boolean managerRemoveRank(UUID var1) throws IOException {
      Set var2 = this.playerRanks.get(var1);
      if (var2 != null && (var2.size() != 1 || this.defaultRankId == null || !var2.contains(this.defaultRankId))) {
         RankLeasePolicy.Lease var3 = this.temporaryRanks.get(var1);
         if (this.defaultRankId == null) {
            this.playerRanks.remove(var1);
         } else {
            this.playerRanks.put(var1, Set.of(this.defaultRankId));
         }

         this.temporaryRanks.remove(var1);
         this.saveRankState(var1, var2, var3);
         this.refreshOnlineRanks(var1);
         return true;
      } else {
         return false;
      }
   }

   private static String parseDefaultRank(FileConfiguration var0, Map<String, SakuraZRanks.RankDefinition> var1) {
      if (var0.contains("default-rank") && !var0.isString("default-rank")) {
         throw new IllegalStateException("default-rank must be a rank id or an empty string.");
      } else {
         return resolveDefaultRankId(var0.getString("default-rank", "default"), var1);
      }
   }

   static boolean addDefaultRankConfigIfMissing(FileConfiguration var0) {
      boolean var1 = false;
      if (!var0.isSet("default-rank")) {
         var0.set("default-rank", "default");
         var1 = true;
      }

      String var2 = var0.getString("default-rank", "");
      if (var2 != null && !var2.isBlank() && normalizeRankId(var2).equals("default") && !var0.isSet("ranks.default")) {
         var0.set("ranks.default.name", "&7Default");
         var0.set("ranks.default.prefix", "");
         var0.set("ranks.default.weight", 0);
         var0.set("ranks.default.material", "PAPER");
         var0.set("ranks.default.slot", -1);
         var0.set("ranks.default.stack", false);
         var0.set("ranks.default.permissions", List.of());
         var1 = true;
      }

      return var1;
   }

   static boolean addMissingRankNameColors(FileConfiguration var0) {
      ConfigurationSection var1 = var0.getConfigurationSection("ranks");
      if (var1 == null) {
         return false;
      }

      boolean var2 = false;

      for (String var4 : var1.getKeys(false)) {
         String var5 = "ranks." + var4;
         if (!var0.isSet(var5 + ".name_color")) {
            var0.set(var5 + ".name_color", firstNameColor(var0.getString(var5 + ".prefix", "")));
            var2 = true;
         }
      }

      return var2;
   }

   private static String firstNameColor(String var0) {
      Matcher var1 = NAME_COLOR_TOKEN.matcher(var0 == null ? "" : var0);

      while (var1.find()) {
         if (var1.group(1) != null) {
            return "&#" + var1.group(1);
         }

         if (var1.group(2) != null) {
            StringBuilder var4 = new StringBuilder(6);

            for (int var3 = 2; var3 <= 7; var3++) {
               var4.append(var1.group(var3));
            }

            return "&#" + var4;
         }

         char var2 = Character.toLowerCase(var1.group(8).charAt(0));
         if (var2 != 'r') {
            return "&" + var2;
         }
      }

      return "&f";
   }

   static boolean addMissingRankStackSettings(FileConfiguration var0) {
      ConfigurationSection var1 = var0.getConfigurationSection("ranks");
      if (var1 == null) {
         return false;
      }

      boolean var2 = false;

      for (String var4 : var1.getKeys(false)) {
         String var5 = "ranks." + var4 + ".stack";
         if (!var0.isSet(var5)) {
            var0.set(var5, false);
            var2 = true;
         }
      }

      return var2;
   }

   static boolean addMissingRankSuffixes(FileConfiguration var0) {
      ConfigurationSection var1 = var0.getConfigurationSection("ranks");
      if (var1 == null) {
         return false;
      }

      boolean var2 = false;
      if (!var0.isSet("placeholders.no-rank.suffix")) {
         var0.set("placeholders.no-rank.suffix", "");
         var2 = true;
      }

      for (String var4 : var1.getKeys(false)) {
         String var5 = "ranks." + var4 + ".suffix";
         if (!var0.isSet(var5)) {
            var0.set(var5, DEFAULT_RANK_SUFFIX);
            var2 = true;
         }
      }

      return var2;
   }

   static String resolveDefaultRankId(String var0, Map<String, SakuraZRanks.RankDefinition> var1) {
      if (var0 != null && !var0.isBlank()) {
         String var2 = normalizeRankId(var0);
         if (!isValidRankId(var2)) {
            throw new IllegalStateException("Invalid default-rank id: " + var0);
         } else if (!var1.containsKey(var2)) {
            throw new IllegalStateException("default-rank refers to an unknown rank: " + var2);
         } else {
            return var2;
         }
      } else {
         return null;
      }
   }

   private Map<String, SakuraZRanks.RankDefinition> parseRanks(FileConfiguration var1) {
      ConfigurationSection var2 = var1.getConfigurationSection("ranks");
      if (var2 != null && !var2.getKeys(false).isEmpty()) {
         LinkedHashMap var3 = new LinkedHashMap();

         for (String var5 : var2.getKeys(false)) {
            String var6 = normalizeRankId(var5);
            if (!isValidRankId(var6)) {
               throw new IllegalStateException("Invalid rank id: " + var5);
            }

            if (var3.containsKey(var6)) {
               throw new IllegalStateException("Duplicate rank id: " + var6);
            }

            String var7 = "ranks." + var5;
            String var8 = var1.getString(var7 + ".name", var5);
            String var9 = var1.getString(var7 + ".prefix", "");
            if (var1.contains(var7 + ".suffix") && !var1.isString(var7 + ".suffix")) {
               throw new IllegalStateException(var7 + ".suffix must be a string.");
            }

            String var20 = var1.getString(var7 + ".suffix", DEFAULT_RANK_SUFFIX);
            String var10 = var1.getString(var7 + ".material", "PAPER");
            Material var11 = Material.matchMaterial(var10);
            if (var11 == null || !var11.isItem()) {
               throw new IllegalStateException("Invalid item material at " + var7 + ".material: " + var10);
            }

            List var12 = var1.getStringList(var7 + ".permissions").stream().map(String::strip).filter(var0 -> !var0.isEmpty()).distinct().toList();
            if (var1.contains(var7 + ".stack") && !var1.isBoolean(var7 + ".stack")) {
               throw new IllegalStateException(var7 + ".stack must be true or false.");
            }

            boolean var13 = var1.getBoolean(var7 + ".stack", false);
            if (var1.contains(var7 + ".slot") && !var1.isInt(var7 + ".slot")) {
               throw new IllegalStateException("GUI slot at " + var7 + ".slot must be an integer.");
            }

            int var14 = var1.getInt(var7 + ".slot", -1);
            if (!isValidRankSlot(var14)) {
               throw new IllegalStateException("Invalid GUI slot at " + var7 + ".slot: " + var14 + " (use 0-44 or -1 for automatic placement).");
            }

            int var15 = -1;
            if (var1.contains(var7 + ".page")) {
               if (!var1.isInt(var7 + ".page")) {
                  throw new IllegalStateException("GUI page at " + var7 + ".page must be an integer.");
               }

               int var16 = var1.getInt(var7 + ".page", 0);
               if (var16 < 1 || var16 > 1000) {
                  throw new IllegalStateException("Invalid GUI page at " + var7 + ".page: " + var16 + " (use 1-1000).");
               }

               var15 = var16 - 1;
            } else if (var14 >= 0) {
               var15 = 0;
            }

            boolean var24 = var1.contains(var7 + ".lore");
            String var17 = var1.getString(var7 + ".gui-name", var8);
            List var18 = var1.getStringList(var7 + ".lore");
            if (var1.contains(var7 + ".name_color") && !var1.isString(var7 + ".name_color")) {
               throw new IllegalStateException(var7 + ".name_color must be a color string.");
            }

            String var19 = var1.getString(var7 + ".name_color", firstNameColor(var9));
            var3.put(
               var6,
               new SakuraZRanks.RankDefinition(
                  var6, var8, var9, var19, var1.getInt(var7 + ".weight", 0), var11, var12, var13, var14, var15, var17, var18, var24, var20
               )
            );
         }

         List<SakuraZRanks.RankDefinition> var20 = assignRankSlots(List.copyOf(var3.values()));
         LinkedHashMap var21 = new LinkedHashMap();

         for (SakuraZRanks.RankDefinition var23 : sortRanks(var20)) {
            var21.put(var23.id(), var23);
         }

         return Map.copyOf(var21);
      } else {
         throw new IllegalStateException("At least one rank must be configured under ranks.");
      }
   }

   static List<String> permissionOptions(FileConfiguration var0) {
      String var1 = "permission-editor.permissions";
      Object var2 = var0.get(var1);
      if (var2 == null) {
         return List.of();
      }

      if (var2 instanceof List var3) {
         ArrayList var4 = new ArrayList();
         HashSet var5 = new HashSet();

         for (Object var7 : var3) {
            if (!(var7 instanceof String var8)) {
               throw new IllegalStateException(var1 + " must contain only permission nodes.");
            }

            String var9 = normalizePermission(var8);
            if (var5.add(var9.toLowerCase(Locale.ROOT))) {
               var4.add(var9);
            }
         }

         return List.copyOf(var4);
      } else {
         throw new IllegalStateException(var1 + " must be a list of permission nodes.");
      }
   }

   static List<String> mergePermissionOptions(List<String> var0, List<String> var1) {
      LinkedHashMap var2 = new LinkedHashMap();

      for (String var4 : var0) {
         var2.putIfAbsent(var4.toLowerCase(Locale.ROOT), var4);
      }

      for (String var6 : var1) {
         var2.putIfAbsent(var6.toLowerCase(Locale.ROOT), var6);
      }

      return List.copyOf(var2.values());
   }

   static List<String> updatePermissionList(List<String> var0, String var1, boolean var2) {
      String var3 = normalizePermission(var1).toLowerCase(Locale.ROOT);
      ArrayList var4 = new ArrayList();
      boolean var5 = false;

      for (String var7 : var0) {
         if (var7.equalsIgnoreCase(var3)) {
            if (var2 && !var5) {
               var4.add(var7);
            }

            var5 = true;
         } else {
            var4.add(var7);
         }
      }

      if (var2 && !var5) {
         var4.add(var1);
      }

      return List.copyOf(var4);
   }

   private static String normalizePermission(String var0) {
      if (var0 != null && !var0.isBlank()) {
         String var1 = var0.strip();
         if (var1.codePoints().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException("Permission node cannot contain whitespace: " + var0);
         } else {
            return var1;
         }
      } else {
         throw new IllegalArgumentException("Permission node cannot be blank.");
      }
   }


   private static String findConfiguredRankId(FileConfiguration var0, String var1) {
      ConfigurationSection var2 = var0.getConfigurationSection("ranks");
      if (var2 != null) {
         for (String var4 : var2.getKeys(false)) {
            if (normalizeRankId(var4).equals(var1)) {
               return var4;
            }
         }
      }

      throw new IllegalArgumentException("Unknown SakuraZ rank: " + var1);
   }

   private void saveCandidateConfig(File var1, YamlConfiguration var2) throws IOException {
      Path var3 = var1.toPath();
      Path var4 = var3.toAbsolutePath().getParent();
      Files.createDirectories(var4);
      Path var5 = var4.resolve("config.yml.tmp");

      try {
         var2.save(var5.toFile());

         try {
            Files.move(var5, var3, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
         } catch (AtomicMoveNotSupportedException var10) {
            Files.move(var5, var3, StandardCopyOption.REPLACE_EXISTING);
         }
      } finally {
         Files.deleteIfExists(var5);
      }
   }

   static List<SakuraZRanks.RankDefinition> assignRankSlots(List<SakuraZRanks.RankDefinition> var0) {
      HashSet var1 = new HashSet();
      ArrayList var2 = new ArrayList();

      for (SakuraZRanks.RankDefinition var4 : var0) {
         int var5 = var4.page();
         int var6 = var4.slot();
         if (var5 < 0 && var6 >= 0) {
            var5 = 0;
         }

         if (var6 < 0) {
            if (var5 < 0) {
               var5 = 0;

               while (firstAvailableRankSlot(var1, var5) < 0) {
                  var5++;
               }
            }

            var6 = firstAvailableRankSlot(var1, var5);
            if (var6 < 0) {
               throw new IllegalStateException("All rank GUI slots are occupied on page " + (var5 + 1) + ".");
            }
         }

         if (!isValidRankSlot(var6)) {
            throw new IllegalStateException("Invalid GUI slot for rank " + var4.id() + ": " + var6);
         }

         if (!var1.add(var5 + ":" + var6)) {
            throw new IllegalStateException("Duplicate SakuraZ rank GUI position: page " + (var5 + 1) + ", slot " + var6 + ".");
         }

         var2.add(
            new SakuraZRanks.RankDefinition(
               var4.id(),
               var4.displayName(),
               var4.prefix(),
               var4.nameColor(),
               var4.weight(),
               var4.material(),
               var4.permissions(),
               var4.stack(),
               var6,
               var5,
               var4.guiName(),
               var4.lore(),
               var4.customLore(),
               var4.suffix()
            )
         );
      }

      return List.copyOf(var2);
   }

   private static int firstAvailableRankSlot(Set<String> var0, int var1) {
      for (int var2 = 0; var2 < 45; var2++) {
         if (!var0.contains(var1 + ":" + var2)) {
            return var2;
         }
      }

      return -1;
   }

   static boolean isValidRankSlot(int var0) {
      return var0 == -1 || var0 >= 0 && var0 < 45;
   }

   private void loadPlayerRanks() {
      File var1 = new File(this.getDataFolder(), "players.yml");
      if (var1.exists()) {
         YamlConfiguration var2 = YamlConfiguration.loadConfiguration(var1);

         for (String var4 : var2.getKeys(false)) {
            try {
               UUID var5 = UUID.fromString(var4);
               Object var6 = var2.get(var4);
               List var7 = var6 instanceof List var9 ? var9 : (var6 instanceof String var8 ? List.of(var8) : List.of());
               LinkedHashSet var14 = new LinkedHashSet();

               for (Object var10 : var7) {
                  if (var10 instanceof String var11) {
                     String var12 = normalizeRankId(var11);
                     if (!var12.isEmpty()) {
                        var14.add(var12);
                     }
                  }
               }

               if (!var14.isEmpty()) {
                  this.playerRanks.put(var5, Set.copyOf(var14));
               } else {
                  this.getLogger().warning("Ignoring invalid rank data in players.yml: " + var4);
               }
            } catch (IllegalArgumentException var13) {
               this.getLogger().warning("Ignoring invalid player UUID in players.yml: " + var4);
            }
         }
      }
   }

   private void savePlayerRanks() throws IOException {
      YamlConfiguration var1 = new YamlConfiguration();
      this.playerRanks
         .entrySet()
         .stream()
         .sorted(Entry.comparingByKey())
         .forEach(var1x -> var1.set(var1x.getKey().toString(), var1x.getValue().stream().sorted().toList()));
      Path var2 = new File(this.getDataFolder(), "players.yml").toPath();
      Path var3 = var2.resolveSibling("players.yml.tmp");
      var1.save(var3.toFile());

      try {
         Files.move(var3, var2, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException var8) {
         Files.move(var3, var2, StandardCopyOption.REPLACE_EXISTING);
      } finally {
         Files.deleteIfExists(var3);
      }
   }

   private void loadTemporaryRanks() {
      File var1 = new File(this.getDataFolder(), "temporary-ranks.yml");
      if (var1.exists()) {
         YamlConfiguration var2 = YamlConfiguration.loadConfiguration(var1);

         for (String var4 : var2.getKeys(false)) {
            try {
               UUID var5 = UUID.fromString(var4);
               ConfigurationSection var6 = var2.getConfigurationSection(var4);
               if (var6 != null && var6.isString("rank") && var6.isLong("expires-at")) {
                  String var7 = normalizeRankId(var6.getString("rank"));
                  long var8 = var6.getLong("expires-at");
                  LinkedHashSet var10 = new LinkedHashSet();

                  for (String var12 : var6.getStringList("previous-ranks")) {
                     String var13 = normalizeRankId(var12);
                     if (!var13.isEmpty()) {
                        var10.add(var13);
                     }
                  }

                  this.temporaryRanks.put(var5, new RankLeasePolicy.Lease(var7, var8, var10));
               } else {
                  this.getLogger().warning("Ignoring invalid temporary rank data in temporary-ranks.yml: " + var4);
               }
            } catch (IllegalArgumentException var14) {
               this.getLogger().warning("Ignoring invalid temporary rank data in temporary-ranks.yml: " + var4);
            }
         }
      }
   }

   private void saveTemporaryRanks() throws IOException {
      YamlConfiguration var1 = new YamlConfiguration();
      this.temporaryRanks.entrySet().stream().sorted(Entry.comparingByKey()).forEach(var1x -> {
         String var2x = var1x.getKey().toString();
         RankLeasePolicy.Lease var3x = var1x.getValue();
         var1.set(var2x + ".rank", var3x.rankId());
         var1.set(var2x + ".expires-at", var3x.expiresAtMillis());
         var1.set(var2x + ".previous-ranks", var3x.previousRankIds().stream().sorted().toList());
      });
      Path var2 = new File(this.getDataFolder(), "temporary-ranks.yml").toPath();
      Path var3 = var2.resolveSibling("temporary-ranks.yml.tmp");
      var1.save(var3.toFile());

      try {
         Files.move(var3, var2, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException var8) {
         Files.move(var3, var2, StandardCopyOption.REPLACE_EXISTING);
      } finally {
         Files.deleteIfExists(var3);
      }
   }

   private void saveRankState(UUID var1, Set<String> var2, RankLeasePolicy.Lease var3) throws IOException {
      try {
         this.savePlayerRanks();
         this.saveTemporaryRanks();
      } catch (IOException | RuntimeException var7) {
         this.restoreRank(var1, var2);
         this.restoreTemporaryRank(var1, var3);

         try {
            this.savePlayerRanks();
            this.saveTemporaryRanks();
         } catch (IOException | RuntimeException var6) {
            var7.addSuppressed(var6);
         }

         throw var7;
      }
   }

   private void restoreTemporaryRank(UUID var1, RankLeasePolicy.Lease var2) {
      if (var2 == null) {
         this.temporaryRanks.remove(var1);
      } else {
         this.temporaryRanks.put(var1, var2);
      }
   }

   private void refreshOnlineRanks(UUID var1) {
      Player var2 = this.getServer().getPlayer(var1);
      if (var2 != null) {
         try {
            this.applyRankPermissions(var2);
         } catch (RuntimeException var4) {
            this.getLogger().log(Level.SEVERE, "Could not refresh SakuraZRanks permissions for " + var2.getName() + ".", var4);
         }
      }
   }

   private synchronized void expireTemporaryRanks() {
      long var1 = System.currentTimeMillis();

      for (Entry var4 : List.copyOf(this.temporaryRanks.entrySet())) {
         UUID var5 = (UUID)var4.getKey();
         RankLeasePolicy.Lease var6 = (RankLeasePolicy.Lease)var4.getValue();
         if (var6.expired(var1) && this.temporaryRanks.get(var5) == var6) {
            Set var7 = this.playerRanks.get(var5);
            Set var8 = var7 == null ? Set.of() : var7;
            Set var9 = RankLeasePolicy.restore(var6, var8, this.defaultRankId);
            if (var9.isEmpty()) {
               this.playerRanks.remove(var5);
            } else {
               this.playerRanks.put(var5, var9);
            }

            this.temporaryRanks.remove(var5, var6);

            try {
               this.saveRankState(var5, var7, var6);
            } catch (IOException | RuntimeException var11) {
               this.getLogger().log(Level.SEVERE, "Could not persist expiry of temporary rank " + var6.rankId() + " for " + var5 + ".", var11);
               continue;
            }

            this.refreshOnlineRanks(var5);
         }
      }
   }

   private void restoreRank(UUID var1, Set<String> var2) {
      if (var2 == null) {
         this.playerRanks.remove(var1);
      } else {
         this.playerRanks.put(var1, var2);
      }
   }

   private void normalizePlayerAssignments(Map<String, SakuraZRanks.RankDefinition> var1, String var2) throws IOException {
      LinkedHashMap<UUID, Set<String>> var3 = new LinkedHashMap<>(this.playerRanks);
      boolean var4 = false;

      for (Entry<UUID, Set<String>> var6 : var3.entrySet()) {
         Set<String> var7 = var6.getValue();
         SakuraZRanks.RankDefinition var8 = var7.stream()
            .map(var1::get)
            .filter(Objects::nonNull)
            .filter(var0 -> !var0.stack())
            .max(Comparator.comparingInt(SakuraZRanks.RankDefinition::weight).thenComparing(SakuraZRanks.RankDefinition::id, String.CASE_INSENSITIVE_ORDER))
            .orElse(null);
         Set<String> var9 = var8 != null && var7.size() > 1 ? Set.of(var8.id()) : var7;
         if (var9.isEmpty() && var2 != null) {
            var9 = Set.of(var2);
         }

         if (!var9.equals(var7)) {
            this.playerRanks.put((UUID)var6.getKey(), var9);
            var4 = true;
         }
      }

      if (var4) {
         try {
            this.savePlayerRanks();
         } catch (IOException var10) {
            this.playerRanks.clear();
            this.playerRanks.putAll(var3);
            throw var10;
         }
      }
   }

   private void applyRankPermissions(Player var1) {
      this.removeRankPermissions(var1);
      List var2 = this.assignedRankDefinitions(var1.getUniqueId());
      if (!var2.isEmpty()) {
         PermissionAttachment var3 = var1.addAttachment(this.suite);

         for (String var5 : RankAssignmentPolicy.permissions(this.playerRanks.getOrDefault(var1.getUniqueId(), Set.of()), this.ranks)) {
            var3.setPermission(var5, true);
         }

         this.attachments.put(var1.getUniqueId(), var3);
      }
   }

   private synchronized void applyDefaultRankIfMissing(Player var1) {
      UUID var2 = var1.getUniqueId();
      if (this.defaultRankId != null && this.rankFor(var2) == null) {
         try {
            this.managerAssignRank(var2, this.defaultRankId);
            return;
         } catch (IOException var4) {
            this.getLogger().log(Level.SEVERE, "Could not assign default rank " + this.defaultRankId + " to " + var1.getName() + ".", var4);
         }
      }

      this.applyRankPermissions(var1);
   }

   private void checkOnlinePlayersForDefaultRank() {
      if (this.defaultRankId != null) {
         for (Player var2 : this.getServer().getOnlinePlayers()) {
            if (this.rankFor(var2.getUniqueId()) == null) {
               this.applyDefaultRankIfMissing(var2);
            }
         }
      }
   }

   private void removeRankPermissions(Player var1) {
      PermissionAttachment var2 = this.attachments.remove(var1.getUniqueId());
      if (var2 != null) {
         var1.removeAttachment(var2);
      }
   }

   private SakuraZRanks.RankDefinition rankFor(UUID var1) {
      return this.assignedRankDefinitions(var1).stream().findFirst().orElse(null);
   }

   private List<SakuraZRanks.RankDefinition> assignedRankDefinitions(UUID var1) {
      Set var2 = this.playerRanks.getOrDefault(var1, Set.of());
      return sortRanks(var2.stream().map(this.ranks::get).filter(Objects::nonNull).toList());
   }

   @EventHandler
   public void onPlayerJoin(PlayerJoinEvent var1) {
      this.applyDefaultRankIfMissing(var1.getPlayer());
   }

   @EventHandler
   public void onPlayerQuit(PlayerQuitEvent var1) {
      this.removeRankPermissions(var1.getPlayer());
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void onChatFormat(AsyncPlayerChatEvent var1) {
      String var2 = var1.getFormat();
      if (var2.contains("%sakurazranks_prefix%")) {
         String var3 = this.placeholder(var1.getPlayer().getUniqueId(), "prefix");
         var1.setFormat(replaceChatPrefix(var2, var3 == null ? "" : var3));
      }
   }

   private void registerEssentialsChatIntegration() {
      Plugin var1 = this.getServer().getPluginManager().getPlugin("EssentialsChat");
      Plugin var2 = this.getServer().getPluginManager().getPlugin("Essentials");
      if (var1 != null && var1.isEnabled() && var2 != null && var2.isEnabled()) {
         try {
            ClassLoader var3 = var2.getClass().getClassLoader();
            Class var4 = Class.forName("net.essentialsx.api.v2.events.chat.GlobalChatEvent", true, var3).asSubclass(Event.class);
            Class var5 = Class.forName("net.essentialsx.api.v2.events.chat.LocalChatEvent", true, var3).asSubclass(Event.class);
            Method var6 = var4.getMethod("getFormat");
            Method var7 = var4.getMethod("setFormat", String.class);
            Method var8 = var4.getMethod("getPlayer");
            EventExecutor var9 = (var4x, var5x) -> this.replaceEssentialsChatPrefix(var5x, var6, var7, var8);
            this.getServer().getPluginManager().registerEvent(var4, this.essentialsChatListener, EventPriority.HIGHEST, var9, this.suite, true);
            this.getServer().getPluginManager().registerEvent(var5, this.essentialsChatListener, EventPriority.HIGHEST, var9, this.suite, true);
            this.getLogger().info("Enabled SakuraZRanks prefix integration for EssentialsChat.");
         } catch (ReflectiveOperationException | LinkageError var10) {
            this.getLogger().log(Level.WARNING, "EssentialsChat is installed, but its chat prefix integration could not be registered.", var10);
         }
      }
   }

   private void replaceEssentialsChatPrefix(Event var1, Method var2, Method var3, Method var4) throws EventException {
      try {
         String var5 = (String)var2.invoke(var1);
         if (var5.contains("%sakurazranks_prefix%")) {
            Player var6 = (Player)var4.invoke(var1);
            String var7 = this.placeholder(var6.getUniqueId(), "prefix");
            var3.invoke(var1, replaceChatPrefix(var5, var7 == null ? "" : var7));
         }
      } catch (ReflectiveOperationException var8) {
         throw new EventException(var8);
      }
   }

   String placeholder(UUID var1, String var2) {
      String var4 = var2.toLowerCase(Locale.ROOT);
      if (var4.equals("suffix")) {
         Player var5 = var1 == null ? null : this.getServer().getPlayer(var1);
         if (var5 == null || !DialogClientSupport.supportsVersion12111(this.suite, var5)) {
            return "";
         }
      }

      return this.placeholderValue(var1, var2);
   }

   String relationalPlaceholder(Player var1, Player var2, String var3) {
      if (!var3.equalsIgnoreCase("suffix")) {
         return null;
      }

      if (!DialogClientSupport.supportsVersion12111(this.suite, var1)) {
         return "";
      }

      return this.placeholderValue(var2.getUniqueId(), var3);
   }

   private String placeholderValue(UUID var1, String var2) {
      String var4 = var2.toLowerCase(Locale.ROOT);
      SakuraZRanks.RankDefinition var3 = var1 == null ? null : this.rankFor(var1);
      if (var3 == null) {
         return var4.equals("namecolorhex")
            ? colorText(this.getConfig().getString("placeholders.no-rank.namecolorhex", "&f"))
            : this.getConfig().getString("placeholders.no-rank." + var4, var4.equals("weight") ? "0" : (var4.equals("namecolor") ? "&f" : ""));
      } else {
         return rankPlaceholderValue(var2, var3);
      }
   }

   static String rankPlaceholderValue(String var0, SakuraZRanks.RankDefinition var1) {
      String var2 = var0.toLowerCase(Locale.ROOT);
      if (var1 == null) {
         return var2.equals("weight") ? "0" : "";
      }

      return switch (var2) {
         case "prefix" -> colorText(var1.prefix());
         case "suffix" -> colorText(var1.suffix());
         case "namecolor" -> rankNameColor(var1.nameColor());
         case "namecolorhex" -> colorText(var1.nameColor());
         case "rank", "name" -> colorText(var1.displayName());
         case "weight" -> Integer.toString(var1.weight());
         case "id" -> var1.id();
         default -> null;
      };
   }

   static String rankNameColor(String var0) {
      Matcher var1 = NAME_COLOR_TOKEN.matcher(var0 == null ? "" : var0);

      while (var1.find()) {
         if (var1.group(1) != null) {
            return nearestLegacyNameColor(Integer.parseInt(var1.group(1), 16)).toString();
         }

         if (var1.group(2) != null) {
            StringBuilder var4 = new StringBuilder(6);

            for (int var5 = 2; var5 <= 7; var5++) {
               var4.append(var1.group(var5));
            }

            return nearestLegacyNameColor(Integer.parseInt(var4.toString(), 16)).toString();
         }

         char var2 = Character.toLowerCase(var1.group(8).charAt(0));
         if (var2 != 'r') {
            ChatColor var3 = ChatColor.getByChar(var2);
            if (var3 != null) {
               return var3.toString();
            }
         }
      }

      return ChatColor.WHITE.toString();
   }

   private static ChatColor nearestLegacyNameColor(int var0) {
      int var1 = var0 >> 16 & 0xFF;
      int var2 = var0 >> 8 & 0xFF;
      int var3 = var0 & 0xFF;
      int var4 = 0;
      int var5 = Integer.MAX_VALUE;

      for (int var6 = 0; var6 < LEGACY_NAME_COLORS.length; var6++) {
         int var7 = LEGACY_NAME_COLORS[var6];
         int var8 = var1 - (var7 >> 16 & 0xFF);
         int var9 = var2 - (var7 >> 8 & 0xFF);
         int var10 = var3 - (var7 & 0xFF);
         int var11 = var8 * var8 + var9 * var9 + var10 * var10;
         if (var11 < var5) {
            var5 = var11;
            var4 = var6;
         }
      }

      return ChatColor.getByChar("0123456789abcdef".charAt(var4));
   }

   static List<SakuraZRanks.RankDefinition> sortRanks(Collection<SakuraZRanks.RankDefinition> var0) {
      return var0.stream()
         .sorted(
            Comparator.comparingInt(SakuraZRanks.RankDefinition::weight)
               .reversed()
               .thenComparing(SakuraZRanks.RankDefinition::id, String.CASE_INSENSITIVE_ORDER)
         )
         .toList();
   }

   static String normalizeRankId(String var0) {
      return var0 == null ? "" : var0.strip().toLowerCase(Locale.ROOT);
   }

   static boolean isValidRankId(String var0) {
      return var0 != null && var0.matches("[a-z0-9_-]+");
   }

   static String resolveRankKey(Map<String, SakuraZRanks.RankDefinition> var0, String var1) {
      String var2 = normalizeRankId(var1);
      SakuraZRanks.RankDefinition var3 = (SakuraZRanks.RankDefinition)var0.get(var2);
      return var3 != null
         ? var3.id()
         : var0.values()
            .stream()
            .filter(var1x -> var1x.displayName().equalsIgnoreCase(var1 == null ? "" : var1.strip()))
            .map(SakuraZRanks.RankDefinition::id)
            .findFirst()
            .orElse(null);
   }

   static String replaceChatPrefix(String var0, String var1) {
      return var0.replace("%sakurazranks_prefix%", var1 == null ? "" : var1);
   }

   private static String colorText(String var0) {
      Matcher var1 = HEX_COLOR.matcher(var0);
      StringBuffer var2 = new StringBuffer();

      while (var1.find()) {
         StringBuilder var3 = new StringBuilder("§x");

         for (char var7 : var1.group(1).toCharArray()) {
            var3.append('§').append(var7);
         }

         var1.appendReplacement(var2, Matcher.quoteReplacement(var3.toString()));
      }

      var1.appendTail(var2);
      return ChatColor.translateAlternateColorCodes('&', var2.toString());
   }

   public record RankDefinition(
      String id,
      String displayName,
      String prefix,
      String nameColor,
      int weight,
      Material material,
      List<String> permissions,
      boolean stack,
      int slot,
      int page,
      String guiName,
      List<String> lore,
      boolean customLore,
      String suffix
   ) {
      public RankDefinition(
         String id,
         String displayName,
         String prefix,
         String nameColor,
         int weight,
         Material material,
         List<String> permissions,
         boolean stack,
         int slot,
         int page,
         String guiName,
         List<String> lore,
         boolean customLore
      ) {
         this(id, displayName, prefix, nameColor, weight, material, permissions, stack, slot, page, guiName, lore, customLore, "");
      }

      public RankDefinition(
         String id,
         String displayName,
         String prefix,
         String nameColor,
         int weight,
         Material material,
         List<String> permissions,
         boolean stack,
         int slot,
         int page,
         String guiName,
         List<String> lore,
         boolean customLore,
         String suffix
      ) {
         permissions = List.copyOf(permissions);
         lore = List.copyOf(lore);
         if (guiName == null) {
            guiName = displayName;
         }

         this.id = id;
         this.displayName = displayName;
         this.prefix = prefix;
         this.nameColor = nameColor;
         this.weight = weight;
         this.material = material;
         this.permissions = permissions;
         this.stack = stack;
         this.slot = slot;
         this.page = page;
         this.guiName = guiName;
         this.lore = lore;
         this.customLore = customLore;
         this.suffix = suffix == null ? "" : suffix;
      }
   }
}
