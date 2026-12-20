import com.google.gson.JsonParseException;
import io.papermc.paper.datacomponent.DataComponentType;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction;
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry.Builder;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback.Options;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.generator.WorldInfo;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.Plugin;

public final class SakuraZManager extends SakuraZSuiteModule implements Listener, TabCompleter {
   private static final int INVENTORY_SIZE = 54;
   private static final int PLAYER_LIST_SIZE = 54;
   private static final int SELECTOR_SIZE = 27;
   private static final int MANAGEMENT_DEFAULT_SIZE = 27;
   private static final int PLAYER_SLOTS = 45;
   private static final int PLAYER_PREVIOUS_SLOT = 45;
   private static final int PLAYER_NEXT_SLOT = 53;
   private static final int RANK_SLOTS = 45;
   private static final int PERMISSION_SLOTS = 45;
   private static final int PREVIOUS_SLOT = 45;
   private static final int NEXT_SLOT = 53;
   private static final int SELECTOR_PLAYER_SLOT = 11;
   private static final int SELECTOR_RANK_SLOT = 15;
   private static final int PLAYER_LIST_BACK_SLOT = 46;
   private static final String CODE_ACCESS_PERMISSION = "code-access";
   private static final String RANK_MANAGER_PERMISSION = "rank-manager";
   private static final String PLAYER_MANAGER_PERMISSION = "manager-access";
   private static final int MONEY_SLOT = 10;
   private static final int SHARD_SLOT = 12;
   private static final int CANDY_SLOT = 15;
   private static final int INVENTORY_SLOT = 14;
   private static final int ENDER_CHEST_SLOT = 16;
   private static final int RANK_SLOT = 18;
   private static final int HOMES_SLOT = 20;
   private static final int BACK_SLOT = 22;
   private static final int HOME_PAGE_SIZE = 45;
   private static final int HOME_PREVIOUS_SLOT = 45;
   private static final int HOME_BACK_SLOT = 49;
   private static final int HOME_NEXT_SLOT = 53;
   private static final int RANK_BACK_SLOT = 49;
   private static final int INVENTORY_EDITOR_BACK_SLOT = 53;
   private static final String ADMIN_PERMISSION = "sakurazmanager.admin";
   private static final String MANAGERACCESS_PERMISSION = "manageraccess";
   private static final Pattern HEX_COLOR = Pattern.compile("&#([A-Fa-f0-9]{6})");
   private static final Pattern CURRENCY_AMOUNT = Pattern.compile("([0-9]+(?:\\.[0-9]{1,2})?)([kKmMbBtT]?)");
   private DateTimeFormatter lastSeenFormat;
   private Plugin fastLogin;
   private Object fastLoginStorage;
   private Method loadFastLoginProfile;
   private Method getFastLoginStatus;
   private SakuraZSuiteModule sakuraZRanksPlugin;
   private Method getSakuraRanks;
   private Method getSakuraAssignedRanks;
   private Method assignSakuraRank;
   private Method assignSakuraTemporaryRank;
   private Method removeSakuraRank;
   private Method getSakuraRankPermissionOptions;
   private Method toggleSakuraRankPermission;
   private SakuraZSuiteModule currencies;
   private Method getManagerBalance;
   private Method adjustManagerBalance;
   private SakuraZSuiteModule sakuraZChristmasPlugin;
   private Method getCandyBalance;
   private Method setCandyBalance;
   private final Map<UUID, SakuraZManager.PlayerInventorySession> inventorySessions = new HashMap<>();
   private final Map<UUID, String> accountTypeCache = new HashMap<>();
   private final Map<UUID, Long> lastPlayedCache = new HashMap<>();
   private List<UUID> playerIndexCache;
   private volatile Map<UUID, String> playerNameCache = Map.of();
   private boolean playerIndexLoading;
   private final Set<UUID> accountLookupsInProgress = new HashSet<>();
   private final Set<UUID> rankUpdatesInProgress = new HashSet<>();
   private final Set<String> rankPermissionUpdatesInProgress = new HashSet<>();

   public SakuraZManager(SakuraZSuite var1) {
      super(var1, "SakuraZManager");
   }

   @Override
   public void onEnable() {
      this.saveDefaultConfig();
      addRankConfigDefaults(this.getConfig());
      validateManagementSlots(this.getConfig());
      validateHomeManagerConfig(this.getConfig());
      validateCurrencyDialogSlots(this.getConfig());
      validateManagerNavigationConfig(this.getConfig());
      validateRankMenuConfig(this.getConfig());

      try {
         this.lastSeenFormat = DateTimeFormatter.ofPattern(this.getConfig().getString("gui.player.last-seen.format", "yyyy-MM-dd HH:mm"));
      } catch (IllegalArgumentException var4) {
         throw new IllegalStateException("Invalid gui.player.last-seen.format in config.yml.", var4);
      }

      this.initializeFastLogin();
      this.initializeSakuraZRanks();
      this.initializeCurrencies();
      this.initializeCandy();
      this.material("gui.items.player.material");
      this.material("gui.items.previous.material");
      this.material("gui.items.next.material");
      this.material("gui.items.empty.material");
      this.material("gui.management.items.ranks.material");
      this.material("gui.management.items.homes.material", defaultManagementMaterial("homes"));
      this.material("gui.selector.items.player.material", "CHEST");
      this.material("gui.selector.items.ranks.material", "BOOKSHELF");
      this.material("gui.selector.items.codes.material", "EMERALD");
      this.material("gui.items.back-to-selector.material", "ARROW");
      this.material("gui.ranks.items.group.assigned-material");
      this.material("gui.ranks.items.group.unassigned-material");
      this.material("gui.ranks.items.group.conditional-material");
      this.material("gui.ranks.items.previous.material");
      this.material("gui.ranks.items.next.material");
      this.material("gui.ranks.items.back.material");
      this.material("gui.ranks.items.empty.material");
      validateRankPermissionMaterials(this.getConfig());
      PluginCommand var1 = this.getCommand("manager");
      if (var1 == null) {
         throw new IllegalStateException("The manager command is missing from plugin.yml.");
      }

      var1.setExecutor(this);
      PluginCommand var2 = this.getCommand("srank");
      if (var2 == null) {
         throw new IllegalStateException("The srank command is missing from plugin.yml.");
      }

      var2.setExecutor(this);
      var2.setTabCompleter(this);
      PluginCommand var3 = this.getCommand("sakurazmanager");
      if (var3 == null) {
         throw new IllegalStateException("The sakurazmanager command is missing from plugin.yml.");
      }

      var3.setExecutor(this);
      this.getServer().getPluginManager().registerEvents(this, this.suite);
   }

   @Override
   void reloadModuleConfig() {
      try {
         YamlConfiguration var1 = new YamlConfiguration();
         var1.load(new File(this.getDataFolder(), "config.yml"));
         addRankConfigDefaults(var1);
         validateManagementSlots(var1);
         validateHomeManagerConfig(var1);
         validateCurrencyDialogSlots(var1);
         validateManagerNavigationConfig(var1);
         validateRankMenuConfig(var1);
         DateTimeFormatter var2 = DateTimeFormatter.ofPattern(var1.getString("gui.player.last-seen.format", "yyyy-MM-dd HH:mm"));
         this.validateMaterials(var1);
         validateRankPermissionMaterials(var1);
         this.reloadConfig();
         addRankConfigDefaults(this.getConfig());
         this.lastSeenFormat = var2;
         this.refreshOpenManagementMenus();
      } catch (IOException | InvalidConfigurationException | IllegalArgumentException | IllegalStateException var3) {
         throw new IllegalStateException("Could not reload SakuraZManager config.yml; the current settings remain active.", var3);
      }
   }

   static int defaultManagementSlot(String var0) {
      return switch (var0) {
         case "money" -> 10;
         case "shards" -> 12;
         case "candy" -> 15;
         case "inventory" -> 14;
         case "ender-chest" -> 16;
         case "ranks" -> 18;
         case "homes" -> 20;
         case "back" -> 22;
         default -> throw new IllegalArgumentException("Unknown management item: " + var0);
      };
   }

   private static int defaultCurrencyDialogSlot(String var0) {
      return switch (var0) {
         case "back" -> 11;
         case "amount" -> 13;
         case "type" -> 14;
         case "apply" -> 15;
         default -> throw new IllegalArgumentException("Unknown currency dialog item: " + var0);
      };
   }

   private static String defaultCurrencyDialogMaterial(String var0) {
      return switch (var0) {
         case "back" -> "BARRIER";
         case "amount" -> "PAPER";
         case "type" -> "NETHER_STAR";
         case "apply" -> "LIME_DYE";
         default -> throw new IllegalArgumentException("Unknown currency dialog item: " + var0);
      };
   }

   private static void validateCurrencyDialogSlots(FileConfiguration var0) {
      String var1 = "gui.dialog.legacy.size-gui";
      if (var0.contains(var1, true) && !var0.isInt(var1)) {
         throw new IllegalStateException("Inventory size at " + var1 + " must be an integer.");
      }

      int var2 = var0.getInt(var1, 27);
      if (var2 >= 9 && var2 <= 54 && var2 % 9 == 0) {
         HashSet var3 = new HashSet();

         for (String var5 : List.of("back", "amount", "type", "apply")) {
            String var6 = "gui.dialog.legacy.items." + var5 + ".slot";
            if (var0.contains(var6, true) && !var0.isInt(var6)) {
               throw new IllegalStateException("GUI slot at " + var6 + " must be an integer.");
            }

            int var7 = var0.getInt(var6, defaultCurrencyDialogSlot(var5));
            if (var7 < 0 || var7 >= var2) {
               throw new IllegalStateException("GUI slot at " + var6 + " must be between 0 and " + (var2 - 1) + ".");
            }

            if (!var3.add(var7)) {
               throw new IllegalStateException("Currency dialog item slots must be unique; duplicate slot " + var7 + ".");
            }
         }
      } else {
         throw new IllegalStateException("Invalid inventory size at " + var1 + ": " + var2);
      }
   }

   private static void validateManagementSlots(FileConfiguration var0) {
      int var1 = managementSize(var0);
      LinkedHashMap var2 = new LinkedHashMap();

      for (String var4 : List.of("money", "shards", "inventory", "ender-chest", "ranks", "back", "homes")) {
         String var5 = "gui.management.items." + var4 + ".slot";
         if (var0.contains(var5) && !var0.isInt(var5)) {
            throw new IllegalStateException("GUI slot at " + var5 + " must be an integer.");
         }

         var2.put(var4, var0.getInt(var5, defaultManagementSlot(var4)));
      }

      String var6 = "gui.management.items.candy.slot";
      if (var0.contains(var6, true) && !var0.isInt(var6)) {
         throw new IllegalStateException("GUI slot at " + var6 + " must be an integer.");
      }

      var2.put("candy", managementSlot(var0, "candy", var1));
      var2.put("homes", managementSlot(var0, "homes", var1));
      validateManagementSlotValues(var2, var1);
   }

   private static void validateRankMenuConfig(FileConfiguration var0) {
      String var1 = "gui.ranks.items.mode.slot";
      if (var0.contains(var1, true) && !var0.isInt(var1)) {
         throw new IllegalStateException("GUI slot at " + var1 + " must be an integer.");
      }

      int var2 = var0.getInt(var1, 48);
      if (var2 >= 0 && var2 < 54 && var2 >= 45 && var2 != 45 && var2 != 53 && var2 != 49) {
         for (String var4 : List.of("permanent", "temporary")) {
            validateMaterial(var0, "gui.ranks.items.mode." + var4 + ".material", "CLOCK");
         }

         int var5 = var0.getStringList("gui.ranks.sign-lines").size();
         if (var5 < 3 || var5 > 4) {
            throw new IllegalStateException("gui.ranks.sign-lines must contain three or four lines.");
         }
      } else {
         throw new IllegalStateException("Invalid temporary-rank mode button slot: " + var2 + ".");
      }
   }

   private static int managementSize(FileConfiguration var0) {
      String var1 = "gui.management.size-gui";
      if (var0.contains(var1, true) && !var0.isInt(var1)) {
         throw new IllegalStateException("GUI size at " + var1 + " must be an integer.");
      } else {
         int var2 = var0.getInt(var1, 27);
         if (var2 >= 9 && var2 <= 54 && var2 % 9 == 0) {
            return var2;
         } else {
            throw new IllegalStateException("Invalid GUI size at " + var1 + ": " + var2 + " (use 9, 18, 27, 36, 45, or 54).");
         }
      }
   }

   private static int managementSlot(FileConfiguration var0, String var1) {
      return managementSlot(var0, var1, managementSize(var0));
   }

   private static int managementSlot(FileConfiguration var0, String var1, int var2) {
      String var3 = "gui.management.items." + var1 + ".slot";
      if (Set.of("candy", "homes").contains(var1) && !var0.contains(var3, true)) {
         HashSet var4 = new HashSet();

         for (String var6 : List.of("money", "shards", "inventory", "ender-chest", "ranks", "back")) {
            var4.add(var0.getInt("gui.management.items." + var6 + ".slot", defaultManagementSlot(var6)));
         }

         String var9 = var1.equals("candy") ? "homes" : "candy";
         String var10 = "gui.management.items." + var9 + ".slot";
         if (var0.contains(var10, true)) {
            var4.add(var0.getInt(var10, defaultManagementSlot(var9)));
         } else if (var9.equals("candy")) {
            var4.add(defaultManagementSlot("candy"));
         }

         for (int var7 = 0; var7 < var2; var7++) {
            int var8 = (defaultManagementSlot(var1) + var7) % var2;
            if (!var4.contains(var8)) {
               return var8;
            }
         }

         throw new IllegalStateException("No free GUI slot is available for " + var1 + ".");
      } else {
         return var0.getInt(var3, defaultManagementSlot(var1));
      }
   }

   static void validateManagementSlotValues(Map<String, Integer> var0, int var1) {
      HashSet var2 = new HashSet();

      for (Entry var4 : var0.entrySet()) {
         int var5 = (Integer)var4.getValue();
         if (var5 < 0 || var5 >= var1) {
            throw new IllegalStateException("Invalid GUI slot for " + (String)var4.getKey() + ": " + var5 + " (use 0-" + (var1 - 1) + ").");
         }

         if (!var2.add(var5)) {
            throw new IllegalStateException("Duplicate management GUI slot: " + var5 + ".");
         }
      }
   }

   @Override
   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var2.getName().equalsIgnoreCase("srank")) {
         return this.manageRankCommand(var1, var4);
      }

      if (var2.getName().equalsIgnoreCase("sakurazmanager")) {
         if (!var1.hasPermission("sakurazmanager.admin")) {
            var1.sendMessage(color(this.getConfig().getString("messages.no-permission", "&cYou do not have permission to use this command.")));
            return true;
         }

         if (var4.length == 1 && var4[0].equalsIgnoreCase("reload")) {
            try {
               this.reloadModuleConfig();
            } catch (RuntimeException var6) {
               this.getLogger().log(Level.SEVERE, "Could not reload SakuraZManager config.yml.", var6);
               var1.sendMessage(
                  color(this.getConfig().getString("messages.reload-failed", "&cCould not reload SakuraZManager config.yml. Check the server console."))
               );
               return true;
            }

            var1.sendMessage(color(this.getConfig().getString("messages.reload-success", "&aSakuraZManager config reloaded.")));
            return true;
         } else {
            var1.sendMessage(color(this.getConfig().getString("messages.manager-usage", "&cUsage: /sakurazmanager reload")));
            return true;
         }
      } else {
         if (!this.hasPlayerManagerAccess(var1) && !var1.hasPermission("code-access") && !var1.hasPermission("rank-manager")) {
            var1.sendMessage(color(this.getConfig().getString("messages.no-permission", "&cYou do not have permission to use this command.")));
            return true;
         }

         if (var1 instanceof Player var5) {
            if (var4.length != 0) {
               var5.sendMessage(color(this.getConfig().getString("messages.usage", "&cUsage: /manager")));
               return true;
            } else {
               this.openManagerSelector(var5);
               return true;
            }
         } else {
            var1.sendMessage(color(this.getConfig().getString("messages.player-only", "&cThis command can only be used in-game.")));
            return true;
         }
      }
   }

   @Override
   public List<String> onTabComplete(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var2.getName().equalsIgnoreCase("srank") && this.hasRankManagerAccess(var1)) {
         List var5 = this.getServer()
            .getOnlinePlayers()
            .stream()
            .filter(var1x -> !(var1 instanceof Player var2x && !var2x.canSee(var1x)))
            .map(Player::getName)
            .toList();
         List var6 = List.of();
         if ((var4.length >= 4 && var4[0].equalsIgnoreCase("give") || var4.length >= 3 && var4[0].equalsIgnoreCase("remove"))
            && this.sakuraZRanksPlugin != null
            && this.getSakuraRanks != null) {
            try {
               var6 = this.loadSakuraRankDefinitions().stream().map(SakuraZManager.RankEntry::id).toList();
            } catch (ReflectiveOperationException | IllegalStateException var8) {
               this.getLogger().log(Level.WARNING, "Could not load ranks for /srank tab completion.", var8);
            }
         }

         return rankCommandCompletions(var4, var5, var6);
      } else {
         return List.of();
      }
   }

   static List<String> rankCommandCompletions(String[] var0, Collection<String> var1, Collection<String> var2) {
      if (var0.length == 0) {
         return List.of();
      }

      String var3 = var0[var0.length - 1].toLowerCase(Locale.ROOT);
      Collection<String> var4;
      if (var0.length == 1) {
         var4 = List.of("give", "remove");
      } else if (var0.length != 2 || !var0[0].equalsIgnoreCase("give") && !var0[0].equalsIgnoreCase("remove")) {
         if (var0.length == 3 && var0[0].equalsIgnoreCase("give")) {
            var4 = List.of("permanent", "temp");
         } else if (var0.length == 4 && var0[0].equalsIgnoreCase("give") && var0[2].equalsIgnoreCase("permanent")) {
            var4 = var2;
         } else if (var0.length == 4 && var0[0].equalsIgnoreCase("give") && var0[2].equalsIgnoreCase("temp")) {
            var4 = var2;
         } else if (var0.length == 5 && var0[0].equalsIgnoreCase("give") && var0[2].equalsIgnoreCase("temp")) {
            var4 = List.of("1h", "1d");
         } else {
            if (var0.length != 3 || !var0[0].equalsIgnoreCase("remove")) {
               return List.of();
            }

            var4 = var2;
         }
      } else {
         var4 = var1;
      }

      return var4.stream().filter(var1x -> var1x != null && var1x.toLowerCase(Locale.ROOT).startsWith(var3)).sorted(String.CASE_INSENSITIVE_ORDER).toList();
   }

   private boolean manageRankCommand(CommandSender var1, String[] var2) {
      if (!this.hasRankManagerAccess(var1)) {
         var1.sendMessage(color(this.getConfig().getString("messages.no-permission", "&cYou do not have permission to use this command.")));
         return true;
      }

      if (var2.length == 0) {
         this.sendRankCommandUsage(var1);
         return true;
      }

      boolean var3 = var2[0].equalsIgnoreCase("remove");
      boolean var4 = var2[0].equalsIgnoreCase("give");
      if (!var3 && !var4) {
         this.sendRankCommandUsage(var1);
         return true;
      }

      int var5 = var3 ? 2 : 3;
      if ((!var3 || var2.length == 3) && (!var4 || var2.length >= 4) && (!var4 || var2.length <= 5)) {
         String var6 = var4 ? var2[2] : "";
         if (var4 && !var6.equalsIgnoreCase("permanent") && !var6.equalsIgnoreCase("temp")) {
            this.sendRankCommandUsage(var1);
            return true;
         }

         boolean var7 = var4 && var6.equalsIgnoreCase("temp");
         if ((!var7 || var2.length == 5) && (!var4 || var7 || var2.length == 4)) {
            long var8 = 0L;
            String var10 = "";
            if (var7) {
               var10 = var2[4].strip();

               try {
                  var8 = BanDuration.parseSeconds(var10);
                  if (var8 <= 0L) {
                     throw new IllegalArgumentException("Rank duration must be positive.");
                  }
               } catch (IllegalArgumentException var26) {
                  var1.sendMessage(color(this.getConfig().getString("messages.rank-invalid-duration", "&cEnter a valid duration such as 1h or 1d.")));
                  return true;
               }
            }

            OfflinePlayer var11 = this.findKnownPlayer(var2[1]);
            if (var11 == null) {
               var1.sendMessage(
                  color(this.getConfig().getString("messages.rank-command-target-not-found", "&cPlayer %player% was not found.").replace("%player%", var2[1]))
               );
               return true;
            }

            if (this.sakuraZRanksPlugin != null
               && this.getSakuraRanks != null
               && this.assignSakuraRank != null
               && this.assignSakuraTemporaryRank != null
               && this.removeSakuraRank != null) {
               SakuraZManager.RankEntry var12;
               try {
                  var12 = this.loadSakuraRankDefinitions().stream().filter(var2x -> var2x.id().equalsIgnoreCase(var2[var5])).findFirst().orElse(null);
               } catch (ReflectiveOperationException | IllegalStateException var25) {
                  this.getLogger().log(Level.SEVERE, "Could not load ranks for /srank.", var25);
                  var1.sendMessage(
                     color(this.getConfig().getString("messages.rank-load-failed", "&cCould not load ranks from SakuraZRanks. Check the server console."))
                  );
                  return true;
               }

               if (var12 == null) {
                  var1.sendMessage(
                     color(this.getConfig().getString("messages.rank-command-unknown-rank", "&cUnknown rank: %rank%.").replace("%rank%", var2[var5]))
                  );
                  return true;
               }

               UUID var13 = var11.getUniqueId();
               String var14 = var11.getName() == null ? var2[1] : var11.getName();
               if (!this.rankUpdatesInProgress.add(var13)) {
                  var1.sendMessage(
                     color(format(this.getConfig().getString("messages.rank-busy", "&cA rank change for %player% is already in progress."), "player", var14))
                  );
                  return true;
               }

               try {
                  if (var3) {
                     if (!(this.removeSakuraRank.invoke(this.sakuraZRanksPlugin, var13, var12.id()) instanceof Boolean var16)) {
                        throw new IllegalStateException("SakuraZRanks returned an invalid rank removal result.");
                     }

                     if (!var16) {
                        var1.sendMessage(
                           color(
                              format(
                                 this.getConfig().getString("messages.rank-command-not-assigned", "&c%player% does not have rank %group%."),
                                 "player",
                                 var14,
                                 "group",
                                 var12.name()
                              )
                           )
                        );
                        return true;
                     }

                     var1.sendMessage(
                        color(
                           format(
                              this.getConfig().getString("messages.rank-removed", "&eRemoved rank %group% from %player%."),
                              "group",
                              var12.name(),
                              "player",
                              var14
                           )
                        )
                     );
                  } else {
                     this.updateRank(var13, var12.id(), false, var8);
                     if (var7) {
                        var1.sendMessage(
                           color(
                              format(
                                 this.getConfig().getString("messages.rank-temporary-assigned", "&aAssigned rank %group% to %player% for %duration%."),
                                 "group",
                                 var12.name(),
                                 "player",
                                 var14,
                                 "duration",
                                 var10
                              )
                           )
                        );
                     } else {
                        var1.sendMessage(
                           color(
                              format(
                                 this.getConfig().getString("messages.rank-assigned", "&aAssigned rank %group% to %player%."),
                                 "group",
                                 var12.name(),
                                 "player",
                                 var14
                              )
                           )
                        );
                     }
                  }
               } catch (ReflectiveOperationException | IllegalStateException var23) {
                  this.getLogger().log(Level.SEVERE, "Could not update SakuraZRanks rank " + var12.id() + " for " + var14 + " (" + var13 + ").", var23);
                  var1.sendMessage(
                     color(
                        this.getConfig()
                           .getString("messages.rank-update-failed", "&cCould not update %player%'s rank. Check the server console.")
                           .replace("%player%", var14)
                     )
                  );
               } finally {
                  this.rankUpdatesInProgress.remove(var13);
               }

               return true;
            } else {
               var1.sendMessage(color(this.getConfig().getString("messages.rank-unavailable", "&cSakuraZRanks is unavailable.")));
               return true;
            }
         } else {
            this.sendRankCommandUsage(var1);
            return true;
         }
      } else {
         this.sendRankCommandUsage(var1);
         return true;
      }
   }

   private void sendRankCommandUsage(CommandSender var1) {
      var1.sendMessage(
         color(
            this.getConfig()
               .getString("messages.rank-command-usage", "&cUsage: /srank give <player> <permanent|temp> <rank> [1h|1d] or /srank remove <player> <rank>")
         )
      );
   }

   private OfflinePlayer findKnownPlayer(String var1) {
      Player var2 = this.getServer().getPlayerExact(var1);
      if (var2 != null) {
         return var2;
      }

      for (OfflinePlayer var6 : this.getServer().getOfflinePlayers()) {
         if (var1.equalsIgnoreCase(var6.getName())) {
            return var6;
         }
      }

      return null;
   }

   private boolean hasPlayerManagerAccess(CommandSender var1) {
      return var1.hasPermission("sakurazmanager.admin") || var1.hasPermission("manager-access") || var1.hasPermission("manageraccess");
   }

   private boolean hasRankManagerAccess(CommandSender var1) {
      return var1.hasPermission("sakurazmanager.admin") || var1.hasPermission("rank-manager");
   }

   @EventHandler
   public void onPlayerCommandSend(PlayerCommandSendEvent var1) {
      if (!this.hasPlayerManagerAccess(var1.getPlayer()) && !var1.getPlayer().hasPermission("code-access") && !var1.getPlayer().hasPermission("rank-manager")) {
         var1.getCommands().removeIf(SakuraZManager::isManagerCommand);
      }
   }

   static boolean isManagerCommand(String var0) {
      return var0.equalsIgnoreCase("manager")
         || var0.equalsIgnoreCase("sakurazmanager:manager")
         || var0.equalsIgnoreCase("sakurazmanager")
         || var0.equalsIgnoreCase("sakurazsuite:sakurazmanager");
   }

   private void validateMaterials(YamlConfiguration var1) {
      validateMaterial(var1, "gui.items.player.material", "PLAYER_HEAD");
      validateMaterial(var1, "gui.items.previous.material", "ARROW");
      validateMaterial(var1, "gui.items.next.material", "ARROW");
      validateMaterial(var1, "gui.items.empty.material", "BARRIER");
      validateMaterial(var1, "gui.items.back-to-selector.material", "ARROW");
      validateMaterial(var1, "gui.items.sort.material", "HOPPER");
      validateMaterial(var1, "gui.items.refresh.material", "SUNFLOWER");
      validateMaterial(var1, "gui.items.loading.material", "CLOCK");
      validateMaterial(var1, "gui.items.load-failed.material", "BARRIER");
      validateMaterial(var1, "gui.items.search.material", "OAK_SIGN");
      validateMaterial(var1, "gui.selector.items.player.material", "CHEST");
      validateMaterial(var1, "gui.selector.items.ranks.material", "BOOKSHELF");
      validateMaterial(var1, "gui.selector.items.codes.material", "EMERALD");

      for (String var3 : List.of("money", "shards", "candy", "inventory", "ender-chest", "ranks", "back")) {
         validateMaterial(var1, "gui.management.items." + var3 + ".material", defaultManagementMaterial(var3));
      }

      validateMaterial(var1, "gui.management.items.homes.material", defaultManagementMaterial("homes"));

      for (String var7 : List.of("back", "amount", "type", "apply")) {
         validateMaterial(var1, "gui.dialog.legacy.items." + var7 + ".material", defaultCurrencyDialogMaterial(var7));
      }

      validateManagementSlots(var1);
      validateCurrencyDialogSlots(var1);

      for (String var8 : List.of("assigned-material", "unassigned-material", "conditional-material")) {
         validateMaterial(
            var1, "gui.ranks.items.group." + var8, var8.equals("assigned-material") ? "LIME_DYE" : (var8.equals("conditional-material") ? "CLOCK" : "GRAY_DYE")
         );
      }

      for (String var9 : List.of("previous", "next", "back", "empty")) {
         validateMaterial(
            var1, "gui.ranks.items." + var9 + ".material", !var9.equals("previous") && !var9.equals("next") && !var9.equals("back") ? "BARRIER" : "ARROW"
         );
      }

      validateMaterial(var1, "gui.management.inventory-editor.label-material", "PAPER");
      validateMaterial(var1, "gui.management.inventory-editor.filler-material", "GRAY_STAINED_GLASS_PANE");
      validateManagerNavigationConfig(var1);
      validateRankMenuConfig(var1);
      validateHomeManagerConfig(var1);
      validateRankPermissionMaterials(var1);
   }

   private static void validateRankPermissionMaterials(FileConfiguration var0) {
      for (String var2 : List.of("previous", "next", "back", "empty")) {
         validateMaterial(var0, "gui.rank-permissions.ranks.items." + var2 + ".material", var2.equals("empty") ? "BARRIER" : "ARROW");
      }

      for (String var4 : List.of("previous", "next", "back", "empty")) {
         validateMaterial(var0, "gui.rank-permissions.permissions.items." + var4 + ".material", var4.equals("empty") ? "BARRIER" : "ARROW");
      }

      validateMaterial(var0, "gui.rank-permissions.permissions.items.permission.enabled-material", "LIME_DYE");
      validateMaterial(var0, "gui.rank-permissions.permissions.items.permission.disabled-material", "GRAY_DYE");
   }

   private static void validateHomeManagerConfig(FileConfiguration var0) {
      for (String var2 : List.of("home", "previous", "next", "back", "empty")) {
         validateMaterial(
            var0, "gui.home-manager.items." + var2 + ".material", var2.equals("home") ? "WHITE_BED" : (var2.equals("empty") ? "BARRIER" : "ARROW")
         );
      }

      for (String var10 : List.of("home", "teleport", "delete", "back")) {
         validateMaterial(
            var0,
            "gui.home-manager.details.items." + var10 + ".material",
            var10.equals("home")
               ? "WHITE_BED"
               : (var10.equals("teleport") ? "ENDER_PEARL" : (!var10.equals("delete") && !var10.equals("confirm") ? "ARROW" : "RED_DYE"))
         );
      }

      validateMaterial(var0, "gui.home-manager.confirm.items.home.material", "WHITE_BED");
      validateMaterial(var0, "gui.home-manager.confirm.items.confirm.material", "RED_DYE");
      validateMaterial(var0, "gui.home-manager.confirm.items.cancel.material", "ARROW");
      HashSet var9 = new HashSet();

      for (String var3 : List.of("previous", "back", "next")) {
         String var4 = "gui.home-manager.items." + var3 + ".slot";
         if (var0.contains(var4, true) && !var0.isInt(var4)) {
            throw new IllegalStateException("GUI slot at " + var4 + " must be an integer.");
         }
         byte var5 = switch (var3) {
            case "previous" -> 45;
            case "back" -> 49;
            default -> 53;
         };
         int var19 = var0.getInt(var4, var5);
         if (var19 < 45 || var19 >= 54 || !var9.add(var19)) {
            throw new IllegalStateException("Home Manager control slot at " + var4 + " must be unique and between 45 and 53.");
         }
      }

      LinkedHashMap var12 = new LinkedHashMap();

      for (String var15 : List.of("home", "teleport", "delete", "back")) {
         String var17 = "gui.home-manager.details.items." + var15 + ".slot";
         if (var0.contains(var17, true) && !var0.isInt(var17)) {
            throw new IllegalStateException("GUI slot at " + var17 + " must be an integer.");
         }

         int var20 = var15.equals("home") ? 13 : (var15.equals("teleport") ? 11 : (var15.equals("delete") ? 15 : 22));
         var12.put(var15, var0.getInt(var17, var20));
      }

      validateConfiguredSlots(var12, 27, "Home Manager detail");
      LinkedHashMap var14 = new LinkedHashMap();

      for (String var18 : List.of("confirm", "cancel", "home")) {
         String var21 = "gui.home-manager.confirm.items." + var18 + ".slot";
         if (var0.contains(var21, true) && !var0.isInt(var21)) {
            throw new IllegalStateException("GUI slot at " + var21 + " must be an integer.");
         }

         int var22 = var18.equals("confirm") ? 15 : (var18.equals("cancel") ? 11 : 13);
         var14.put(var18, var0.getInt(var21, var22));
      }

      validateConfiguredSlots(var14, 27, "Home Manager delete confirmation");
   }

   private static void validateConfiguredSlots(Map<String, Integer> var0, int var1, String var2) {
      HashSet var3 = new HashSet();

      for (Entry var5 : var0.entrySet()) {
         int var6 = (Integer)var5.getValue();
         if (var6 < 0 || var6 >= var1 || !var3.add(var6)) {
            throw new IllegalStateException(var2 + " slot for " + (String)var5.getKey() + " must be unique and between 0 and " + (var1 - 1) + ".");
         }
      }
   }

   private static void validateManagerNavigationConfig(FileConfiguration var0) {
      LinkedHashMap var1 = new LinkedHashMap();

      for (String var3 : List.of("player", "ranks", "codes")) {
         String var4 = "gui.selector.items." + var3 + ".slot";
         if (var0.contains(var4, true) && !var0.isInt(var4)) {
            throw new IllegalStateException("GUI slot at " + var4 + " must be an integer.");
         }
         byte var5 = switch (var3) {
            case "player" -> 11;
            case "ranks" -> 15;
            default -> 13;
         };
         var1.put(var3, var0.getInt(var4, var5));
      }

      validateSelectorSlotValues(var1);
      HashSet var9 = new HashSet();

      for (String var12 : List.of("previous", "next", "back-to-selector", "sort", "search", "refresh")) {
         String var14 = "gui.items." + var12 + ".slot";
         if (var0.contains(var14, true) && !var0.isInt(var14)) {
            throw new IllegalStateException("GUI slot at " + var14 + " must be an integer.");
         }
         byte var17 = switch (var12) {
            case "previous" -> 45;
            case "next" -> 53;
            case "back-to-selector" -> 46;
            case "sort" -> 48;
            case "search" -> 47;
            default -> 51;
         };
         int var21 = var0.getInt(var14, var17);
         if (var21 < 45 || var21 >= 54 || !var9.add(var21)) {
            throw new IllegalStateException("Player-list control slot at " + var14 + " must be unique and between 45 and 53.");
         }
      }

      String var11 = "gui.items.self.slot";
      if (var0.contains(var11, true) && !var0.isInt(var11)) {
         throw new IllegalStateException("GUI slot at " + var11 + " must be an integer.");
      }

      int var13 = var0.getInt(var11, 13);
      if (var13 >= 0 && var13 < 45 && !var9.contains(var13)) {
         validateRankPermissionControlSlots(var0, "gui.rank-permissions.ranks.items");
         validateRankPermissionControlSlots(var0, "gui.rank-permissions.permissions.items");

         for (String var18 : List.of("gui.rank-permissions.ranks.items.empty.slot", "gui.rank-permissions.permissions.items.empty.slot")) {
            if (var0.contains(var18, true) && !var0.isInt(var18)) {
               throw new IllegalStateException("GUI slot at " + var18 + " must be an integer.");
            }

            int var22 = var0.getInt(var18, 22);
            if (var22 < 0 || var22 >= 45) {
               throw new IllegalStateException("Empty-item slot at " + var18 + " must be between 0 and 44.");
            }
         }

         String var16 = "gui.rank-permissions.permissions.items.permission.start-slot";
         if (var0.contains(var16, true) && !var0.isInt(var16)) {
            throw new IllegalStateException("GUI slot at " + var16 + " must be an integer.");
         } else {
            int var19 = var0.getInt(var16, 0);
            if (var19 < 0 || var19 >= 45) {
               throw new IllegalStateException("Permission item start slot must be between 0 and 44.");
            }
         }
      } else {
         throw new IllegalStateException("The self player-head slot must be between 0 and 44 and must not overlap player-list controls.");
      }
   }

   static void validateSelectorSlotValues(Map<String, Integer> var0) {
      HashSet var1 = new HashSet();

      for (Entry var3 : var0.entrySet()) {
         int var4 = (Integer)var3.getValue();
         if (var4 < 0 || var4 >= 27) {
            throw new IllegalStateException("Invalid selector slot for " + (String)var3.getKey() + ": " + var4 + " (use 0-26).");
         }

         if (!var1.add(var4)) {
            throw new IllegalStateException("Duplicate manager selector slot: " + var4 + ".");
         }
      }
   }

   private static void validateRankPermissionControlSlots(FileConfiguration var0, String var1) {
      LinkedHashMap var2 = new LinkedHashMap();

      for (String var4 : List.of("previous", "next", "back")) {
         String var5 = var1 + "." + var4 + ".slot";
         if (var0.contains(var5, true) && !var0.isInt(var5)) {
            throw new IllegalStateException("GUI slot at " + var5 + " must be an integer.");
         }
         var2.put(var4, var0.getInt(var5, switch (var4) {
            case "previous" -> 45;
            case "next" -> 53;
            default -> 49;
         }));
      }

      validateRankPermissionControlSlotValues(var2);
   }

   static void validateRankPermissionControlSlotValues(Map<String, Integer> var0) {
      HashSet var1 = new HashSet();

      for (Entry var3 : var0.entrySet()) {
         int var4 = (Integer)var3.getValue();
         if (var4 < 45 || var4 >= 54) {
            throw new IllegalStateException("Invalid rank permission control slot for " + (String)var3.getKey() + ": " + var4 + " (use 45-53).");
         }

         if (!var1.add(var4)) {
            throw new IllegalStateException("Duplicate rank permission control slot: " + var4 + ".");
         }
      }
   }

   private static void addRankConfigDefaults(FileConfiguration var0) {
      var0.addDefault("gui.selector.title", "&8SakuraZManager");
      var0.addDefault("gui.selector.items.player.slot", 11);
      var0.addDefault("gui.selector.items.player.material", "CHEST");
      var0.addDefault("gui.selector.items.player.name", "&bPlayer Manager");
      var0.addDefault("gui.selector.items.player.lore", List.of("&7Manage player balances, ranks and inventories."));
      var0.addDefault("gui.selector.items.ranks.slot", 15);
      var0.addDefault("gui.selector.items.ranks.material", "BOOKSHELF");
      var0.addDefault("gui.selector.items.ranks.name", "&dRank Manager");
      var0.addDefault("gui.selector.items.ranks.lore", List.of("&7Edit permission nodes for each SakuraZ rank."));
      var0.addDefault("gui.selector.items.codes.slot", 13);
      var0.addDefault("gui.selector.items.codes.material", "EMERALD");
      var0.addDefault("gui.selector.items.codes.name", "&aCode Manager");
      var0.addDefault("gui.selector.items.codes.lore", List.of("&7Create and manage redeem codes."));
      var0.addDefault("gui.items.previous.slot", 45);
      var0.addDefault("gui.items.previous.material", "ARROW");
      var0.addDefault("gui.items.previous.name", "&ePrevious Page");
      var0.addDefault("gui.items.previous.lore", List.of("&7Page %page% of %pages%"));
      var0.addDefault("gui.items.next.slot", 53);
      var0.addDefault("gui.items.next.material", "ARROW");
      var0.addDefault("gui.items.next.name", "&eNext Page");
      var0.addDefault("gui.items.next.lore", List.of("&7Page %page% of %pages%"));
      var0.addDefault("gui.items.back-to-selector.slot", 46);
      var0.addDefault("gui.items.back-to-selector.material", "ARROW");
      var0.addDefault("gui.items.back-to-selector.name", "&eBack to Manager");
      var0.addDefault("gui.items.back-to-selector.lore", List.of("&7Return to the manager selector."));
      var0.addDefault("gui.items.sort.slot", 48);
      var0.addDefault("gui.items.sort.material", "HOPPER");
      var0.addDefault("gui.items.sort.name", "&eSort: %sort%");
      var0.addDefault("gui.items.sort.lore", List.of("%online%", "%offline%", "%last_seen%", "%banned%"));
      var0.addDefault("gui.items.refresh.slot", 51);
      var0.addDefault("gui.items.refresh.material", "SUNFLOWER");
      var0.addDefault("gui.items.refresh.name", "&eRefresh player list");
      var0.addDefault("gui.items.refresh.lore", List.of("&7Reload saved player data."));
      var0.addDefault("gui.items.loading.slot", 22);
      var0.addDefault("gui.items.loading.material", "CLOCK");
      var0.addDefault("gui.items.loading.name", "&eLoading players...");
      var0.addDefault("gui.items.loading.lore", List.of("&7Reading saved player files."));
      var0.addDefault("gui.items.load-failed.slot", 22);
      var0.addDefault("gui.items.load-failed.material", "BARRIER");
      var0.addDefault("gui.items.load-failed.name", "&cCould not load players");
      var0.addDefault("gui.items.load-failed.lore", List.of("&7Click refresh to retry."));
      var0.addDefault("gui.items.search.slot", 47);
      var0.addDefault("gui.items.search.material", "OAK_SIGN");
      var0.addDefault("gui.items.search.name", "&bSearch players");
      var0.addDefault("gui.items.search.lore", List.of("&7Click to search by player name."));
      var0.addDefault("gui.items.self.slot", 13);
      var0.addDefault("gui.sort.default", "online");
      var0.addDefault("gui.sort.order", List.of("online", "offline", "last-seen", "banned"));
      var0.addDefault("gui.sort.names.online", "Online first");
      var0.addDefault("gui.sort.names.offline", "Offline first");
      var0.addDefault("gui.sort.names.last-seen", "Last seen");
      var0.addDefault("gui.sort.names.banned", "Banned first");
      var0.addDefault("gui.sort.lore-labels.online", "online");
      var0.addDefault("gui.sort.lore-labels.offline", "offline");
      var0.addDefault("gui.sort.lore-labels.last-seen", "last seen");
      var0.addDefault("gui.sort.lore-labels.banned", "banned");
      var0.addDefault("gui.sort.lore-highlight.selected", "&a");
      var0.addDefault("gui.sort.lore-highlight.unselected", "&7");
      var0.addDefault("gui.search.dialog.title", "&8Search players");
      var0.addDefault("gui.search.dialog.input", "&7Player name");
      var0.addDefault("gui.search.dialog.apply", "&aSearch");
      var0.addDefault("gui.search.dialog.cancel", "&cCancel");
      var0.addDefault("gui.search.sign-lines", List.of("Enter player name", "", "^^^^^^^^^^^^", ""));
      var0.addDefault("messages.search-too-long", "&cSearch must be 80 characters or fewer.");
      var0.addDefault("gui.rank-permissions.ranks.title", "&8Rank Manager &7(%page%/%pages%)");
      var0.addDefault("gui.rank-permissions.ranks.items.rank.name", "&b%group%");
      var0.addDefault(
         "gui.rank-permissions.ranks.items.rank.lore", List.of("&7Permission nodes: &f%permission_count%", "&eClick to edit this rank's permissions.")
      );
      addNavigationItemDefaults(var0, "gui.rank-permissions.ranks.items", "previous", "&ePrevious Page", "&7Page %page% of %pages%", 45);
      addNavigationItemDefaults(var0, "gui.rank-permissions.ranks.items", "next", "&eNext Page", "&7Page %page% of %pages%", 53);
      addNavigationItemDefaults(var0, "gui.rank-permissions.ranks.items", "back", "&eBack to Manager", "&7Return to the manager selector.", 49);
      addNavigationItemDefaults(var0, "gui.rank-permissions.ranks.items", "empty", "&cNo ranks found", "&7No SakuraZ ranks are configured.", 22);
      var0.addDefault("gui.rank-permissions.permissions.title", "&8%rank% Permissions &7(%page%/%pages%)");
      var0.addDefault("gui.rank-permissions.permissions.status.enabled", "&aEnabled");
      var0.addDefault("gui.rank-permissions.permissions.status.disabled", "&cDisabled");
      var0.addDefault("gui.rank-permissions.permissions.action.enable", "enable");
      var0.addDefault("gui.rank-permissions.permissions.action.disable", "disable");
      var0.addDefault("gui.rank-permissions.permissions.items.permission.start-slot", 0);
      var0.addDefault("gui.rank-permissions.permissions.items.permission.enabled-material", "LIME_DYE");
      var0.addDefault("gui.rank-permissions.permissions.items.permission.disabled-material", "GRAY_DYE");
      var0.addDefault("gui.rank-permissions.permissions.items.permission.name", "&b%permission%");
      var0.addDefault("gui.rank-permissions.permissions.items.permission.lore", List.of("&7Status: %status%", "&eClick to %action% this permission."));
      addNavigationItemDefaults(var0, "gui.rank-permissions.permissions.items", "previous", "&ePrevious Page", "&7Page %page% of %pages%", 45);
      addNavigationItemDefaults(var0, "gui.rank-permissions.permissions.items", "next", "&eNext Page", "&7Page %page% of %pages%", 53);
      addNavigationItemDefaults(var0, "gui.rank-permissions.permissions.items", "back", "&eBack to Ranks", "&7Return to the rank list.", 49);
      addNavigationItemDefaults(
         var0,
         "gui.rank-permissions.permissions.items",
         "empty",
         "&cNo permissions configured",
         "&7Add nodes under permission-editor.permissions in SakuraZRanks/config.yml.",
         22
      );
      var0.addDefault("messages.rank-permission-updated", "&a%permission% is now %status% for %rank%.");
      var0.addDefault("messages.rank-permission-update-failed", "&cCould not update %permission% for %rank%. Check the console.");
      var0.addDefault("gui.management.items.ranks.material", "BOOKSHELF");
      var0.addDefault("gui.management.items.ranks.name", "&bRanks");
      var0.addDefault("gui.management.items.ranks.lore", List.of("&7Manage this player's SakuraZ ranks."));
      var0.addDefault("gui.management.items.ranks.no-rank", "&7None");
      var0.addDefault("gui.management.items.ranks.unavailable", "&cUnavailable");
      var0.addDefault("gui.management.items.homes.material", "OAK_DOOR");
      var0.addDefault("gui.management.items.homes.name", "&aHome Manager");
      var0.addDefault("gui.management.items.homes.lore", List.of("&7View, visit, or remove this player's homes."));
      var0.addDefault("gui.home-manager.title", "&8Homes: %player% &7(%page%/%pages%)");
      var0.addDefault("gui.home-manager.items.home.material", "WHITE_BED");
      var0.addDefault("gui.home-manager.items.home.name", "&e%name%");
      var0.addDefault(
         "gui.home-manager.items.home.lore", List.of("&7Slot: &f%slot%", "&7World: &f%world%", "&7Location: &f%x%, %y%, %z%", "&eClick to manage this home.")
      );
      var0.addDefault("gui.home-manager.items.previous.slot", 45);
      var0.addDefault("gui.home-manager.items.previous.material", "ARROW");
      var0.addDefault("gui.home-manager.items.previous.name", "&ePrevious Page");
      var0.addDefault("gui.home-manager.items.previous.lore", List.of("&7Page %page% of %pages%"));
      var0.addDefault("gui.home-manager.items.next.slot", 53);
      var0.addDefault("gui.home-manager.items.next.material", "ARROW");
      var0.addDefault("gui.home-manager.items.next.name", "&eNext Page");
      var0.addDefault("gui.home-manager.items.next.lore", List.of("&7Page %page% of %pages%"));
      var0.addDefault("gui.home-manager.items.back.slot", 49);
      var0.addDefault("gui.home-manager.items.back.material", "ARROW");
      var0.addDefault("gui.home-manager.items.back.name", "&eBack");
      var0.addDefault("gui.home-manager.items.back.lore", List.of("&7Return to the player manager."));
      var0.addDefault("gui.home-manager.items.empty.material", "BARRIER");
      var0.addDefault("gui.home-manager.items.empty.name", "&cNo Homes");
      var0.addDefault("gui.home-manager.items.empty.lore", List.of("&7This player has no saved homes."));
      var0.addDefault("gui.home-manager.details.title", "&8Home: %name%");
      var0.addDefault("gui.home-manager.details.items.home.slot", 13);
      var0.addDefault("gui.home-manager.details.items.home.material", "WHITE_BED");
      var0.addDefault("gui.home-manager.details.items.home.name", "&e%name%");
      var0.addDefault("gui.home-manager.details.items.home.lore", List.of("&7Slot: &f%slot%", "&7World: &f%world%", "&7Location: &f%x%, %y%, %z%"));
      var0.addDefault("gui.home-manager.details.items.teleport.slot", 11);
      var0.addDefault("gui.home-manager.details.items.teleport.material", "ENDER_PEARL");
      var0.addDefault("gui.home-manager.details.items.teleport.name", "&aVisit Home");
      var0.addDefault("gui.home-manager.details.items.teleport.lore", List.of("&7Teleport yourself to this home."));
      var0.addDefault("gui.home-manager.details.items.delete.slot", 15);
      var0.addDefault("gui.home-manager.details.items.delete.material", "RED_DYE");
      var0.addDefault("gui.home-manager.details.items.delete.name", "&cDelete Home");
      var0.addDefault("gui.home-manager.details.items.delete.lore", List.of("&7Ask for confirmation before deleting this home."));
      var0.addDefault("gui.home-manager.details.items.back.slot", 22);
      var0.addDefault("gui.home-manager.details.items.back.material", "ARROW");
      var0.addDefault("gui.home-manager.details.items.back.name", "&eBack");
      var0.addDefault("gui.home-manager.details.items.back.lore", List.of("&7Return to this player's homes."));
      var0.addDefault("gui.home-manager.confirm.title", "&cDelete Home?");
      var0.addDefault("gui.home-manager.confirm.items.home.slot", 13);
      var0.addDefault("gui.home-manager.confirm.items.home.material", "WHITE_BED");
      var0.addDefault("gui.home-manager.confirm.items.home.name", "&e%name%");
      var0.addDefault("gui.home-manager.confirm.items.home.lore", List.of("&7This action cannot be undone."));
      var0.addDefault("gui.home-manager.confirm.items.confirm.slot", 15);
      var0.addDefault("gui.home-manager.confirm.items.confirm.material", "RED_DYE");
      var0.addDefault("gui.home-manager.confirm.items.confirm.name", "&cConfirm Delete");
      var0.addDefault("gui.home-manager.confirm.items.confirm.lore", List.of());
      var0.addDefault("gui.home-manager.confirm.items.cancel.slot", 11);
      var0.addDefault("gui.home-manager.confirm.items.cancel.material", "ARROW");
      var0.addDefault("gui.home-manager.confirm.items.cancel.name", "&eCancel");
      var0.addDefault("gui.home-manager.confirm.items.cancel.lore", List.of("&7Keep this home."));
      var0.addDefault("messages.home-manager-unavailable", "&cSakuraZHomes is not available.");
      var0.addDefault("messages.home-manager-no-world", "&cThe world for this home is unavailable.");
      var0.addDefault("messages.home-manager-stale", "&eThat home changed. The list has been refreshed.");
      var0.addDefault("messages.home-manager-teleport-start", "&aTeleporting to %name%...");
      var0.addDefault("messages.home-manager-teleport-success", "&aTeleported to %name%.");
      var0.addDefault("messages.home-manager-teleport-failed", "&cCould not teleport to %name%.");
      var0.addDefault("messages.home-manager-delete-success", "&aDeleted home %name% for %player%.");
      var0.addDefault("messages.home-manager-delete-failed", "&cCould not delete home %name%. Check the console.");
      var0.addDefault("gui.ranks.title", "&8Ranks: %player% &7(%page%/%pages%)");
      var0.addDefault("gui.ranks.status.assigned", "&aAssigned");
      var0.addDefault("gui.ranks.status.conditional", "&eConditional");
      var0.addDefault("gui.ranks.status.unassigned", "&7Not assigned");
      var0.addDefault("gui.ranks.status.loading", "&eLoading...");
      var0.addDefault("gui.ranks.action.assign", "assign");
      var0.addDefault("gui.ranks.action.remove", "remove");
      var0.addDefault("gui.ranks.items.group.assigned-material", "LIME_DYE");
      var0.addDefault("gui.ranks.items.group.unassigned-material", "GRAY_DYE");
      var0.addDefault("gui.ranks.items.group.conditional-material", "CLOCK");
      var0.addDefault("gui.ranks.items.group.name", "&b%group%");
      var0.addDefault(
         "gui.ranks.items.group.lore", List.of("&7Prefix: %prefix%", "&7Weight: &f%weight%", "&7Status: %status%", "&eClick to %action% this rank.")
      );
      var0.addDefault("gui.ranks.items.previous.material", "ARROW");
      var0.addDefault("gui.ranks.items.previous.name", "&ePrevious Page");
      var0.addDefault("gui.ranks.items.previous.lore", List.of("&7Page %page% of %pages%"));
      var0.addDefault("gui.ranks.items.next.material", "ARROW");
      var0.addDefault("gui.ranks.items.next.name", "&eNext Page");
      var0.addDefault("gui.ranks.items.next.lore", List.of("&7Page %page% of %pages%"));
      var0.addDefault("gui.ranks.items.back.material", "ARROW");
      var0.addDefault("gui.ranks.items.back.name", "&eBack");
      var0.addDefault("gui.ranks.items.back.lore", List.of("&7Return to the player menu."));
      var0.addDefault("gui.ranks.items.mode.slot", 48);
      var0.addDefault("gui.ranks.items.mode.permanent.material", "CLOCK");
      var0.addDefault("gui.ranks.items.mode.permanent.name", "&eMode: &fPermanent");
      var0.addDefault("gui.ranks.items.mode.permanent.lore", List.of("&7Click to switch to temporary ranks."));
      var0.addDefault("gui.ranks.items.mode.temporary.material", "CLOCK");
      var0.addDefault("gui.ranks.items.mode.temporary.name", "&eMode: &cTemporary");
      var0.addDefault("gui.ranks.items.mode.temporary.lore", List.of("&7Click to switch to permanent ranks."));
      var0.addDefault("gui.ranks.sign-lines", List.of("Enter rank duration", "Example: 3d", "{query}", ""));
      var0.addDefault("messages.rank-temporary-assigned", "&aAssigned rank %group% to %player% for %duration%.");
      var0.addDefault("messages.rank-invalid-duration", "&cEnter a valid duration such as 1s, 1m, 1h, or 1d.");
      var0.addDefault("messages.rank-command-usage", "&cUsage: /srank give <player> <permanent|temp> <rank> [1h|1d] or /srank remove <player> <rank>");
      var0.addDefault("messages.rank-command-target-not-found", "&cPlayer %player% was not found.");
      var0.addDefault("messages.rank-command-unknown-rank", "&cUnknown rank: %rank%.");
      var0.addDefault("messages.rank-command-not-assigned", "&c%player% does not have rank %group%.");
      var0.addDefault("gui.ranks.items.empty.material", "BARRIER");
      var0.addDefault("gui.ranks.items.empty.name", "&cNo ranks found");
      var0.addDefault("gui.ranks.items.empty.lore", List.of("&7No SakuraZ ranks are configured."));
      var0.addDefault("messages.rank-unavailable", "&cSakuraZRanks is unavailable.");
      var0.addDefault("messages.rank-load-failed", "&cCould not load ranks from SakuraZRanks. Check the server console.");
      var0.addDefault("messages.rank-assigned", "&aAssigned rank %group% to %player%.");
      var0.addDefault("messages.rank-removed", "&eRemoved rank %group% from %player%.");
      var0.addDefault("messages.rank-busy", "&cA rank change for %player% is already in progress.");
      var0.addDefault("messages.rank-update-failed", "&cCould not update %player%'s rank. Check the server console.");
   }

   private static void addNavigationItemDefaults(FileConfiguration var0, String var1, String var2, String var3, String var4, int var5) {
      String var6 = var1 + "." + var2;
      var0.addDefault(var6 + ".slot", var5);
      var0.addDefault(var6 + ".material", var2.equals("empty") ? "BARRIER" : "ARROW");
      var0.addDefault(var6 + ".name", var3);
      var0.addDefault(var6 + ".lore", List.of(var4));
   }

   private static void validateMaterial(FileConfiguration var0, String var1, String var2) {
      String var3 = materialValueOrFallback(var0.getString(var1), var2);
      Material var4 = Material.matchMaterial(var3);
      if (var4 == null || !var4.isItem()) {
         throw new IllegalStateException("Invalid item material at " + var1 + ": " + var3);
      }
   }

   private void openPage(Player var1, int var2) {
      Inventory var3 = var1.getOpenInventory().getTopInventory();
      SakuraZManager.MenuHolder var4 = var3.getHolder() instanceof SakuraZManager.MenuHolder var5
         ? var5
         : new SakuraZManager.MenuHolder(var2, this.defaultSortMode());
      this.openPage(var1, var2, var4);
   }

   private void openPage(Player var1, int var2, SakuraZManager.MenuHolder var3) {
      if (this.playerIndexCache == null) {
         this.showPlayerIndexLoading(var1, var3);
         if (!this.playerIndexLoading) {
            this.loadPlayerIndex(var1, var3);
         }
      } else {
         if (var3.allPlayers == null) {
            var3.allPlayers = this.playerIndexCache.stream().<OfflinePlayer>map(Bukkit::getOfflinePlayer).toList();
         }

         if (var3.orderedPlayers == null) {
            var3.bans = this.loadBanSnapshot();
            var3.orderedPlayers = this.playerResults(var3, var3.allPlayers);
         }

         List var4 = var3.orderedPlayers;
         int var5 = totalPages(var4.size());
         int var6 = Math.max(0, Math.min(var2, var5 - 1));
         int var7 = var6 * 45;
         List var8 = var4.subList(var7, Math.min(var4.size(), var7 + 45));
         String var9 = format(
            this.getConfig().getString("gui.title", "&8SakuraZManager &7| Players &8(%page%/%pages%)"),
            "page",
            Integer.toString(var6 + 1),
            "pages",
            Integer.toString(var5)
         );
         var3.page = var6;
         var3.players = List.of();
         Inventory var10 = var3.inventory;
         if (var10 == null) {
            var10 = Bukkit.createInventory(var3, 54, color(var9));
            var3.inventory = var10;
         } else {
            var10.clear();
         }

         if (var8.isEmpty()) {
            this.setConfiguredItem(var10, this.getConfig().getInt("gui.items.empty.slot", 13), "gui.items.empty", var6, var5);
         } else {
            var3.players = var8;

            for (int var11 = 0; var11 < var3.players.size(); var11++) {
               this.setPlayerHead(var10, var11, var3.players.get(var11), var6, var5, this.accountTypeLabel(var3.players.get(var11)), var3.bans);
            }
         }

         if (var6 > 0) {
            this.setConfiguredItem(var10, this.getConfig().getInt("gui.items.previous.slot", 45), "gui.items.previous", var6, var5);
         }

         if (var6 + 1 < var5) {
            this.setConfiguredItem(var10, this.getConfig().getInt("gui.items.next.slot", 53), "gui.items.next", var6, var5);
         }

         this.setConfiguredItem(var10, this.getConfig().getInt("gui.items.back-to-selector.slot", 46), "gui.items.back-to-selector", var6, var5);
         this.setConfiguredItem(
            var10,
            this.getConfig().getInt("gui.items.sort.slot", 48),
            "gui.items.sort",
            var6,
            var5,
            "sort",
            this.sortModeName(var3.sortMode),
            "online",
            this.sortLoreLabel("online", var3.sortMode),
            "offline",
            this.sortLoreLabel("offline", var3.sortMode),
            "last_seen",
            this.sortLoreLabel("last-seen", var3.sortMode),
            "banned",
            this.sortLoreLabel("banned", var3.sortMode)
         );
         this.setConfiguredItem(var10, this.getConfig().getInt("gui.items.search.slot", 47), "gui.items.search", var6, var5, "query", var3.query);
         this.showOrUpdateInventory(var1, var10);
         if (var1.getOpenInventory().getTopInventory() == var10) {
            var1.getOpenInventory().setTitle(LegacyComponentSerializer.legacySection().serialize(color(var9)));
         }

         if (this.fastLoginStorage != null && !var3.allPlayers.isEmpty()) {
            this.loadAccountTypes(var1, var3, var3.allPlayers);
         }
      }
   }

   private void showPlayerIndexLoading(Player var1, SakuraZManager.MenuHolder var2) {
      var2.page = 0;
      String var3 = format(this.getConfig().getString("gui.title", "&8SakuraZManager &7| Players &8(%page%/%pages%)"), "page", "1", "pages", "1");
      if (var2.inventory == null) {
         var2.inventory = Bukkit.createInventory(var2, 54, color(var3));
         var1.openInventory(var2.inventory);
      } else if (var1.getOpenInventory().getTopInventory() != var2.inventory) {
         var1.openInventory(var2.inventory);
      } else {
         var2.inventory.clear();
      }

      this.setConfiguredItem(
         var2.inventory, this.getConfig().getInt("gui.items.loading.slot", 22), var2.loadingFailed ? "gui.items.load-failed" : "gui.items.loading", 0, 1
      );
      this.setConfiguredItem(var2.inventory, this.getConfig().getInt("gui.items.refresh.slot", 51), "gui.items.refresh", 0, 1);
      this.setConfiguredItem(var2.inventory, this.getConfig().getInt("gui.items.back-to-selector.slot", 46), "gui.items.back-to-selector", 0, 1);
   }

   private void loadPlayerIndex(Player var1, SakuraZManager.MenuHolder var2) {
      if (!this.playerIndexLoading) {
         this.playerIndexLoading = true;
         ArrayList var3 = new ArrayList();

         for (World var5 : Bukkit.getWorlds()) {
            Path var6 = var5.getWorldFolder().toPath();
            var3.add(var6.resolve("playerdata"));
            var3.add(var6.resolve("players").resolve("data"));
         }

         List var9 = var3.stream().distinct().toList();
         Path var10 = this.getServer().getWorldContainer().toPath().resolve("usercache.json");
         HashSet var11 = new HashSet();

         for (Player var8 : Bukkit.getOnlinePlayers()) {
            var11.add(var8.getUniqueId());
         }

         this.getServer()
            .getScheduler()
            .runTaskAsynchronously(
               this.suite,
               () -> {
                  Set var4 = Set.of();
                  Map var5x = Map.of();
                  IOException var6x = null;

                  try {
                     try {
                        var5x = Leaderboards.readCachedPlayerNames(var10);
                     } catch (IOException | JsonParseException | SecurityException var10x) {
                        this.getLogger().log(Level.WARNING, "Could not read Minecraft usercache.json; some offline players may be unavailable.", var10x);
                     }

                     var4 = discoverPlayerIds(var9, var11, var5x.keySet());
                  } catch (IOException var11x) {
                     var6x = var11x;
                  } catch (SecurityException var12) {
                     var6x = new IOException("Cannot access player data directories.", var12);
                  }

                  List var7 = var6x == null ? List.copyOf(var4) : List.of();
                  IOException var8x = var6x;
                  Map var9x = Map.copyOf(var5x);
                  this.getServer()
                     .getScheduler()
                     .runTask(
                        this.suite,
                        () -> {
                           this.playerIndexLoading = false;
                           if (var8x != null) {
                              this.getLogger().log(Level.SEVERE, "Could not load saved player files for SakuraZManager.", var8x);

                              for (Player var9xx : Bukkit.getOnlinePlayers()) {
                                 if (var9xx.getOpenInventory().getTopInventory().getHolder() instanceof SakuraZManager.MenuHolder var10xx) {
                                    var10xx.loadingFailed = true;
                                    this.showPlayerIndexLoading(var9xx, var10xx);
                                    var9xx.sendMessage(
                                       color(
                                          this.getConfig()
                                             .getString("messages.player-list-load-failed", "&cCould not load the saved player list. Check the server log.")
                                       )
                                    );
                                 }
                              }
                           } else {
                              HashSet var4x = new HashSet(var7);
                              HashMap var5xx = new HashMap(var9x);

                              for (Player var7x : Bukkit.getOnlinePlayers()) {
                                 var4x.add(var7x.getUniqueId());
                                 var5xx.put(var7x.getUniqueId(), var7x.getName());
                              }

                              this.playerNameCache = Map.copyOf(var5xx);
                              this.playerIndexCache = List.copyOf(var4x);
                              this.refreshOpenPlayerMenus();
                           }
                        }
                     );
               }
            );
      }
   }

   static Set<UUID> discoverPlayerIds(Collection<Path> var0, Collection<UUID> var1, Collection<UUID> var2) throws IOException {
      HashSet<UUID> var3 = new HashSet<>(var1);
      var3.addAll(var2);

      for (Path var5 : var0) {
         if (Files.isDirectory(var5)) {
            try (Stream<Path> var6 = Files.list(var5)) {
               var6.filter(var0x -> Files.isRegularFile(var0x))
                  .map(var0x -> var0x.getFileName().toString())
                  .filter(var0x -> var0x.endsWith(".dat"))
                  .forEach(var1x -> {
                     try {
                        var3.add(UUID.fromString(var1x.substring(0, var1x.length() - 4)));
                     } catch (IllegalArgumentException var3x) {
                     }
                  });
            }
         }
      }

      return Set.copyOf(var3);
   }

   private void refreshOpenPlayerMenus() {
      for (Player var2 : Bukkit.getOnlinePlayers()) {
         if (var2.getOpenInventory().getTopInventory().getHolder() instanceof SakuraZManager.MenuHolder var3) {
            var3.loadingFailed = false;
            var3.orderedPlayers = null;
            var3.allPlayers = null;
            this.openPage(var2, 0, var3);
         }
      }
   }

   private List<OfflinePlayer> playerResults(SakuraZManager.MenuHolder var1, List<OfflinePlayer> var2) {
      Comparator<OfflinePlayer> var3 = this.playerListComparator(var1);
      LinkedHashMap<UUID, OfflinePlayer> var4 = new LinkedHashMap<>();

      for (OfflinePlayer var6 : var2) {
         if (this.matchesPlayerSearch(var6, var1.query)) {
            var4.putIfAbsent(var6.getUniqueId(), var6);
         }
      }

      return var4.values().stream().sorted(var3).toList();
   }

   private boolean matchesPlayerSearch(OfflinePlayer var1, String var2) {
      if (var2 != null && !var2.isBlank()) {
         String var3 = var2.toLowerCase(Locale.ROOT);
         return this.playerName(var1).toLowerCase(Locale.ROOT).contains(var3) || var1.getUniqueId().toString().toLowerCase(Locale.ROOT).contains(var3);
      } else {
         return true;
      }
   }

   private Comparator<OfflinePlayer> playerListComparator(SakuraZManager.MenuHolder var1) {
      Comparator<OfflinePlayer> var2 = Comparator.comparing(this::playerName, String.CASE_INSENSITIVE_ORDER)
         .thenComparing(var0 -> var0.getUniqueId().toString());

      Comparator<OfflinePlayer> var3 = switch (var1.sortMode) {
         case "offline" -> Comparator.comparing(OfflinePlayer::isOnline);
         case "last-seen" -> Comparator.<OfflinePlayer>comparingLong(var1x -> var1x.isOnline() ? Long.MAX_VALUE : this.lastPlayed(var1x))
            .reversed()
            .thenComparing(Comparator.comparing(OfflinePlayer::isOnline).reversed());
         case "banned" -> {
            HashMap<UUID, Integer> var6 = new HashMap<>();
            yield Comparator.<OfflinePlayer>comparingInt(
                  var3x -> var6.computeIfAbsent(var3x.getUniqueId(), var3xx -> this.findBan(var3x, var1.bans) == null ? 1 : 0)
               )
               .thenComparing(Comparator.comparing(OfflinePlayer::isOnline).reversed());
         }
         default -> Comparator.comparing(OfflinePlayer::isOnline).reversed();
      };
      return var3.thenComparing(var2);
   }

   private String sortLoreLabel(String var1, String var2) {
      String var3 = this.getConfig().getString("gui.sort.lore-labels." + var1, var1);
      String var4 = this.getConfig().getString("gui.sort.lore-highlight." + (var1.equals(var2) ? "selected" : "unselected"), var1.equals(var2) ? "&a" : "&7");
      return var4 + var3;
   }

   private String accountTypeKey(OfflinePlayer var1) {
      if (this.fastLogin == null) {
         return this.getServer().getOnlineMode() ? "premium" : "crack";
      } else {
         return this.accountTypeCache.getOrDefault(var1.getUniqueId(), "unknown");
      }
   }

   private String accountTypeLabel(OfflinePlayer var1) {
      String var2 = this.accountTypeKey(var1);

      String var3 = switch (var2) {
         case "premium" -> "&aPremium";
         case "crack" -> "&cCrack";
         default -> "&7Unknown";
      };
      return this.getConfig().getString("gui.player.account." + var2, var3);
   }

   private List<String> sortModes() {
      List var1 = this.getConfig()
         .getStringList("gui.sort.order")
         .stream()
         .map(var0 -> var0.toLowerCase(Locale.ROOT))
         .filter(Set.of("online", "offline", "last-seen", "banned")::contains)
         .distinct()
         .toList();
      return var1.isEmpty() ? List.of("online", "offline", "last-seen", "banned") : var1;
   }

   private String defaultSortMode() {
      String var1 = this.getConfig().getString("gui.sort.default", "online").toLowerCase(Locale.ROOT);
      return this.sortModes().contains(var1) ? var1 : this.sortModes().get(0);
   }

   private String sortModeName(String var1) {
      String var2 = switch (var1) {
         case "offline" -> "Offline first";
         case "last-seen" -> "Last seen";
         case "banned" -> "Banned first";
         default -> "Online first";
      };
      return this.getConfig().getString("gui.sort.names." + var1, var2);
   }

   private String nextSortMode(String var1) {
      List var2 = this.sortModes();
      int var3 = var2.indexOf(var1);
      return (String)var2.get((var3 + 1 + var2.size()) % var2.size());
   }

   private void showOrUpdateInventory(Player var1, Inventory var2) {
      if (var1.getOpenInventory().getTopInventory() != var2) {
         var1.openInventory(var2);
      }
   }

   private void openManagerSelector(Player var1) {
      SakuraZManager.ManagerSelectorHolder var2 = new SakuraZManager.ManagerSelectorHolder();
      Inventory var3 = Bukkit.createInventory(var2, 27, color(this.getConfig().getString("gui.selector.title", "&8SakuraZManager")));
      var2.inventory = var3;

      for (String var5 : List.of("player", "ranks", "codes")) {
         String var6 = "gui.selector.items." + var5;

         byte var7 = switch (var5) {
            case "player" -> 11;
            case "ranks" -> 15;
            default -> 13;
         };

         String var12 = switch (var5) {
            case "player" -> "CHEST";
            case "ranks" -> "BOOKSHELF";
            default -> "EMERALD";
         };
         int var14 = this.getConfig().getInt(var6 + ".slot", var7);
         ItemStack var15 = new ItemStack(this.material(var6 + ".material", var12));
         ItemMeta var11 = var15.getItemMeta();
         var11.displayName(color(this.getConfig().getString(var6 + ".name", "&b" + var5)).decoration(TextDecoration.ITALIC, false));
         var11.lore(
            SuiteText.lore(this.getConfig().getStringList(var6 + ".lore")).stream().map(var0 -> color(var0).decoration(TextDecoration.ITALIC, false)).toList()
         );
         var15.setItemMeta(var11);
         var3.setItem(var14, var15);
      }

      var1.openInventory(var3);
   }

   public void openSelectorForModule(Player var1) {
      if (this.hasPlayerManagerAccess(var1) || var1.hasPermission("code-access") || var1.hasPermission("rank-manager")) {
         this.openManagerSelector(var1);
      }
   }

   private void openPlayerSearch(Player var1, SakuraZManager.MenuHolder var2) {
      String var3 = this.getConfig().getString("gui.search.dialog.title", "&8Search players");
      String var4 = this.getConfig().getString("gui.search.dialog.input", "&7Player name");
      if (!DialogClientSupport.supportsNativeDialogs(this.suite, var1)) {
         var1.closeInventory();
         this.suite
            .searchSignGui()
            .open(
               var1,
               var2.query,
               this.getConfig().getStringList("gui.search.sign-lines"),
               this.getConfig().getString("messages.search-too-long", "&cSearch must be 80 characters or fewer."),
               var3x -> this.applyPlayerSearch(var1, var2, var3x),
               () -> {
                  if (var1.isOnline()) {
                     this.openPage(var1, var2.page, var2);
                  }
               }
            );
      } else {
         TextDialogInput var5 = DialogInput.text("query", color(var4)).width(200).initial(var2.query).maxLength(80).build();
         ActionButton var6 = ActionButton.builder(color(this.getConfig().getString("gui.search.dialog.apply", "&aSearch")))
            .action(DialogAction.customClick((var3x, var4x) -> {
               if (var4x instanceof Player var5x && var5x.getUniqueId().equals(var1.getUniqueId())) {
                  String var6x = var3x.getText("query");
                  this.getServer().getScheduler().runTask(this.suite, () -> this.applyPlayerSearch(var5x, var2, var6x));
               }
            }, (Options)Options.builder().uses(1).build()))
            .build();
         ActionButton var7 = ActionButton.builder(color(this.getConfig().getString("gui.search.dialog.cancel", "&cCancel")))
            .action(DialogAction.customClick((var3x, var4x) -> {
               if (var4x instanceof Player var5x && var5x.getUniqueId().equals(var1.getUniqueId())) {
                  this.getServer().getScheduler().runTask(this.suite, () -> {
                     if (var5x.isOnline()) {
                        this.openPage(var5x, var2.page, var2);
                     }
                  });
               }
            }, (Options)Options.builder().uses(1).build()))
            .build();
         Dialog var8 = Dialog.create(
            var4x -> ((Builder)var4x.empty())
               .base(DialogBase.builder(color(var3)).inputs(List.of(var5)).canCloseWithEscape(true).afterAction(DialogAfterAction.CLOSE).build())
               .type(DialogType.confirmation(var6, var7))
         );
         var1.closeInventory();
         var1.showDialog(var8);
      }
   }

   private void applyPlayerSearch(Player var1, SakuraZManager.MenuHolder var2, String var3) {
      if (var1.isOnline()) {
         String var4 = var3 == null ? "" : var3.strip();
         if (var4.length() > 80) {
            var1.sendMessage(color(this.getConfig().getString("messages.search-too-long", "&cSearch must be 80 characters or fewer.")));
            this.openPage(var1, var2.page, var2);
         } else {
            var2.query = var4;
            var2.orderedPlayers = null;
            this.openPage(var1, 0, var2);
         }
      }
   }

   private int selectorSlot(String var1) {
      return this.getConfig().getInt("gui.selector.items." + var1 + ".slot", var1.equals("player") ? 11 : 15);
   }

   private long lastPlayed(OfflinePlayer var1) {
      return this.lastPlayedCache.computeIfAbsent(var1.getUniqueId(), var1x -> var1.getLastPlayed());
   }

   private String playerName(OfflinePlayer var1) {
      return resolvePlayerName(var1.getName(), var1.getUniqueId(), this.playerNameCache);
   }

   static String resolvePlayerName(String var0, UUID var1, Map<UUID, String> var2) {
      if (var0 != null && !var0.isBlank() && !var0.equalsIgnoreCase(var1.toString())) {
         return var0;
      }

      String var3 = (String)var2.get(var1);
      return var3 != null && !var3.isBlank() ? var3 : var1.toString();
   }

   private void setPlayerHead(Inventory var1, int var2, OfflinePlayer var3, int var4, int var5, String var6, SakuraZManager.BanSnapshot var7) {
      Material var8 = this.material("gui.items.player.material");
      ItemStack var9 = new ItemStack(var8);
      ItemMeta var10 = var9.getItemMeta();
      boolean var11 = var10 instanceof SkullMeta;
      if (var10 instanceof SkullMeta var12 && var3.isOnline()) {
         var12.setOwningPlayer(var3);
      }

      String var17 = this.getConfig()
         .getString(var3.isOnline() ? "gui.player.status.online" : "gui.player.status.offline", var3.isOnline() ? "&aOnline" : "&7Offline");
      String var13 = this.lastSeen(var3);
      SakuraZManager.ManagedBan var14 = this.findBan(var3, var7);
      String var15 = var7.available()
         ? (var14 == null ? this.getConfig().getString("gui.player.banned.no", "&afalse") : this.getConfig().getString("gui.player.banned.yes", "&ctrue"))
         : this.getConfig().getString("gui.player.banned.unknown", "&7Unknown");
      var10.displayName(
         color(
               format(
                  this.getConfig().getString("gui.items.player.name", "&b%player%"),
                  "player",
                  this.playerName(var3),
                  "uuid",
                  var3.getUniqueId().toString(),
                  "status",
                  var17,
                  "last_seen",
                  var13,
                  "account",
                  var6,
                  "banned",
                  var15,
                  "ban_reason",
                  var14 == null ? "" : var14.reason(),
                  "ban_expiry",
                  var14 == null ? "" : this.formatBanExpiry(var14.expiresAt()),
                  "page",
                  Integer.toString(var4 + 1),
                  "pages",
                  Integer.toString(var5)
               )
            )
            .decoration(TextDecoration.ITALIC, false)
      );
      List<String> var16 = uuidLast(
         this.getConfig().getStringList("gui.items.player.lore"), this.getConfig().getString("gui.items.player.uuid-line", "&7UUID: &f%uuid%")
      );
      var10.lore(
         SuiteText.lore(var16)
            .stream()
            .filter(var1x -> var14 != null || !var1x.contains("%ban_reason%") && !var1x.contains("%ban_expiry%"))
            .map(
               var9x -> color(
                     format(
                        var9x,
                        "player",
                        this.playerName(var3),
                        "uuid",
                        var3.getUniqueId().toString(),
                        "status",
                        var17,
                        "last_seen",
                        var13,
                        "account",
                        var6,
                        "banned",
                        var15,
                        "ban_reason",
                        var14 == null ? "" : var14.reason(),
                        "ban_expiry",
                        var14 == null ? "" : this.formatBanExpiry(var14.expiresAt()),
                        "page",
                        Integer.toString(var4 + 1),
                        "pages",
                        Integer.toString(var5)
                     )
                  )
                  .decoration(TextDecoration.ITALIC, false)
            )
            .toList()
      );
      var9.setItemMeta(var10);
      if (var11) {
         hideProfileTooltip(var9);
      }

      var1.setItem(var2, var9);
   }

   private void openPlayerMenu(Player var1, UUID var2, String var3, int var4) {
      SakuraZManager.PlayerMenuHolder var5 = new SakuraZManager.PlayerMenuHolder(var2, var3, var4);
      Inventory var6 = Bukkit.createInventory(
         var5, managementSize(this.getConfig()), color(format(this.getConfig().getString("gui.management.title", "&8Manage %player%"), "player", var3))
      );
      var5.inventory = var6;
      String var7 = this.balanceText(var2, 0);
      String var8 = this.balanceText(var2, 1);
      String var9 = this.candyBalanceText(var2);
      this.setManagementItem(var6, this.managementSlot("money"), "money", var2, var3, var7, var8, var9);
      this.setManagementItem(var6, this.managementSlot("shards"), "shards", var2, var3, var7, var8, var9);
      this.setManagementItem(var6, this.managementSlot("candy"), "candy", var2, var3, var7, var8, var9);
      this.setManagementItem(var6, this.managementSlot("inventory"), "inventory", var2, var3, var7, var8, var9);
      this.setManagementItem(var6, this.managementSlot("ender-chest"), "ender-chest", var2, var3, var7, var8, var9);
      this.setManagementItem(var6, this.managementSlot("ranks"), "ranks", var2, var3, var7, var8, var9);
      this.setManagementItem(var6, this.managementSlot("homes"), "homes", var2, var3, var7, var8, var9);
      this.setManagementItem(var6, this.managementSlot("back"), "back", var2, var3, var7, var8, var9);
      var1.openInventory(var6);
   }

   private IceHomes homesModule() {
      return this.suite.module("SakuraZHomes") instanceof IceHomes var2 && var2.isEnabled() ? var2 : null;
   }

   private void openHomeManager(Player var1, UUID var2, String var3, int var4, int var5) {
      IceHomes var6 = this.homesModule();
      if (var6 == null) {
         var1.sendMessage(color(this.getConfig().getString("messages.home-manager-unavailable", "&cSakuraZHomes is not available.")));
      } else {
         List var7 = var6.managerHomes(var2);
         int var8 = Math.max(1, (var7.size() + 45 - 1) / 45);
         int var9 = Math.max(0, Math.min(var5, var8 - 1));
         int var10 = var9 * 45;
         List var11 = List.copyOf(var7.subList(var10, Math.min(var10 + 45, var7.size())));
         SakuraZManager.HomeManagerHolder var12 = new SakuraZManager.HomeManagerHolder(var2, var3, var4, var9, var11);
         Inventory var13 = Bukkit.createInventory(
            var12,
            54,
            color(
               format(
                  this.getConfig().getString("gui.home-manager.title", "&8Homes: %player% &7(%page%/%pages%)"),
                  "player",
                  var3,
                  "page",
                  Integer.toString(var9 + 1),
                  "pages",
                  Integer.toString(var8)
               )
            )
         );
         var12.inventory = var13;
         if (var11.isEmpty()) {
            this.setHomeMenuItem(
               var13,
               22,
               "gui.home-manager.items.empty",
               "BARRIER",
               "&cNo Homes",
               List.of("&7This player has no saved homes."),
               "page",
               Integer.toString(var9 + 1),
               "pages",
               Integer.toString(var8)
            );
         } else {
            for (int var14 = 0; var14 < var11.size(); var14++) {
               this.setManagerHomeItem(var13, var14, "gui.home-manager.items.home", (IceHomes.ManagerHome)var11.get(var14), var3, var9, var8);
            }
         }

         if (var9 > 0) {
            this.setHomeMenuItem(
               var13,
               this.configSlot("gui.home-manager.items.previous.slot", 45),
               "gui.home-manager.items.previous",
               "ARROW",
               "&ePrevious Page",
               List.of("&7Page %page% of %pages%"),
               "page",
               Integer.toString(var9 + 1),
               "pages",
               Integer.toString(var8)
            );
         }

         this.setHomeMenuItem(
            var13,
            this.configSlot("gui.home-manager.items.back.slot", 49),
            "gui.home-manager.items.back",
            "ARROW",
            "&eBack",
            List.of("&7Return to the player manager.")
         );
         if (var9 + 1 < var8) {
            this.setHomeMenuItem(
               var13,
               this.configSlot("gui.home-manager.items.next.slot", 53),
               "gui.home-manager.items.next",
               "ARROW",
               "&eNext Page",
               List.of("&7Page %page% of %pages%"),
               "page",
               Integer.toString(var9 + 1),
               "pages",
               Integer.toString(var8)
            );
         }

         var1.openInventory(var13);
      }
   }

   private void openHomeDetails(Player var1, SakuraZManager.HomeManagerHolder var2, IceHomes.ManagerHome var3) {
      IceHomes var4 = this.homesModule();
      if (var4 == null) {
         var1.sendMessage(color(this.getConfig().getString("messages.home-manager-unavailable", "&cSakuraZHomes is not available.")));
      } else if (!var4.isManagedHomeCurrent(var2.targetId, var3.slot(), var3.generation())) {
         var1.sendMessage(color(this.getConfig().getString("messages.home-manager-stale", "&eThat home changed. The list has been refreshed.")));
         this.openHomeManager(var1, var2.targetId, var2.targetName, var2.playerPage, var2.page);
      } else {
         SakuraZManager.HomeDetailsHolder var5 = new SakuraZManager.HomeDetailsHolder(var2.targetId, var2.targetName, var2.playerPage, var2.page, var3);
         Inventory var6 = Bukkit.createInventory(
            var5,
            27,
            color(
               format(
                  this.getConfig().getString("gui.home-manager.details.title", "&8Home: %name%"),
                  "player",
                  var2.targetName,
                  "name",
                  var3.name(),
                  "slot",
                  Integer.toString(var3.slot())
               )
            )
         );
         var5.inventory = var6;
         this.setManagerHomeItem(
            var6, this.configSlot("gui.home-manager.details.items.home.slot", 13), "gui.home-manager.details.items.home", var3, var2.targetName, 0, 1
         );
         this.setHomeMenuItem(
            var6,
            this.configSlot("gui.home-manager.details.items.teleport.slot", 11),
            "gui.home-manager.details.items.teleport",
            "ENDER_PEARL",
            "&aVisit Home",
            List.of("&7Teleport yourself to this home."),
            "player",
            var2.targetName,
            "name",
            var3.name(),
            "slot",
            Integer.toString(var3.slot())
         );
         this.setHomeMenuItem(
            var6,
            this.configSlot("gui.home-manager.details.items.delete.slot", 15),
            "gui.home-manager.details.items.delete",
            "RED_DYE",
            "&cDelete Home",
            List.of("&7Ask for confirmation before deleting this home."),
            "player",
            var2.targetName,
            "name",
            var3.name(),
            "slot",
            Integer.toString(var3.slot())
         );
         this.setHomeMenuItem(
            var6,
            this.configSlot("gui.home-manager.details.items.back.slot", 22),
            "gui.home-manager.details.items.back",
            "ARROW",
            "&eBack",
            List.of("&7Return to this player's homes.")
         );
         var1.openInventory(var6);
      }
   }

   private void openHomeDeleteConfirm(Player var1, SakuraZManager.HomeDetailsHolder var2) {
      SakuraZManager.HomeDeleteHolder var3 = new SakuraZManager.HomeDeleteHolder(var2.targetId, var2.targetName, var2.playerPage, var2.homePage, var2.home);
      Inventory var4 = Bukkit.createInventory(
         var3,
         27,
         color(
            format(
               this.getConfig().getString("gui.home-manager.confirm.title", "&cDelete Home?"),
               "player",
               var2.targetName,
               "name",
               var2.home.name(),
               "slot",
               Integer.toString(var2.home.slot())
            )
         )
      );
      var3.inventory = var4;
      this.setManagerHomeItem(
         var4, this.configSlot("gui.home-manager.confirm.items.home.slot", 13), "gui.home-manager.confirm.items.home", var2.home, var2.targetName, 0, 1
      );
      this.setHomeMenuItem(
         var4,
         this.configSlot("gui.home-manager.confirm.items.cancel.slot", 11),
         "gui.home-manager.confirm.items.cancel",
         "ARROW",
         "&eCancel",
         List.of("&7Keep this home."),
         "player",
         var2.targetName,
         "name",
         var2.home.name(),
         "slot",
         Integer.toString(var2.home.slot())
      );
      this.setHomeMenuItem(
         var4,
         this.configSlot("gui.home-manager.confirm.items.confirm.slot", 15),
         "gui.home-manager.confirm.items.confirm",
         "RED_DYE",
         "&cConfirm Delete",
         List.of(),
         "player",
         var2.targetName,
         "name",
         var2.home.name(),
         "slot",
         Integer.toString(var2.home.slot())
      );
      var1.openInventory(var4);
   }

   private void handleHomeManagerClick(Player var1, SakuraZManager.HomeManagerHolder var2, int var3) {
      if (var3 == this.configSlot("gui.home-manager.items.back.slot", 49)) {
         this.openPlayerMenu(var1, var2.targetId, var2.targetName, var2.playerPage);
      } else if (var3 == this.configSlot("gui.home-manager.items.previous.slot", 45) && var2.page > 0) {
         IceMenuSounds.page(var1);
         this.openHomeManager(var1, var2.targetId, var2.targetName, var2.playerPage, var2.page - 1);
      } else if (var3 == this.configSlot("gui.home-manager.items.next.slot", 53)) {
         IceHomes var4 = this.homesModule();
         if (var4 == null) {
            return;
         }

         int var5 = Math.max(1, (var4.managerHomes(var2.targetId).size() + 45 - 1) / 45);
         if (var2.page + 1 < var5) {
            IceMenuSounds.page(var1);
            this.openHomeManager(var1, var2.targetId, var2.targetName, var2.playerPage, var2.page + 1);
         }
      } else if (var3 >= 0 && var3 < var2.homes.size()) {
         this.openHomeDetails(var1, var2, var2.homes.get(var3));
      }
   }

   private void handleHomeDetailsClick(Player var1, SakuraZManager.HomeDetailsHolder var2, int var3) {
      if (var3 == this.configSlot("gui.home-manager.details.items.back.slot", 22)) {
         this.openHomeManager(var1, var2.targetId, var2.targetName, var2.playerPage, var2.homePage);
      } else if (var3 == this.configSlot("gui.home-manager.details.items.teleport.slot", 11)) {
         this.teleportManagerToHome(var1, var2);
      } else if (var3 == this.configSlot("gui.home-manager.details.items.delete.slot", 15)) {
         this.openHomeDeleteConfirm(var1, var2);
      }
   }

   private void handleHomeDeleteClick(Player var1, SakuraZManager.HomeDeleteHolder var2, int var3) {
      if (var3 == this.configSlot("gui.home-manager.confirm.items.cancel.slot", 11)) {
         SakuraZManager.HomeManagerHolder var4 = new SakuraZManager.HomeManagerHolder(
            var2.targetId, var2.targetName, var2.playerPage, var2.homePage, List.of(var2.home)
         );
         this.openHomeDetails(var1, var4, var2.home);
      } else if (var3 == this.configSlot("gui.home-manager.confirm.items.confirm.slot", 15)) {
         this.deleteManagedHome(var1, var2);
      }
   }

   private void teleportManagerToHome(Player var1, SakuraZManager.HomeDetailsHolder var2) {
      IceHomes var3 = this.homesModule();
      if (var3 == null) {
         var1.sendMessage(color(this.getConfig().getString("messages.home-manager-unavailable", "&cSakuraZHomes is not available.")));
      } else {
         IceHomes.ManagerHome var4 = var2.home;
         if (!var3.isManagedHomeCurrent(var2.targetId, var4.slot(), var4.generation())) {
            var1.sendMessage(color(this.getConfig().getString("messages.home-manager-stale", "&eThat home changed. The list has been refreshed.")));
            this.openHomeManager(var1, var2.targetId, var2.targetName, var2.playerPage, var2.homePage);
         } else {
            World var5 = this.getServer().getWorld(var4.world());
            if (var5 == null) {
               var1.sendMessage(color(this.getConfig().getString("messages.home-manager-no-world", "&cThe world for this home is unavailable.")));
            } else {
               Location var6 = new Location(var5, var4.x(), var4.y(), var4.z(), var4.yaw(), var4.pitch());
               var1.closeInventory();
               var1.sendMessage(
                  color(format(this.getConfig().getString("messages.home-manager-teleport-start", "&aTeleporting to %name%..."), "name", var4.name()))
               );

               try {
                  var1.teleportAsync(var6, TeleportCause.PLUGIN)
                     .whenComplete(
                        (var4x, var5x) -> {
                           if (this.isEnabled() && var1.isOnline()) {
                              this.getServer()
                                 .getScheduler()
                                 .runTask(
                                    this.suite,
                                    () -> {
                                       if (this.isEnabled() && var1.isOnline()) {
                                          if (var5x != null) {
                                             this.getLogger()
                                                .log(Level.WARNING, "Could not teleport Manager to home " + var4.slot() + " for " + var2.targetId + ".", var5x);
                                             var1.sendMessage(
                                                color(
                                                   format(
                                                      this.getConfig().getString("messages.home-manager-teleport-failed", "&cCould not teleport to %name%."),
                                                      "name",
                                                      var4.name()
                                                   )
                                                )
                                             );
                                          } else if (Boolean.TRUE.equals(var4x)) {
                                             var1.sendMessage(
                                                color(
                                                   format(
                                                      this.getConfig().getString("messages.home-manager-teleport-success", "&aTeleported to %name%."),
                                                      "name",
                                                      var4.name()
                                                   )
                                                )
                                             );
                                          } else {
                                             var1.sendMessage(
                                                color(
                                                   format(
                                                      this.getConfig().getString("messages.home-manager-teleport-failed", "&cCould not teleport to %name%."),
                                                      "name",
                                                      var4.name()
                                                   )
                                                )
                                             );
                                          }
                                       }
                                    }
                                 );
                           }
                        }
                     );
               } catch (RuntimeException var8) {
                  this.getLogger().log(Level.WARNING, "Could not start Manager teleport to home " + var4.slot() + " for " + var2.targetId + ".", var8);
                  var1.sendMessage(
                     color(format(this.getConfig().getString("messages.home-manager-teleport-failed", "&cCould not teleport to %name%."), "name", var4.name()))
                  );
               }
            }
         }
      }
   }

   private void deleteManagedHome(Player var1, SakuraZManager.HomeDeleteHolder var2) {
      IceHomes var3 = this.homesModule();
      if (var3 == null) {
         var1.sendMessage(color(this.getConfig().getString("messages.home-manager-unavailable", "&cSakuraZHomes is not available.")));
      } else {
         try {
            if (!var3.deleteManagedHome(var2.targetId, var2.home.slot(), var2.home.generation())) {
               var1.sendMessage(color(this.getConfig().getString("messages.home-manager-stale", "&eThat home changed. The list has been refreshed.")));
               this.openHomeManager(var1, var2.targetId, var2.targetName, var2.playerPage, var2.homePage);
               return;
            }

            var1.sendMessage(
               color(
                  format(
                     this.getConfig().getString("messages.home-manager-delete-success", "&aDeleted home %name% for %player%."),
                     "name",
                     var2.home.name(),
                     "player",
                     var2.targetName
                  )
               )
            );
            this.openHomeManager(var1, var2.targetId, var2.targetName, var2.playerPage, var2.homePage);
         } catch (IOException var5) {
            this.getLogger().log(Level.SEVERE, "Could not delete home " + var2.home.slot() + " for player " + var2.targetId + ".", var5);
            var1.sendMessage(
               color(
                  format(
                     this.getConfig().getString("messages.home-manager-delete-failed", "&cCould not delete home %name%. Check the console."),
                     "name",
                     var2.home.name()
                  )
               )
            );
            this.openHomeManager(var1, var2.targetId, var2.targetName, var2.playerPage, var2.homePage);
         }
      }
   }

   private void setManagerHomeItem(Inventory var1, int var2, String var3, IceHomes.ManagerHome var4, String var5, int var6, int var7) {
      Material var8 = Material.matchMaterial(var4.icon());
      if (var8 == null || !var8.isItem()) {
         var8 = this.material(var3 + ".material", "WHITE_BED");
      }

      String var9 = Optional.ofNullable(this.getServer().getWorld(var4.world())).<String>map(WorldInfo::getName).orElse(var4.world().toString());
      String var10 = formatHomeCoordinate(var4.x());
      String var11 = formatHomeCoordinate(var4.y());
      String var12 = formatHomeCoordinate(var4.z());
      String var13 = "&e%name%";
      List<String> var14 = List.of("&7Slot: &f%slot%", "&7World: &f%world%", "&7Location: &f%x%, %y%, %z%", "&eClick to manage this home.");
      ItemStack var15 = new ItemStack(var8);
      ItemMeta var16 = var15.getItemMeta();
      String[] var17 = new String[]{
         "player",
         var5,
         "name",
         var4.name(),
         "slot",
         Integer.toString(var4.slot()),
         "world",
         var9,
         "x",
         var10,
         "y",
         var11,
         "z",
         var12,
         "page",
         Integer.toString(var6 + 1),
         "pages",
         Integer.toString(var7)
      };
      var16.displayName(color(format(this.getConfig().getString(var3 + ".name", var13), var17)).decoration(TextDecoration.ITALIC, false));
      List<String> var18 = this.getConfig().getStringList(var3 + ".lore");
      if (!this.getConfig().contains(var3 + ".lore", true)) {
         var18 = var14;
      }

      var16.lore(SuiteText.lore(var18).stream().map(var1x -> color(format(var1x, var17)).decoration(TextDecoration.ITALIC, false)).toList());
      var15.setItemMeta(var16);
      var1.setItem(var2, var15);
   }

   private void setHomeMenuItem(Inventory var1, int var2, String var3, String var4, String var5, List<String> var6, String... var7) {
      ItemStack var8 = new ItemStack(this.material(var3 + ".material", var4));
      ItemMeta var9 = var8.getItemMeta();
      var9.displayName(color(format(this.getConfig().getString(var3 + ".name", var5), var7)).decoration(TextDecoration.ITALIC, false));
      List<String> var10 = this.getConfig().getStringList(var3 + ".lore");
      if (!this.getConfig().contains(var3 + ".lore", true)) {
         var10 = var6;
      }

      var9.lore(SuiteText.lore(var10).stream().map(var1x -> color(format(var1x, var7)).decoration(TextDecoration.ITALIC, false)).toList());
      var8.setItemMeta(var9);
      var1.setItem(var2, var8);
   }

   private int configSlot(String var1, int var2) {
      return this.getConfig().getInt(var1, var2);
   }

   private static String formatHomeCoordinate(double var0) {
      return BigDecimal.valueOf(var0).stripTrailingZeros().toPlainString();
   }

   private int managementSlot(String var1) {
      return managementSlot(this.getConfig(), var1);
   }

   private void setManagementItem(Inventory var1, int var2, String var3, UUID var4, String var5, String var6, String var7, String var8) {
      String var9 = "gui.management.items." + var3;
      Material var10 = this.material(var9 + ".material", defaultManagementMaterial(var3));
      ItemStack var11 = new ItemStack(var10);
      ItemMeta var12 = var11.getItemMeta();
      String var13 = this.getConfig().getString(var9 + ".name", "&b" + var3);
      List<String> var14 = this.getConfig().getStringList(var9 + ".lore");
      String var15 = var3.equals("money") ? var6 : (var3.equals("candy") ? var8 : var7);
      String var16 = !var13.contains("%player_rank%") && !var14.stream().anyMatch(var0 -> var0.contains("%player_rank%")) ? "" : this.playerRankName(var4);
      var12.displayName(
         color(format(var13, "player", var5, "player_rank", var16, "amount", var15, "money", var6, "shards", var7, "candy", var8))
            .decoration(TextDecoration.ITALIC, false)
      );
      var12.lore(
         SuiteText.lore(var14)
            .stream()
            .map(
               var6x -> color(format(var6x, "player", var5, "amount", var15, "player_rank", var16, "money", var6, "shards", var7, "candy", var8))
                  .decoration(TextDecoration.ITALIC, false)
            )
            .toList()
      );
      var11.setItemMeta(var12);
      var1.setItem(var2, var11);
   }

   private String playerRankName(UUID var1) {
      String var2 = this.getConfig().getString("gui.management.items.ranks.unavailable", "Unavailable");
      if (this.sakuraZRanksPlugin != null && this.sakuraZRanksPlugin.isEnabled() && this.getSakuraRanks != null && this.getSakuraAssignedRanks != null) {
         try {
            return rankDisplayName(this.loadSakuraRankEntries(var1), this.getConfig().getString("gui.management.items.ranks.no-rank", "None"));
         } catch (ReflectiveOperationException | IllegalStateException | ClassCastException var4) {
            this.getLogger().log(Level.SEVERE, "Could not load SakuraZRanks rank for player " + var1 + ".", var4);
            return var2;
         }
      } else {
         return var2;
      }
   }

   static String rankDisplayName(List<SakuraZManager.RankEntry> var0, String var1) {
      String var2 = var0.stream().filter(SakuraZManager.RankEntry::assigned).map(SakuraZManager.RankEntry::name).collect(Collectors.joining(", "));
      return var2.isEmpty() ? var1 : var2;
   }

   static String rankMenuDisplayName(SakuraZManager.RankEntry var0, String var1) {
      return var0.guiName().equals(var0.name()) ? var1 : var0.guiName();
   }

   private String currencyDisplayName(int var1) {
      return switch (var1) {
         case 0 -> this.getConfig().getString("gui.dialog.currencies.money", "Money");
         case 1 -> this.getConfig().getString("gui.dialog.currencies.shards", "Shards");
         case 2 -> this.getConfig().getString("gui.dialog.currencies.candy", this.getConfig().getString("gui.dialog.candy.currency", "Candy"));
         default -> throw new IllegalArgumentException("Unknown currency.");
      };
   }

   private String currencyDialogSetting(int var1, String var2, String var3) {
      String var4 = this.getConfig().getString("gui.dialog." + var2, var3);
      return var1 == 2 ? this.getConfig().getString("gui.dialog.candy." + var2, var4) : var4;
   }

   private String currencyDialogTitleTemplate(int var1) {
      String var2 = switch (var1) {
         case 0 -> "money";
         case 1 -> "shards";
         case 2 -> "candy";
         default -> throw new IllegalArgumentException("Unknown currency.");
      };
      return this.getConfig().getString("gui.dialog.currency-titles." + var2, "&8%currency% &7%balance% &8| %player%");
   }

   private Component currencyDialogTitle(int var1, String var2, String var3, String var4) {
      Component var5 = color(format(var2, "balance", var3, "player", var4));
      return var5.replaceText(var2x -> var2x.matchLiteral("%currency%").replacement(color(this.currencyDisplayName(var1))));
   }

   private String formattedBalance(BigDecimal var1) {
      return CompactAmount.format(var1);
   }

   private boolean candyAvailable() {
      return this.sakuraZChristmasPlugin != null && this.sakuraZChristmasPlugin.isEnabled() && this.getCandyBalance != null && this.setCandyBalance != null;
   }

   private void sendCandyUnavailable(Player var1) {
      var1.sendMessage(color(this.getConfig().getString("messages.candy-unavailable", "&cSakuraZChristmas is unavailable.")));
   }

   private void openRankPage(Player var1, UUID var2, String var3, int var4, int var5) {
      if (this.sakuraZRanksPlugin != null && this.sakuraZRanksPlugin.isEnabled() && this.getSakuraRanks != null && this.getSakuraAssignedRanks != null) {
         try {
            List var6 = this.loadSakuraRankEntries(var2);
            this.renderRankPage(var1, var2, var3, var4, var6, var5, true);
         } catch (ReflectiveOperationException | IllegalStateException | ClassCastException var7) {
            this.reportRankLoadFailure(var1, var2, var7);
         }
      } else {
         var1.sendMessage(color(this.getConfig().getString("messages.rank-unavailable", "&cSakuraZRanks is unavailable.")));
      }
   }

   private List<SakuraZManager.RankEntry> loadSakuraRankEntries(UUID var1) throws ReflectiveOperationException {
      Object var2 = this.getSakuraAssignedRanks.invoke(this.sakuraZRanksPlugin, var1);
      HashSet var3 = new HashSet();
      if (var2 instanceof Collection) {
         for (Object var7 : (Collection)var2) {
            if (var7 instanceof String var5) {
               var3.add(var5);
            }
         }
      }

      Object var8 = this.getSakuraRanks.invoke(this.sakuraZRanksPlugin);
      return this.readRankEntries(var8, var3);
   }

   private List<SakuraZManager.RankEntry> loadSakuraRankDefinitions() throws ReflectiveOperationException {
      return this.readRankEntries(this.getSakuraRanks.invoke(this.sakuraZRanksPlugin), Set.of());
   }

   private List<SakuraZManager.RankEntry> readRankEntries(Object var1, Set<String> var2) throws ReflectiveOperationException {
      if (var1 instanceof List var3) {
         ArrayList var4 = new ArrayList();

         for (Object var6 : var3) {
            Class var7 = var6.getClass();
            String var8 = (String)var7.getMethod("id").invoke(var6);
            String var9 = (String)var7.getMethod("displayName").invoke(var6);
            String var10 = (String)var7.getMethod("prefix").invoke(var6);
            int var11 = (Integer)var7.getMethod("weight").invoke(var6);
            Material var12 = (Material)this.invokeRankMethod(var7, var6, "material");
            int var13 = (Integer)var7.getMethod("slot").invoke(var6);
            int var14 = (Integer)var7.getMethod("page").invoke(var6);
            String var15 = (String)var7.getMethod("guiName").invoke(var6);
            if (!(var7.getMethod("lore").invoke(var6) instanceof List var17)) {
               throw new IllegalStateException("SakuraZRanks returned invalid rank lore for " + var8 + ".");
            }

            List var18 = var17.stream().map(String.class::cast).toList();
            if (!(this.invokeRankMethod(var7, var6, "permissions") instanceof List var20)) {
               throw new IllegalStateException("SakuraZRanks returned invalid permissions for " + var8 + ".");
            }

            List var21 = var20.stream().map(String.class::cast).toList();
            boolean var22 = (Boolean)var7.getMethod("customLore").invoke(var6);
            var4.add(
               new SakuraZManager.RankEntry(
                  var8,
                  var9,
                  var10,
                  var11,
                  var12,
                  var13,
                  var14,
                  var15,
                  var18,
                  var22,
                  var21,
                  var2.stream().anyMatch(var1x -> var8.equalsIgnoreCase(var1x)),
                  false
               )
            );
         }

         return sortRankEntries(var4);
      } else {
         throw new IllegalStateException("SakuraZRanks returned an invalid rank list.");
      }
   }

   private Object invokeRankMethod(Class<?> var1, Object var2, String var3) throws IllegalStateException {
      try {
         return var1.getMethod(var3).invoke(var2);
      } catch (ReflectiveOperationException var5) {
         throw new IllegalStateException("SakuraZRanks returned an unsupported rank definition: " + var3, var5);
      }
   }

   private void renderRankPage(Player var1, UUID var2, String var3, int var4, List<SakuraZManager.RankEntry> var5, int var6, boolean var7) {
      int var8 = totalRankPages(var5);
      int var9 = Math.max(0, Math.min(var6, var8 - 1));
      Inventory var10 = var1.getOpenInventory().getTopInventory();
      SakuraZManager.RankMenuHolder var11 = var10.getHolder() instanceof SakuraZManager.RankMenuHolder var12
            && var12.targetId.equals(var2)
            && var12.playerPage == var4
            && var12.targetName.equals(var3)
         ? var12
         : new SakuraZManager.RankMenuHolder(var2, var3, var4, var9, var5, var7);
      var11.page = var9;
      var11.ranks = List.copyOf(var5);
      var11.ready = var7;
      String var16 = format(
         this.getConfig().getString("gui.ranks.title", "&8Ranks: %player% &7(%page%/%pages%)"),
         "player",
         var3,
         "page",
         Integer.toString(var9 + 1),
         "pages",
         Integer.toString(var8)
      );
      Inventory var17 = var11.inventory;
      if (var17 == null) {
         var17 = Bukkit.createInventory(var11, 54, color(var16));
         var11.inventory = var17;
      } else {
         var17.clear();
      }

      if (var5.isEmpty()) {
         this.setConfiguredItem(var17, 22, "gui.ranks.items.empty", var9, var8);
      } else {
         for (SakuraZManager.RankEntry var15 : var5) {
            if (var15.page() == var9) {
               this.setRankItem(var17, var15.slot(), var15, var3, var9, var8, var7);
            }
         }
      }

      if (var9 > 0) {
         this.setConfiguredItem(var17, 45, "gui.ranks.items.previous", var9, var8);
      }

      if (var9 + 1 < var8) {
         this.setConfiguredItem(var17, 53, "gui.ranks.items.next", var9, var8);
      }

      this.setConfiguredItem(
         var17,
         this.getConfig().getInt("gui.ranks.items.mode.slot", 48),
         "gui.ranks.items.mode." + (var11.temporaryMode ? "temporary" : "permanent"),
         var9,
         var8
      );
      this.setConfiguredItem(var17, 49, "gui.ranks.items.back", var9, var8);
      this.showOrUpdateInventory(var1, var17);
   }

   private void openRankPermissionRanks(Player var1, int var2) {
      if (!this.sakuraRanksPermissionApiAvailable()) {
         this.sendRankUnavailable(var1);
      } else {
         try {
            this.renderRankPermissionRanks(var1, this.loadSakuraRankDefinitions(), var2);
         } catch (ReflectiveOperationException | IllegalStateException | ClassCastException var4) {
            this.reportRankLoadFailure(var1, null, var4);
         }
      }
   }

   private boolean sakuraRanksPermissionApiAvailable() {
      return this.sakuraZRanksPlugin != null
         && this.sakuraZRanksPlugin.isEnabled()
         && this.getSakuraRanks != null
         && this.getSakuraRankPermissionOptions != null
         && this.toggleSakuraRankPermission != null;
   }

   private void sendRankUnavailable(Player var1) {
      var1.sendMessage(color(this.getConfig().getString("messages.rank-unavailable", "&cSakuraZRanks is unavailable.")));
   }

   private void renderRankPermissionRanks(Player var1, List<SakuraZManager.RankEntry> var2, int var3) {
      int var4 = totalRankPages(var2);
      int var5 = Math.max(0, Math.min(var3, var4 - 1));
      Inventory var6 = var1.getOpenInventory().getTopInventory();
      SakuraZManager.RankPermissionRanksHolder var7 = var6.getHolder() instanceof SakuraZManager.RankPermissionRanksHolder var8
         ? var8
         : new SakuraZManager.RankPermissionRanksHolder(var5, var2);
      var7.page = var5;
      var7.ranks = List.copyOf(var2);
      String var12 = format(
         this.getConfig().getString("gui.rank-permissions.ranks.title", "&8Rank Manager &7(%page%/%pages%)"),
         "page",
         Integer.toString(var5 + 1),
         "pages",
         Integer.toString(var4)
      );
      Inventory var13 = var7.inventory;
      if (var13 == null) {
         var13 = Bukkit.createInventory(var7, 54, color(var12));
         var7.inventory = var13;
      } else {
         var13.clear();
      }

      if (var2.isEmpty()) {
         String var10 = "gui.rank-permissions.ranks.items.empty";
         this.setConfiguredItem(var13, this.getConfig().getInt(var10 + ".slot", 22), var10, var5, var4);
      } else {
         for (SakuraZManager.RankEntry var11 : var2) {
            if (var11.page() == var5) {
               this.setRankPermissionRankItem(var13, var11, var5, var4);
            }
         }
      }

      if (var5 > 0) {
         this.renderRankPermissionControl(var13, "ranks", "previous", var5, var4, null);
      }

      if (var5 + 1 < var4) {
         this.renderRankPermissionControl(var13, "ranks", "next", var5, var4, null);
      }

      this.renderRankPermissionControl(var13, "ranks", "back", var5, var4, null);
      this.showOrUpdateInventory(var1, var13);
   }

   private void setRankPermissionRankItem(Inventory var1, SakuraZManager.RankEntry var2, int var3, int var4) {
      String var5 = "gui.rank-permissions.ranks.items.rank";
      ItemStack var6 = new ItemStack(var2.material());
      ItemMeta var7 = var6.getItemMeta();
      String var8 = rankMenuDisplayName(var2, this.getConfig().getString(var5 + ".name", "&b%group%"));
      var7.displayName(
         color(
               format(
                  var8,
                  "group",
                  var2.name(),
                  "rank",
                  var2.name(),
                  "id",
                  var2.id(),
                  "prefix",
                  var2.prefix(),
                  "weight",
                  Integer.toString(var2.weight()),
                  "slot",
                  Integer.toString(var2.slot()),
                  "page",
                  Integer.toString(var3 + 1),
                  "pages",
                  Integer.toString(var4),
                  "permission_count",
                  Integer.toString(var2.permissions().size())
               )
            )
            .decoration(TextDecoration.ITALIC, false)
      );
      List<String> var9 = var2.customLore() ? var2.lore() : this.getConfig().getStringList(var5 + ".lore");
      var7.lore(
         SuiteText.lore(var9)
            .stream()
            .map(
               var3x -> color(
                     format(
                        var3x,
                        "group",
                        var2.name(),
                        "rank",
                        var2.name(),
                        "id",
                        var2.id(),
                        "prefix",
                        var2.prefix(),
                        "weight",
                        Integer.toString(var2.weight()),
                        "slot",
                        Integer.toString(var2.slot()),
                        "page",
                        Integer.toString(var3 + 1),
                        "pages",
                        Integer.toString(var4),
                        "permission_count",
                        Integer.toString(var2.permissions().size())
                     )
                  )
                  .decoration(TextDecoration.ITALIC, false)
            )
            .toList()
      );
      var6.setItemMeta(var7);
      var1.setItem(var2.slot(), var6);
   }

   private void openRankPermissionEditor(Player var1, String var2, int var3, int var4) {
      if (!this.sakuraRanksPermissionApiAvailable()) {
         this.sendRankUnavailable(var1);
      } else {
         try {
            List<SakuraZManager.RankEntry> var5 = this.loadSakuraRankDefinitions();
            SakuraZManager.RankEntry var6 = var5.stream()
               .filter(var1x -> var1x.id().equalsIgnoreCase(var2))
               .findFirst()
               .orElseThrow(() -> new IllegalStateException("Unknown SakuraZ rank: " + var2));
            if (!(this.getSakuraRankPermissionOptions.invoke(this.sakuraZRanksPlugin, var6.id()) instanceof List var8)) {
               throw new IllegalStateException("SakuraZRanks returned an invalid permission option list.");
            }

            List<String> var9 = var8.stream().map(String.class::cast).toList();
            this.renderRankPermissionEditor(var1, var6, var3, var9, var4);
         } catch (ReflectiveOperationException | IllegalStateException | ClassCastException var10) {
            this.reportRankLoadFailure(var1, null, var10);
         }
      }
   }

   private void renderRankPermissionEditor(Player var1, SakuraZManager.RankEntry var2, int var3, List<String> var4, int var5) {
      int var6 = totalPermissionPages(var4.size());
      int var7 = Math.max(0, Math.min(var5, var6 - 1));
      Inventory var8 = var1.getOpenInventory().getTopInventory();
      SakuraZManager.RankPermissionEditorHolder var9 = var8.getHolder() instanceof SakuraZManager.RankPermissionEditorHolder var10
            && var10.rank.id().equalsIgnoreCase(var2.id())
            && var10.ranksPage == var3
         ? var10
         : new SakuraZManager.RankPermissionEditorHolder(var2, var3, var7, var4);
      var9.rank = var2;
      var9.ranksPage = var3;
      var9.page = var7;
      var9.permissions = List.copyOf(var4);
      String var16 = format(
         this.getConfig().getString("gui.rank-permissions.permissions.title", "&8%rank% Permissions &7(%page%/%pages%)"),
         "rank",
         var2.name(),
         "id",
         var2.id(),
         "page",
         Integer.toString(var7 + 1),
         "pages",
         Integer.toString(var6)
      );
      Inventory var17 = var9.inventory;
      if (var17 == null) {
         var17 = Bukkit.createInventory(var9, 54, color(var16));
         var9.inventory = var17;
      } else {
         var17.clear();
      }

      if (var4.isEmpty()) {
         String var12 = "gui.rank-permissions.permissions.items.empty";
         this.setConfiguredItem(var17, this.getConfig().getInt(var12 + ".slot", 22), var12, var7, var6);
      } else {
         int var18 = this.getConfig().getInt("gui.rank-permissions.permissions.items.permission.start-slot", 0);
         int var13 = var7 * 45;
         int var14 = Math.min(var13 + 45, var4.size());

         for (int var15 = var13; var15 < var14; var15++) {
            this.setRankPermissionItem(var17, var2, (String)var4.get(var15), permissionSlot(var15 - var13, var18), var7, var6);
         }
      }

      if (var7 > 0) {
         this.renderRankPermissionControl(var17, "permissions", "previous", var7, var6, var2.name());
      }

      if (var7 + 1 < var6) {
         this.renderRankPermissionControl(var17, "permissions", "next", var7, var6, var2.name());
      }

      this.renderRankPermissionControl(var17, "permissions", "back", var7, var6, var2.name());
      this.showOrUpdateInventory(var1, var17);
   }

   private void setRankPermissionItem(Inventory var1, SakuraZManager.RankEntry var2, String var3, int var4, int var5, int var6) {
      boolean var7 = var2.permissions().stream().anyMatch(var1x -> var1x.equalsIgnoreCase(var3));
      String var8 = this.getConfig().getString("gui.rank-permissions.permissions.status." + (var7 ? "enabled" : "disabled"), var7 ? "&aEnabled" : "&cDisabled");
      String var9 = this.getConfig().getString("gui.rank-permissions.permissions.action." + (var7 ? "disable" : "enable"), var7 ? "disable" : "enable");
      String var10 = "gui.rank-permissions.permissions.items.permission";
      String var11 = var7 ? "enabled-material" : "disabled-material";
      ItemStack var12 = new ItemStack(this.material(var10 + "." + var11, var7 ? "LIME_DYE" : "GRAY_DYE"));
      ItemMeta var13 = var12.getItemMeta();
      String var14 = this.getConfig().getString(var10 + ".name", "&b%permission%");
      var13.displayName(
         color(
               format(
                  var14,
                  "permission",
                  var3,
                  "rank",
                  var2.name(),
                  "id",
                  var2.id(),
                  "status",
                  var8,
                  "action",
                  var9,
                  "page",
                  Integer.toString(var5 + 1),
                  "pages",
                  Integer.toString(var6)
               )
            )
            .decoration(TextDecoration.ITALIC, false)
      );
      var13.lore(
         SuiteText.lore(this.getConfig().getStringList(var10 + ".lore"))
            .stream()
            .map(
               var6x -> color(
                     format(
                        var6x,
                        "permission",
                        var3,
                        "rank",
                        var2.name(),
                        "id",
                        var2.id(),
                        "status",
                        var8,
                        "action",
                        var9,
                        "page",
                        Integer.toString(var5 + 1),
                        "pages",
                        Integer.toString(var6)
                     )
                  )
                  .decoration(TextDecoration.ITALIC, false)
            )
            .toList()
      );
      var12.setItemMeta(var13);
      var1.setItem(var4, var12);
   }

   private void renderRankPermissionControl(Inventory var1, String var2, String var3, int var4, int var5, String var6) {
      String var7 = "gui.rank-permissions." + var2 + ".items." + var3;
      int var8 = this.rankPermissionControlSlot(var2, var3);
      ItemStack var9 = new ItemStack(this.material(var7 + ".material", var3.equals("empty") ? "BARRIER" : "ARROW"));
      ItemMeta var10 = var9.getItemMeta();
      String var11 = this.getConfig().getString(var7 + ".name", "");
      var10.displayName(
         color(format(var11, "rank", var6 == null ? "" : var6, "page", Integer.toString(var4 + 1), "pages", Integer.toString(var5)))
            .decoration(TextDecoration.ITALIC, false)
      );
      var10.lore(
         SuiteText.lore(this.getConfig().getStringList(var7 + ".lore"))
            .stream()
            .map(
               var3x -> color(format(var3x, "rank", var6 == null ? "" : var6, "page", Integer.toString(var4 + 1), "pages", Integer.toString(var5)))
                  .decoration(TextDecoration.ITALIC, false)
            )
            .toList()
      );
      var9.setItemMeta(var10);
      var1.setItem(var8, var9);
   }

   private int rankPermissionControlSlot(String var1, String var2) {
      byte var3 = switch (var2) {
         case "previous" -> 45;
         case "next" -> 53;
         default -> 49;
      };
      return this.getConfig().getInt("gui.rank-permissions." + var1 + ".items." + var2 + ".slot", var3);
   }

   static int totalPermissionPages(int var0) {
      if (var0 < 0) {
         throw new IllegalArgumentException("permissionCount must not be negative.");
      } else {
         return Math.max(1, (var0 + 45 - 1) / 45);
      }
   }

   static int permissionSlot(int var0, int var1) {
      if (var0 >= 0 && var1 >= 0 && var1 < 45) {
         return Math.floorMod(var1 + var0, 45);
      } else {
         throw new IllegalArgumentException("Invalid permission GUI position.");
      }
   }

   static int permissionIndexAtPosition(int var0, int var1, int var2, int var3) {
      if (var0 >= 0 && var1 >= 0 && var1 < 45 && var2 >= 0 && var2 < 45) {
         int var4 = var0 * 45 + Math.floorMod(var1 - var2, 45);
         return var4 < var3 ? var4 : -1;
      } else {
         return -1;
      }
   }

   private void setRankItem(Inventory var1, int var2, SakuraZManager.RankEntry var3, String var4, int var5, int var6, boolean var7) {
      String var8 = var7 ? rankState(var3.assigned(), var3.conditional()) : "loading";
      String var9 = var7 ? var8 + "-material" : "conditional-material";
      ItemStack var10 = new ItemStack(this.material("gui.ranks.items.group." + var9));
      ItemMeta var11 = var10.getItemMeta();
      String var12 = this.getConfig()
         .getString(
            "gui.ranks.status." + var8,
            var8.equals("assigned")
               ? "&aAssigned"
               : (var8.equals("conditional") ? "&eConditional" : (var8.equals("loading") ? "&eLoading..." : "&7Not assigned"))
         );
      boolean var13 = var7 && var8.equals("assigned");
      String var14 = this.getConfig().getString("gui.ranks.action." + (var13 ? "remove" : "assign"), var7 ? (var13 ? "remove" : "assign") : "");
      String var15 = rankMenuDisplayName(var3, this.getConfig().getString("gui.ranks.items.group.name", "&b%group%"));
      var11.displayName(
         color(
               format(
                  var15,
                  "group",
                  var3.name(),
                  "rank",
                  var3.name(),
                  "id",
                  var3.id(),
                  "player",
                  var4,
                  "slot",
                  Integer.toString(var3.slot()),
                  "prefix",
                  var3.prefix(),
                  "weight",
                  Integer.toString(var3.weight()),
                  "status",
                  var12,
                  "action",
                  var14,
                  "page",
                  Integer.toString(var5 + 1),
                  "pages",
                  Integer.toString(var6)
               )
            )
            .decoration(TextDecoration.ITALIC, false)
      );
      List<String> var16 = var3.customLore() ? var3.lore() : this.getConfig().getStringList("gui.ranks.items.group.lore");
      var11.lore(
         SuiteText.lore(var16)
            .stream()
            .filter(var1x -> var7 || !var1x.contains("%action%"))
            .map(
               var6x -> color(
                     format(
                        var6x,
                        "group",
                        var3.name(),
                        "rank",
                        var3.name(),
                        "id",
                        var3.id(),
                        "player",
                        var4,
                        "slot",
                        Integer.toString(var3.slot()),
                        "prefix",
                        var3.prefix(),
                        "weight",
                        Integer.toString(var3.weight()),
                        "status",
                        var12,
                        "action",
                        var14,
                        "page",
                        Integer.toString(var5 + 1),
                        "pages",
                        Integer.toString(var6)
                     )
                  )
                  .decoration(TextDecoration.ITALIC, false)
            )
            .toList()
      );
      var10.setItemMeta(var11);
      var1.setItem(var2, var10);
   }

   private void updateRank(UUID var1, String var2, boolean var3, long var4) throws ReflectiveOperationException {
      try {
         if (var3) {
            this.removeSakuraRank.invoke(this.sakuraZRanksPlugin, var1, var2);
         } else if (var4 > 0L) {
            this.assignSakuraTemporaryRank.invoke(this.sakuraZRanksPlugin, var1, var2, var4);
         } else {
            this.assignSakuraRank.invoke(this.sakuraZRanksPlugin, var1, var2);
         }
      } catch (InvocationTargetException var8) {
         Throwable var7 = var8.getCause() == null ? var8 : var8.getCause();
         throw new IllegalStateException("SakuraZRanks could not save the rank change.", var7);
      }
   }

   private void promptTemporaryRankDuration(Player var1, SakuraZManager.RankMenuHolder var2, SakuraZManager.RankEntry var3) {
      var1.closeInventory();
      String var4 = this.getConfig().getString("messages.rank-invalid-duration", "&cEnter a valid duration such as 1s, 1m, 1h, or 1d.");
      this.suite.searchSignGui().open(var1, "3d", this.getConfig().getStringList("gui.ranks.sign-lines"), var4, var5 -> {
         String var6 = var5 == null ? "" : var5.strip();

         long var7;
         try {
            var7 = BanDuration.parseSeconds(var6);
            if (var7 <= 0L) {
               throw new IllegalArgumentException("Temporary rank duration must be positive.");
            }
         } catch (IllegalArgumentException var10) {
            var1.sendMessage(color(var4));
            this.promptTemporaryRankDuration(var1, var2, var3);
            return;
         }

         this.toggleRank(var1, var2, var3, var7, var6);
         if (var1.isOnline() && !this.isViewingRanksMenu(var1, var2.targetId)) {
            this.openRankPage(var1, var2.targetId, var2.targetName, var2.playerPage, var2.page);
         }
      }, () -> {
         if (var1.isOnline()) {
            this.openRankPage(var1, var2.targetId, var2.targetName, var2.playerPage, var2.page);
         }
      });
   }

   private void toggleRank(Player var1, SakuraZManager.RankMenuHolder var2, SakuraZManager.RankEntry var3, long var4, String var6) {
      if (!this.rankUpdatesInProgress.add(var2.targetId)) {
         var1.sendMessage(
            color(format(this.getConfig().getString("messages.rank-busy", "&cA rank change for %player% is already in progress."), "player", var2.targetName))
         );
      } else {
         try {
            this.updateRank(var2.targetId, var3.id(), var3.assigned(), var4);
            if (var3.assigned()) {
               var1.sendMessage(
                  color(
                     format(
                        this.getConfig().getString("messages.rank-removed", "&eRemoved rank %group% from %player%."),
                        "group",
                        var3.name(),
                        "player",
                        var2.targetName
                     )
                  )
               );
            } else if (var4 > 0L) {
               var1.sendMessage(
                  color(
                     format(
                        this.getConfig().getString("messages.rank-temporary-assigned", "&aAssigned rank %group% to %player% for %duration%."),
                        "group",
                        var3.name(),
                        "player",
                        var2.targetName,
                        "duration",
                        var6
                     )
                  )
               );
            } else {
               var1.sendMessage(
                  color(
                     format(
                        this.getConfig().getString("messages.rank-assigned", "&aAssigned rank %group% to %player%."),
                        "group",
                        var3.name(),
                        "player",
                        var2.targetName
                     )
                  )
               );
            }
         } catch (ReflectiveOperationException | IllegalStateException var11) {
            this.getLogger()
               .log(Level.SEVERE, "Could not update SakuraZRanks rank " + var3.id() + " for " + var2.targetName + " (" + var2.targetId + ").", var11);
            var1.sendMessage(
               color(
                  this.getConfig()
                     .getString("messages.rank-update-failed", "&cCould not update %player%'s rank. Check the server console.")
                     .replace("%player%", var2.targetName)
               )
            );
         } finally {
            this.rankUpdatesInProgress.remove(var2.targetId);
         }

         if (var1.isOnline() && this.isViewingRanksMenu(var1, var2.targetId)) {
            this.openRankPage(var1, var2.targetId, var2.targetName, var2.playerPage, var2.page);
         }
      }
   }

   private void toggleRankPermission(Player var1, SakuraZManager.RankPermissionEditorHolder var2, String var3) {
      String var4 = var2.rank.id() + ":" + var3.toLowerCase(Locale.ROOT);
      if (this.rankPermissionUpdatesInProgress.add(var4)) {
         try {
            if (!(this.toggleSakuraRankPermission.invoke(this.sakuraZRanksPlugin, var2.rank.id(), var3) instanceof Boolean var13)) {
               throw new IllegalStateException("SakuraZRanks returned an invalid permission toggle result.");
            }

            String var14 = this.getConfig()
               .getString("gui.rank-permissions.permissions.status." + (var13 ? "enabled" : "disabled"), var13 ? "&aEnabled" : "&cDisabled");
            var1.sendMessage(
               color(
                  format(
                     this.getConfig().getString("messages.rank-permission-updated", "&a%permission% is now %status% for %rank%."),
                     "permission",
                     var3,
                     "status",
                     var14,
                     "rank",
                     var2.rank.name()
                  )
               )
            );
         } catch (ReflectiveOperationException | IllegalStateException | IllegalArgumentException var11) {
            Throwable var6 = var11 instanceof InvocationTargetException var7 && var7.getCause() != null ? var7.getCause() : var11;
            this.getLogger().log(Level.SEVERE, "Could not update SakuraZRanks permission " + var3 + " for rank " + var2.rank.id() + ".", var6);
            var1.sendMessage(
               color(
                  format(
                     this.getConfig().getString("messages.rank-permission-update-failed", "&cCould not update %permission% for %rank%. Check the console."),
                     "permission",
                     var3,
                     "rank",
                     var2.rank.name()
                  )
               )
            );
         } finally {
            this.rankPermissionUpdatesInProgress.remove(var4);
         }

         if (var1.isOnline() && this.isViewingRankPermissionEditor(var1, var2.rank.id())) {
            this.openRankPermissionEditor(var1, var2.rank.id(), var2.ranksPage, var2.page);
         }
      }
   }

   private boolean isViewingRankPermissionEditor(Player var1, String var2) {
      return var1.getOpenInventory().getTopInventory().getHolder() instanceof SakuraZManager.RankPermissionEditorHolder var4
         && var4.rank.id().equalsIgnoreCase(var2);
   }

   private boolean isViewingRanksMenu(Player var1, UUID var2) {
      return var1.getOpenInventory().getTopInventory().getHolder() instanceof SakuraZManager.RankMenuHolder var4 && var4.targetId.equals(var2);
   }

   private void reportRankLoadFailure(Player var1, UUID var2, Throwable var3) {
      String var4 = var2 == null ? "" : " for player " + var2;
      this.getLogger().log(Level.SEVERE, "Could not load SakuraZRanks ranks" + var4 + ".", var3);
      var1.sendMessage(color(this.getConfig().getString("messages.rank-load-failed", "&cCould not load ranks from SakuraZRanks. Check the server console.")));
   }

   private void openCurrencyDialog(Player var1, SakuraZManager.PlayerMenuHolder var2, int var3, String var4, String var5) {
      if (var3 == 2) {
         if (!this.candyAvailable()) {
            var1.sendMessage(color(this.getConfig().getString("messages.candy-unavailable", "&cSakuraZChristmas is unavailable.")));
            return;
         }
      } else if (this.currencies == null || !this.currencies.isEnabled() || this.getManagerBalance == null || this.adjustManagerBalance == null) {
         var1.sendMessage(color(this.getConfig().getString("messages.currency-unavailable", "&cSakuraZCurrencies is unavailable.")));
         return;
      }

      String var6 = var5 == null ? "" : var5;
      String var7 = this.currencyDialogSetting(var3, "types." + var4.toLowerCase(Locale.ROOT), var4);
      String var8 = var3 == 2 ? this.candyBalanceText(var2.targetId) : this.balanceText(var2.targetId, var3);
      Component var9 = this.currencyDialogTitle(var3, this.currencyDialogTitleTemplate(var3), var8, var2.targetName);
      if (!DialogClientSupport.supportsNativeDialogs(this.suite, var1)) {
         this.openCurrencyDialogFallback(var1, var2, var3, var4, var6, var7, var9);
      } else {
         TextDialogInput var10 = DialogInput.text("amount", color(this.currencyDialogSetting(var3, "input", "&7Amount")))
            .width(200)
            .initial(var6)
            .maxLength(24)
            .build();
         ActionButton var11 = ActionButton.builder(color(this.currencyDialogSetting(var3, "apply", "&aApply")))
            .action(DialogAction.customClick((var5x, var6x) -> {
               if (var6x instanceof Player var7x && var7x.getUniqueId().equals(var1.getUniqueId())) {
                  String var8x = var5x.getText("amount");
                  this.getServer().getScheduler().runTask(this.suite, () -> {
                     if (var7x.isOnline()) {
                        this.applyCurrencyChange(var7x, var2, var3, var4, var8x);
                     }
                  });
               }
            }, (Options)Options.builder().uses(1).build()))
            .build();
         ActionButton var12 = ActionButton.builder(color(format(this.currencyDialogSetting(var3, "type-button", "&eType: %type%"), "type", var7)))
            .action(DialogAction.customClick((var5x, var6x) -> {
               if (var6x instanceof Player var7x && var7x.getUniqueId().equals(var1.getUniqueId())) {
                  String var8x = var5x.getText("amount");
                  String var9x = nextAdjustmentType(var4);
                  this.getServer().getScheduler().runTask(this.suite, () -> {
                     if (var7x.isOnline()) {
                        this.openCurrencyDialog(var7x, var2, var3, var9x, var8x);
                     }
                  });
               }
            }, (Options)Options.builder().uses(1).build()))
            .build();
         ActionButton var13 = ActionButton.builder(color(this.currencyDialogSetting(var3, "back", "&cBack to Player Menu")))
            .action(DialogAction.customClick((var3x, var4x) -> {
               if (var4x instanceof Player var5x && var5x.getUniqueId().equals(var1.getUniqueId())) {
                  this.getServer().getScheduler().runTask(this.suite, () -> {
                     if (var5x.isOnline()) {
                        this.openPlayerMenu(var5x, var2.targetId, var2.targetName, var2.page);
                     }
                  });
               }
            }, (Options)Options.builder().uses(1).build()))
            .build();
         Dialog var14 = Dialog.create(
            var5x -> ((Builder)var5x.empty())
               .base(DialogBase.builder(var9).pause(false).canCloseWithEscape(true).afterAction(DialogAfterAction.NONE).inputs(List.of(var10)).build())
               .type(DialogType.multiAction(List.of(var11, var12), var13, 2))
         );
         var1.showDialog(var14);
      }
   }

   private void openCurrencyDialogFallback(Player var1, SakuraZManager.PlayerMenuHolder var2, int var3, String var4, String var5, String var6, Component var7) {
      SakuraZManager.CurrencyDialogHolder var8 = new SakuraZManager.CurrencyDialogHolder(var1.getUniqueId(), var2, var3, var4, var5);
      int var9 = this.getConfig().getInt("gui.dialog.legacy.size-gui", 27);
      var8.inventory = this.getServer().createInventory(var8, var9, var7);
      this.setCurrencyDialogItem(var8.inventory, "back", this.currencyDialogSetting(var3, "back", "&cBack to Player Menu"));
      this.setCurrencyDialogItem(var8.inventory, "amount", this.currencyDialogSetting(var3, "input", "&7Amount"), "amount", var5);
      this.setCurrencyDialogItem(var8.inventory, "type", format(this.currencyDialogSetting(var3, "type-button", "&eType: %type%"), "type", var6), "type", var6);
      this.setCurrencyDialogItem(var8.inventory, "apply", this.currencyDialogSetting(var3, "apply", "&aApply"));
      var1.openInventory(var8.inventory);
   }

   private void setCurrencyDialogItem(Inventory var1, String var2, String var3, String... var4) {
      String var5 = "gui.dialog.legacy.items." + var2;
      ItemStack var6 = new ItemStack(this.material(var5 + ".material", defaultCurrencyDialogMaterial(var2)));
      ItemMeta var7 = var6.getItemMeta();
      var7.displayName(color(format(var3, var4)).decoration(TextDecoration.ITALIC, false));
      var7.lore(
         SuiteText.lore(this.getConfig().getStringList(var5 + ".lore"))
            .stream()
            .map(var1x -> color(format(var1x, var4)).decoration(TextDecoration.ITALIC, false))
            .toList()
      );
      var6.setItemMeta(var7);
      var1.setItem(this.getConfig().getInt(var5 + ".slot", defaultCurrencyDialogSlot(var2)), var6);
   }

   private void promptCurrencyAmount(Player var1, SakuraZManager.CurrencyDialogHolder var2) {
      var1.closeInventory();
      String var3 = this.getConfig().getString("messages.invalid-amount", "&cEnter a valid amount.");
      this.suite.searchSignGui().open(var1, var2.amount, this.getConfig().getStringList("gui.dialog.legacy.sign-lines"), var3, var4 -> {
         String var5 = var4 == null ? "" : var4.strip();

         try {
            parseAdjustmentAmount(var5, var2.currency, var2.type);
         } catch (IllegalArgumentException var7) {
            var1.sendMessage(color(var3));
            this.promptCurrencyAmount(var1, var2);
            return;
         }

         this.openCurrencyDialog(var1, var2.playerMenu, var2.currency, var2.type, var5);
      }, () -> {
         if (var1.isOnline()) {
            this.openCurrencyDialog(var1, var2.playerMenu, var2.currency, var2.type, var2.amount);
         }
      });
   }

   private void closeScreen(Player var1) {
      if (var1.getOpenInventory().getTopInventory().getHolder() instanceof SakuraZManager.CurrencyDialogHolder) {
         var1.closeInventory();
      } else {
         if (DialogClientSupport.supportsNativeDialogs(this.suite, var1)) {
            var1.closeDialog();
         } else {
            DialogInventoryFallback.forPlugin(this.suite).close(var1);
         }
      }
   }

   private void applyCurrencyChange(Player var1, SakuraZManager.PlayerMenuHolder var2, int var3, String var4, String var5) {
      BigDecimal var6;
      try {
         var6 = parseAdjustmentAmount(var5, var3, var4);
      } catch (IllegalArgumentException var9) {
         var1.sendMessage(
            color(
               this.getConfig()
                  .getString("messages.invalid-amount", "&cEnter a valid amount. Shards and Candy must be whole numbers; Money supports up to 2 decimals.")
            )
         );
         this.openCurrencyDialog(var1, var2, var3, var4, var5);
         return;
      }

      if (var3 == 2) {
         this.applyCandyBalanceChange(var1, var2, var4, var5, var6);
      } else {
         try {
            String var13 = CompactAmount.isInfiniteBalance(var6) ? "SET" : var4;
            if (!(this.adjustManagerBalance.invoke(this.currencies, var2.targetId, var3, var13, var6) instanceof BigDecimal var12)) {
               throw new IllegalStateException("SakuraZCurrencies returned an invalid balance.");
            }

            var1.sendMessage(
               color(
                  format(
                     this.getConfig().getString("messages.currency-updated", "&a%player%'s %currency% is now %balance%."),
                     "player",
                     var2.targetName,
                     "currency",
                     this.currencyDisplayName(var3),
                     "balance",
                     this.formattedBalance(var12)
                  )
               )
            );
            this.closeScreen(var1);
            this.openPlayerMenu(var1, var2.targetId, var2.targetName, var2.page);
         } catch (InvocationTargetException var10) {
            Throwable var8 = var10.getCause() == null ? var10 : var10.getCause();
            if (var8 instanceof IllegalArgumentException) {
               var1.sendMessage(color(this.getConfig().getString("messages.invalid-balance-change", "&cThat change would make the balance invalid.")));
               this.openCurrencyDialog(var1, var2, var3, var4, var5);
               return;
            }

            this.getLogger().log(Level.SEVERE, "Could not save an administrator currency change for " + var2.targetName + " (" + var2.targetId + ").", var8);
            var1.sendMessage(
               color(this.getConfig().getString("messages.currency-save-failed", "&cCould not save the balance change. The balance was not changed."))
            );
            this.closeScreen(var1);
            this.openPlayerMenu(var1, var2.targetId, var2.targetName, var2.page);
         } catch (ReflectiveOperationException | IllegalStateException var11) {
            this.getLogger().log(Level.SEVERE, "SakuraZCurrencies admin balance API failed.", var11);
            var1.sendMessage(color(this.getConfig().getString("messages.currency-unavailable", "&cSakuraZCurrencies is unavailable.")));
            this.closeScreen(var1);
            this.openPlayerMenu(var1, var2.targetId, var2.targetName, var2.page);
         }
      }
   }

   private void applyCandyBalanceChange(Player var1, SakuraZManager.PlayerMenuHolder var2, String var3, String var4, BigDecimal var5) {
      if (!this.candyAvailable()) {
         this.sendCandyUnavailable(var1);
         this.closeScreen(var1);
         this.openPlayerMenu(var1, var2.targetId, var2.targetName, var2.page);
      } else {
         boolean infiniteBalance = CompactAmount.isInfiniteBalance(var5);
         long var6;
         try {
            var6 = infiniteBalance ? Long.MAX_VALUE : var5.longValueExact();
         } catch (ArithmeticException var15) {
            var1.sendMessage(color(this.getConfig().getString("messages.invalid-amount", "&cCandy amounts must be whole numbers within the supported range.")));
            this.openCurrencyDialog(var1, var2, 2, var3, var4);
            return;
         }

         long var8;
         try {
            if (!(this.getCandyBalance.invoke(this.sakuraZChristmasPlugin, var2.targetId) instanceof Long var21)) {
               throw new IllegalStateException("SakuraZChristmas returned an invalid Candy balance.");
            }

            var8 = var21;
         } catch (InvocationTargetException var18) {
            Throwable var11 = var18.getCause() == null ? var18 : var18.getCause();
            this.getLogger().log(Level.SEVERE, "Could not read Candy balance for " + var2.targetName + " (" + var2.targetId + ").", var11);
            var1.sendMessage(
               color(this.getConfig().getString("messages.currency-save-failed", "&cCould not save the balance change. The balance was not changed."))
            );
            this.closeScreen(var1);
            this.openPlayerMenu(var1, var2.targetId, var2.targetName, var2.page);
            return;
         } catch (ReflectiveOperationException | IllegalStateException var19) {
            this.getLogger().log(Level.SEVERE, "SakuraZChristmas Candy balance API failed.", var19);
            this.sendCandyUnavailable(var1);
            this.closeScreen(var1);
            this.openPlayerMenu(var1, var2.targetId, var2.targetName, var2.page);
            return;
         }

         long var20;
         try {
            var20 = calculateCandyBalance(var8, var6, infiniteBalance ? "SET" : var3);
         } catch (IllegalArgumentException | ArithmeticException var14) {
            var1.sendMessage(color(this.getConfig().getString("messages.invalid-balance-change", "&cThat change would make the balance invalid.")));
            this.openCurrencyDialog(var1, var2, 2, var3, var4);
            return;
         }

         try {
            this.setCandyBalance.invoke(this.sakuraZChristmasPlugin, var2.targetId, var20);
         } catch (InvocationTargetException var16) {
            Throwable var13 = var16.getCause() == null ? var16 : var16.getCause();
            if (!(var13 instanceof IllegalArgumentException) && !(var13 instanceof ArithmeticException)) {
               this.getLogger().log(Level.SEVERE, "Could not save a Candy balance change for " + var2.targetName + " (" + var2.targetId + ").", var13);
               var1.sendMessage(
                  color(this.getConfig().getString("messages.currency-save-failed", "&cCould not save the balance change. The balance was not changed."))
               );
               this.closeScreen(var1);
               this.openPlayerMenu(var1, var2.targetId, var2.targetName, var2.page);
               return;
            }

            var1.sendMessage(color(this.getConfig().getString("messages.invalid-balance-change", "&cThat change would make the balance invalid.")));
            this.openCurrencyDialog(var1, var2, 2, var3, var4);
            return;
         } catch (ReflectiveOperationException var17) {
            this.getLogger().log(Level.SEVERE, "Could not invoke SakuraZChristmas Candy balance API.", var17);
            this.sendCandyUnavailable(var1);
            this.closeScreen(var1);
            this.openPlayerMenu(var1, var2.targetId, var2.targetName, var2.page);
            return;
         }

         var1.sendMessage(
            color(
               format(
                  this.getConfig().getString("messages.currency-updated", "&a%player%'s %currency% is now %balance%."),
                  "player",
                  var2.targetName,
                  "currency",
                  this.currencyDisplayName(2),
                  "balance",
                  CandyAmountFormat.format(var20)
               )
            )
         );
         this.closeScreen(var1);
         this.openPlayerMenu(var1, var2.targetId, var2.targetName, var2.page);
      }
   }

   private void openTargetInventory(Player var1, SakuraZManager.PlayerMenuHolder var2, boolean var3) {
      Player var4 = Bukkit.getPlayer(var2.targetId);
      if (var4 == null) {
         this.openOfflineTargetInventory(var1, var2, var3);
      } else if (!var3) {
         this.openInventoryEditor(var1, var2, var4);
      } else {
         try {
            IceCurrencies var5 = this.requireCurrencyModule();
            ItemStack[] var6 = var5.managerEnderChestContents(var4);
            SakuraZManager.EnderChestEditorHolder var7 = new SakuraZManager.EnderChestEditorHolder(
               var1.getUniqueId(), var2.targetId, var2.targetName, var2.page
            );
            Inventory var8 = Bukkit.createInventory(
               var7,
               54,
               color(format(this.getConfig().getString("gui.management.ender-chest-editor.title", "&8Ender Chest: %player%"), "player", var2.targetName))
            );
            var7.inventory = var8;
            var8.setContents(copyItems(var6));
            InventoryView var9 = var1.openInventory(var8);
            if (var9 == null || var9.getTopInventory() != var8) {
               var1.sendMessage(color(this.getConfig().getString("messages.inventory-open-failed", "&cCould not open that inventory.")));
               return;
            }

            this.inventorySessions
               .put(
                  var1.getUniqueId(),
                  new SakuraZManager.PlayerInventorySession(var2.targetId, var2.targetName, var2.page, var8, false, true, null, copyItems(var6))
               );
            var1.playSound(var1.getLocation(), Sound.BLOCK_ENDER_CHEST_OPEN, 1.0F, 1.0F);
         } catch (RuntimeException var10) {
            this.getLogger().log(Level.WARNING, "Could not open expanded Ender Chest for " + var2.targetName + " (" + var2.targetId + ").", var10);
            var1.sendMessage(color(this.getConfig().getString("messages.inventory-open-failed", "&cCould not open that inventory.")));
         }
      }
   }

   private void openOfflineTargetInventory(Player var1, SakuraZManager.PlayerMenuHolder var2, boolean var3) {
      try {
         ManagerOfflinePlayerData.Snapshot var4 = ManagerOfflinePlayerData.load(var2.targetId);
         if (var3) {
            SakuraZManager.EnderChestEditorHolder var9 = new SakuraZManager.EnderChestEditorHolder(
               var1.getUniqueId(), var2.targetId, var2.targetName, var2.page
            );
            Inventory var10 = Bukkit.createInventory(
               var9,
               54,
               color(format(this.getConfig().getString("gui.management.ender-chest-editor.title", "&8Ender Chest: %player%"), "player", var2.targetName))
            );
            var9.inventory = var10;
            var10.setContents(var4.enderChest());
            InventoryView var11 = var1.openInventory(var10);
            if (var11 == null || var11.getTopInventory() != var10) {
               var1.sendMessage(color(this.getConfig().getString("messages.inventory-open-failed", "&cCould not open that inventory.")));
               return;
            }

            this.inventorySessions
               .put(var1.getUniqueId(), new SakuraZManager.PlayerInventorySession(var2.targetId, var2.targetName, var2.page, var10, false, true, var4, null));
         } else {
            SakuraZManager.InventoryEditorHolder var5 = new SakuraZManager.InventoryEditorHolder(var2.targetId, var2.targetName, var2.page, var4);
            Inventory var6 = Bukkit.createInventory(
               var5, 54, color(format(this.getConfig().getString("gui.management.inventory-editor.title", "&8Inventory: %player%"), "player", var2.targetName))
            );
            var5.inventory = var6;
            this.renderInventoryEditor(var4.storage(), armorInEditorSlots(var4.armor()), var4.offhand(), var5);
            InventoryView var7 = var1.openInventory(var6);
            if (var7 == null || var7.getTopInventory() != var6) {
               var1.sendMessage(color(this.getConfig().getString("messages.inventory-open-failed", "&cCould not open that inventory.")));
               return;
            }

            this.inventorySessions
               .put(var1.getUniqueId(), new SakuraZManager.PlayerInventorySession(var2.targetId, var2.targetName, var2.page, var6, true, false, var4, null));
         }
      } catch (IOException | RuntimeException var8) {
         this.getLogger().log(Level.WARNING, "Could not load offline player data for " + var2.targetName + " (" + var2.targetId + ").", var8);
         var1.sendMessage(
            color(
               format(this.getConfig().getString("messages.offline-data-load-failed", "&cCould not load offline data for %player%."), "player", var2.targetName)
            )
         );
      }
   }

   private IceCurrencies requireCurrencyModule() {
      SakuraZSuiteModule var1 = this.suite.module("SakuraZCurrencies");
      if (var1 instanceof IceCurrencies var2 && var1.isEnabled()) {
         return var2;
      } else {
         throw new IllegalStateException("Expanded Ender Chest module is unavailable.");
      }
   }

   private void openInventoryEditor(Player var1, SakuraZManager.PlayerMenuHolder var2, Player var3) {
      SakuraZManager.InventoryEditorHolder var4 = new SakuraZManager.InventoryEditorHolder(var2.targetId, var2.targetName, var2.page);
      Inventory var5 = Bukkit.createInventory(
         var4, 54, color(format(this.getConfig().getString("gui.management.inventory-editor.title", "&8Inventory: %player%"), "player", var2.targetName))
      );
      var4.inventory = var5;
      this.renderInventoryEditor(var3, var4);

      try {
         InventoryView var6 = var1.openInventory(var5);
         if (var6 == null || var6.getTopInventory() != var5) {
            var1.sendMessage(color(this.getConfig().getString("messages.inventory-open-failed", "&cCould not open that inventory.")));
            return;
         }

         this.inventorySessions
            .put(var1.getUniqueId(), new SakuraZManager.PlayerInventorySession(var2.targetId, var2.targetName, var2.page, var5, true, false, null, null));
      } catch (IllegalArgumentException | IllegalStateException var7) {
         this.getLogger().log(Level.WARNING, "Could not open inventory editor for " + var2.targetName + " (" + var2.targetId + ").", var7);
         var1.sendMessage(color(this.getConfig().getString("messages.inventory-open-failed", "&cCould not open that inventory.")));
      }
   }

   private void renderInventoryEditor(Player var1, SakuraZManager.InventoryEditorHolder var2) {
      this.renderInventoryEditor(
         var1.getInventory().getStorageContents(), armorInEditorSlots(var1.getInventory().getArmorContents()), var1.getInventory().getItemInOffHand(), var2
      );
      var2.capture(var1);
   }

   private void renderInventoryEditor(ItemStack[] var1, ItemStack[] var2, ItemStack var3, SakuraZManager.InventoryEditorHolder var4) {
      for (int var5 = 0; var5 < 36; var5++) {
         var4.inventory.setItem(var5, copyItem(var1[var5]));
      }

      for (int var9 = 0; var9 < var2.length; var9++) {
         var4.inventory.setItem(45 + var9, copyItem(var2[var9]));
      }

      var4.inventory.setItem(49, copyItem(var3));
      String[] var10 = new String[]{"helmet", "chestplate", "leggings", "boots", "offhand"};

      for (int var6 = 0; var6 < var10.length; var6++) {
         this.setInventoryEditorLabel(var4.inventory, 36 + var6, var10[var6]);
      }

      ItemStack var11 = new ItemStack(this.material("gui.management.inventory-editor.filler-material", "GRAY_STAINED_GLASS_PANE"));
      ItemMeta var7 = var11.getItemMeta();
      var7.displayName(color(this.getConfig().getString("gui.management.inventory-editor.filler-name", " ")).decoration(TextDecoration.ITALIC, false));
      var7.lore(
         SuiteText.lore(this.getConfig().getStringList("gui.management.inventory-editor.filler-lore"))
            .stream()
            .map(var0 -> color(var0).decoration(TextDecoration.ITALIC, false))
            .toList()
      );
      var11.setItemMeta(var7);

      for (int var8 = 41; var8 < 45; var8++) {
         var4.inventory.setItem(var8, var11.clone());
      }

      this.setInventoryEditorLabel(var4.inventory, 53, "back");
   }

   private boolean saveOfflineInventoryEditor(Player var1, SakuraZManager.InventoryEditorHolder var2) {
      try {
         ItemStack[] var3 = new ItemStack[36];

         for (int var4 = 0; var4 < var3.length; var4++) {
            var3[var4] = copyItem(var2.inventory.getItem(var4));
         }

         ItemStack[] var6 = armorFromEditorSlots(
            copyItem(var2.inventory.getItem(45)),
            copyItem(var2.inventory.getItem(46)),
            copyItem(var2.inventory.getItem(47)),
            copyItem(var2.inventory.getItem(48))
         );
         var2.offlineSnapshot.saveInventory(var3, var6, copyItem(var2.inventory.getItem(49)));
         var1.sendMessage(
            color(format(this.getConfig().getString("messages.offline-data-saved", "&aSaved offline inventory for %player%."), "player", var2.targetName))
         );
         return true;
      } catch (IOException | RuntimeException var5) {
         this.getLogger().log(Level.SEVERE, "Could not save offline inventory for " + var2.targetName + " (" + var2.targetId + ").", var5);
         var1.sendMessage(
            color(
               format(
                  this.getConfig()
                     .getString("messages.offline-data-save-failed", "&cCould not save offline data for %player%; the player file was left unchanged."),
                  "player",
                  var2.targetName
               )
            )
         );
         return false;
      }
   }

   private void setInventoryEditorLabel(Inventory var1, int var2, String var3) {
      String var4 = "gui.management.inventory-editor.labels." + var3;
      ItemStack var5 = new ItemStack(this.material("gui.management.inventory-editor.label-material", "PAPER"));
      ItemMeta var6 = var5.getItemMeta();
      var6.displayName(color(this.getConfig().getString(var4, "&e" + var3)).decoration(TextDecoration.ITALIC, false));
      var5.setItemMeta(var6);
      var1.setItem(var2, var5);
   }

   private boolean syncInventoryEditor(Player var1, SakuraZManager.InventoryEditorHolder var2) {
      if (var2.offlineSnapshot != null) {
         return true;
      }

      Player var3 = Bukkit.getPlayer(var2.targetId);
      if (var3 == null) {
         return false;
      }

      if (!var2.matches(var3)) {
         var1.sendMessage(
            color(
               this.getConfig()
                  .getString("messages.inventory-changed", "&c%player%'s inventory changed elsewhere. The editor was closed to avoid overwriting it.")
                  .replace("%player%", var2.targetName)
            )
         );
         return false;
      }

      ItemStack[] var4 = new ItemStack[36];

      for (int var5 = 0; var5 < var4.length; var5++) {
         var4[var5] = copyItem(var2.inventory.getItem(var5));
      }

      var3.getInventory().setStorageContents(var4);
      var3.getInventory()
         .setArmorContents(
            armorFromEditorSlots(
               copyItem(var2.inventory.getItem(45)),
               copyItem(var2.inventory.getItem(46)),
               copyItem(var2.inventory.getItem(47)),
               copyItem(var2.inventory.getItem(48))
            )
         );
      var3.getInventory().setItemInOffHand(copyItem(var2.inventory.getItem(49)));
      var2.capture(var3);
      return true;
   }

   private void scheduleInventorySync(Player var1, SakuraZManager.InventoryEditorHolder var2) {
      if (var2.offlineSnapshot == null) {
         this.getServer().getScheduler().runTask(this.suite, () -> {
            if (var1.isOnline() && var1.getOpenInventory().getTopInventory() == var2.inventory) {
               if (!this.syncInventoryEditor(var1, var2)) {
                  this.inventorySessions.remove(var1.getUniqueId());
                  var1.closeInventory();
                  this.getServer().getScheduler().runTask(this.suite, () -> {
                     if (var1.isOnline()) {
                        this.openPlayerMenu(var1, var2.targetId, var2.targetName, var2.page);
                     }
                  });
               }
            }
         });
      }
   }

   private static ItemStack copyItem(ItemStack var0) {
      return var0 != null && !var0.getType().isAir() ? var0.clone() : null;
   }

   static ItemStack[] armorInEditorSlots(ItemStack[] var0) {
      if (var0 != null && var0.length == 4) {
         return new ItemStack[]{var0[3], var0[2], var0[1], var0[0]};
      } else {
         throw new IllegalArgumentException("Expected four armor slots.");
      }
   }

   static ItemStack[] armorFromEditorSlots(ItemStack var0, ItemStack var1, ItemStack var2, ItemStack var3) {
      return new ItemStack[]{var3, var2, var1, var0};
   }

   private static boolean sameItems(ItemStack[] var0, ItemStack[] var1) {
      if (var0.length != var1.length) {
         return false;
      }

      for (int var2 = 0; var2 < var0.length; var2++) {
         ItemStack var3 = var0[var2];
         ItemStack var4 = var1[var2];
         boolean var5 = var3 == null || var3.getType().isAir();
         boolean var6 = var4 == null || var4.getType().isAir();
         if (!var5 && !var6) {
            if (var3.getAmount() != var4.getAmount() || !var3.isSimilar(var4)) {
               return false;
            }
         } else if (var5 != var6) {
            return false;
         }
      }

      return true;
   }

   private String balanceText(UUID var1, int var2) {
      String var3 = this.getConfig().getString("gui.management.unavailable-balance", "Unavailable");
      if (this.currencies != null && this.getManagerBalance != null) {
         try {
            if (this.getManagerBalance.invoke(this.currencies, var1, var2) instanceof BigDecimal var8) {
               return this.formattedBalance(var8);
            }

            throw new IllegalStateException("SakuraZCurrencies returned an invalid balance.");
         } catch (InvocationTargetException var6) {
            Throwable var5 = var6.getCause() == null ? var6 : var6.getCause();
            this.getLogger().log(Level.SEVERE, "Could not read a currency balance for " + var1 + ".", var5);
         } catch (ReflectiveOperationException | IllegalStateException var7) {
            this.getLogger().log(Level.SEVERE, "SakuraZCurrencies balance API is unavailable.", var7);
         }

         return var3;
      } else {
         return var3;
      }
   }

   private String candyBalanceText(UUID var1) {
      String var2 = this.getConfig().getString("gui.management.items.candy.unavailable", "&cUnavailable");
      if (!this.candyAvailable()) {
         return var2;
      }

      try {
         if (this.getCandyBalance.invoke(this.sakuraZChristmasPlugin, var1) instanceof Long var7 && var7 >= 0L) {
            return CandyAmountFormat.format(var7);
         }

         throw new IllegalStateException("SakuraZChristmas returned an invalid Candy balance.");
      } catch (InvocationTargetException var5) {
         Throwable var4 = var5.getCause() == null ? var5 : var5.getCause();
         this.getLogger().log(Level.SEVERE, "Could not read Candy balance for " + var1 + ".", var4);
      } catch (ReflectiveOperationException | IllegalStateException var6) {
         this.getLogger().log(Level.SEVERE, "SakuraZChristmas Candy balance API is unavailable.", var6);
      }

      return var2;
   }

   static void hideProfileTooltip(ItemStack var0) {
      var0.setData(DataComponentTypes.TOOLTIP_DISPLAY, profileTooltipDisplay());
   }

   static TooltipDisplay profileTooltipDisplay() {
      return (TooltipDisplay)TooltipDisplay.tooltipDisplay()
         .hideTooltip(false)
         .addHiddenComponents(new DataComponentType[]{DataComponentTypes.PROFILE})
         .build();
   }

   private void initializeFastLogin() {
      this.fastLogin = this.getServer().getPluginManager().getPlugin("FastLogin");
      if (this.fastLogin != null && this.fastLogin.isEnabled()) {
         try {
            Object var1 = this.fastLogin.getClass().getMethod("getCore").invoke(this.fastLogin);
            this.fastLoginStorage = var1.getClass().getMethod("getStorage").invoke(var1);
            this.loadFastLoginProfile = this.fastLoginStorage.getClass().getMethod("loadProfile", String.class);
            this.getFastLoginStatus = this.fastLogin.getClass().getMethod("getStatus", UUID.class);
         } catch (ReflectiveOperationException var2) {
            this.fastLoginStorage = null;
            this.getLogger().log(Level.WARNING, "FastLogin account status integration is unavailable.", var2);
         }
      }
   }

   private void initializeSakuraZRanks() {
      this.sakuraZRanksPlugin = this.suite().module("SakuraZRanks");
      if (this.sakuraZRanksPlugin != null && this.sakuraZRanksPlugin.isEnabled()) {
         Class var1 = this.sakuraZRanksPlugin.getClass();

         try {
            this.getSakuraRanks = var1.getMethod("managerRanks");
            this.getSakuraAssignedRanks = var1.getMethod("managerAssignedRanks", UUID.class);
            this.assignSakuraRank = var1.getMethod("managerAssignRank", UUID.class, String.class);
            this.assignSakuraTemporaryRank = var1.getMethod("managerAssignTemporaryRank", UUID.class, String.class, long.class);
            this.removeSakuraRank = var1.getMethod("managerRemoveRank", UUID.class, String.class);
         } catch (ReflectiveOperationException | LinkageError var4) {
            this.getSakuraRanks = null;
            this.getSakuraAssignedRanks = null;
            this.assignSakuraRank = null;
            this.assignSakuraTemporaryRank = null;
            this.removeSakuraRank = null;
            this.getLogger().log(Level.WARNING, "SakuraZRanks management API is unavailable.", var4);
            return;
         }

         try {
            this.getSakuraRankPermissionOptions = var1.getMethod("managerRankPermissionOptions", String.class);
            this.toggleSakuraRankPermission = var1.getMethod("managerToggleRankPermission", String.class, String.class);
         } catch (ReflectiveOperationException | LinkageError var3) {
            this.getSakuraRankPermissionOptions = null;
            this.toggleSakuraRankPermission = null;
            this.getLogger().log(Level.WARNING, "SakuraZRanks rank permission editing API is unavailable.", var3);
         }
      }
   }

   private void initializeCurrencies() {
      this.currencies = this.suite().module("SakuraZCurrencies");
      if (this.currencies != null && this.currencies.isEnabled()) {
         try {
            this.getManagerBalance = this.currencies.getClass().getMethod("managerBalance", UUID.class, int.class);
            this.adjustManagerBalance = this.currencies.getClass().getMethod("adjustManagerBalance", UUID.class, int.class, String.class, BigDecimal.class);
         } catch (ReflectiveOperationException var2) {
            this.getManagerBalance = null;
            this.adjustManagerBalance = null;
            this.getLogger().log(Level.WARNING, "SakuraZCurrencies balance management API is unavailable.", var2);
         }
      }
   }

   private void initializeCandy() {
      this.sakuraZChristmasPlugin = this.suite().module("SakuraZChristmas");
      if (this.sakuraZChristmasPlugin != null && this.sakuraZChristmasPlugin.isEnabled()) {
         try {
            this.getCandyBalance = this.sakuraZChristmasPlugin.getClass().getMethod("getCandyBalance", UUID.class);
            this.setCandyBalance = this.sakuraZChristmasPlugin.getClass().getMethod("setCandyBalance", UUID.class, long.class);
         } catch (ReflectiveOperationException | LinkageError var2) {
            this.getCandyBalance = null;
            this.setCandyBalance = null;
            this.getLogger().log(Level.WARNING, "SakuraZChristmas Candy management API is unavailable.", var2);
         }
      }
   }

   static BigDecimal parseAdjustmentAmount(String var0, int var1, String var2) {
      if (var1 >= 0 && var1 <= 2 && var0 != null && var0.length() <= 24) {
         String var3 = var0.strip();
         if (var3.equalsIgnoreCase("inf")) {
            return CompactAmount.INFINITE_BALANCE;
         }

         Matcher var4 = CURRENCY_AMOUNT.matcher(var3);
         if (!var4.matches()) {
            throw new IllegalArgumentException("Invalid amount.");
         }

         String var5 = var4.group(1);
         String var6 = var4.group(2).toLowerCase(Locale.ROOT);
         boolean var7 = var1 != 0;
         if (var7 && var5.contains(".") && var6.isEmpty()) {
            throw new IllegalArgumentException("Shard and Candy amounts must be whole numbers.");
         }

         BigDecimal var8 = switch (var6) {
            case "" -> BigDecimal.ONE;
            case "k" -> BigDecimal.valueOf(1000L);
            case "m" -> BigDecimal.valueOf(1000000L);
            case "b" -> BigDecimal.valueOf(1000000000L);
            case "t" -> BigDecimal.valueOf(1000000000000L);
            default -> throw new IllegalArgumentException("Invalid amount suffix.");
         };
         BigDecimal var12 = new BigDecimal(var5).multiply(var8);
         if (var7 && var12.stripTrailingZeros().scale() > 0) {
            throw new IllegalArgumentException("Shard and Candy amounts must be whole numbers.");
         }

         if (var1 == 2) {
            try {
               var12.longValueExact();
            } catch (ArithmeticException var11) {
               throw new IllegalArgumentException("Candy amount exceeds the supported range.", var11);
            }
         }

         if (var2.equalsIgnoreCase("SET")) {
            return var12;
         } else if (var12.signum() <= 0) {
            throw new IllegalArgumentException("Amount must be greater than zero.");
         } else {
            return var12;
         }
      } else {
         throw new IllegalArgumentException("Invalid amount.");
      }
   }

   static long calculateCandyBalance(long var0, long var2, String var4) {
      if (var0 >= 0L && var2 >= 0L) {
         if (var0 == Long.MAX_VALUE && !var4.equalsIgnoreCase("SET")) {
            return var0;
         }

         long var5 = switch (var4.toUpperCase(Locale.ROOT)) {
            case "ADD" -> Math.addExact(var0, var2);
            case "REMOVE" -> Math.subtractExact(var0, var2);
            case "SET" -> var2;
            default -> throw new IllegalArgumentException("Unknown balance operation.");
         };
         if (var5 < 0L) {
            throw new IllegalArgumentException("Candy balance cannot be negative.");
         } else {
            return var5;
         }
      } else {
         throw new IllegalArgumentException("Candy balances cannot be negative.");
      }
   }

   static String nextAdjustmentType(String var0) {
      return switch (var0.toUpperCase(Locale.ROOT)) {
         case "ADD" -> "REMOVE";
         case "REMOVE" -> "SET";
         case "SET" -> "ADD";
         default -> throw new IllegalArgumentException("Unknown balance operation.");
      };
   }

   private void loadAccountTypes(Player var1, SakuraZManager.MenuHolder var2, List<OfflinePlayer> var3) {
      List<SakuraZManager.AccountLookup> var4 = var3.stream()
         .filter(var1x -> !this.accountTypeCache.containsKey(var1x.getUniqueId()) && this.accountLookupsInProgress.add(var1x.getUniqueId()))
         .map(var1x -> new SakuraZManager.AccountLookup(var1x.getUniqueId(), this.playerName(var1x)))
         .toList();
      if (!var4.isEmpty()) {
         this.getServer().getScheduler().runTaskAsynchronously(this.suite, () -> {
            HashMap<UUID, String> var4x = new HashMap<>();

            try {
               for (SakuraZManager.AccountLookup var6 : var4) {
                  Object var7 = this.loadFastLoginProfile == null ? null : this.loadFastLoginProfile.invoke(this.fastLoginStorage, var6.name());
                  Boolean var8 = var7 == null ? null : (Boolean)var7.getClass().getMethod("isPremium").invoke(var7);
                  if (var8 == null && this.getFastLoginStatus != null && this.fastLogin != null) {
                     Object var9 = this.getFastLoginStatus.invoke(this.fastLogin, var6.uuid());
                     String var10 = String.valueOf(var9);
                     if (var10.equals("PREMIUM")) {
                        var8 = true;
                     } else if (var10.equals("CRACKED")) {
                        var8 = false;
                     }
                  }

                  var4x.put(var6.uuid(), var8 == null ? "unknown" : (var8 ? "premium" : "crack"));
               }
            } catch (ReflectiveOperationException var11) {
               this.getLogger().log(Level.WARNING, "Could not load a FastLogin account status for SakuraZManager.", var11);
            }

            if (this.isEnabled()) {
               this.getServer().getScheduler().runTask(this.suite, () -> {
                  for (SakuraZManager.AccountLookup var6x : var4) {
                     this.accountLookupsInProgress.remove(var6x.uuid());
                     this.accountTypeCache.put(var6x.uuid(), var4x.getOrDefault(var6x.uuid(), "unknown"));
                  }

                  if (var1.isOnline() && var1.getOpenInventory().getTopInventory().getHolder() == var2) {
                     var2.orderedPlayers = null;
                     this.openPage(var1, var2.page, var2);
                  }
               });
            }
         });
      }
   }

   private SakuraZManager.BanSnapshot loadBanSnapshot() {
      SakuraZSuiteModule var1 = this.suite().module("SakuraZBan");
      if (var1 != null && var1.isEnabled()) {
         File var2 = new File(var1.getDataFolder(), "ban-list.yml");
         if (!var2.isFile()) {
            this.getLogger().warning("SakuraZBan ban-list.yml is missing; ban status will be Unknown.");
            return new SakuraZManager.BanSnapshot(false, List.of());
         }

         try {
            YamlConfiguration var3 = new YamlConfiguration();
            var3.load(var2);
            long var4 = System.currentTimeMillis();
            List var6 = var3.getMapList("bans")
               .stream()
               .map(
                  var0 -> new SakuraZManager.ManagedBan(
                     stringValue(var0.get("username")),
                     stringValue(var0.get("uuid")),
                     stringValue(var0.get("type")).toLowerCase(Locale.ROOT),
                     stringValue(var0.get("reason")),
                     expiryMillis((Map<?, ?>)var0)
                  )
               )
               .filter(var2x -> (var2x.type().equals("player") || var2x.type().equals("ip")) && isActiveBan(var2x.expiresAt(), var4))
               .toList();
            return new SakuraZManager.BanSnapshot(true, var6);
         } catch (IOException | InvalidConfigurationException | IllegalArgumentException var7) {
            this.getLogger().log(Level.WARNING, "Could not read SakuraZBan ban-list.yml; ban status will be Unknown.", var7);
            return new SakuraZManager.BanSnapshot(false, List.of());
         }
      } else {
         return new SakuraZManager.BanSnapshot(false, List.of());
      }
   }

   private static String stringValue(Object var0) {
      return var0 == null ? "" : String.valueOf(var0);
   }

   private static long expiryMillis(Map<?, ?> var0) {
      if (var0.get("expires-at") instanceof Number var3) {
         return var3.longValue();
      } else {
         String var2 = stringValue(var0.get("expires"));
         return !var2.isBlank() && !var2.equalsIgnoreCase("permanent") && !var2.equalsIgnoreCase("never") ? Instant.parse(var2).toEpochMilli() : 0L;
      }
   }

   private SakuraZManager.ManagedBan findBan(OfflinePlayer var1, SakuraZManager.BanSnapshot var2) {
      if (!var2.available()) {
         return null;
      }

      String var3 = this.playerName(var1);
      String var4 = var1.getUniqueId().toString();
      return var2.entries()
         .stream()
         .filter(var2x -> matchesBan(var2x.username(), var2x.uuid(), var3, var4))
         .sorted(Comparator.comparingInt(var0 -> var0.type().equals("player") ? 0 : 1))
         .findFirst()
         .orElse(null);
   }

   static boolean isActiveBan(long var0, long var2) {
      return var0 == 0L || var0 > var2;
   }

   static List<String> uuidLast(List<String> var0, String var1) {
      ArrayList var2 = new ArrayList();

      for (String var4 : var0) {
         if (!var4.contains("%uuid%")) {
            var2.add(var4);
         }
      }

      var2.add(var1);
      return List.copyOf(var2);
   }

   static boolean matchesBan(String var0, String var1, String var2, String var3) {
      return var0.equalsIgnoreCase(var2) || !var1.isBlank() && var1.equalsIgnoreCase(var3);
   }

   static String accountLabel(Boolean var0, String var1, String var2, String var3) {
      return var0 == null ? var3 : (var0 ? var1 : var2);
   }

   private String formatBanExpiry(long var1) {
      if (var1 == 0L) {
         return this.getConfig().getString("gui.player.banned.permanent", "Permanent");
      }

      long var3 = Math.max(0L, var1 - System.currentTimeMillis()) / 1000L;
      return this.formatDuration(var3) + " " + this.getConfig().getString("gui.player.banned.remaining-suffix", "left");
   }

   private String formatDuration(long var1) {
      String var3 = "gui.player.banned.duration.";
      if (var1 <= 0L) {
         return this.getConfig().getString(var3 + "less-than-second", "less than a second");
      } else {
         long var4 = var1 / 86400L;
         var1 %= 86400L;
         long var6 = var1 / 3600L;
         var1 %= 3600L;
         long var8 = var1 / 60L;
         var1 %= 60L;
         if (var4 > 0L) {
            return this.durationText(var3, var4, "day");
         } else if (var6 > 0L) {
            return this.durationText(var3, var6, "hour");
         } else {
            return var8 > 0L ? this.durationText(var3, var8, "minute") : this.durationText(var3, var1, "second");
         }
      }
   }

   private String durationText(String var1, long var2, String var4) {
      String var5 = var4 + (var2 == 1L ? "" : "s");
      return this.getConfig().getString(var1 + var5, "%count% " + var5).replace("%count%", Long.toString(var2));
   }

   private String lastSeen(OfflinePlayer var1) {
      if (var1.isOnline()) {
         return this.getConfig().getString("gui.player.last-seen.online", "&aOnline now");
      }

      long var2 = this.lastPlayed(var1);
      return var2 <= 0L
         ? this.getConfig().getString("gui.player.last-seen.unknown", "&7Unknown")
         : this.lastSeenFormat.format(Instant.ofEpochMilli(var2).atZone(ZoneId.systemDefault()));
   }

   private void setConfiguredItem(Inventory var1, int var2, String var3, int var4, int var5, String... var6) {
      String var7 = switch (var3) {
         case "gui.items.back-to-selector" -> "ARROW";
         case "gui.items.sort" -> "HOPPER";
         case "gui.items.search" -> "OAK_SIGN";
         default -> null;
      };
      Material var14 = this.material(var3 + ".material", var7);
      ItemStack var15 = new ItemStack(var14);
      ItemMeta var10 = var15.getItemMeta();

      String var11 = switch (var3) {
         case "gui.items.back-to-selector" -> "&eBack to Manager";
         case "gui.items.sort" -> "&eSort: %sort%";
         case "gui.items.search" -> "&bSearch players";
         default -> "";
      };
      String var16 = this.getConfig().getString(var3 + ".name", var11);
      String[] var17 = new String[4 + var6.length];
      var17[0] = "page";
      var17[1] = Integer.toString(var4 + 1);
      var17[2] = "pages";
      var17[3] = Integer.toString(var5);
      System.arraycopy(var6, 0, var17, 4, var6.length);
      var10.displayName(color(format(var16, var17)).decoration(TextDecoration.ITALIC, false));
      var10.lore(
         SuiteText.lore(this.getConfig().getStringList(var3 + ".lore"))
            .stream()
            .map(var1x -> color(format(var1x, var17)).decoration(TextDecoration.ITALIC, false))
            .toList()
      );
      var15.setItemMeta(var10);
      var1.setItem(var2, var15);
   }

   private Material material(String var1) {
      return this.material(var1, null);
   }

   private Material material(String var1, String var2) {
      String var3 = materialValueOrFallback(this.getConfig().getString(var1), var2);
      Material var4 = Material.matchMaterial(var3);
      if (var4 != null && var4.isItem()) {
         return var4;
      } else {
         throw new IllegalStateException("Invalid item material at " + var1 + ": " + var3);
      }
   }

   static String materialValueOrFallback(String var0, String var1) {
      return var0 != null && !var0.isBlank() ? var0 : (var1 == null ? "" : var1);
   }

   static String defaultManagementMaterial(String var0) {
      return switch (var0) {
         case "money" -> "GOLD_INGOT";
         case "shards" -> "AMETHYST_SHARD";
         case "candy" -> "COOKIE";
         case "inventory" -> "CHEST";
         case "ender-chest" -> "ENDER_CHEST";
         case "ranks" -> "BOOKSHELF";
         case "homes" -> "OAK_DOOR";
         case "back" -> "ARROW";
         default -> throw new IllegalArgumentException("Unknown management item: " + var0);
      };
   }

   static List<SakuraZManager.RankEntry> sortRankEntries(List<SakuraZManager.RankEntry> var0) {
      return var0.stream()
         .sorted(
            Comparator.comparingInt(SakuraZManager.RankEntry::weight).reversed().thenComparing(SakuraZManager.RankEntry::name, String.CASE_INSENSITIVE_ORDER)
         )
         .toList();
   }

   static String rankState(boolean var0, boolean var1) {
      return var0 ? "assigned" : (var1 ? "conditional" : "unassigned");
   }

   static int totalRankPages(int var0) {
      if (var0 < 0) {
         throw new IllegalArgumentException("rankCount must not be negative.");
      } else {
         return Math.max(1, (var0 + 45 - 1) / 45);
      }
   }

   static int totalRankPages(List<SakuraZManager.RankEntry> var0) {
      return Math.max(1, var0.stream().mapToInt(SakuraZManager.RankEntry::page).max().orElse(0) + 1);
   }

   static SakuraZManager.RankEntry rankAtPosition(List<SakuraZManager.RankEntry> var0, int var1, int var2) {
      return var0.stream().filter(var2x -> var2x.page() == var1 && var2x.slot() == var2).findFirst().orElse(null);
   }

   private void refreshOpenManagementMenus() {
      for (Player var2 : Bukkit.getOnlinePlayers()) {
         Inventory var3 = var2.getOpenInventory().getTopInventory();
         if (var3.getHolder() instanceof SakuraZManager.ManagerSelectorHolder) {
            this.openManagerSelector(var2);
         } else if (var3.getHolder() instanceof SakuraZManager.MenuHolder var4) {
            var4.orderedPlayers = null;
            this.openPage(var2, var4.page);
         } else if (var3.getHolder() instanceof SakuraZManager.PlayerMenuHolder var5) {
            this.openPlayerMenu(var2, var5.targetId, var5.targetName, var5.page);
         } else if (var3.getHolder() instanceof SakuraZManager.HomeManagerHolder var6) {
            this.openHomeManager(var2, var6.targetId, var6.targetName, var6.playerPage, var6.page);
         } else if (var3.getHolder() instanceof SakuraZManager.HomeDetailsHolder var7) {
            SakuraZManager.HomeManagerHolder var16 = new SakuraZManager.HomeManagerHolder(
               var7.targetId, var7.targetName, var7.playerPage, var7.homePage, List.of(var7.home)
            );
            this.openHomeDetails(var2, var16, var7.home);
         } else if (var3.getHolder() instanceof SakuraZManager.HomeDeleteHolder var8) {
            SakuraZManager.HomeDetailsHolder var18 = new SakuraZManager.HomeDetailsHolder(
               var8.targetId, var8.targetName, var8.playerPage, var8.homePage, var8.home
            );
            this.openHomeDeleteConfirm(var2, var18);
         } else if (var3.getHolder() instanceof SakuraZManager.RankMenuHolder var9) {
            this.openRankPage(var2, var9.targetId, var9.targetName, var9.playerPage, var9.page);
         } else if (var3.getHolder() instanceof SakuraZManager.RankPermissionRanksHolder var10) {
            this.openRankPermissionRanks(var2, var10.page);
         } else if (var3.getHolder() instanceof SakuraZManager.RankPermissionEditorHolder var11) {
            this.openRankPermissionEditor(var2, var11.rank.id(), var11.ranksPage, var11.page);
         }
      }
   }

   private void invalidateOpenPlayerLists() {
      for (Player var2 : Bukkit.getOnlinePlayers()) {
         Inventory var3 = var2.getOpenInventory().getTopInventory();
         if (var3.getHolder() instanceof SakuraZManager.MenuHolder var4) {
            var4.orderedPlayers = null;
         }
      }
   }

   private static String format(String var0, String... var1) {
      for (byte var2 = 0; var2 + 1 < var1.length; var2 += 2) {
         var0 = var0.replace("%" + var1[var2] + "%", var1[var2 + 1]);
      }

      return var0;
   }

   static Component color(String var0) {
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
      return LegacyComponentSerializer.legacySection().deserialize(ChatColor.translateAlternateColorCodes('&', var2.toString()));
   }

   static int totalPages(int var0) {
      if (var0 < 0) {
         throw new IllegalArgumentException("playerCount must not be negative.");
      } else {
         return Math.max(1, (var0 + 45 - 1) / 45);
      }
   }

   private static int totalPages(int var0, int var1) {
      if (var0 < 0) {
         throw new IllegalArgumentException("itemCount must not be negative.");
      } else if (var1 < 1) {
         throw new IllegalArgumentException("pageSize must be positive.");
      } else {
         return Math.max(1, (var0 + var1 - 1) / var1);
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
   public void onInventoryClick(InventoryClickEvent var1) {
      Inventory var2 = var1.getView().getTopInventory();
      InventoryHolder var3 = var2.getHolder();
      if (var3 instanceof SakuraZManager.InventoryEditorHolder var16) {
         if (var1.getWhoClicked() instanceof Player var19) {
            if (!this.hasPlayerManagerAccess(var19)) {
               var1.setCancelled(true);
               var19.closeInventory();
               var19.sendMessage(color(this.getConfig().getString("messages.no-permission", "&cYou do not have permission to use this command.")));
            } else if (!var1.isCancelled()) {
               int var24 = var1.getRawSlot();
               if (var1.getClickedInventory() == var2 && var24 == 53) {
                  var1.setCancelled(true);
                  boolean var27 = var16.offlineSnapshot != null ? this.saveOfflineInventoryEditor(var19, var16) : this.syncInventoryEditor(var19, var16);
                  if (var27) {
                     this.inventorySessions.remove(var19.getUniqueId());
                     this.openPlayerMenu(var19, var16.targetId, var16.targetName, var16.page);
                  } else {
                     this.inventorySessions.remove(var19.getUniqueId());
                     var19.closeInventory();
                     this.getServer().getScheduler().runTask(this.suite, () -> {
                        if (var19.isOnline()) {
                           this.openPlayerMenu(var19, var16.targetId, var16.targetName, var16.page);
                        }
                     });
                  }
               } else if (var1.getClickedInventory() == var2 && !isEditableInventoryEditorSlot(var24)) {
                  var1.setCancelled(true);
               } else if (var1.getClickedInventory() != var2 && var1.isShiftClick()) {
                  var1.setCancelled(true);
               } else {
                  this.scheduleInventorySync(var19, var16);
               }
            }
         }
      } else if (var3 instanceof SakuraZManager.EnderChestEditorHolder var15) {
         if (var1.getWhoClicked() instanceof Player var18) {
            if (!var1.isCancelled()) {
               if (!var18.getUniqueId().equals(var15.viewerId) || !this.hasPlayerManagerAccess(var18)) {
                  var1.setCancelled(true);
                  var18.closeInventory();
                  var18.sendMessage(color(this.getConfig().getString("messages.no-permission", "&cYou do not have permission to use this command.")));
               }
            }
         }
      } else if (var3 instanceof SakuraZManager.CurrencyDialogHolder var14) {
         boolean var17 = var1.isCancelled();
         var1.setCancelled(true);
         if (!var17 && var1.getClickedInventory() == var2 && var1.getWhoClicked() instanceof Player var21 && var21.getUniqueId().equals(var14.viewerId)) {
            if (!this.hasPlayerManagerAccess(var21)) {
               var21.closeInventory();
               var21.sendMessage(color(this.getConfig().getString("messages.no-permission", "&cYou do not have permission to use this command.")));
            } else {
               int var26 = var1.getRawSlot();
               if (var26 == this.getConfig().getInt("gui.dialog.legacy.items.back.slot", defaultCurrencyDialogSlot("back"))) {
                  var21.closeInventory();
                  this.openPlayerMenu(var21, var14.playerMenu.targetId, var14.playerMenu.targetName, var14.playerMenu.page);
               } else if (var26 == this.getConfig().getInt("gui.dialog.legacy.items.amount.slot", defaultCurrencyDialogSlot("amount"))) {
                  this.promptCurrencyAmount(var21, var14);
               } else if (var26 == this.getConfig().getInt("gui.dialog.legacy.items.type.slot", defaultCurrencyDialogSlot("type"))) {
                  this.openCurrencyDialog(var21, var14.playerMenu, var14.currency, nextAdjustmentType(var14.type), var14.amount);
               } else if (var26 == this.getConfig().getInt("gui.dialog.legacy.items.apply.slot", defaultCurrencyDialogSlot("apply"))) {
                  this.applyCurrencyChange(var21, var14.playerMenu, var14.currency, var14.type, var14.amount);
               }
            }
         }
      } else if (var3 instanceof SakuraZManager.ManagerSelectorHolder
         || var3 instanceof SakuraZManager.MenuHolder
         || var3 instanceof SakuraZManager.PlayerMenuHolder
         || var3 instanceof SakuraZManager.HomeManagerHolder
         || var3 instanceof SakuraZManager.HomeDetailsHolder
         || var3 instanceof SakuraZManager.HomeDeleteHolder
         || var3 instanceof SakuraZManager.RankMenuHolder
         || var3 instanceof SakuraZManager.RankPermissionRanksHolder
         || var3 instanceof SakuraZManager.RankPermissionEditorHolder) {
         boolean var4 = var1.isCancelled();
         var1.setCancelled(true);
         if (!var4 && var1.getClickedInventory() == var2 && var1.getWhoClicked() instanceof Player var5) {
            boolean var20 = var3 instanceof SakuraZManager.ManagerSelectorHolder;
            boolean var7 = var20 && var5.hasPermission("code-access");
            boolean var8 = var20 && var5.hasPermission("rank-manager");
            boolean var9 = var3 instanceof SakuraZManager.RankPermissionRanksHolder || var3 instanceof SakuraZManager.RankPermissionEditorHolder;
            if (!this.hasPlayerManagerAccess(var5) && !var7 && !var8 && (!var9 || !this.hasRankManagerAccess(var5))) {
               var5.closeInventory();
               var5.sendMessage(color(this.getConfig().getString("messages.no-permission", "&cYou do not have permission to use this command.")));
            } else if (var2.getHolder() instanceof SakuraZManager.ManagerSelectorHolder) {
               int var35 = var1.getRawSlot();
               if (this.hasPlayerManagerAccess(var5) && var35 == this.selectorSlot("player")) {
                  this.openPage(var5, 0);
               } else if (this.hasRankManagerAccess(var5) && var35 == this.selectorSlot("ranks")) {
                  this.openRankPermissionRanks(var5, 0);
               } else if ((this.hasPlayerManagerAccess(var5) || var5.hasPermission("code-access"))
                  && var35 == this.selectorSlot("codes")
                  && this.suite.module("SakuraZRedeem") instanceof SakuraZRedeem var52) {
                  var52.openManager(var5);
               }
            } else if (var2.getHolder() instanceof SakuraZManager.RankPermissionRanksHolder var34) {
               int var47 = var1.getRawSlot();
               if (var47 >= 0 && var47 < 45) {
                  SakuraZManager.RankEntry var51 = rankAtPosition(var34.ranks, var34.page, var47);
                  if (var51 != null) {
                     this.openRankPermissionEditor(var5, var51.id(), var34.page, 0);
                  }
               } else if (var47 == this.rankPermissionControlSlot("ranks", "previous") && var34.page > 0) {
                  IceMenuSounds.page(var5);
                  this.openRankPermissionRanks(var5, var34.page - 1);
               } else if (var47 == this.rankPermissionControlSlot("ranks", "next") && var34.page + 1 < totalRankPages(var34.ranks)) {
                  IceMenuSounds.page(var5);
                  this.openRankPermissionRanks(var5, var34.page + 1);
               } else if (var47 == this.rankPermissionControlSlot("ranks", "back")) {
                  this.openManagerSelector(var5);
               }
            } else if (var2.getHolder() instanceof SakuraZManager.RankPermissionEditorHolder var33) {
               int var46 = var1.getRawSlot();
               if (var46 >= 0 && var46 < 45) {
                  int var50 = this.getConfig().getInt("gui.rank-permissions.permissions.items.permission.start-slot", 0);
                  int var13 = permissionIndexAtPosition(var33.page, var46, var50, var33.permissions.size());
                  if (var13 >= 0) {
                     this.toggleRankPermission(var5, var33, var33.permissions.get(var13));
                  }
               } else if (var46 == this.rankPermissionControlSlot("permissions", "previous") && var33.page > 0) {
                  IceMenuSounds.page(var5);
                  this.openRankPermissionEditor(var5, var33.rank.id(), var33.ranksPage, var33.page - 1);
               } else if (var46 == this.rankPermissionControlSlot("permissions", "next") && var33.page + 1 < totalPermissionPages(var33.permissions.size())) {
                  IceMenuSounds.page(var5);
                  this.openRankPermissionEditor(var5, var33.rank.id(), var33.ranksPage, var33.page + 1);
               } else if (var46 == this.rankPermissionControlSlot("permissions", "back")) {
                  this.openRankPermissionRanks(var5, var33.ranksPage);
               }
            } else if (var2.getHolder() instanceof SakuraZManager.HomeManagerHolder var32) {
               this.handleHomeManagerClick(var5, var32, var1.getRawSlot());
            } else if (var2.getHolder() instanceof SakuraZManager.HomeDetailsHolder var31) {
               this.handleHomeDetailsClick(var5, var31, var1.getRawSlot());
            } else if (var2.getHolder() instanceof SakuraZManager.HomeDeleteHolder var30) {
               this.handleHomeDeleteClick(var5, var30, var1.getRawSlot());
            } else if (var2.getHolder() instanceof SakuraZManager.RankMenuHolder var29) {
               int var45 = var1.getRawSlot();
               if (var45 >= 0 && var45 < 45) {
                  SakuraZManager.RankEntry var49 = rankAtPosition(var29.ranks, var29.page, var45);
                  if (var29.ready && var49 != null) {
                     if (var49.assigned()) {
                        this.toggleRank(var5, var29, var49, 0L, "");
                     } else if (var29.temporaryMode) {
                        this.promptTemporaryRankDuration(var5, var29, var49);
                     } else {
                        this.toggleRank(var5, var29, var49, 0L, "");
                     }
                  }
               } else if (var45 == 45 && var29.page > 0) {
                  IceMenuSounds.page(var5);
                  this.renderRankPage(var5, var29.targetId, var29.targetName, var29.playerPage, var29.ranks, var29.page - 1, var29.ready);
               } else if (var45 == 53 && var29.page + 1 < totalRankPages(var29.ranks)) {
                  IceMenuSounds.page(var5);
                  this.renderRankPage(var5, var29.targetId, var29.targetName, var29.playerPage, var29.ranks, var29.page + 1, var29.ready);
               } else if (var45 == this.getConfig().getInt("gui.ranks.items.mode.slot", 48)) {
                  var29.temporaryMode = !var29.temporaryMode;
                  IceMenuSounds.page(var5);
                  this.renderRankPage(var5, var29.targetId, var29.targetName, var29.playerPage, var29.ranks, var29.page, var29.ready);
               } else if (var45 == 49) {
                  this.openPlayerMenu(var5, var29.targetId, var29.targetName, var29.playerPage);
               }
            } else if (var2.getHolder() instanceof SakuraZManager.MenuHolder var10) {
               int var42 = var1.getRawSlot();
               if (var42 == this.getConfig().getInt("gui.items.previous.slot", 45) && var10.page > 0) {
                  IceMenuSounds.page(var5);
                  this.openPage(var5, var10.page - 1, var10);
               } else if (var42 == this.getConfig().getInt("gui.items.next.slot", 53) && var10.page + 1 < totalPages(var10.orderedPlayers.size())) {
                  IceMenuSounds.page(var5);
                  this.openPage(var5, var10.page + 1, var10);
               } else if (var42 == this.getConfig().getInt("gui.items.back-to-selector.slot", 46)) {
                  this.openManagerSelector(var5);
               } else if (var42 == this.getConfig().getInt("gui.items.refresh.slot", 51) && !this.playerIndexLoading) {
                  this.playerIndexCache = null;
                  this.playerIndexLoading = false;
                  var10.loadingFailed = false;
                  var10.allPlayers = null;
                  var10.orderedPlayers = null;
                  this.openPage(var5, 0, var10);
               } else if (var42 == this.getConfig().getInt("gui.items.search.slot", 47)) {
                  this.openPlayerSearch(var5, var10);
               } else if (var42 == this.getConfig().getInt("gui.items.sort.slot", 48)) {
                  var10.sortMode = this.nextSortMode(var10.sortMode);
                  var10.orderedPlayers = null;
                  this.openPage(var5, 0, var10);
               } else if (var42 >= 0 && var42 < 45 && var42 < var10.players.size()) {
                  OfflinePlayer var12 = var10.players.get(var42);
                  this.openPlayerMenu(var5, var12.getUniqueId(), this.playerName(var12), var10.page);
               }
            } else if (var2.getHolder() instanceof SakuraZManager.PlayerMenuHolder var28) {
               int var44 = var1.getRawSlot();
               if (var44 == this.managementSlot("money")) {
                  this.openCurrencyDialog(var5, var28, 0, "ADD", "");
               } else if (var44 == this.managementSlot("shards")) {
                  this.openCurrencyDialog(var5, var28, 1, "ADD", "");
               } else if (var44 == this.managementSlot("candy")) {
                  this.openCurrencyDialog(var5, var28, 2, "ADD", "");
               } else if (var44 == this.managementSlot("inventory")) {
                  this.openTargetInventory(var5, var28, false);
               } else if (var44 == this.managementSlot("ender-chest")) {
                  this.openTargetInventory(var5, var28, true);
               } else if (var44 == this.managementSlot("ranks")) {
                  this.openRankPage(var5, var28.targetId, var28.targetName, var28.page, 0);
               } else if (var44 == this.managementSlot("homes")) {
                  this.openHomeManager(var5, var28.targetId, var28.targetName, var28.page, 0);
               } else if (var44 == this.managementSlot("back")) {
                  this.openPage(var5, var28.page);
               }
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
   public void onInventoryDrag(InventoryDragEvent var1) {
      InventoryHolder var2 = var1.getView().getTopInventory().getHolder();
      if (var2 instanceof SakuraZManager.InventoryEditorHolder var6) {
         if (var1.getWhoClicked() instanceof Player var7 && !var1.isCancelled()) {
            if (!this.hasPlayerManagerAccess(var7)) {
               var1.setCancelled(true);
               var7.closeInventory();
               var7.sendMessage(color(this.getConfig().getString("messages.no-permission", "&cYou do not have permission to use this command.")));
            } else if (var1.getRawSlots().stream().anyMatch(var0 -> var0 < 54 && !isEditableInventoryEditorSlot(var0))) {
               var1.setCancelled(true);
            } else {
               this.scheduleInventorySync(var7, var6);
            }
         }
      } else if (var2 instanceof SakuraZManager.EnderChestEditorHolder var3) {
         if (var1.getWhoClicked() instanceof Player var4) {
            if (!var1.isCancelled()) {
               if (!var4.getUniqueId().equals(var3.viewerId) || !this.hasPlayerManagerAccess(var4)) {
                  var1.setCancelled(true);
                  var4.closeInventory();
                  var4.sendMessage(color(this.getConfig().getString("messages.no-permission", "&cYou do not have permission to use this command.")));
               }
            }
         }
      } else if (var2 instanceof SakuraZManager.CurrencyDialogHolder) {
         var1.setCancelled(true);
      } else {
         if (var2 instanceof SakuraZManager.ManagerSelectorHolder
            || var2 instanceof SakuraZManager.MenuHolder
            || var2 instanceof SakuraZManager.PlayerMenuHolder
            || var2 instanceof SakuraZManager.HomeManagerHolder
            || var2 instanceof SakuraZManager.HomeDetailsHolder
            || var2 instanceof SakuraZManager.HomeDeleteHolder
            || var2 instanceof SakuraZManager.RankMenuHolder
            || var2 instanceof SakuraZManager.RankPermissionRanksHolder
            || var2 instanceof SakuraZManager.RankPermissionEditorHolder) {
            var1.setCancelled(true);
         }
      }
   }

   private static boolean isEditableInventoryEditorSlot(int var0) {
      return var0 >= 0 && var0 < 36 || var0 >= 45 && var0 <= 49;
   }

   @EventHandler
   public void onInventoryClose(InventoryCloseEvent var1) {
      if (var1.getPlayer() instanceof Player var2) {
         SakuraZManager.PlayerInventorySession var7 = this.inventorySessions.get(var2.getUniqueId());
         if (var7 != null && var7.inventory() == var1.getInventory()) {
            if (var7.enderChest()) {
               var2.playSound(var2.getLocation(), Sound.BLOCK_ENDER_CHEST_CLOSE, 1.0F, 1.0F);
            }

            if (var7.offlineData() != null) {
               if (var7.editor() && var1.getInventory().getHolder() instanceof SakuraZManager.InventoryEditorHolder var5) {
                  this.saveOfflineInventoryEditor(var2, var5);
               } else if (var7.enderChest()) {
                  this.saveOfflineEnderChest(var2, var7);
               }
            } else if (var7.editor() && var1.getInventory().getHolder() instanceof SakuraZManager.InventoryEditorHolder var4) {
               this.syncInventoryEditor(var2, var4);
            } else if (var7.enderChest()) {
               this.saveOnlineEnderChest(var2, var7);
            }

            this.inventorySessions.remove(var2.getUniqueId());
            this.getServer().getScheduler().runTask(this.suite, () -> {
               if (var2.isOnline()) {
                  Inventory var3 = var2.getOpenInventory().getTopInventory();
                  if (var3.getType() == InventoryType.CRAFTING || var3.getType() == InventoryType.PLAYER) {
                     this.openPlayerMenu(var2, var7.targetId(), var7.targetName(), var7.page());
                  }
               }
            });
         }
      }
   }

   private void saveOfflineEnderChest(Player var1, SakuraZManager.PlayerInventorySession var2) {
      try {
         var2.offlineData().saveEnderChest(var2.inventory().getContents());
         var1.sendMessage(
            color(format(this.getConfig().getString("messages.offline-data-saved", "&aSaved offline inventory for %player%."), "player", var2.targetName()))
         );
      } catch (IOException | RuntimeException var4) {
         this.getLogger().log(Level.SEVERE, "Could not save offline Ender Chest for " + var2.targetName() + " (" + var2.targetId() + ").", var4);
         var1.sendMessage(
            color(
               format(
                  this.getConfig()
                     .getString("messages.offline-data-save-failed", "&cCould not save offline data for %player%; the player file was left unchanged."),
                  "player",
                  var2.targetName()
               )
            )
         );
      }
   }

   private void saveOnlineEnderChest(Player var1, SakuraZManager.PlayerInventorySession var2) {
      Player var3 = Bukkit.getPlayer(var2.targetId());
      if (var3 == null) {
         var1.sendMessage(
            color(
               format(
                  this.getConfig().getString("messages.ender-chest-target-offline", "&c%player% went offline; Ender Chest changes were not applied."),
                  "player",
                  var2.targetName()
               )
            )
         );
      } else {
         try {
            IceCurrencies var4 = this.requireCurrencyModule();
            ItemStack[] var5 = var4.managerEnderChestContents(var3);
            if (!sameItems(var2.expectedEnderChest(), var5)) {
               var1.sendMessage(
                  color(
                     format(
                        this.getConfig()
                           .getString("messages.inventory-changed", "&c%player%'s inventory changed elsewhere. The editor was closed to avoid overwriting it.")
                           .replace("%player%", var2.targetName()),
                        "player",
                        var2.targetName()
                     )
                  )
               );
               return;
            }

            var4.saveManagerEnderChestContents(var3, var2.inventory().getContents());
            var1.sendMessage(
               color(format(this.getConfig().getString("messages.ender-chest-saved", "&aSaved %player%'s expanded Ender Chest."), "player", var2.targetName()))
            );
         } catch (RuntimeException var6) {
            this.getLogger().log(Level.SEVERE, "Could not save expanded Ender Chest for " + var2.targetName() + " (" + var2.targetId() + ").", var6);
            var1.sendMessage(
               color(format(this.getConfig().getString("messages.inventory-open-failed", "&cCould not open that inventory."), "player", var2.targetName()))
            );
         }
      }
   }

   @EventHandler
   public void onPlayerJoin(PlayerJoinEvent var1) {
      UUID var2 = var1.getPlayer().getUniqueId();
      HashMap var3 = new HashMap<>(this.playerNameCache);
      var3.put(var2, var1.getPlayer().getName());
      this.playerNameCache = Map.copyOf(var3);
      if (this.playerIndexCache != null && !this.playerIndexCache.contains(var2)) {
         ArrayList var4 = new ArrayList<>(this.playerIndexCache);
         var4.add(var2);
         this.playerIndexCache = List.copyOf(var4);
      }

      this.invalidateOpenPlayerLists();
   }

   @EventHandler
   public void onPlayerQuit(PlayerQuitEvent var1) {
      UUID var2 = var1.getPlayer().getUniqueId();
      this.invalidateOpenPlayerLists();
      this.lastPlayedCache.put(var2, System.currentTimeMillis());

      for (Entry var4 : new ArrayList<>(this.inventorySessions.entrySet())) {
         SakuraZManager.PlayerInventorySession var5 = (SakuraZManager.PlayerInventorySession)var4.getValue();
         if (var5.targetId().equals(var2)) {
            Player var6 = Bukkit.getPlayer((UUID)var4.getKey());
            if (var5.editor() && var6 != null && var5.inventory().getHolder() instanceof SakuraZManager.InventoryEditorHolder var7) {
               this.syncInventoryEditor(var6, var7);
            }

            this.inventorySessions.remove(var4.getKey());
            if (var6 != null && var6.isOnline()) {
               var6.closeInventory();
               this.getServer().getScheduler().runTask(this.suite, () -> {
                  if (var6.isOnline()) {
                     this.openPlayerMenu(var6, var5.targetId(), var5.targetName(), var5.page());
                  }
               });
            }
         }
      }
   }

   @EventHandler
   public void onPlayerDeath(PlayerDeathEvent var1) {
      UUID var2 = var1.getEntity().getUniqueId();

      for (Entry var4 : new ArrayList<>(this.inventorySessions.entrySet())) {
         SakuraZManager.PlayerInventorySession var5 = (SakuraZManager.PlayerInventorySession)var4.getValue();
         if (var5.editor() && var5.targetId().equals(var2)) {
            this.inventorySessions.remove(var4.getKey());
            Player var6 = Bukkit.getPlayer((UUID)var4.getKey());
            if (var6 != null && var6.isOnline()) {
               var6.closeInventory();
               this.getServer().getScheduler().runTask(this.suite, () -> {
                  if (var6.isOnline()) {
                     this.openPlayerMenu(var6, var5.targetId(), var5.targetName(), var5.page());
                  }
               });
            }
         }
      }
   }

   private static ItemStack[] copyItems(ItemStack[] var0) {
      ItemStack[] var1 = new ItemStack[var0.length];

      for (int var2 = 0; var2 < var0.length; var2++) {
         var1[var2] = copyItem(var0[var2]);
      }

      return var1;
   }

   private static boolean sameItem(ItemStack var0, ItemStack var1) {
      boolean var2 = var0 == null || var0.getType().isAir();
      boolean var3 = var1 == null || var1.getType().isAir();
      return !var2 && !var3 ? var0.getAmount() == var1.getAmount() && var0.isSimilar(var1) : var2 == var3;
   }

   private record AccountLookup(UUID uuid, String name) {
   }

   private record BanSnapshot(boolean available, List<SakuraZManager.ManagedBan> entries) {
   }

   private static final class CurrencyDialogHolder implements InventoryHolder {
      private final UUID viewerId;
      private final SakuraZManager.PlayerMenuHolder playerMenu;
      private final int currency;
      private final String type;
      private final String amount;
      private Inventory inventory;

      private CurrencyDialogHolder(UUID var1, SakuraZManager.PlayerMenuHolder var2, int var3, String var4, String var5) {
         this.viewerId = var1;
         this.playerMenu = var2;
         this.currency = var3;
         this.type = var4;
         this.amount = var5;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private static final class EnderChestEditorHolder implements InventoryHolder {
      private final UUID viewerId;
      private final UUID targetId;
      private final String targetName;
      private final int page;
      private Inventory inventory;

      private EnderChestEditorHolder(UUID var1, UUID var2, String var3, int var4) {
         this.viewerId = var1;
         this.targetId = var2;
         this.targetName = var3;
         this.page = var4;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private static final class HomeDeleteHolder implements InventoryHolder {
      private final UUID targetId;
      private final String targetName;
      private final int playerPage;
      private final int homePage;
      private final IceHomes.ManagerHome home;
      private Inventory inventory;

      private HomeDeleteHolder(UUID var1, String var2, int var3, int var4, IceHomes.ManagerHome var5) {
         this.targetId = var1;
         this.targetName = var2;
         this.playerPage = var3;
         this.homePage = var4;
         this.home = var5;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private static final class HomeDetailsHolder implements InventoryHolder {
      private final UUID targetId;
      private final String targetName;
      private final int playerPage;
      private final int homePage;
      private final IceHomes.ManagerHome home;
      private Inventory inventory;

      private HomeDetailsHolder(UUID var1, String var2, int var3, int var4, IceHomes.ManagerHome var5) {
         this.targetId = var1;
         this.targetName = var2;
         this.playerPage = var3;
         this.homePage = var4;
         this.home = var5;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private static final class HomeManagerHolder implements InventoryHolder {
      private final UUID targetId;
      private final String targetName;
      private final int playerPage;
      private final int page;
      private final List<IceHomes.ManagerHome> homes;
      private Inventory inventory;

      private HomeManagerHolder(UUID var1, String var2, int var3, int var4, List<IceHomes.ManagerHome> var5) {
         this.targetId = var1;
         this.targetName = var2;
         this.playerPage = var3;
         this.page = var4;
         this.homes = List.copyOf(var5);
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private static final class InventoryEditorHolder implements InventoryHolder {
      private final UUID targetId;
      private final String targetName;
      private final int page;
      private final ManagerOfflinePlayerData.Snapshot offlineSnapshot;
      private Inventory inventory;
      private ItemStack[] expectedStorage;
      private ItemStack[] expectedArmor;
      private ItemStack expectedOffhand;

      private InventoryEditorHolder(UUID var1, String var2, int var3) {
         this(var1, var2, var3, null);
      }

      private InventoryEditorHolder(UUID var1, String var2, int var3, ManagerOfflinePlayerData.Snapshot var4) {
         this.targetId = var1;
         this.targetName = var2;
         this.page = var3;
         this.offlineSnapshot = var4;
      }

      private void capture(Player var1) {
         this.expectedStorage = SakuraZManager.copyItems(var1.getInventory().getStorageContents());
         this.expectedArmor = SakuraZManager.copyItems(var1.getInventory().getArmorContents());
         this.expectedOffhand = SakuraZManager.copyItem(var1.getInventory().getItemInOffHand());
      }

      private boolean matches(Player var1) {
         return SakuraZManager.sameItems(this.expectedStorage, var1.getInventory().getStorageContents())
            && SakuraZManager.sameItems(this.expectedArmor, var1.getInventory().getArmorContents())
            && SakuraZManager.sameItem(this.expectedOffhand, var1.getInventory().getItemInOffHand());
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private record ManagedBan(String username, String uuid, String type, String reason, long expiresAt) {
   }

   private static final class ManagerSelectorHolder implements InventoryHolder {
      private Inventory inventory;

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private static final class MenuHolder implements InventoryHolder {
      private int page;
      private String sortMode;
      private String query = "";
      private List<OfflinePlayer> players = List.of();
      private List<OfflinePlayer> allPlayers;
      private List<OfflinePlayer> orderedPlayers;
      private SakuraZManager.BanSnapshot bans = new SakuraZManager.BanSnapshot(false, List.of());
      private Inventory inventory;
      private boolean loadingFailed;

      private MenuHolder(int var1, String var2) {
         this.page = var1;
         this.sortMode = var2;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private record PlayerInventorySession(
      UUID targetId,
      String targetName,
      int page,
      Inventory inventory,
      boolean editor,
      boolean enderChest,
      ManagerOfflinePlayerData.Snapshot offlineData,
      ItemStack[] expectedEnderChest
   ) {
   }

   private static final class PlayerMenuHolder implements InventoryHolder {
      private final UUID targetId;
      private final String targetName;
      private final int page;
      private Inventory inventory;

      private PlayerMenuHolder(UUID var1, String var2, int var3) {
         this.targetId = var1;
         this.targetName = var2;
         this.page = var3;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   record RankEntry(
      String id,
      String name,
      String prefix,
      int weight,
      Material material,
      int slot,
      int page,
      String guiName,
      List<String> lore,
      boolean customLore,
      List<String> permissions,
      boolean assigned,
      boolean conditional
   ) {
   }

   private static final class RankMenuHolder implements InventoryHolder {
      private final UUID targetId;
      private final String targetName;
      private final int playerPage;
      private int page;
      private List<SakuraZManager.RankEntry> ranks;
      private boolean ready;
      private boolean temporaryMode;
      private Inventory inventory;

      private RankMenuHolder(UUID var1, String var2, int var3, int var4, List<SakuraZManager.RankEntry> var5, boolean var6) {
         this.targetId = var1;
         this.targetName = var2;
         this.playerPage = var3;
         this.page = var4;
         this.ranks = var5;
         this.ready = var6;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private static final class RankPermissionEditorHolder implements InventoryHolder {
      private SakuraZManager.RankEntry rank;
      private int ranksPage;
      private int page;
      private List<String> permissions;
      private Inventory inventory;

      private RankPermissionEditorHolder(SakuraZManager.RankEntry var1, int var2, int var3, List<String> var4) {
         this.rank = var1;
         this.ranksPage = var2;
         this.page = var3;
         this.permissions = var4;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private static final class RankPermissionRanksHolder implements InventoryHolder {
      private int page;
      private List<SakuraZManager.RankEntry> ranks;
      private Inventory inventory;

      private RankPermissionRanksHolder(int var1, List<SakuraZManager.RankEntry> var2) {
         this.page = var1;
         this.ranks = var2;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }
}
