import java.io.File;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.logging.Level;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.java.JavaPlugin;

public final class SakuraZSuite extends JavaPlugin implements Listener {
   private final List<SakuraZSuiteModule> modules = new ArrayList<>();
   private boolean modulesStarted;
   private boolean legacyOwnerJoinMigrationAttempted;
   private Throwable startupFailure;
   private SakuraZBan ban;
   private SakuraZChristmas christmas;
   private SakuraZKits kits;
   private IceCurrencies currencies;
   private Conflips conflips;
   private PlaytimeShards playtimeShards;
   private SakuraZSpawner spawner;
   private IceHomes homes;
   private SakuraZManager manager;
   private SakuraZRedeem redeem;
   private SakuraZRanks ranks;
   private IceRTP rtp;
   private SakuraZSpawn spawn;
   private IceTPA tpa;
   private SakuraZTeam team;
   private SakuraZFriends friends;
   private PrivateMessages privateMessages;
   private SakuraZStats stats;
   private SakuraZRTPQueue rtpQueue;
   private SakuraZWorldRules worldRules;
   private BlockBreakable blockBreakable;
   private JoinMessage joinMessage;
   private ChatMentions chatMentions;
   private Worth worth;
   private NightVision nightVision;
   private SakuraZVanish vanish;
   private SakuraZScoreboard scoreboard;
   private SettingsBehavior settingsBehavior;
   private YamlConfiguration coreConfig;
   private YamlConfiguration settingsConfig;
   private PlayerSettingsStore playerSettings;
   private PlayerDataStore playerDataStore;

   public void onLoad() {
      try {
         this.migrateLegacyPluginDataFolder();
         this.ban = this.add(new SakuraZBan(this));
         this.christmas = this.add(new SakuraZChristmas(this));
         this.kits = this.add(new SakuraZKits(this));
         this.spawner = this.add(new SakuraZSpawner(this));
         this.currencies = this.add(new IceCurrencies(this));
         this.conflips = this.add(new Conflips(this, this.currencies));
         this.playtimeShards = this.add(new PlaytimeShards(this));
         this.homes = this.add(new IceHomes(this));
         this.manager = this.add(new SakuraZManager(this));
         this.redeem = this.add(new SakuraZRedeem(this));
         this.ranks = this.add(new SakuraZRanks(this));
         this.rtp = this.add(new IceRTP(this));
         this.spawn = this.add(new SakuraZSpawn(this));
         this.tpa = this.add(new IceTPA(this));
         this.team = this.add(new SakuraZTeam(this));
         this.friends = this.add(new SakuraZFriends(this));
         this.privateMessages = this.add(new PrivateMessages(this));
         this.stats = this.add(new SakuraZStats(this));
         this.rtpQueue = this.add(new SakuraZRTPQueue(this));
         this.worldRules = this.add(new SakuraZWorldRules(this));
         this.blockBreakable = this.add(new BlockBreakable(this));
         this.joinMessage = this.add(new JoinMessage(this));
         this.chatMentions = new ChatMentions(this);
         this.worth = this.add(new Worth(this));
         this.nightVision = this.add(new NightVision(this));
         this.vanish = this.add(new SakuraZVanish(this));
         this.scoreboard = this.add(new SakuraZScoreboard(this));
         this.migrateZoneConfigurations();
         this.currencies.onLoad();
         this.worldRules.onLoad();
      } catch (RuntimeException | LinkageError var3) {
         this.startupFailure = var3;
         this.getLogger().log(Level.SEVERE, "Could not initialize SakuraMainEconomy modules; verify required dependencies.", var3);
      }

      if (this.startupFailure == null) {
         try {
            this.settingsConfig = SuiteModuleConfig.load(this, "Settings");
            this.playerSettings = new PlayerSettingsStore(this);
            SuitePauseMenu.install(this, this.settingsConfig);
         } catch (IOException | RuntimeException var2) {
            this.getLogger().log(Level.SEVERE, "Could not install the Ice MainMenu pause-screen dialog.", var2);
         }
      }
   }

   public void onEnable() {
      if (this.startupFailure != null) {
         this.disableSuite("Module initialization failed; see the earlier error.");
      } else {
         try {
            this.playerDataStore = new PlayerDataStore(this.getModuleDataFolder("Data").toPath().resolve("data.db"));
         } catch (IOException | SQLException var2) {
            this.getLogger().log(Level.SEVERE, "Could not initialize Modules/Data/data.db; SakuraMainEconomy will not start.", var2);
            this.getServer().getPluginManager().disablePlugin(this);
            return;
         }

         this.currencies.registerVaultEconomy();
         this.coreConfig = SuiteModuleConfig.load(this, "Core");
         PluginCommand var1 = Objects.requireNonNull(this.getCommand("sakurazsuite"), "Missing sakurazsuite command in plugin.yml");
         var1.setExecutor(this);
         Objects.requireNonNull(this.getCommand("settings"), "Missing settings command in plugin.yml").setExecutor(this);
         this.conflips.registerCommands();
         new SuiteGuiDefaults(this);
         this.getServer().getPluginManager().registerEvents(this, this);
         this.settingsBehavior = new SettingsBehavior(this);
         this.settingsBehavior.start();
         this.getServer().getScheduler().runTask(this, this::startModules);
      }
   }

   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var2.getName().equalsIgnoreCase("settings")) {
         if (var1 instanceof Player var5) {
            SuitePauseMenu.showSettings(this, var5);
            return true;
         } else {
            var1.sendMessage("Only players can open the settings dialog.");
            return true;
         }
      } else {
         return !var2.getName().equalsIgnoreCase("sakurazsuite") ? false : this.handleReload(var1, var4);
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void onEcoReload(PlayerCommandPreprocessEvent var1) {
      if (this.isEcoReload(var1.getMessage())) {
         var1.setCancelled(true);
         this.handleReload(var1.getPlayer(), new String[]{"reload"});
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void onEcoReload(ServerCommandEvent var1) {
      if (this.isEcoReload(var1.getCommand())) {
         var1.setCancelled(true);
         this.handleReload(var1.getSender(), new String[]{"reload"});
      }
   }

   private boolean isEcoReload(String var1) {
      String var2 = var1.strip();
      if (var2.startsWith("/")) {
         var2 = var2.substring(1).stripLeading();
      }

      String[] var3 = var2.split("\\s+");
      return var3.length == 2 && var3[0].equalsIgnoreCase("eco") && var3[1].equalsIgnoreCase("reload");
   }

   private boolean handleReload(CommandSender var1, String[] var2) {
      if (!var1.hasPermission("sakurazsuite.admin")) {
         this.sendMessage(var1, "no-permission");
         return true;
      }

      if (var2.length != 1 || !var2[0].equalsIgnoreCase("reload")) {
         this.sendMessage(var1, "usage");
         return true;
      }

      if (!this.modulesStarted) {
         this.sendMessage(var1, "modules-not-ready");
         return true;
      }

      for (Player player : this.getServer().getOnlinePlayers()) {
         if (player.getOpenInventory() != null
            && player.getOpenInventory().getTopInventory() != null
            && player.getOpenInventory().getTopInventory().getType() != org.bukkit.event.inventory.InventoryType.CRAFTING) {
            player.closeInventory();
         }
      }

      try {
         this.coreConfig = SuiteModuleConfig.load(this, "Core");
      } catch (RuntimeException var9) {
         this.getLogger().log(Level.SEVERE, "Could not reload SakuraMainEconomy root config.yml.", var9);
         this.sendMessage(var1, "root-config-reload-failed");
         return true;
      }

      ArrayList var3 = new ArrayList();

      for (SakuraZSuiteModule var5 : List.of(
         this.ban,
         this.christmas,
         this.kits,
         this.spawner,
         this.currencies,
         this.conflips,
         this.playtimeShards,
         this.worth,
         this.homes,
         this.ranks,
         this.rtp,
         this.rtpQueue,
         this.spawn,
         this.tpa,
         this.team,
         this.friends,
         this.privateMessages,
         this.stats,
         this.manager,
         this.redeem,
         this.worldRules,
         this.blockBreakable,
         this.joinMessage,
         this.nightVision,
         this.vanish,
         this.scoreboard
      )) {
         try {
            var5.reloadModuleConfig();
         } catch (RuntimeException | LinkageError var8) {
            var3.add(var5.moduleName());
            this.getLogger().log(Level.SEVERE, "Could not reload " + var5.moduleName() + " configuration.", var8);
         }
      }

      try {
         YamlConfiguration var10 = SuiteModuleConfig.load(this, "Settings");
         SuitePauseMenu.install(this, var10);
         this.settingsConfig = var10;
         if (this.scoreboard != null) {
            this.scoreboard.refreshPlayers();
         }
      } catch (IOException | RuntimeException var7) {
         var3.add("Settings");
         this.getLogger().log(Level.SEVERE, "Could not reload Settings configuration.", var7);
      }

      int var11 = this.modules.size() + 1;
      int var12 = var11 - var3.size();
      if (var3.isEmpty()) {
         this.sendMessage(var1, "reload-success", "count", String.valueOf(var11));
      } else {
         this.sendMessage(var1, "reload-partial", "count", String.valueOf(var12), "failed", String.join(", ", var3));
      }

      return true;
   }

   private void sendMessage(CommandSender var1, String var2, String... var3) {
      String var4 = Objects.requireNonNull(this.coreConfig.getString("messages." + var2), "Missing configured message: " + var2);

      for (byte var5 = 0; var5 + 1 < var3.length; var5 += 2) {
         var4 = var4.replace("{" + var3[var5] + "}", var3[var5 + 1]);
      }

      var1.sendMessage(CurrencyMessages.colors(var4));
   }

   @EventHandler
   public void onServerLoad(ServerLoadEvent var1) {
      this.startModules();
   }

   private void startModules() {
      if (!this.modulesStarted) {
         this.modulesStarted = true;

         for (SakuraZSuiteModule var2 : List.of(
            this.ban,
            this.christmas,
            this.kits,
            this.spawner,
            this.currencies,
            this.conflips,
            this.playtimeShards,
            this.worth,
            this.homes,
            this.ranks,
            this.rtp,
            this.rtpQueue,
            this.spawn,
            this.tpa,
            this.team,
            this.friends,
            this.stats,
            this.manager,
            this.redeem,
            this.worldRules,
            this.blockBreakable,
            this.joinMessage,
            this.nightVision,
            this.vanish,
            this.scoreboard
         )) {
            if (!this.isEnabled()) {
               return;
            }

            try {
               var2.enable();
            } catch (RuntimeException | LinkageError var4) {
               this.getLogger().log(Level.SEVERE, "SakuraMainEconomy module " + var2.moduleName() + " failed to start.", var4);
               this.getServer().getPluginManager().disablePlugin(this);
               return;
            }
         }

         this.syncDatabaseFromModules();
         this.chatMentions.register();
         if (this.settingsBehavior != null) {
            this.settingsBehavior.refresh();
         }

         this.getLogger().info("Enabled all " + this.modules.size() + " SakuraMainEconomy modules.");
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void syncPlayerDataOnJoin(PlayerJoinEvent var1) {
      if (this.playerDataStore != null && this.modulesStarted) {
         Player var2 = var1.getPlayer();
         UUID var3 = var2.getUniqueId();

         try {
            this.playerDataStore.updateUsername(var3, var2.getName());
            PlayerDataStore.CurrencyBalance var4 = this.currencies.dataBalance(var3);
            this.playerDataStore.syncCurrencyBalance(var3, var4.money(), var4.shards());
            this.playerDataStore.syncCandyBalance(var3, this.christmas.getCandyBalance(var3));
            this.playerDataStore.replaceHomes(var3, this.homes.dataHomes(var3));
         } catch (SQLException var5) {
            this.getLogger().log(Level.SEVERE, "Could not refresh Modules/Data/data.db for " + var3, var5);
         }
      }
   }

   private void syncDatabaseFromModules() {
      try {
         this.playerDataStore.syncCurrencyBalances(this.currencies.dataBalanceSnapshot());
         this.playerDataStore.syncCandyBalances(this.christmas.candyBalanceSnapshot());
         this.playerDataStore.replaceHomeSnapshot(this.homes.dataHomeSnapshot());

         for (OfflinePlayer var4 : this.getServer().getOfflinePlayers()) {
            if (var4.getName() != null) {
               this.playerDataStore.updateUsername(var4.getUniqueId(), var4.getName());
            }
         }
      } catch (SQLException var5) {
         this.getLogger().log(Level.SEVERE, "Could not import existing player data into Modules/Data/data.db.", var5);
      }
   }

   public void onDisable() {
      if (this.settingsBehavior != null) {
         this.settingsBehavior.stop();
      }

      for (int var1 = this.modules.size() - 1; var1 >= 0; var1--) {
         SakuraZSuiteModule var2 = this.modules.get(var1);

         try {
            var2.disable();
         } catch (RuntimeException | LinkageError var5) {
            this.getLogger().log(Level.SEVERE, "Could not stop SakuraMainEconomy module " + var2.moduleName() + ".", var5);
         }
      }

      if (this.playerDataStore != null) {
         try {
            this.playerDataStore.close();
         } catch (SQLException var4) {
            this.getLogger().log(Level.SEVERE, "Could not close Modules/Data/data.db cleanly.", var4);
         }

         this.playerDataStore = null;
      }
   }

   private <T extends SakuraZSuiteModule> T add(T var1) {
      this.modules.add(var1);
      return (T)var1;
   }

   private void migrateLegacyPluginDataFolder() {
      Path var1 = this.getDataFolder().toPath().toAbsolutePath().normalize();
      Path var2 = var1.resolveSibling("SakuraZSuite");
      if (Files.isDirectory(var2) && !var2.equals(var1)) {
         int var3 = 0;
         int var4 = 0;

         try (Stream<Path> var5 = Files.walk(var2)) {
            for (Path var7 : var5.filter(var0 -> Files.isRegularFile(var0)).toList()) {
               Path var8 = var1.resolve(var2.relativize(var7)).normalize();
               if (!var8.startsWith(var1)) {
                  throw new IOException("Legacy plugin data path escaped the destination folder: " + var7);
               }

               if (Files.exists(var8)) {
                  var4++;
               } else {
                  Files.createDirectories(var8.getParent());

                  try {
                     Files.copy(var7, var8, StandardCopyOption.COPY_ATTRIBUTES);
                     var3++;
                  } catch (FileAlreadyExistsException var11) {
                     var4++;
                  }
               }
            }
         } catch (IOException var13) {
            throw new IllegalStateException("Could not migrate data from " + var2 + " to " + var1 + "; the original data was left untouched.", var13);
         }

         this.getLogger()
            .info(
               "Migrated "
                  + var3
                  + " data file(s) from the legacy SakuraZSuite folder"
                  + (var4 == 0 ? "." : "; preserved " + var4 + " existing destination file(s) without overwriting.")
            );
      }
   }

   SearchSignGui searchSignGui() {
      return this.currencies.searchSignGui();
   }

   SakuraZSpawner sakuraZSpawner() {
      return this.spawner;
   }

   IceCurrencies currencies() {
      return this.currencies;
   }

   public long getShardMineResetSecondsRemaining() {
      return this.currencies == null ? -1L : this.currencies.getShardMineResetSecondsRemaining();
   }

   PlayerDataStore playerDataStore() {
      return Objects.requireNonNull(this.playerDataStore, "Player data database is not available.");
   }

   YamlConfiguration settingsConfig() {
      return this.settingsConfig;
   }

   PlayerSettingsStore playerSettings() {
      return Objects.requireNonNull(this.playerSettings, "Settings store is not available.");
   }

   String playerSetting(UUID var1, String var2, String var3) {
      PlayerSettingsStore var4 = this.playerSettings();
      String var5 = var4.get(var1, "preferences." + var2, null);
      if (var5 != null) {
         if (var2.equals("chat.private-message")) {
            return switch (var5.toUpperCase(Locale.ROOT)) {
               case "EVERYONE", "FRIENDS_FOLLOWED", "ON", "TRUE" -> "ON";
               case "OFF", "FALSE" -> "OFF";
               default -> var5;
            };
         } else {
            return var5;
         }
      } else if (var2.startsWith("scoreboard.")) {
         String var6 = var2.substring("scoreboard.".length());
         if (var6.equals("show-deaths-duplicate")) {
            var6 = "show-deaths";
         }

         return var4.get(var1, "preferences.privacy." + var6, var3);
      } else {
         return var3;
      }
   }

   String settingStorageKey(String var1, String var2) {
      String var3 = var1.equals("scoreboard") && var2.equals("show-deaths-duplicate") ? "show-deaths" : var2;
      return var1 + "." + var3;
   }

   boolean playerSettingEnabled(UUID var1, String var2, boolean var3) {
      String var4 = this.playerSetting(var1, var2, var3 ? "ON" : "OFF");
      return var4.equalsIgnoreCase("ON") || var4.equalsIgnoreCase("TRUE");
   }

   boolean isPlayerVanished(Player player) {
      return this.vanish != null && this.vanish.isVanished(player);
   }

   boolean managesSettingsPreference(String var1, String var2) {
      return var1.equals("privacy") && Set.of("teleport-requests", "teleport-here-requests", "allow-payments").contains(var2)
         || var1.equals("general") && var2.equals("tp-auto");
   }

   String managedSettingsPreference(UUID var1, String var2, String var3) {
      if (var2.equals("privacy") && Set.of("teleport-requests", "teleport-here-requests").contains(var3)) {
         return this.tpa == null ? null : this.tpa.settingsValue(var1, var3);
      } else if (var2.equals("privacy") && var3.equals("allow-payments")) {
         return this.currencies != null && this.currencies.moneyPaymentsEnabled(var1) ? "ON" : "OFF";
      } else if (var2.equals("general") && var3.equals("tp-auto")) {
         return this.tpa == null ? null : this.tpa.settingsValue(var1, var3);
      } else {
         return null;
      }
   }

   boolean setManagedSettingsPreference(Player var1, String var2, String var3, String var4) {
      boolean var5 = var4.equalsIgnoreCase("ON") || var4.equalsIgnoreCase("TRUE");
      if (var2.equals("privacy") && Set.of("teleport-requests", "teleport-here-requests").contains(var3)) {
         return this.tpa != null && this.tpa.setSettingsValue(var1, var3, var5);
      } else if (var2.equals("privacy") && var3.equals("allow-payments")) {
         return this.currencies != null && this.currencies.setMoneyPaymentsEnabled(var1, var5);
      } else {
         return var2.equals("general") && var3.equals("tp-auto") ? this.tpa != null && this.tpa.setSettingsValue(var1, var3, var5) : false;
      }
   }

   void applyPlayerSetting(Player var1, String var2, String var3, String var4) {
      if (var2.equals("scoreboard") && var3.equals("scoreboard") && this.scoreboard != null) {
         this.scoreboard.applyMode(var1);
      }

      if (var2.equals("visuals") && var3.equals("night-vision") && this.nightVision != null) {
         this.nightVision.applySettingsValue(var1, var4.equalsIgnoreCase("ON"));
      }

      if (var2.equals("visuals") && var3.equals("worth-display")) {
         var1.updateInventory();
      }

      if (this.settingsBehavior != null) {
         this.settingsBehavior.refresh();
      }
   }

   public boolean isFriendsConnection(UUID var1, UUID var2) {
      return this.friends != null && this.friends.isConnection(var1, var2);
   }

   public boolean canReceiveFriendMessage(UUID var1, UUID var2) {
      return this.playerSettingEnabled(var1, "chat.private-message", true) && (this.friends == null || this.friends.canReceiveDirectMessage(var1, var2));
   }

   public boolean canReceiveFriendTransactions(UUID var1, UUID var2) {
      return this.friends == null || this.friends.canReceiveTransactions(var1, var2);
   }

   public boolean canReceiveFriendActivity(UUID var1, UUID var2) {
      return this.friends == null || this.friends.canReceiveActivity(var1, var2);
   }

   public boolean canReceiveFriendPayment(UUID var1, UUID var2) {
      return this.friends == null || this.friends.canReceivePayments(var1, var2);
   }

   public boolean canReceiveFriendTpaRequests(UUID var1, UUID var2, boolean var3) {
      return this.friends == null ? var3 : this.friends.canReceiveTpaRequests(var1, var2, var3);
   }

   public boolean autoAcceptFriendTpa(UUID var1, UUID var2, boolean var3) {
      return this.friends != null && this.friends.autoAcceptTpaFrom(var1, var2, var3);
   }

   public boolean tpaRequestsEnabled(UUID var1) {
      return this.tpa == null || this.tpa.acceptsTpa(var1) || this.tpa.autoAccept(var1);
   }

   public boolean autoAcceptTpa(UUID var1) {
      return this.tpa != null && this.tpa.autoAccept(var1);
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onPlayerAdvancement(PlayerAdvancementDoneEvent var1) {
      Component var2 = var1.message();
      if (var2 != null) {
         var1.message(null);
         this.broadcastPlayerMessage(var1.getPlayer(), var2, "advancement-messages");
      }
   }

   void broadcastPlayerMessage(Player var1, Component var2, String var3) {
      String var4 = "settings-dialog.pages.chat.settings." + var3 + ".default";
      String var5 = this.settingsConfig.getString(var4, "FRIENDS_FOLLOWED");
      UUID var6 = var1.getUniqueId();

      for (Player var8 : this.getServer().getOnlinePlayers()) {
         UUID var9 = var8.getUniqueId();
         String var10 = this.playerSetting(var9, "chat." + var3, var5);

         boolean var11 = switch (var10.toUpperCase(Locale.ROOT)) {
            case "EVERYONE" -> true;
            case "OFF" -> false;
            default -> var9.equals(var6) || this.isFriendsConnection(var9, var6) && this.canReceiveFriendActivity(var9, var6);
         };
         if (var11) {
            var8.sendMessage(var2);
         }
      }
   }

   void registerKitPermissionOption(String var1) {
      String var2 = "kit." + var1;
      if (this.getServer().getPluginManager().getPermission(var2) == null) {
         this.getServer().getPluginManager().addPermission(new Permission(var2, PermissionDefault.FALSE));
      }

      this.ranks.registerPermissionOption(var2);
   }

   private void migrateZoneConfigurations() {
      YamlConfiguration var1 = SuiteModuleConfig.load(this, "Zones");
      String[][] var2 = new String[][]{{"SpawnWorld", "afk-zones"}, {"RTP", "rtp-zone.zones"}, {"RTP", "rtp-zone.selection"}, {"ShardMine", "shardmine.zones"}};
      LinkedHashMap<String, YamlConfiguration> var3 = new LinkedHashMap<>();
      LinkedHashMap<String, List<String>> var4 = new LinkedHashMap<>();
      boolean var5 = false;

      for (String[] var9 : var2) {
         String var10 = var9[0];
         String var11 = var9[1];
         YamlConfiguration var12 = var3.computeIfAbsent(var10, var1x -> SuiteModuleConfig.load(this, var1x));
         if (var12.contains(var11, true)) {
            boolean var13 = this.zoneConfigConflict(var12, var11, var1, var11);
            SuiteModuleConfig.copyPath(var12, var11, var1, var11, false);
            var5 = true;
            if (!var13) {
               var4.computeIfAbsent(var10, var0 -> new ArrayList<>()).add(var11);
            } else {
               this.getLogger()
                  .warning("Kept conflicting legacy zone settings at " + var10 + "/config.yml#" + var11 + "; existing Modules/Zones values were preserved.");
            }
         }
      }

      if (var5) {
         SuiteModuleConfig.save(this, "Zones", var1);

         for (Entry<String, List<String>> var15 : var4.entrySet()) {
            YamlConfiguration var16 = var3.get(var15.getKey());

            for (String var18 : var15.getValue()) {
               var16.set(var18, null);
            }

            SuiteModuleConfig.save(this, var15.getKey(), var16);
         }

         this.getLogger().info("Moved AFK, RTP, and Shard Mine zones into Modules/Zones/config.yml.");
      }
   }

   private boolean zoneConfigConflict(YamlConfiguration var1, String var2, YamlConfiguration var3, String var4) {
      ConfigurationSection var5 = var1.getConfigurationSection(var2);
      if (var5 != null) {
         for (String var7 : var5.getKeys(false)) {
            if (this.zoneConfigConflict(var1, var2 + "." + var7, var3, var4 + "." + var7)) {
               return true;
            }
         }

         return false;
      } else {
         return var3.contains(var4) && !Objects.equals(var1.get(var2), var3.get(var4));
      }
   }

   File getModuleDataFolder(String var1) {
      return new File(new File(this.getDataFolder(), "Modules"), this.configFolderName(var1));
   }

   void migrateLegacyModuleData(String var1) {
      Path var2 = this.getModuleDataFolder(var1).toPath();

      for (Path var4 : List.of(this.getDataFolder().toPath().resolve(var1), this.getDataFolder().toPath().getParent().resolve(var1))) {
         if (Files.isDirectory(var4) && !var4.equals(var2)) {
            try (Stream<Path> var5 = Files.walk(var4)) {
               for (Path var7 : var5.filter(var0 -> Files.isRegularFile(var0)).filter(var2x -> !this.isLegacyConfigFile(var1, var2x)).toList()) {
                  Path var8 = var2.resolve(var4.relativize(var7));
                  if (!Files.exists(var8)) {
                     Files.createDirectories(var8.getParent());
                     Files.copy(var7, var8, StandardCopyOption.COPY_ATTRIBUTES);
                  }
               }
            } catch (IOException var11) {
               throw new IllegalStateException("Could not migrate legacy data for " + var1 + " from " + var4, var11);
            }
         }
      }
   }

   List<String> configModuleNames(String var1) {
      return var1.equals("SakuraZCurrencies")
         ? List.of(
            "Currency",
            "Shop",
            "AuctionHouse",
            "Order",
            "Sell",
            "Combat",
            "EnderChest",
            "Leaderboard",
            "Keyall",
            "ShardItems",
            "ShardMine",
            "Media",
            "Guide",
            "Rules",
            "PlaytimeShards"
         )
         : List.of(this.configFolderName(var1));
   }

   String configFolderName(String var1) {
      return switch (var1) {
         case "SakuraZBan", "SakuraZVanish" -> "Staff";
         case "SakuraZChristmas" -> "Christmas";
         case "SakuraZCurrencies" -> "Currency";
         case "Conflips" -> "Coinflip";
         case "SakuraZHomes" -> "Homes";
         case "SakuraZManager" -> "Manager";
         case "SakuraZRedeem" -> "Redeem";
         case "SakuraZRanks" -> "Ranks";
         case "SakuraZRTP" -> "RTP";
         case "SakuraZRTPQueue" -> "RTPQ";
         case "SakuraZSpawn", "SakuraZWorldRules" -> "SpawnWorld";
         case "SakuraZSpawner" -> "Spawner";
         case "SakuraZTeam" -> "Team";
         case "SakuraZFriends" -> "Friends";
         case "SakuraZTPA" -> "TPA";
         default -> var1;
      };
   }

   private boolean isLegacyConfigFile(String var1, Path var2) {
      String var3 = var2.getFileName().toString().toLowerCase(Locale.ROOT);
      return var3.equals("config.yml")
         ? true
         : var1.equals("SakuraZCurrencies") && Set.of("shops.yml", "auction.yml", "orders.yml", "sell.yml", "sell-prices.yml", "combat.yml").contains(var3);
   }

   void migrateLegacyModuleConfig(String var1) {
      if (var1.equals("Coinflip")) {
         this.migrateLegacyCoinflipConfig();
      }

      if (var1.equals("JoinMessage")) {
         this.migrateOwnerJoinModule();
      }

      if (var1.equals("SakuraZBan")) {
         this.migrateBanModuleToStaff();
      }

      File var2 = new File(this.getModuleDataFolder(var1), "config.yml");
      if (!var2.isFile()) {
         YamlConfiguration var3 = new YamlConfiguration();

         boolean var4 = switch (var1) {
            case "Core" -> this.migrateWholeFile(new File(this.getDataFolder(), "config.yml"), var3);
            case "Currency", "Shop", "AuctionHouse", "Order", "Sell", "Combat", "EnderChest", "Leaderboard", "Keyall", "ShardItems", "ShardMine", "Media", "Guide", "Rules", "PlaytimeShards" -> this.migrateCurrencyModule(
               var1, var3
            );
            case "SpawnWorld" -> this.migrateSpawnWorld(var3);
            default -> {
               String var7 = this.legacyModuleName(var1);
               File var8 = this.legacyConfigFile(var7);
               boolean var9 = this.migrateWholeFile(var8, var3);
               if (var1.equals("RTPQ") && !var9) {
                  var9 = this.migrateWholeFile(new File(this.getDataFolder().getParentFile(), "RTPQueue/config.yml"), var3);
               }

               yield var9;
            }
         };
         if (var4) {
            SuiteModuleConfig.save(this, var1, var3);
         }
      }
   }

   private void migrateLegacyCoinflipConfig() {
      Path legacyFolder = this.getDataFolder().toPath().resolve("Modules").resolve("Conflips");
      Path coinflipFolder = this.getModuleDataFolder("Conflips").toPath();
      int migratedFiles = 0;
      for (String fileName : List.of("config.yml", "message.yml")) {
         Path source = legacyFolder.resolve(fileName);
         Path destination = coinflipFolder.resolve(fileName);
         if (!Files.isRegularFile(source) || Files.exists(destination)) {
            continue;
         }

         try {
            Files.createDirectories(destination.getParent());
            Files.copy(source, destination, StandardCopyOption.COPY_ATTRIBUTES);
            migratedFiles++;
         } catch (IOException exception) {
            throw new IllegalStateException("Could not migrate Modules/Conflips/" + fileName + " to Modules/Coinflip.", exception);
         }
      }

      if (migratedFiles > 0) {
         this.getLogger().info("Copied " + migratedFiles + " Conflips configuration file(s) to Modules/Coinflip.");
      }
   }

   private void migrateOwnerJoinModule() {
      if (this.legacyOwnerJoinMigrationAttempted) {
         return;
      }

      this.legacyOwnerJoinMigrationAttempted = true;
      Path legacyFolder = this.getDataFolder().toPath().resolve("Modules").resolve("OwnerJoin");
      if (!Files.isDirectory(legacyFolder)) {
         return;
      }

      Path newFolder = this.getDataFolder().toPath().resolve("Modules").resolve("JoinMessage");
      int migratedFiles = 0;
      try (Stream<Path> files = Files.walk(legacyFolder)) {
         for (Path source : files.filter(Files::isRegularFile).toList()) {
            Path destination = newFolder.resolve(legacyFolder.relativize(source));
            if (Files.exists(destination)) {
               this.getLogger().info(
                  "Kept existing Modules/JoinMessage/" + legacyFolder.relativize(source) + "; legacy Modules/OwnerJoin file was not overwritten."
               );
               continue;
            }

            Files.createDirectories(destination.getParent());
            Files.copy(source, destination, StandardCopyOption.COPY_ATTRIBUTES);
            migratedFiles++;
         }
      } catch (IOException exception) {
         throw new IllegalStateException("Could not migrate Modules/OwnerJoin data to Modules/JoinMessage.", exception);
      }

      if (migratedFiles > 0) {
         this.getLogger().info("Copied " + migratedFiles + " file(s) from Modules/OwnerJoin to Modules/JoinMessage.");
      }
   }

   private void migrateBanModuleToStaff() {
      Path var1 = this.getDataFolder().toPath().resolve("Modules").resolve("Ban");
      if (Files.isDirectory(var1)) {
         Path var2 = this.getDataFolder().toPath().resolve("Modules").resolve("Staff");
         int var3 = 0;

         try (Stream<Path> var4 = Files.walk(var1)) {
            for (Path var6 : var4.filter(Files::isRegularFile).toList()) {
               Path var7 = var2.resolve(var1.relativize(var6));
               if (Files.exists(var7)) {
                  this.getLogger().warning("Kept legacy Modules/Ban/" + var1.relativize(var6) + " because the corresponding Modules/Staff file already exists.");
               } else {
                  Files.createDirectories(var7.getParent());
                  Files.move(var6, var7);
                  var3++;
               }
            }
         } catch (IOException var9) {
            throw new IllegalStateException("Could not migrate Modules/Ban data to Modules/Staff.", var9);
         }

         if (var3 > 0) {
            this.getLogger().info("Migrated " + var3 + " file(s) from Modules/Ban to Modules/Staff.");
         }
      }
   }

   private boolean migrateSpawnWorld(YamlConfiguration var1) {
      boolean var2 = false;
      File var3 = new File(this.getDataFolder().getParentFile(), "SakuraZSpawn/config.yml");
      var2 |= this.migrateWholeFile(var3, var1);
      var2 |= this.migrateWholeFile(new File(new File(this.getDataFolder(), "SakuraZSpawn"), "config.yml"), var1);
      File var4 = new File(new File(this.getDataFolder(), "SakuraZWorldRules"), "config.yml");
      var2 |= this.migrateWorldRulesFile(var4, var1);
      File var5 = new File(this.getDataFolder().getParentFile(), "SakuraZWorldRules/config.yml");
      return var2 | this.migrateWorldRulesFile(var5, var1);
   }

   private boolean migrateWorldRulesFile(File var1, YamlConfiguration var2) {
      if (!var1.isFile()) {
         return false;
      }

      YamlConfiguration var3 = SuiteModuleConfig.loadFile(var1);

      for (String var5 : var3.getKeys(false)) {
         if (!var5.equals("gui") && !var5.equals("messages")) {
            SuiteModuleConfig.copyPath(var3, var5, var2, var5, false);
         }
      }

      return true;
   }

   private boolean migrateCurrencyModule(String var1, YamlConfiguration var2) {
      File var3 = this.legacyCurrencyFile("config.yml");
      boolean var4 = false;
      if (var3.isFile()) {
         var4 |= this.copyCurrencyModule(SuiteModuleConfig.loadFile(var3), var1, var2);
      }
      String var5 = switch (var1) {
         case "Shop" -> "shops.yml";
         case "AuctionHouse" -> "auction.yml";
         case "Order" -> "orders.yml";
         case "Combat" -> "combat.yml";
         default -> null;
      };
      if (var5 != null) {
         var4 |= this.migrateWholeFile(this.legacyCurrencyFile(var5), var2);
      }

      if (var1.equals("Sell")) {
         var4 |= this.migrateWholeFile(this.legacyCurrencyFile("sell.yml"), var2);
         File var9 = this.legacyCurrencyFile("sell-prices.yml");
         if (var9.isFile()) {
            YamlConfiguration var10 = SuiteModuleConfig.loadFile(var9);
            SuiteModuleConfig.copyPath(var10, "prices", var2, "prices", false);
            var4 = true;
         }
      }

      if (var1.equals("EnderChest")) {
         var4 |= this.migrateEnderChestFrom(new File(new File(this.getDataFolder(), "SakuraZWorldRules"), "config.yml"), var2);
         var4 |= this.migrateEnderChestFrom(new File(this.getDataFolder().getParentFile(), "SakuraZWorldRules/config.yml"), var2);
      }

      return var4;
   }

   private boolean copyCurrencyModule(YamlConfiguration var1, String var2, YamlConfiguration var3) {
      if (var2.equals("Currency")) {
         Set var8 = Set.of("media", "guide", "rules", "leaderboard", "legacy-gui", "keyall", "shard-items", "shardmine", "playtime-shards", "gui");

         for (String var11 : List.of("discord", "amount-format", "currency-labels")) {
            SuiteModuleConfig.copyPath(var1, var11, var3, var11, false);
         }

         ConfigurationSection var10 = var1.getConfigurationSection("messages");
         if (var10 != null) {
            for (String var7 : var10.getKeys(false)) {
               if (!var7.equalsIgnoreCase("enderchest-open-failed")) {
                  SuiteModuleConfig.copyPath(var1, "messages." + var7, var3, "messages." + var7, false);
               }
            }
         }

         for (String var14 : var1.getKeys(false)) {
            if (!var8.contains(var14) && !var14.equals("messages")) {
               SuiteModuleConfig.copyPath(var1, var14, var3, var14, false);
            }
         }

         return !var3.getKeys(true).isEmpty();
      } else {
         if (var2.equals("EnderChest")) {
            SuiteModuleConfig.copyPath(var1, "gui.enderchest-title", var3, "gui.enderchest-title", false);
            SuiteModuleConfig.copyPath(var1, "messages.enderchest-open-failed", var3, "messages.enderchest-open-failed", false);
            return var3.contains("gui.enderchest-title") || var3.contains("messages.enderchest-open-failed");
         }

         String var4 = switch (var2) {
            case "Media" -> "media";
            case "Guide" -> "guide";
            case "Rules" -> "rules";
            case "Leaderboard" -> "leaderboard";
            case "Keyall" -> "keyall";
            case "ShardItems" -> "shard-items";
            case "ShardMine" -> "shardmine";
            case "PlaytimeShards" -> "playtime-shards";
            default -> null;
         };
         if (var4 != null) {
            SuiteModuleConfig.copyPath(var1, var4, var3, var4, false);
         }

         if (var2.equals("Leaderboard")) {
            SuiteModuleConfig.copyPath(var1, "legacy-gui", var3, "legacy-gui", false);
         }

         return var4 != null && var3.contains(var4);
      }
   }

   private boolean migrateEnderChestFrom(File var1, YamlConfiguration var2) {
      if (!var1.isFile()) {
         return false;
      }

      YamlConfiguration var3 = SuiteModuleConfig.loadFile(var1);
      SuiteModuleConfig.copyPath(var3, "gui.enderchest-title", var2, "gui.enderchest-title", false);
      SuiteModuleConfig.copyPath(var3, "messages.enderchest-open-failed", var2, "messages.enderchest-open-failed", false);
      return var2.contains("gui.enderchest-title") || var2.contains("messages.enderchest-open-failed");
   }

   private boolean migrateWholeFile(File var1, YamlConfiguration var2) {
      if (!var1.isFile()) {
         return false;
      }

      SuiteModuleConfig.merge(var2, SuiteModuleConfig.loadFile(var1));
      return true;
   }

   private File legacyConfigFile(String var1) {
      File var2 = new File(new File(this.getDataFolder(), var1), "config.yml");
      return var2.isFile() ? var2 : new File(new File(this.getDataFolder().getParentFile(), var1), "config.yml");
   }

   private File legacyCurrencyFile(String var1) {
      File var2 = new File(new File(this.getDataFolder(), "SakuraZCurrencies"), var1);
      return var2.isFile() ? var2 : new File(new File(this.getDataFolder().getParentFile(), "SakuraZCurrencies"), var1);
   }

   private String legacyModuleName(String var1) {
      return switch (var1) {
         case "Ban" -> "SakuraZBan";
         case "Christmas" -> "SakuraZChristmas";
         case "Homes" -> "SakuraZHomes";
         case "Manager" -> "SakuraZManager";
         case "Ranks" -> "SakuraZRanks";
         case "RTP" -> "SakuraZRTP";
         case "RTPQ" -> "SakuraZRTPQueue";
         case "SpawnWorld" -> "SakuraZSpawn";
         case "Spawner" -> "SakuraZSpawner";
         case "Team" -> "SakuraZTeam";
         case "Friends" -> "SakuraZFriends";
         case "TPA" -> "SakuraZTPA";
         default -> var1;
      };
   }

   boolean isModuleEnabled(String var1) {
      return this.modules.stream().anyMatch(var1x -> var1x.moduleName().equals(var1) && var1x.isEnabled());
   }

   SakuraZSuiteModule module(String var1) {
      return this.modules.stream().filter(var1x -> var1x.moduleName().equals(var1)).findFirst().orElse(null);
   }

   void disableSuite(String var1) {
      this.getLogger().severe("Disabling Suite: " + var1);
      this.getServer().getPluginManager().disablePlugin(this);
   }
}
