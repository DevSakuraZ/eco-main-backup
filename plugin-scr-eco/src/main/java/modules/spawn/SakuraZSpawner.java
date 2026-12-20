import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.Map.Entry;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.Configuration;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.SpawnerSpawnEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

public final class SakuraZSpawner extends SakuraZSuiteModule implements Listener {
   private static final String LEGACY_ITEM_KEY = "icecurrencies:shop_spawner";
   private static final int MAX_BREAK_BATCH = 64;
   private final NamespacedKey entityKey;
   private final NamespacedKey stackKey;
   private final NamespacedKey payloadKey;
   private final NamespacedKey managedKey;
   private final Map<String, SakuraZSpawner.SpawnerData> spawners = new HashMap<>();
   private File dataFile;
   private BukkitTask productionTask;
   private BukkitTask boosterProductionTask;
   private BukkitTask saveTask;

   public SakuraZSpawner(SakuraZSuite var1) {
      super(var1, "SakuraZSpawner");
      this.entityKey = new NamespacedKey("sakurazsuite", "spawner_type");
      this.stackKey = new NamespacedKey("sakurazsuite", "spawner_stack");
      this.payloadKey = new NamespacedKey("sakurazsuite", "spawner_payload");
      this.managedKey = new NamespacedKey("sakurazsuite", "managed_spawner");
   }

   @Override
   public void onEnable() {
      File var1 = this.getDataFolder();
      this.migrateDonutFiles(var1);
      this.saveDefaultConfig();
      this.mergeConfigDefaults();
      SuiteText.expandNewlines(this.getConfig());
      this.validateConfig();
      this.dataFile = new File(var1, "spawners.yml");
      this.loadData();

      for (SakuraZSpawner.SpawnerData var3 : this.spawners.values()) {
         World var4 = this.getServer().getWorld(var3.world);
         if (var4 != null && var4.isChunkLoaded(var3.x >> 4, var3.z >> 4)) {
            this.markPlayerPlaced(var3.block(var4), var3.type);
         }
      }

      this.getServer().getPluginManager().registerEvents(this, this.suite);
      PluginCommand var5 = Objects.requireNonNull(this.getCommand("givespawner"), "Missing givespawner command in plugin.yml");
      var5.setExecutor(this);
      var5.setTabCompleter(this);
      int var6 = this.getConfig().getInt("settings.production_interval", 600);
      int var20 = Math.max(1, var6 / 20);
      int var7 = this.getConfig().getInt("settings.auto_save_interval", 6000);
      this.productionTask = this.getServer().getScheduler().runTaskTimer(this.suite, this::produce, var6, var6);
      this.boosterProductionTask = this.getServer().getScheduler().runTaskTimer(this.suite, this::produceBoosted, var20, var20);
      this.saveTask = this.getServer().getScheduler().runTaskTimer(this.suite, this::saveSafely, var7, var7);
      this.getLogger().info("Loaded " + this.spawners.size() + " SakuraZSpawner location(s).");
   }

   @Override
   public void onDisable() {
      if (this.productionTask != null) {
         this.productionTask.cancel();
      }
      if (this.boosterProductionTask != null) {
         this.boosterProductionTask.cancel();
      }

      if (this.saveTask != null) {
         this.saveTask.cancel();
      }
      if (this.boosterProductionTask != null) {
         this.boosterProductionTask.cancel();
      }

      if (this.dataFile != null) {
         this.saveSafely();
      }
   }

   @Override
   void reloadModuleConfig() {
      this.reloadConfig();
      SuiteText.expandNewlines(this.getConfig());
      this.validateConfig();
      if (this.productionTask != null) {
         this.productionTask.cancel();
      }

      if (this.saveTask != null) {
         this.saveTask.cancel();
      }

      int var1 = this.getConfig().getInt("settings.production_interval", 600);
      int var20 = Math.max(1, var1 / 20);
      int var2 = this.getConfig().getInt("settings.auto_save_interval", 6000);
      this.productionTask = this.getServer().getScheduler().runTaskTimer(this.suite, this::produce, var1, var1);
      if (this.boosterProductionTask != null) {
         this.boosterProductionTask.cancel();
      }
      this.boosterProductionTask = this.getServer().getScheduler().runTaskTimer(this.suite, this::produceBoosted, var20, var20);
      this.saveTask = this.getServer().getScheduler().runTaskTimer(this.suite, this::saveSafely, var2, var2);
   }

   private void validateConfig() {
      if (this.getConfig().getInt("settings.production_interval", 600) >= 20
         && this.getConfig().getInt("settings.auto_save_interval", 6000) >= 20
         && this.getConfig().getInt("settings.isolation_radius", 5) >= 0
         && this.getConfig().getLong("settings.max_stack", 1000000000L) >= 1L
         && this.getConfig().getLong("settings.max_storage_per_item", 1000000000000L) >= 1L
         && !(this.getConfig().getDouble("isolated_bonus", 0.5) < 0.0)
         && this.getConfig().getInt("gui.storage.size", 54) == 54
         && this.getConfig().getInt("gui.storage.size", 54) % 9 == 0) {
         int var1 = this.getConfig().getInt("gui.storage.size", 54);
         int var2 = var1 - 9;
         List var3 = List.of(
            this.getConfig().getInt("gui.storage.previous_slot", 45),
            this.getConfig().getInt("gui.storage.booster_slot", 49),
            this.getConfig().getInt("gui.storage.filter_slot", 50),
            this.getConfig().getInt("gui.storage.sell_slot", 51),
            this.getConfig().getInt("gui.storage.drop_all_slot", 52),
            this.getConfig().getInt("gui.storage.next_slot", 53)
         );
         if (!var3.stream().anyMatch(var2x -> var2x < var2 || var2x >= var1) && var3.stream().distinct().count() == var3.size()) {
            for (String var5 : List.of(
               "gui.storage.previous_material",
               "gui.storage.booster_material",
               "gui.storage.filter_material",
               "gui.storage.drop_all_material",
               "gui.storage.sell_material",
               "gui.storage.next_material"
            )) {
               if (Material.matchMaterial(this.getConfig().getString(var5, "")) == null) {
                  throw new IllegalArgumentException("Invalid SakuraZSpawner GUI material at " + var5);
               }
            }

            if (!Double.isFinite(this.getConfig().getDouble("isolated_bonus", 0.5))) {
               throw new IllegalArgumentException("Invalid SakuraZSpawner production settings.");
            }

            ConfigurationSection var16 = this.getConfig().getConfigurationSection("multipliers");
            if (var16 != null) {
               for (String var6 : var16.getKeys(false)) {
                  try {
                     EntityType.valueOf(var6.toUpperCase(Locale.ROOT));
                  } catch (IllegalArgumentException var15) {
                     throw new IllegalArgumentException("Invalid spawner entity type: " + var6, var15);
                  }

                  double var7 = var16.getDouble(var6);
                  if (!Double.isFinite(var7) || var7 < 0.0) {
                     throw new IllegalArgumentException("Invalid production multiplier for " + var6);
                  }
               }
            }

            ConfigurationSection var18 = this.getConfig().getConfigurationSection("drop-yields");
            if (var18 != null) {
               for (String var20 : var18.getKeys(false)) {
                  try {
                     EntityType.valueOf(var20.toUpperCase(Locale.ROOT));
                  } catch (IllegalArgumentException var14) {
                     throw new IllegalArgumentException("Invalid drop-yield entity type: " + var20, var14);
                  }

                  ConfigurationSection var8 = var18.getConfigurationSection(var20);
                  if (var8 == null) {
                     throw new IllegalArgumentException("Drop yields must be a mapping for " + var20);
                  }

                  for (String var10 : var8.getKeys(false)) {
                     Material var11 = Material.matchMaterial(var10);
                     double var12 = var8.getDouble(var10);
                     if (var11 == null || !var11.isItem() || !Double.isFinite(var12) || var12 < 0.0) {
                        throw new IllegalArgumentException("Invalid drop yield " + var20 + "." + var10);
                     }
                  }
               }
            }
         } else {
            throw new IllegalArgumentException("SakuraZSpawner storage controls must be distinct and in the footer row.");
         }
      } else {
         throw new IllegalArgumentException("Invalid SakuraZSpawner settings.");
      }
   }

   private void migrateDonutFiles(File var1) {
      File var2 = new File(this.suite.getDataFolder().getParentFile(), "DonutSpawners");

      for (String var4 : List.of("config.yml", "spawners.yml")) {
         File var5 = new File(var2, var4);
         File var6 = new File(var1, var4);
         if (var5.isFile() && !var6.exists()) {
            try {
               Files.copy(var5.toPath(), var6.toPath());
            } catch (IOException var8) {
               throw new IllegalStateException("Could not copy legacy DonutSpawners/" + var4 + " to SakuraZSpawner.", var8);
            }
         }
      }
   }

   private void mergeConfigDefaults() {
      Configuration var1 = this.getConfig().getDefaults();
      if (var1 != null) {
         for (String var3 : List.of(
            "gui.main",
            "gui.filter_name",
            "messages.gui_title",
            "messages.gui_open_storage",
            "messages.gui_collect_xp",
            "messages.gui_close",
            "messages.gui_click_to_sell",
            "messages.spawner_broken",
            "messages.no_xp",
            "xp",
            "gui.storage.item_name",
            "gui.storage.item_lore",
            "gui.storage.stored-lore"
         )) {
            this.getConfig().set(var3, null);
         }

         for (String var5 : var1.getKeys(true)) {
            if (!var1.isConfigurationSection(var5) && !this.getConfig().contains(var5, true)) {
               this.getConfig().set(var5, var1.get(var5));
            }
         }

         this.saveConfig();
      }
   }

   private void loadData() {
      if (this.dataFile.isFile()) {
         YamlConfiguration var1 = YamlConfiguration.loadConfiguration(this.dataFile);

         for (String var3 : var1.getKeys(false)) {
            ConfigurationSection var4 = var1.getConfigurationSection(var3);
            if (var4 != null) {
               try {
                  String[] var5 = var3.split(",", -1);
                  if (var5.length != 4) {
                     throw new IllegalArgumentException("Expected world,x,y,z");
                  }

                  String var6 = var5[0];
                  int var7 = Integer.parseInt(var5[1]);
                  int var8 = Integer.parseInt(var5[2]);
                  int var9 = Integer.parseInt(var5[3]);
                  String var10 = var4.getString("owner");
                  if (var10 == null || var10.isBlank()) {
                     throw new IllegalArgumentException("Missing owner UUID");
                  }

                  UUID var11 = UUID.fromString(var10);
                  EntityType var12 = EntityType.valueOf(var4.getString("type", "").toUpperCase(Locale.ROOT));
                  long var13 = var4.getLong("stack", 1L);
                  if (var13 < 1L) {
                     throw new IllegalArgumentException("Invalid spawner stack count");
                  }

                  SakuraZSpawner.SpawnerData var15 = new SakuraZSpawner.SpawnerData(var6, var7, var8, var9, var11, var12, var13);
                  var15.filter = var4.getString("drop_filter");
                  var15.boosterUntil = var4.getLong("booster_until", 0L);
                  ConfigurationSection var16 = var4.getConfigurationSection("drops");
                  if (var16 != null) {
                     for (String var18 : var16.getKeys(false)) {
                        Material var19 = Material.valueOf(var18.toUpperCase(Locale.ROOT));
                        long var20 = var16.getLong(var18);
                        if (var19.isItem() && var20 > 0L) {
                           var15.drops.put(var19, Math.min(var20, this.getConfig().getLong("settings.max_storage_per_item", 1000000000000L)));
                        }
                     }
                  }

                  ConfigurationSection var24 = var4.getConfigurationSection("fractions");
                  if (var24 != null) {
                     for (String var26 : var24.getKeys(false)) {
                        Material var27 = Material.valueOf(var26.toUpperCase(Locale.ROOT));
                        double var21 = var24.getDouble(var26);
                        if (var27.isItem() && Double.isFinite(var21) && var21 >= 0.0 && var21 < 1.0) {
                           var15.fractions.put(var27, var21);
                        }
                     }
                  }

                  this.spawners.put(var15.key(), var15);
               } catch (IllegalArgumentException var23) {
                  this.getLogger().warning("Skipping invalid SakuraZSpawner data entry '" + var3 + "': " + var23.getMessage());
               }
            }
         }
      }
   }

   private void saveData() throws IOException {
      YamlConfiguration var1 = new YamlConfiguration();

      for (SakuraZSpawner.SpawnerData var4 : this.spawners.values().stream().sorted(Comparator.comparing(SakuraZSpawner.SpawnerData::key)).toList()) {
         String var5 = var4.key();
         var1.set(var5 + ".owner", var4.owner.toString());
         var1.set(var5 + ".type", var4.type.name());
         var1.set(var5 + ".stack", var4.stack);
         if (var4.filter != null) {
            var1.set(var5 + ".drop_filter", var4.filter);
         }
         if (var4.boosterUntil > 0L) {
            var1.set(var5 + ".booster_until", var4.boosterUntil);
         }

         for (Entry var7 : var4.drops.entrySet()) {
            if ((Long)var7.getValue() > 0L) {
               var1.set(var5 + ".drops." + ((Material)var7.getKey()).name(), var7.getValue());
            }
         }

         for (Entry var12 : var4.fractions.entrySet()) {
            if ((Double)var12.getValue() > 0.0) {
               var1.set(var5 + ".fractions." + ((Material)var12.getKey()).name(), var12.getValue());
            }
         }
      }

      File var9 = this.dataFile.getParentFile();
      if (!var9.isDirectory() && !var9.mkdirs()) {
         throw new IOException("Could not create " + var9);
      }

      File var10 = new File(var9, "spawners.yml.tmp");
      var1.save(var10);

      try {
         Files.move(var10.toPath(), this.dataFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      } catch (AtomicMoveNotSupportedException var8) {
         Files.move(var10.toPath(), this.dataFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
      }
   }

   private void saveSafely() {
      try {
         this.saveData();
      } catch (IOException var2) {
         this.getLogger().severe("Could not save SakuraZSpawner data: " + var2.getMessage());
      }
   }

   private String color(String var1) {
      return CurrencyMessages.colors(var1 == null ? "" : var1);
   }

   private String message(String var1, String... var2) {
      String var3 = this.getConfig().getString("messages." + var1, "&c" + var1);

      for (byte var4 = 0; var4 + 1 < var2.length; var4 += 2) {
         var3 = var3.replace("%" + var2[var4] + "%", var2[var4 + 1]);
      }

      return this.color(var3);
   }

   public ItemStack createSpawnerItem(EntityType var1, int var2) {
      return this.createSpawnerItem(var1, var2, null);
   }

   public ItemStack createSpawnerItem(EntityType var1, int var2, String var3) {
      if (var1 != null && var2 >= 1) {
         ItemStack var4 = new ItemStack(Material.SPAWNER);
         ItemMeta var5 = var4.getItemMeta();
         String var6 = (var3 == null ? this.getConfig().getString("item_name", "SakuraZSpawner ({type})") : var3).replace("{type}", this.friendly(var1));
         var5.setDisplayName(this.color(var6));
         var5.setMaxStackSize(64);
         var5.getPersistentDataContainer().set(this.entityKey, PersistentDataType.STRING, var1.name());
         var5.getPersistentDataContainer().set(this.stackKey, PersistentDataType.LONG, (long)var2);
         var4.setItemMeta(var5);
         return var4;
      } else {
         throw new IllegalArgumentException("A valid spawner type and positive stack are required.");
      }
   }

   private void decode(ItemStack var1, SakuraZSpawner.SpawnerData var2) {
      ItemMeta var3 = var1.getItemMeta();
      if (var3 != null) {
         String var4 = (String)var3.getPersistentDataContainer().get(this.payloadKey, PersistentDataType.STRING);
         if (var4 != null) {
            try {
               String var5 = new String(Base64.getDecoder().decode(var4), StandardCharsets.UTF_8);
               YamlConfiguration var6 = new YamlConfiguration();
               var6.loadFromString(var5);
               long var7 = this.getConfig().getLong("settings.max_storage_per_item", 1000000000000L);
               if (var2.filter == null) {
                  var2.filter = var6.getString("filter");
               }

               ConfigurationSection var9 = var6.getConfigurationSection("drops");
               if (var9 != null) {
                  for (String var11 : var9.getKeys(false)) {
                     Material var12 = Material.valueOf(var11);
                     long var13 = var9.getLong(var11);
                     if (var12.isItem() && var13 > 0L) {
                        long var15 = var2.drops.getOrDefault(var12, 0L);
                        var2.drops.put(var12, this.cappedAdd(var15, var13, var7));
                     }
                  }
               }

               ConfigurationSection var18 = var6.getConfigurationSection("fractions");
               if (var18 != null) {
                  for (String var20 : var18.getKeys(false)) {
                     Material var21 = Material.valueOf(var20);
                     double var14 = var6.getDouble("fractions." + var20);
                     if (var21.isItem() && Double.isFinite(var14) && var14 >= 0.0 && var14 < 1.0) {
                        var2.fractions.merge(var21, var14, Double::sum);
                     }
                  }
               }
            } catch (Exception var17) {
               this.getLogger().warning("Ignoring invalid SakuraZSpawner item payload: " + var17.getMessage());
            }
         }
      }
   }

   private String itemSpawnerType(ItemStack var1) {
      if (var1 != null && var1.getType() == Material.SPAWNER && var1.hasItemMeta()) {
         ItemMeta var2 = var1.getItemMeta();
         String var3 = (String)var2.getPersistentDataContainer().get(this.entityKey, PersistentDataType.STRING);
         if (var3 == null) {
            var3 = (String)var2.getPersistentDataContainer()
               .get(Objects.requireNonNull(NamespacedKey.fromString("icecurrencies:shop_spawner")), PersistentDataType.STRING);
         }

         return var3;
      } else {
         return null;
      }
   }

   private int itemSpawnerStack(ItemStack var1) {
      if (var1 != null && var1.hasItemMeta()) {
         Long var2 = (Long)var1.getItemMeta().getPersistentDataContainer().get(this.stackKey, PersistentDataType.LONG);
         return var2 == null ? 1 : (int)Math.min(2147483647L, Math.max(1L, var2));
      } else {
         return 1;
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void placeSpawner(BlockPlaceEvent var1) {
      String var2 = this.itemSpawnerType(var1.getItemInHand());
      if (var2 != null) {
         String var3 = null;
         SakuraZSpawner.SpawnerData var4 = null;

         try {
            EntityType var5 = EntityType.valueOf(var2.toUpperCase(Locale.ROOT));
            Block var6 = var1.getBlockPlaced();
            if (!(var6.getState() instanceof CreatureSpawner) || !this.markPlayerPlaced(var6, var5)) {
               var1.setCancelled(true);
               return;
            }

            SakuraZSpawner.SpawnerData var7 = new SakuraZSpawner.SpawnerData(
               var6.getWorld().getName(),
               var6.getX(),
               var6.getY(),
               var6.getZ(),
               var1.getPlayer().getUniqueId(),
               var5,
               this.itemSpawnerStack(var1.getItemInHand())
            );
            this.decode(var1.getItemInHand(), var7);
            var3 = var7.key();
            var4 = this.spawners.put(var3, var7);

            try {
               this.saveData();
            } catch (IOException var9) {
               if (var4 == null) {
                  this.spawners.remove(var3);
               } else {
                  this.spawners.put(var3, var4);
               }

               throw var9;
            }
         } catch (IllegalArgumentException | IOException var10) {
            if (var3 != null) {
               if (var4 == null) {
                  this.spawners.remove(var3);
               } else {
                  this.spawners.put(var3, var4);
               }
            }

            var1.setCancelled(true);
            var1.getBlockPlaced().setType(Material.AIR, false);
            this.getLogger().warning("Could not place SakuraZSpawner: " + var10.getMessage());
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void loadedSpawnerChunk(ChunkLoadEvent var1) {
      for (SakuraZSpawner.SpawnerData var3 : this.spawners.values()) {
         if (var3.world.equals(var1.getWorld().getName()) && var3.x >> 4 == var1.getChunk().getX() && var3.z >> 4 == var1.getChunk().getZ()) {
            this.markPlayerPlaced(var3.block(var1.getWorld()), var3.type);
         }
      }
   }

   @EventHandler
   public void normalizeSpawnerItems(PlayerJoinEvent var1) {
      ItemStack[] var2 = var1.getPlayer().getInventory().getStorageContents();
      boolean var3 = false;

      for (int var4 = 0; var4 < var2.length; var4++) {
         ItemStack var5 = var2[var4];
         String var6 = this.itemSpawnerType(var5);
         if (var6 != null) {
            EntityType var7;
            try {
               var7 = EntityType.valueOf(var6.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException var14) {
               this.getLogger().warning("Could not normalize a player spawner with invalid type " + var6 + ".");
               continue;
            }

            ItemStack var8 = this.createSpawnerItem(var7, this.itemSpawnerStack(var5));
            var8.setAmount(var5.getAmount());
            int var9 = var8.getAmount();

            for (int var10 = 0; var10 < var4 && var9 > 0; var10++) {
               ItemStack var11 = var2[var10];
               if (var11 != null && var11.isSimilar(var8)) {
                  int var12 = var11.getMaxStackSize() - var11.getAmount();
                  int var13 = Math.min(var9, Math.max(0, var12));
                  if (var13 > 0) {
                     var11.setAmount(var11.getAmount() + var13);
                     var9 -= var13;
                  }
               }
            }

            if (var9 == 0) {
               var2[var4] = null;
            } else {
               var8.setAmount(var9);
               var2[var4] = var8;
            }

            var3 = true;
         }
      }

      if (var3) {
         var1.getPlayer().getInventory().setStorageContents(var2);
      }
   }

   private boolean markPlayerPlaced(Block var1, EntityType var2) {
      if (var1.getState() instanceof CreatureSpawner var4) {
         var4.setSpawnedType(var2);
         var4.getPersistentDataContainer().set(this.managedKey, PersistentDataType.BYTE, (byte)1);
         NamespacedKey var5 = Objects.requireNonNull(NamespacedKey.fromString("iceworldrules:player_placed"));
         var4.getPersistentDataContainer().set(var5, PersistentDataType.BYTE, (byte)1);
         return var4.update(true, false);
      } else {
         return false;
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void breakSpawner(BlockBreakEvent var1) {
      Block var2 = var1.getBlock();
      if (var2.getType() == Material.SPAWNER) {
         String var3 = this.key(var2);
         SakuraZSpawner.SpawnerData var4 = this.spawners.get(var3);
         if (var4 != null || this.getConfig().getBoolean("settings.natural_spawners_virtual", false)) {
            if (var4 == null) {
               CreatureSpawner var5 = (CreatureSpawner)var2.getState();
               var4 = new SakuraZSpawner.SpawnerData(
                  var2.getWorld().getName(), var2.getX(), var2.getY(), var2.getZ(), var1.getPlayer().getUniqueId(), var5.getSpawnedType(), 1L
               );
            }

            Player var14 = var1.getPlayer();
            if (ownerAccessDenied(
               this.getConfig().getBoolean("settings.require_owner_to_break", false),
               var4.owner,
               var14.getUniqueId(),
               var14.hasPermission("sakurazspawner.admin")
            )) {
               var1.setCancelled(true);
               var14.sendMessage(this.message("not_owner"));
            } else if (this.getConfig().getBoolean("settings.require_silk_touch", true)
               && var14.getInventory().getItemInMainHand().getEnchantmentLevel(Enchantment.SILK_TOUCH) == 0) {
               var1.setCancelled(true);
               var14.sendMessage(this.message("cannot_mine_without_silk"));
            } else {
               long var6 = spawnerBreakAmount(var4.stack, var14.isSneaking());
               boolean var8 = var6 < var4.stack;
               Object var9 = null;
               if (var8) {
                  var4.stack -= var6;
                  var1.setCancelled(true);

                  try {
                     this.saveData();
                  } catch (IOException var12) {
                     var4.stack += var6;
                     var1.setCancelled(true);
                     var14.sendMessage(this.message("save_failed"));
                     this.getLogger().warning("Could not save SakuraZSpawner break: " + var12.getMessage());
                     return;
                  }
               } else {
                  var9 = this.spawners.remove(var3);
                  var1.setDropItems(false);
                  var1.setExpToDrop(0);

                  try {
                     this.saveData();
                  } catch (IOException var13) {
                     if (var9 != null) {
                        this.spawners.put(var3, (SakuraZSpawner.SpawnerData)var9);
                     }

                     var1.setCancelled(true);
                     var14.sendMessage(this.message("save_failed"));
                     this.getLogger().warning("Could not save SakuraZSpawner break: " + var13.getMessage());
                     return;
                  }
               }

               ItemStack var10 = this.spawnerBreakItem(var4, (int)var6);
               HashMap var11 = var14.getInventory().addItem(new ItemStack[]{var10});
               var11.values().forEach(var1x -> var2.getWorld().dropItemNaturally(var2.getLocation(), var1x));
            }
         }
      }
   }

   private ItemStack spawnerBreakItem(SakuraZSpawner.SpawnerData var1, int var2) {
      ItemStack var3 = this.createSpawnerItem(var1.type, 1);
      var3.setAmount(var2);
      return var3;
   }

   static long spawnerBreakAmount(long var0, boolean var2) {
      if (var0 < 1L) {
         throw new IllegalArgumentException("Spawner stack must be positive.");
      } else {
         return Math.min(var0, var2 ? 64L : 1L);
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void preventManagedSpawnerMobs(SpawnerSpawnEvent var1) {
      if (this.getConfig().getBoolean("settings.disable-vanilla-spawning", true)) {
         if (this.spawners.containsKey(this.key(var1.getSpawner().getBlock()))) {
            var1.setCancelled(true);
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void interactSpawner(PlayerInteractEvent var1) {
      if (var1.getHand() == EquipmentSlot.HAND && var1.getAction() == Action.RIGHT_CLICK_BLOCK) {
         Block var2 = var1.getClickedBlock();
         if (var2 != null && var2.getType() == Material.SPAWNER) {
            String var3 = this.key(var2);
            SakuraZSpawner.SpawnerData var4 = this.spawners.get(var3);
            if (var4 != null || this.getConfig().getBoolean("settings.natural_spawners_virtual", false)) {
               if (var4 == null) {
                  CreatureSpawner var5 = (CreatureSpawner)var2.getState();
                  var4 = new SakuraZSpawner.SpawnerData(
                     var2.getWorld().getName(), var2.getX(), var2.getY(), var2.getZ(), var1.getPlayer().getUniqueId(), var5.getSpawnedType(), 1L
                  );
                  this.spawners.put(var3, var4);
                  this.saveSafely();
               }

               Player var16 = var1.getPlayer();
               if (ownerAccessDenied(
                  this.getConfig().getBoolean("settings.require_owner_to_use", false),
                  var4.owner,
                  var16.getUniqueId(),
                  var16.hasPermission("sakurazspawner.admin")
               )) {
                  var16.sendMessage(this.message("not_owner"));
                  var1.setCancelled(true);
               } else {
                  ItemStack var6 = var16.getInventory().getItemInMainHand();
                  String var7 = this.itemSpawnerType(var6);
                  if (var7 == null) {
                     var1.setCancelled(true);
                     this.openStorage(var16, var4, 0);
                  } else if (!var7.equals(var4.type.name())) {
                     var1.setCancelled(true);
                  } else {
                     int var8 = var16.isSneaking() ? var6.getAmount() : 1;
                     long var9 = (long)this.itemSpawnerStack(var6) * var8;
                     long var11 = this.getConfig().getLong("settings.max_stack", 1000000000L);
                     if (var9 > var11 - var4.stack) {
                        var16.sendMessage(this.message("max_stack"));
                        var1.setCancelled(true);
                     } else {
                        SakuraZSpawner.SpawnerData var13 = var4.copy();
                        var4.stack += var9;

                        for (int var14 = 0; var14 < var8; var14++) {
                           this.decode(var6, var4);
                        }

                        try {
                           this.saveData();
                        } catch (IOException var15) {
                           this.spawners.put(var3, var13);
                           var16.sendMessage(this.message("save_failed"));
                           this.getLogger().warning("Could not save stacked SakuraZSpawner: " + var15.getMessage());
                           var1.setCancelled(true);
                           return;
                        }

                        this.consumeSpawnerItems(var6, var16, var8);
                        var16.sendMessage(this.message("spawner_stacked", "amount", String.valueOf(var4.stack)));
                        var1.setCancelled(true);
                     }
                  }
               }
            }
         }
      }
   }

   private void consumeSpawnerItems(ItemStack var1, Player var2, int var3) {
      if (var1.getAmount() <= var3) {
         var2.getInventory().setItemInMainHand(new ItemStack(Material.AIR));
      } else {
         var1.setAmount(var1.getAmount() - var3);
      }
   }

   static boolean ownerAccessDenied(boolean var0, UUID var1, UUID var2, boolean var3) {
      return var0 && !var1.equals(var2) && !var3;
   }

   private void openStorage(Player var1, SakuraZSpawner.SpawnerData var2, int var3) {
      this.openStorage(var1, var2, (long)var3);
   }

   private void openStorage(Player var1, SakuraZSpawner.SpawnerData var2, long var3) {
      int var5 = this.getConfig().getInt("gui.storage.size", 54);
      int var6 = var5 - 9;
      long var7 = this.totalStorageStacks(var2);
      long var9 = var7 == 0L ? 1L : 1L + (var7 - 1L) / var6;
      long var11 = Math.max(0L, Math.min(var9 - 1L, var3));
      String var13 = this.color(
         this.getConfig()
            .getString("gui.storage.title", "&8Spawner Storage {stack}")
            .replace("{stack}", String.valueOf(var2.stack))
            .replace("%stack%", String.valueOf(var2.stack))
            .replace("{type}", this.friendly(var2.type))
            .replace("%type%", this.friendly(var2.type))
      );
      SakuraZSpawner.SpawnerMenu var14 = new SakuraZSpawner.SpawnerMenu(var2.key(), var11);
      Inventory var15 = this.getServer().createInventory(var14, var5, var13);
      var14.inventory(var15);
      List var16 = this.visibleStorageStacks(var2, var11, var6);

      for (int var17 = 0; var17 < var16.size(); var17++) {
         SakuraZSpawner.StoredStack var18 = (SakuraZSpawner.StoredStack)var16.get(var17);
         var15.setItem(var17, new ItemStack(var18.material(), var18.amount()));
      }

      this.addButton(
         var15,
         this.getConfig().getInt("gui.storage.previous_slot", 45),
         this.guiMaterial("gui.storage.previous_material", "ARROW"),
         this.getConfig().getString("messages.gui_previous_page", "&ePrevious Page"),
         ""
      );
      int boosterSlot = this.getConfig().getInt("gui.storage.booster_slot", 49);
      ItemStack boosterItem = ShardItems.prototype("BOOSTER_SPAWNER");
      Material boosterMaterial = this.guiMaterial("gui.storage.booster_material", "CHEST");
      boosterItem.setType(boosterMaterial);
      if (var2.boosterUntil > System.currentTimeMillis()) {
         long seconds = (var2.boosterUntil - System.currentTimeMillis() + 999L) / 1000L;
         ItemMeta boosterMeta = boosterItem.getItemMeta();
         boosterMeta.setLore(SuiteText.formatLore(
            List.of("&#AA55FF20x Spawner Booster", "&eActive: " + seconds + "s"),
            this::color
         ));
         boosterItem.setItemMeta(boosterMeta);
      } else {
         ItemMeta boosterMeta = boosterItem.getItemMeta();
         boosterMeta.setDisplayName(this.color(this.getConfig().getString("gui.storage.booster_name", "&#AA55FFSpawner Booster")));
         boosterMeta.setLore(SuiteText.formatLore(
            this.getConfig().getStringList("gui.storage.booster_lore"),
            this::color
         ));
         boosterItem.setItemMeta(boosterMeta);
      }
      var15.setItem(boosterSlot, boosterItem);
      if (!this.filterOptions(var2).isEmpty()) {
         this.addButton(
            var15,
            this.getConfig().getInt("gui.storage.filter_slot", 50),
            this.guiMaterial("gui.storage.filter_material", "HOPPER"),
            this.getConfig().getString("messages.gui_filter", "&eFilter"),
            this.filterLore(var2)
         );
      }

      this.addButton(
         var15,
         this.getConfig().getInt("gui.storage.sell_slot", 50),
         this.guiMaterial("gui.storage.sell_material", "EMERALD"),
         this.getConfig().getString("messages.gui_sell_items", "&aSell All"),
         ""
      );
      this.addButton(
         var15,
         this.getConfig().getInt("gui.storage.drop_all_slot", 51),
         this.guiMaterial("gui.storage.drop_all_material", "SPAWNER"),
         this.getConfig().getString("messages.gui_drop_all", "&bDrop All"),
         ""
      );
      this.addButton(
         var15,
         this.getConfig().getInt("gui.storage.next_slot", 53),
         this.guiMaterial("gui.storage.next_material", "ARROW"),
         this.getConfig().getString("messages.gui_next_page", "&eNext Page"),
         ""
      );
      var1.openInventory(var15);
   }

   private String filterLore(SakuraZSpawner.SpawnerData var1) {
      ArrayList var2 = new ArrayList();
      String var3 = this.activeFilter(var1);
      String var4 = var3 == null ? "selected" : "other";
      String var5 = var3 == null ? "&eAll" : "&7All";
      var2.add(this.getConfig().getString("gui.storage.filter_lore.none." + var4, var5));

      for (SakuraZSpawner.FilterOption var7 : this.filterOptions(var1)) {
         boolean var8 = var3 != null && var7.material().name().equalsIgnoreCase(var3);
         var2.add(this.formatFilterLore(var8, var7.label()));
      }

      return String.join("\n", var2);
   }

   private String formatFilterLore(boolean var1, String var2) {
      String var3 = var1 ? "selected" : "other";
      String var4 = var1 ? "&e{item}" : "&7{item}";
      return this.getConfig().getString("gui.storage.filter_lore." + var3, var4).replace("{item}", var2);
   }

   private List<SakuraZSpawner.FilterOption> filterOptions(SakuraZSpawner.SpawnerData var1) {
      return switch (var1.type) {
         case SKELETON -> List.of(new SakuraZSpawner.FilterOption(Material.BONE, "Bone"), new SakuraZSpawner.FilterOption(Material.ARROW, "Arrow"));
         case IRON_GOLEM -> List.of(new SakuraZSpawner.FilterOption(Material.IRON_INGOT, "Iron"), new SakuraZSpawner.FilterOption(Material.POPPY, "Pose"));
         default -> List.of();
      };
   }

   private String activeFilter(SakuraZSpawner.SpawnerData var1) {
      if (var1.filter == null) {
         return null;
      }

      for (SakuraZSpawner.FilterOption var3 : this.filterOptions(var1)) {
         if (var3.material().name().equalsIgnoreCase(var1.filter)) {
            return var3.material().name();
         }
      }

      return null;
   }

   private void addButton(Inventory var1, int var2, Material var3, String var4, String var5) {
      if (var2 >= 0 && var2 < var1.getSize()) {
         ItemStack var6 = new ItemStack(var3);
         ItemMeta var7 = var6.getItemMeta();
         var7.setDisplayName(this.color(var4));
         if (var5 != null && !var5.isBlank()) {
            var7.setLore(SuiteText.formatLore(List.of(var5), this::color));
         }

         var6.setItemMeta(var7);
         var1.setItem(var2, var6);
      }
   }

   private Material guiMaterial(String var1, String var2) {
      Material var3 = Material.matchMaterial(this.getConfig().getString(var1, var2));
      if (var3 == null) {
         throw new IllegalArgumentException("Invalid SakuraZSpawner GUI material at " + var1);
      } else {
         return var3;
      }
   }

   private List<Entry<Material, Long>> storageEntries(SakuraZSpawner.SpawnerData var1) {
      String var2 = this.activeFilter(var1);
      return var1.drops
         .entrySet()
         .stream()
         .filter(var0 -> var0.getValue() > 1L)
         .filter(var1x -> var2 == null || var1x.getKey().name().equalsIgnoreCase(var2))
         .sorted(Entry.comparingByKey())
         .toList();
   }

   private long totalStorageStacks(SakuraZSpawner.SpawnerData var1) {
      long var2 = 0L;

      for (Entry var5 : this.storageEntries(var1)) {
         long var6 = ((Material)var5.getKey()).getMaxStackSize();
         long var8 = 1L + ((Long)var5.getValue() - 1L) / var6;
         var2 = var2 > Long.MAX_VALUE - var8 ? Long.MAX_VALUE : var2 + var8;
      }

      return var2;
   }

   private List<SakuraZSpawner.StoredStack> visibleStorageStacks(SakuraZSpawner.SpawnerData var1, long var2, int var4) {
      ArrayList var5 = new ArrayList(var4);
      long var6 = var2 * var4;

      for (Entry var9 : this.storageEntries(var1)) {
         Material var10 = (Material)var9.getKey();
         long var11 = var10.getMaxStackSize();
         long var13 = 1L + ((Long)var9.getValue() - 1L) / var11;
         if (var6 >= var13) {
            var6 -= var13;
         } else {
            long var15 = (Long)var9.getValue() - var6 * var11;
            var6 = 0L;

            while (var15 > 0L && var5.size() < var4) {
               int var17 = (int)Math.min(var15, var11);
               var5.add(new SakuraZSpawner.StoredStack(var10, var17));
               var15 -= var17;
            }

            if (var5.size() >= var4) {
               break;
            }
         }
      }

      return var5;
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void clickMenu(InventoryClickEvent var1) {
      if (var1.getWhoClicked() instanceof Player var2 && var1.getInventory().getHolder() instanceof SakuraZSpawner.SpawnerMenu var9) {
         var1.setCancelled(true);
         if (var1.getRawSlot() < 0 || var1.getRawSlot() >= var1.getView().getTopInventory().getSize()) {
            return;
         }

         SakuraZSpawner.SpawnerData var10 = this.spawners.get(var9.key);
         if (var10 == null) {
            var2.closeInventory();
            return;
         }

         if (var1.getClick() != ClickType.LEFT
            && var1.getClick() != ClickType.RIGHT
            && var1.getClick() != ClickType.SHIFT_LEFT
            && var1.getClick() != ClickType.SHIFT_RIGHT) {
            return;
         }

         int var5 = var1.getRawSlot();
         int var6 = var1.getView().getTopInventory().getSize() - 9;
         if (var5 < var6) {
            List var7 = this.visibleStorageStacks(var10, var9.page, var6);
            if (var5 < var7.size() && var1.getClick() == ClickType.LEFT) {
               SakuraZSpawner.StoredStack var8 = (SakuraZSpawner.StoredStack)var7.get(var5);
               this.withdraw(var2, var10, var8.material(), var8.amount());
            }

            this.openStorage(var2, var10, var9.page);
         } else if (var5 == this.getConfig().getInt("gui.storage.previous_slot", 45) && var9.page > 0L) {
            IceMenuSounds.page(var2);
            this.openStorage(var2, var10, var9.page - 1L);
         } else if (var5 == this.getConfig().getInt("gui.storage.booster_slot", 49)) {
            ItemStack booster = var1.getCursor();
            if (ShardItems.kind(booster) != ShardItems.Kind.BOOSTER_SPAWNER) {
               booster = var1.getCurrentItem();
            }
            if (ShardItems.kind(booster) != ShardItems.Kind.BOOSTER_SPAWNER && var1.getHotbarButton() >= 0) {
               booster = var2.getInventory().getItem(var1.getHotbarButton());
            }
            if (ShardItems.kind(booster) == ShardItems.Kind.BOOSTER_SPAWNER) {
               long now = System.currentTimeMillis();
               long deadline = ShardItems.deadline(booster, now);
               if (deadline <= now) {
                  deadline = now + ShardItems.LIFETIME;
               }
               var10.boosterUntil = Math.max(var10.boosterUntil, deadline);
               if (ShardItems.kind(var1.getCursor()) == ShardItems.Kind.BOOSTER_SPAWNER) {
                  ItemStack cursor = var1.getCursor();
                  cursor.setAmount(cursor.getAmount() - 1);
                  var1.setCursor(cursor.getAmount() <= 0 ? null : cursor);
               } else if (var1.getHotbarButton() >= 0) {
                  booster.setAmount(booster.getAmount() - 1);
                  var2.getInventory().setItem(var1.getHotbarButton(), booster.getAmount() <= 0 ? null : booster);
               }
               this.saveSafely();
               this.openStorage(var2, var10, var9.page);
            }
         } else if (var5 == this.getConfig().getInt("gui.storage.filter_slot", 50)) {
            this.cycleFilter(var2, var10, var1.getClick(), var9.page);
         } else if (var5 == this.getConfig().getInt("gui.storage.drop_all_slot", 51)) {
            this.dropAll(var2, var10, var9.page, var6);
            this.refreshStorage(var2);
         } else if (var5 == this.getConfig().getInt("gui.storage.sell_slot", 50)) {
            this.sellItems(var2, var10);
            this.refreshStorage(var2);
         } else if (var5 == this.getConfig().getInt("gui.storage.next_slot", 53)) {
            long var11 = Math.max(1L, 1L + (this.totalStorageStacks(var10) - 1L) / var6);
            if (var9.page + 1L < var11) {
               IceMenuSounds.page(var2);
               this.openStorage(var2, var10, var9.page + 1L);
            }
         }
      }
   }

   private void refreshStorage(Player var1) {
      this.getServer().getScheduler().runTask(this.suite, () -> {
         if (var1.isOnline() && var1.getOpenInventory().getTopInventory().getHolder() instanceof SakuraZSpawner.SpawnerMenu var2) {
            SakuraZSpawner.SpawnerData var4 = this.spawners.get(var2.key);
            if (var4 != null) {
               this.openStorage(var1, var4, var2.page);
            }
         }
      });
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void dragMenu(InventoryDragEvent var1) {
      if (var1.getInventory().getHolder() instanceof SakuraZSpawner.SpawnerMenu var2
         && var1.getWhoClicked() instanceof Player var3) {
         var1.setCancelled(true);
         int boosterSlot = this.getConfig().getInt("gui.storage.booster_slot", 49);
         if (!var1.getNewItems().keySet().contains(boosterSlot)) {
            return;
         }

         ItemStack booster = var1.getOldCursor();
         if (ShardItems.kind(booster) == ShardItems.Kind.BOOSTER_SPAWNER) {
            SakuraZSpawner.SpawnerData data = this.spawners.get(var2.key);
            if (data == null) {
               return;
            }
            long now = System.currentTimeMillis();
            long deadline = ShardItems.deadline(booster, now);
            if (deadline <= now) {
               deadline = now + ShardItems.LIFETIME;
            }
            data.boosterUntil = Math.max(data.boosterUntil, deadline);
            var1.setCursor(new ItemStack(Material.AIR));
            this.saveSafely();
            this.openStorage(var3, data, var2.page);
         }
      }
   }

   private void withdraw(Player var1, SakuraZSpawner.SpawnerData var2, Material var3, int var4) {
      long var5 = var2.drops.getOrDefault(var3, 0L);
      if (var5 > 0L) {
         int var7 = (int)Math.min(var5, var4);
         ItemStack var8 = new ItemStack(var3, var7);
         HashMap var9 = var1.getInventory().addItem(new ItemStack[]{var8});
         int var10 = var7;

         for (ItemStack var12 : var9.values()) {
            var10 -= var12.getAmount();
         }

         if (var10 <= 0) {
            var1.sendMessage(this.message("inventory_full"));
         } else {
            this.setStored(var2, var3, var5 - var10);

            try {
               this.saveData();
            } catch (IOException var13) {
               this.setStored(var2, var3, var5);
               var1.getInventory().removeItem(new ItemStack[]{new ItemStack(var3, var10)});
               var1.sendMessage(this.message("save_failed"));
               this.getLogger().warning("Could not save SakuraZSpawner withdrawal: " + var13.getMessage());
            }
         }
      }
   }

   private void setStored(SakuraZSpawner.SpawnerData var1, Material var2, long var3) {
      if (var3 <= 0L) {
         var1.drops.remove(var2);
      } else {
         var1.drops.put(var2, var3);
      }
   }

   private void sellItems(Player var1, SakuraZSpawner.SpawnerData var2) {
      EnumMap var3 = new EnumMap(Material.class);
      BigDecimal var4 = BigDecimal.ZERO;

      for (Entry var6 : var2.drops.entrySet()) {
         BigDecimal var7 = this.suite.currencies().spawnerSalePrice(((Material)var6.getKey()).name());
         if (var7 != null && var7.signum() > 0) {
            var3.put((Material)var6.getKey(), (Long)var6.getValue());
            var4 = var4.add(var7.multiply(BigDecimal.valueOf((Long)var6.getValue())));
         }
      }

      if (var4.signum() <= 0) {
         var1.sendMessage(this.message("nothing_to_sell"));
      } else {
         EnumMap var9 = new EnumMap<>(var2.drops);

         try {
            this.suite.currencies().creditSale(var1.getUniqueId(), var4, () -> {
               var3.keySet().forEach(var1xx -> var2.drops.remove(var1xx));

               try {
                  this.saveData();
               } catch (IOException var4x) {
                  throw new IllegalStateException(var4x);
               }
            }, () -> {
               var2.drops.clear();
               var2.drops.putAll(var9);
               this.saveSafely();
            });
            var1.sendMessage(this.message("sold", "money", var4.stripTrailingZeros().toPlainString()));
         } catch (IOException | RuntimeException var8) {
            var2.drops.clear();
            var2.drops.putAll(var9);
            var1.sendMessage(this.message("save_failed"));
            this.getLogger().warning("Could not sell SakuraZSpawner storage: " + var8.getMessage());
         }
      }
   }

   private void cycleFilter(Player var1, SakuraZSpawner.SpawnerData var2, ClickType var3, long var4) {
      String var6 = var2.filter;
      if (var3.isRightClick()) {
         var2.filter = null;
      } else {
         List var7 = this.filterOptions(var2);
         String var8 = this.activeFilter(var2);
         int var9 = -1;
         if (var8 != null) {
            for (int var10 = 0; var10 < var7.size(); var10++) {
               if (((SakuraZSpawner.FilterOption)var7.get(var10)).material().name().equalsIgnoreCase(var8)) {
                  var9 = var10;
                  break;
               }
            }
         }

         var2.filter = var9 + 1 >= var7.size() ? null : ((SakuraZSpawner.FilterOption)var7.get(var9 + 1)).material().name();
      }

      try {
         this.saveData();
      } catch (IOException var11) {
         var2.filter = var6;
         var1.sendMessage(this.message("save_failed"));
         this.getLogger().warning("Could not save SakuraZSpawner filter: " + var11.getMessage());
      }

      Player var12 = var1;
      this.getServer().getScheduler().runTask(this.suite, () -> {
         if (var12.isOnline() && var12.getOpenInventory().getTopInventory().getHolder() instanceof SakuraZSpawner.SpawnerMenu) {
            this.openStorage(var12, var2, var4);
         }
      });
   }

   private void dropAll(Player var1, SakuraZSpawner.SpawnerData var2, long var3, int var5) {
      List var6 = this.visibleStorageStacks(var2, var3, var5);
      if (var6.isEmpty()) {
         var1.sendMessage(this.message("nothing_to_drop"));
      } else {
         EnumMap var7 = new EnumMap(Material.class);

         for (SakuraZSpawner.StoredStack var9 : var6) {
            var7.merge(var9.material(), (long)var9.amount(), Long::sum);
         }

         EnumMap var17 = new EnumMap<>(var2.drops);

         for (Entry var10 : var7.entrySet()) {
            this.setStored(var2, (Material)var10.getKey(), var2.drops.getOrDefault(var10.getKey(), 0L) - (Long)var10.getValue());
         }

         try {
            this.saveData();
         } catch (IOException var16) {
            var2.drops.clear();
            var2.drops.putAll(var17);
            var1.sendMessage(this.message("save_failed"));
            this.getLogger().warning("Could not save SakuraZSpawner Drop All: " + var16.getMessage());
            return;
         }

         Location var19 = var1.getEyeLocation();
         Vector var20 = var19.getDirection().multiply(0.3);
         var20.setY(var20.getY() + 0.1);

         for (Entry var12 : var7.entrySet()) {
            long var13 = (Long)var12.getValue();

            while (var13 > 0L) {
               int var15 = (int)Math.min(var13, ((Material)var12.getKey()).getMaxStackSize());
               var19.getWorld().dropItem(var19, new ItemStack((Material)var12.getKey(), var15)).setVelocity(var20);
               var13 -= var15;
            }
         }
      }
   }

   private void produce() {
      if (!this.spawners.isEmpty()) {
         label112:
         for (SakuraZSpawner.SpawnerData var2 : this.spawners.values()) {
            if (var2.boosterUntil > System.currentTimeMillis()) {
               continue;
            }
            World var3 = this.getServer().getWorld(var2.world);
            if (var3 != null && var3.isChunkLoaded(var2.x >> 4, var2.z >> 4)) {
               Block var4 = var2.block(var3);
               if (var4.getState() instanceof CreatureSpawner var5 && var5.getSpawnedType() == var2.type) {
                  double var27 = this.getConfig().getDouble("multipliers." + var2.type.name(), 1.0);
                  if (Double.isFinite(var27) && !(var27 <= 0.0)) {
                     double var8 = this.isIsolated(var2) ? 1.0 + this.getConfig().getDouble("isolated_bonus", 0.5) : 1.0;
                     double var10 = var2.stack * var27 * var8;
                     if (Double.isFinite(var10) && !(var10 <= 0.0)) {
                        ConfigurationSection var12 = this.getConfig().getConfigurationSection("drop-yields." + var2.type.name());
                        if (var12 != null) {
                           Iterator var13 = var12.getKeys(false).iterator();

                           while (true) {
                              String var14;
                              Material var15;
                              while (true) {
                                 if (!var13.hasNext()) {
                                    continue label112;
                                 }

                                 var14 = (String)var13.next();

                                 try {
                                    var15 = Material.valueOf(var14.toUpperCase(Locale.ROOT));
                                    break;
                                 } catch (IllegalArgumentException var26) {
                                 }
                              }

                              double var16 = var12.getDouble(var14);
                              if (var15.isItem() && Double.isFinite(var16) && !(var16 <= 0.0)) {
                                 double var18 = var10 * var16 + var2.fractions.getOrDefault(var15, 0.0);
                                 long var20 = Double.isFinite(var18) && !(var18 >= 9.223372E18F) ? (long)Math.floor(var18) : Long.MAX_VALUE;
                                 var2.fractions.put(var15, Double.isFinite(var18) ? var18 - var20 : 0.0);
                                 long var22 = this.getConfig().getLong("settings.max_storage_per_item", 1000000000000L);
                                 long var24 = var2.drops.getOrDefault(var15, 0L);
                                 if (var20 > 0L) {
                                    var2.drops.put(var15, this.cappedAdd(var24, var20, var22));
                                 }
                              }
                           }

                           private void produceBoosted() {
                              long now = System.currentTimeMillis();
                              for (SakuraZSpawner.SpawnerData spawner : this.spawners.values()) {
                                 if (spawner.boosterUntil <= now) {
                                    continue;
                                 }
                                 this.produceSpawner(spawner, 20.0);
                              }
                           }

                           private void produceSpawner(SakuraZSpawner.SpawnerData spawner, double boosterMultiplier) {
                              World world = this.getServer().getWorld(spawner.world);
                              if (world == null || !world.isChunkLoaded(spawner.x >> 4, spawner.z >> 4)) {
                                 return;
                              }

                              Block block = spawner.block(world);
                              if (!(block.getState() instanceof CreatureSpawner creatureSpawner) || creatureSpawner.getSpawnedType() != spawner.type) {
                                 return;
                              }

                              double typeMultiplier = this.getConfig().getDouble("multipliers." + spawner.type.name(), 1.0);
                              if (!Double.isFinite(typeMultiplier) || typeMultiplier <= 0.0) {
                                 return;
                              }
                              double isolationMultiplier = this.isIsolated(spawner)
                                 ? 1.0 + this.getConfig().getDouble("isolated_bonus", 0.5)
                                 : 1.0;
                              double baseAmount = spawner.stack * typeMultiplier * isolationMultiplier * boosterMultiplier;
                              if (!Double.isFinite(baseAmount) || baseAmount <= 0.0) {
                                 return;
                              }

                              ConfigurationSection yields = this.getConfig().getConfigurationSection("drop-yields." + spawner.type.name());
                              if (yields == null) {
                                 return;
                              }
                              long maxStorage = this.getConfig().getLong("settings.max_storage_per_item", 1000000000000L);
                              for (String yieldName : yields.getKeys(false)) {
                                 Material material;
                                 try {
                                    material = Material.valueOf(yieldName.toUpperCase(Locale.ROOT));
                                 } catch (IllegalArgumentException exception) {
                                    continue;
                                 }
                                 double yield = yields.getDouble(yieldName);
                                 if (!material.isItem() || !Double.isFinite(yield) || yield <= 0.0) {
                                    continue;
                                 }

                                 double amount = baseAmount * yield + spawner.fractions.getOrDefault(material, 0.0);
                                 long whole = Double.isFinite(amount) && amount < 9.223372036854776E18
                                    ? (long)Math.floor(amount)
                                    : Long.MAX_VALUE;
                                 spawner.fractions.put(material, Double.isFinite(amount) ? amount - whole : 0.0);
                                 if (whole > 0L) {
                                    long stored = spawner.drops.getOrDefault(material, 0L);
                                    spawner.drops.put(material, this.cappedAdd(stored, whole, maxStorage));
                                 }
                              }
                           }
                        }
                     }
                  }
               }
            }
         }
      }
   }

   private boolean isIsolated(SakuraZSpawner.SpawnerData var1) {
      int var2 = this.getConfig().getInt("settings.isolation_radius", 5);

      for (SakuraZSpawner.SpawnerData var4 : this.spawners.values()) {
         if (var4 != var1
            && var4.world.equals(var1.world)
            && Math.abs((long)var1.x - var4.x) <= var2
            && Math.abs((long)var1.y - var4.y) <= var2
            && Math.abs((long)var1.z - var4.z) <= var2) {
            return false;
         }
      }

      return true;
   }

   private long cappedAdd(long var1, long var3, long var5) {
      if (var1 >= var5) {
         return var5;
      } else if (var3 <= 0L) {
         return var1;
      } else {
         return var3 >= var5 - var1 ? var5 : var1 + var3;
      }
   }

   private void giveSpawner(Player var1, EntityType var2, int var3) {
      ItemStack var4 = this.createSpawnerItem(var2, var3);
      HashMap var5 = var1.getInventory().addItem(new ItemStack[]{var4});
      var5.values().forEach(var1x -> var1.getWorld().dropItemNaturally(var1.getLocation(), var1x));
   }

   @Override
   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (!var2.getName().equalsIgnoreCase("givespawner")) {
         return false;
      }

      if (!var1.hasPermission("sakurazspawner.admin")) {
         var1.sendMessage(this.message("no_permission"));
         return true;
      }

      if (var4.length >= 2 && var4.length <= 3) {
         Player var5 = this.getServer().getPlayerExact(var4[0]);
         if (var5 == null) {
            var1.sendMessage(this.message("player_not_found"));
            return true;
         }

         EntityType var6;
         try {
            var6 = EntityType.valueOf(var4[1].toUpperCase(Locale.ROOT));
         } catch (IllegalArgumentException var10) {
            var1.sendMessage(this.message("invalid_type"));
            return true;
         }

         if (!this.configuredType(var6)) {
            var1.sendMessage(this.message("invalid_type"));
            return true;
         }

         int var7 = 1;
         if (var4.length == 3) {
            try {
               var7 = Integer.parseInt(var4[2]);
            } catch (NumberFormatException var9) {
               var1.sendMessage(this.message("invalid_stack"));
               return true;
            }
         }

         if (var7 >= 1 && var7 <= this.getConfig().getLong("settings.max_stack", 1000000000L)) {
            this.giveSpawner(var5, var6, var7);
            var1.sendMessage(this.message("spawner_given", "player", var5.getName()));
            return true;
         } else {
            var1.sendMessage(this.message("invalid_stack"));
            return true;
         }
      } else {
         var1.sendMessage(this.color(this.getConfig().getString("messages.give_usage", "&c/givespawner <player> <type> [stack]")));
         return true;
      }
   }

   @Override
   public List<String> onTabComplete(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var4.length == 1) {
         return this.getServer()
            .getOnlinePlayers()
            .stream()
            .<String>map(Player::getName)
            .filter(var1x -> var1x.toLowerCase(Locale.ROOT).startsWith(var4[0].toLowerCase(Locale.ROOT)))
            .toList();
      } else {
         return var4.length == 2
            ? Arrays.stream(EntityType.values())
               .filter(this::configuredType)
               .map(Enum::name)
               .filter(var1x -> var1x.toLowerCase(Locale.ROOT).startsWith(var4[1].toLowerCase(Locale.ROOT)))
               .toList()
            : List.of();
      }
   }

   private boolean configuredType(EntityType var1) {
      return this.getConfig().getConfigurationSection("multipliers") != null && this.getConfig().getConfigurationSection("multipliers").contains(var1.name());
   }

   private String friendly(EntityType var1) {
      return this.friendly(var1.name());
   }

   private String friendly(Material var1) {
      return this.friendly(var1.name());
   }

   private String friendly(String var1) {
      String var2 = var1.toLowerCase(Locale.ROOT).replace('_', ' ');
      StringBuilder var3 = new StringBuilder();

      for (String var7 : var2.split(" ")) {
         if (!var3.isEmpty()) {
            var3.append(' ');
         }

         var3.append(Character.toUpperCase(var7.charAt(0))).append(var7.substring(1));
      }

      return var3.toString();
   }

   private String key(Block var1) {
      return var1.getWorld().getName() + "," + var1.getX() + "," + var1.getY() + "," + var1.getZ();
   }

   private record FilterOption(Material material, String label) {
   }

   private static final class SpawnerData {
      final String world;
      final int x;
      final int y;
      final int z;
      UUID owner;
      EntityType type;
      long stack;
      String filter;
      long boosterUntil;
      final EnumMap<Material, Long> drops = new EnumMap<>(Material.class);
      final EnumMap<Material, Double> fractions = new EnumMap<>(Material.class);

      SpawnerData(String var1, int var2, int var3, int var4, UUID var5, EntityType var6, long var7) {
         this.world = var1;
         this.x = var2;
         this.y = var3;
         this.z = var4;
         this.owner = var5;
         this.type = var6;
         this.stack = var7;
      }

      String key() {
         return this.world + "," + this.x + "," + this.y + "," + this.z;
      }

      Block block(World var1) {
         return var1.getBlockAt(this.x, this.y, this.z);
      }

      SakuraZSpawner.SpawnerData copy() {
         SakuraZSpawner.SpawnerData var1 = new SakuraZSpawner.SpawnerData(this.world, this.x, this.y, this.z, this.owner, this.type, this.stack);
         var1.filter = this.filter;
         var1.boosterUntil = this.boosterUntil;
         var1.drops.putAll(this.drops);
         var1.fractions.putAll(this.fractions);
         return var1;
      }
   }

   private static final class SpawnerMenu implements InventoryHolder {
      final String key;
      final long page;
      private Inventory inventory;

      SpawnerMenu(String var1, long var2) {
         this.key = var1;
         this.page = var2;
      }

      void inventory(Inventory var1) {
         this.inventory = var1;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private record StoredStack(Material material, int amount) {
   }
}
