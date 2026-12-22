import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

final class ShardMine implements Listener, CommandExecutor {
   private static final int AMETHYST_BLOCK_CHANCE_PERCENT = 70;
   private final IceCurrencies plugin;
   private List<ShardMine.Zone> zones = List.of();
   private boolean enabled;
   private int resetIntervalSeconds;
   private long nextResetAtNanos;
   private int blocksPerTick;
   private BigDecimal moneyAmount;
   private double moneyChance;
   private int shardMin;
   private int shardMax;
   private double shardChance;
   private BukkitTask resetTimer;
   private BukkitTask resetBatchTask;
   private List<ShardMine.Zone> resettingZones = List.of();
   private int resetZoneIndex;
   private long resetBlockIndex;
   private BukkitTask preparationTask;
   private ShardMine.Zone pendingZone;
   private long initialFillIndex;
   private Player preparingPlayer;

   ShardMine(IceCurrencies var1) {
      this.plugin = var1;
   }

   void start() {
      this.plugin.getServer().getPluginManager().registerEvents(this, this.plugin.suite());
      this.plugin.getCommand("setshardmine").setExecutor(this);
      this.plugin.getCommand("removeshardmine").setExecutor(this);
      this.reload();
   }

   void reload() {
      this.cancelPreparation();
      ShardMine.Settings var1 = this.readSettings();
      this.cancelTasks();
      this.enabled = var1.enabled();
      this.resetIntervalSeconds = var1.resetIntervalSeconds();
      this.blocksPerTick = var1.blocksPerTick();
      this.moneyAmount = var1.moneyAmount();
      this.moneyChance = var1.moneyChance();
      this.shardMin = var1.shardMin();
      this.shardMax = var1.shardMax();
      this.shardChance = var1.shardChance();
      this.zones = var1.zones();
      if (this.enabled) {
         long var2 = this.resetIntervalSeconds * 20L;
         this.nextResetAtNanos = System.nanoTime() + this.resetIntervalSeconds * 1_000_000_000L;
         this.resetTimer = this.plugin.getServer().getScheduler().runTaskTimer(this.plugin.suite(), this::runScheduledReset, var2, var2);
         this.resetAll();
      }
   }

   long secondsUntilNextReset() {
      if (!this.enabled) {
         return -1L;
      }

      long remainingNanos = this.nextResetAtNanos - System.nanoTime();
      return Math.max(0L, (remainingNanos + 999_999_999L) / 1_000_000_000L);
   }

   private void runScheduledReset() {
      this.nextResetAtNanos = System.nanoTime() + this.resetIntervalSeconds * 1_000_000_000L;
      this.resetAll();
   }

   void shutdown() {
      this.cancelPreparation();
      this.cancelTasks();
   }

   private ShardMine.Settings readSettings() {
      ConfigurationSection var1 = this.plugin.getConfig().getConfigurationSection("shardmine");
      boolean var2 = var1 == null || var1.getBoolean("enabled", true);
      int var3 = this.plugin.getConfig().getInt("shardmine.reset-interval-seconds", 120);
      int var4 = this.plugin.getConfig().getInt("shardmine.reset-blocks-per-tick", 2000);
      if (var3 < 1 || var3 > 86400) {
         throw new IllegalArgumentException("shardmine.reset-interval-seconds must be between 1 and 86400.");
      }

      if (var4 >= 1 && var4 <= 100000) {
         BigDecimal var5 = this.readMoneyAmount();
         double var6 = this.readChance("shardmine.rewards.money.chance-percent");
         double var8 = this.readChance("shardmine.rewards.shard.chance-percent");
         if (var6 + var8 > 100.0) {
            throw new IllegalArgumentException("Shard Mine money and shard chance-percent values must total no more than 100.");
         }

         int var10 = this.plugin.getConfig().getInt("shardmine.rewards.shard.min", 1);
         int var11 = this.plugin.getConfig().getInt("shardmine.rewards.shard.max", 5);
         if (var10 >= 1 && var11 >= var10 && var11 <= 1000000) {
            ArrayList var12 = new ArrayList();
            YamlConfiguration var13 = this.plugin.loadModuleConfiguration("Zones");
            ConfigurationSection var14 = var13.getConfigurationSection("shardmine.zones");
            if (var14 != null) {
               for (String var16 : var14.getKeys(false)) {
                  String var17 = "shardmine.zones." + var16 + ".";
                  boolean var18 = true;

                  for (String var20 : List.of("min-x", "min-y", "min-z", "max-x", "max-y", "max-z")) {
                     if (!var13.isInt(var17 + var20)) {
                        this.plugin.getLogger().warning("Skipping invalid Shard Mine zone " + var16 + ": missing or invalid " + var20 + ".");
                        var18 = false;
                        break;
                     }
                  }

                  if (var18) {
                     String var24 = var13.getString(var17 + "world");
                     World var25 = var24 == null ? null : this.plugin.getServer().getWorld(var24);
                     if (var25 == null) {
                        this.plugin.getLogger().warning("Skipping Shard Mine zone " + var16 + ": world " + var24 + " is not loaded.");
                     } else {
                        ShardMine.Zone var21 = new ShardMine.Zone(
                           var25.getName(),
                           var13.getInt(var17 + "min-x"),
                           var13.getInt(var17 + "min-y"),
                           var13.getInt(var17 + "min-z"),
                           var13.getInt(var17 + "max-x"),
                           var13.getInt(var17 + "max-y"),
                           var13.getInt(var17 + "max-z")
                        );

                        try {
                           this.validateZone(var21, var25);
                        } catch (IllegalArgumentException var23) {
                           this.plugin.getLogger().warning("Skipping invalid Shard Mine zone " + var16 + ": " + var23.getMessage());
                           continue;
                        }

                        var12.add(var21);
                     }
                  }
               }
            }

            return new ShardMine.Settings(var2, var3, var4, var5, var6, var10, var11, var8, List.copyOf(var12));
         } else {
            throw new IllegalArgumentException("Invalid shardmine.rewards.shard min/max; use 1 to 1000000.");
         }
      } else {
         throw new IllegalArgumentException("shardmine.reset-blocks-per-tick must be between 1 and 100000.");
      }
   }

   private BigDecimal readMoneyAmount() {
      String var1 = this.plugin.getConfig().getString("shardmine.rewards.money.amount", "500");

      try {
         BigDecimal var2 = new BigDecimal(var1);
         if (var2.signum() >= 0 && var2.scale() <= 2) {
            return var2;
         } else {
            throw new IllegalArgumentException();
         }
      } catch (NumberFormatException | NullPointerException var3) {
         throw new IllegalArgumentException("shardmine.rewards.money.amount must be a non-negative amount with at most 2 decimals.", var3);
      } catch (IllegalArgumentException var4) {
         throw new IllegalArgumentException("shardmine.rewards.money.amount must be a non-negative amount with at most 2 decimals.", var4);
      }
   }

   private double readChance(String var1) {
      double var2 = this.plugin.getConfig().getDouble(var1, -1.0);
      if (Double.isFinite(var2) && !(var2 < 0.0) && !(var2 > 100.0)) {
         return var2;
      } else {
         throw new IllegalArgumentException(var1 + " must be between 0 and 100.");
      }
   }

   private void validateZone(ShardMine.Zone var1, World var2) {
      if (var1.minX() <= var1.maxX()
         && var1.minY() <= var1.maxY()
         && var1.minZ() <= var1.maxZ()
         && var1.minY() >= var2.getMinHeight()
         && var1.maxY() < var2.getMaxHeight()) {
         try {
            if (var1.blockCount() < 1L) {
               throw new IllegalArgumentException("Shard mine zone must contain at least one block.");
            }
         } catch (ArithmeticException var4) {
            throw new IllegalArgumentException("Shard mine zone is too large.", var4);
         }
      } else {
         throw new IllegalArgumentException("Shard mine zone has invalid coordinates in world " + var2.getName() + ".");
      }
   }

   private void cancelTasks() {
      if (this.resetTimer != null) {
         this.resetTimer.cancel();
         this.resetTimer = null;
      }

      this.cancelResetBatch();
   }

   private void cancelResetBatch() {
      if (this.resetBatchTask != null) {
         this.resetBatchTask.cancel();
         this.resetBatchTask = null;
      }
   }

   private void cancelPreparation() {
      if (this.preparationTask != null) {
         this.preparationTask.cancel();
         this.preparationTask = null;
      }

      this.pendingZone = null;
      this.initialFillIndex = 0L;
      this.preparingPlayer = null;
   }

   private void resetAll() {
      if (this.enabled && !this.zones.isEmpty() && this.pendingZone == null) {
         this.cancelResetBatch();
         this.resettingZones = this.zones;
         this.resetZoneIndex = 0;
         this.resetBlockIndex = 0L;
         this.resetBatchTask = this.plugin.getServer().getScheduler().runTask(this.plugin.suite(), this::resetBatch);
      }
   }

   private void resetBatch() {
      int blocksRemaining = this.blocksPerTick;
      while (blocksRemaining > 0 && this.resetZoneIndex < this.resettingZones.size()) {
         ShardMine.Zone zone = this.resettingZones.get(this.resetZoneIndex);
         World world = this.plugin.getServer().getWorld(zone.world());
         if (world == null) {
            this.plugin.getLogger().warning("Skipping shard mine reset; world is unavailable: " + zone.world());
            this.resetZoneIndex++;
            this.resetBlockIndex = 0L;
            continue;
         }

         long blockCount = zone.blockCount();
         try {
            while (blocksRemaining > 0 && this.resetBlockIndex < blockCount) {
               this.blockAt(world, zone, this.resetBlockIndex++)
                  .setType(randomMineBlock(), false);
               blocksRemaining--;
            }
         } catch (RuntimeException exception) {
            this.plugin.getLogger().log(Level.SEVERE, "Could not reset Shard Mine region " + zone.world() + ".", exception);
            this.resetZoneIndex++;
            this.resetBlockIndex = 0L;
            continue;
         }

         if (this.resetBlockIndex >= blockCount) {
            this.resetZoneIndex++;
            this.resetBlockIndex = 0L;
         }
      }

      if (this.resetZoneIndex >= this.resettingZones.size()) {
         this.resetBatchTask = null;
      } else {
         this.resetBatchTask = this.plugin.getServer().getScheduler().runTaskLater(this.plugin.suite(), this::resetBatch, 1L);
      }
   }

   private void beginZoneFill(Player player, ShardMine.Zone zone, List<ShardMine.Zone> updatedZones) {
      this.saveZones(updatedZones);
      this.zones = List.copyOf(updatedZones);
      this.cancelResetBatch();
      this.pendingZone = zone;
      this.preparingPlayer = player;
      this.initialFillIndex = 0L;
      this.preparationTask = this.plugin.getServer().getScheduler().runTaskTimer(
         this.plugin.suite(),
         this::fillNewZoneBatch,
         1L,
         1L
      );
      this.message(player, "set-started");
   }

   private void fillNewZoneBatch() {
      ShardMine.Zone zone = this.pendingZone;
      if (zone == null) {
         this.cancelPreparation();
         return;
      }

      World world = this.plugin.getServer().getWorld(zone.world());
      if (world == null) {
         this.plugin.getLogger().severe("Could not initialize Shard Mine; world is unavailable: " + zone.world());
         this.failPreparation();
         return;
      }

      try {
         long blockCount = zone.blockCount();
         long nextIndex = this.initialFillIndex;
         for (int blocksRemaining = this.blocksPerTick; blocksRemaining > 0 && nextIndex < blockCount; blocksRemaining--) {
            this.blockAt(world, zone, nextIndex++).setType(randomMineBlock(), false);
         }

         this.initialFillIndex = nextIndex;
         if (nextIndex >= blockCount) {
            this.finishPreparation();
         }
      } catch (RuntimeException exception) {
         this.plugin.getLogger().log(Level.SEVERE, "Could not initialize Shard Mine region " + zone.world() + ".", exception);
         this.failPreparation();
      }
   }

   private Block blockAt(World var1, ShardMine.Zone var2, long var3) {
      long var5 = (long)var2.maxX() - var2.minX() + 1L;
      long var7 = (long)var2.maxZ() - var2.minZ() + 1L;
      long var9 = var5 * var7;
      int var11 = (int)(var2.minX() + var3 % var5);
      int var12 = (int)(var2.minZ() + var3 / var5 % var7);
      int var13 = (int)(var2.minY() + var3 / var9);
      return var1.getBlockAt(var11, var13, var12);
   }

   private static Material randomMineBlock() {
      return ThreadLocalRandom.current().nextInt(100) < AMETHYST_BLOCK_CHANCE_PERCENT
         ? Material.AMETHYST_BLOCK
         : Material.AMETHYST_CLUSTER;
   }

   private static boolean isMineableBlock(Material material) {
      return material == Material.AMETHYST_BLOCK || material == Material.AMETHYST_CLUSTER;
   }

   private void finishPreparation() {
      if (this.preparationTask != null) {
         this.preparationTask.cancel();
         this.preparationTask = null;
      }

      this.pendingZone = null;
      this.initialFillIndex = 0L;
      if (this.preparingPlayer != null && this.preparingPlayer.isOnline()) {
         this.message(this.preparingPlayer, "set");
      }

      this.preparingPlayer = null;
   }

   private void failPreparation() {
      Player var1 = this.preparingPlayer;
      this.cancelPreparation();
      if (var1 != null && var1.isOnline()) {
         this.message(var1, "fill-failed");
      }

      this.preparingPlayer = null;
   }

   private ShardMine.Zone zoneAt(Block var1) {
      if (!this.enabled) {
         return null;
      }

      for (ShardMine.Zone var3 : this.zones) {
         if (var3.contains(var1)) {
            return var3;
         }
      }

      return null;
   }

   boolean contains(Block var1) {
      return this.zoneAt(var1) != null;
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void protectBlockBreak(BlockBreakEvent var1) {
      if (this.pendingZone != null && this.pendingZone.contains(var1.getBlock())) {
         var1.setCancelled(true);
         this.message(var1.getPlayer(), "set-in-progress");
      } else if (this.zoneAt(var1.getBlock()) != null) {
         if (!isMineableBlock(var1.getBlock().getType())) {
            var1.setCancelled(true);
            this.message(var1.getPlayer(), "only-amethyst");
         } else {
            var1.setDropItems(false);
         }
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void rewardBlockBreak(BlockBreakEvent var1) {
      if (this.zoneAt(var1.getBlock()) != null && isMineableBlock(var1.getBlock().getType())) {
         Player var2 = var1.getPlayer();
         if (var2.getGameMode() != GameMode.CREATIVE && var2.getGameMode() != GameMode.SPECTATOR) {
            double var3 = ThreadLocalRandom.current().nextDouble(100.0);
            BigDecimal var5 = BigDecimal.ZERO;
            int var6 = 0;
            if (var3 < this.moneyChance) {
               var5 = this.moneyAmount;
            } else if (var3 < this.moneyChance + this.shardChance) {
               var6 = ThreadLocalRandom.current().nextInt(this.shardMin, this.shardMax + 1);
            }

            if (var5.signum() != 0 || var6 != 0) {
               try {
                  this.plugin.creditShardMineRewards(var2.getUniqueId(), var5, var6);
               } catch (IOException | RuntimeException var8) {
                  this.plugin.getLogger().log(Level.SEVERE, "Could not save Shard Mine reward for " + var2.getName(), var8);
                  this.message(var2, "reward-save-failed");
                  return;
               }

               ArrayList var7 = new ArrayList();
               if (var5.signum() > 0) {
                  var7.add(this.formattedMessage("money-reward", "amount", CompactAmount.format(var5)));
               }

               if (var6 > 0) {
                  var7.add(this.formattedMessage("shard-reward", "amount", Integer.toString(var6)));
               }

               if (!var7.isEmpty()) {
                  var2.sendActionBar(
                     CurrencyMessages.colors(String.join(this.plugin.getConfig().getString("shardmine.messages.reward-separator", " &8| "), var7))
                  );
               }
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void protectBlockPlace(BlockPlaceEvent var1) {
      if (this.pendingZone != null && this.pendingZone.contains(var1.getBlockPlaced())) {
         var1.setCancelled(true);
         this.message(var1.getPlayer(), "set-in-progress");
      } else {
         if (this.zoneAt(var1.getBlockPlaced()) != null) {
            var1.setCancelled(true);
            this.message(var1.getPlayer(), "no-place");
         }
      }
   }

   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var1 instanceof Player var5) {
         if (!var5.hasPermission("icecurrencies.admin")) {
            this.message(var5, "no-permission");
            return true;
         }

         if (this.pendingZone != null) {
            this.message(var5, "set-in-progress");
            return true;
         }

         if (var4.length == 2 && var4[0].equalsIgnoreCase("pos1") && var4[1].equalsIgnoreCase("pos2")) {
            if (var2.getName().equalsIgnoreCase("setshardmine")) {
               this.setZone(var5);
            } else {
               this.removeZone(var5);
            }

            return true;
         } else {
            this.message(var5, var2.getName().equalsIgnoreCase("setshardmine") ? "set-usage" : "remove-usage");
            return true;
         }
      } else {
         var1.sendMessage(
            CurrencyMessages.colors(
               this.plugin.getConfig().getString("shardmine.messages.player-only", "&cShard Mine selection commands can only be used in game.")
            )
         );
         return true;
      }
   }

   private void setZone(Player var1) {
      try {
         ShardMine.Zone var2 = this.worldEditSelection(var1);
         if (var2 == null) {
            this.message(var1, "selection-missing");
            return;
         }

         World var3 = this.plugin.getServer().getWorld(var2.world());
         this.validateZone(var2, var3);
         if (this.zones.stream().anyMatch(var2x -> this.sameZone(var2x, var2))) {
            this.message(var1, "duplicate");
            return;
         }

         ArrayList var4 = new ArrayList<>(this.zones);
         var4.add(var2);
         this.beginZoneFill(var1, var2, var4);
      } catch (ReflectiveOperationException var5) {
         this.reportSelectionError(var1, var5);
      } catch (IllegalArgumentException var6) {
         this.plugin.getLogger().log(Level.WARNING, "Invalid Shard Mine selection.", var6);
         this.message(var1, "invalid-zone");
      }
   }

   private void removeZone(Player var1) {
      try {
         ShardMine.Zone var2 = this.worldEditSelection(var1);
         if (var2 == null) {
            this.message(var1, "selection-missing");
            return;
         }

         ArrayList<ShardMine.Zone> var3 = new ArrayList<>(this.zones);
         if (!var3.removeIf(var2x -> this.sameZone(var2x, var2))) {
            this.message(var1, "not-found");
            return;
         }

         this.saveZones(var3);
         this.reload();
         this.message(var1, "removed");
      } catch (ReflectiveOperationException var4) {
         this.reportSelectionError(var1, var4);
      }
   }

   private void saveZones(List<ShardMine.Zone> var1) {
      YamlConfiguration var2 = this.plugin.loadModuleConfiguration("Zones");
      var2.set("shardmine.zones", null);

      for (int var3 = 0; var3 < var1.size(); var3++) {
         ShardMine.Zone var4 = (ShardMine.Zone)var1.get(var3);
         String var5 = "shardmine.zones.zone-" + (var3 + 1) + ".";
         var2.set(var5 + "world", var4.world());
         var2.set(var5 + "min-x", var4.minX());
         var2.set(var5 + "min-y", var4.minY());
         var2.set(var5 + "min-z", var4.minZ());
         var2.set(var5 + "max-x", var4.maxX());
         var2.set(var5 + "max-y", var4.maxY());
         var2.set(var5 + "max-z", var4.maxZ());
      }

      this.plugin.saveModuleConfiguration("Zones", var2);
   }

   private boolean sameZone(ShardMine.Zone var1, ShardMine.Zone var2) {
      return var1.world().equalsIgnoreCase(var2.world())
         && var1.minX() == var2.minX()
         && var1.minY() == var2.minY()
         && var1.minZ() == var2.minZ()
         && var1.maxX() == var2.maxX()
         && var1.maxY() == var2.maxY()
         && var1.maxZ() == var2.maxZ();
   }

   private ShardMine.Zone worldEditSelection(Player var1) throws ReflectiveOperationException {
      Plugin var2 = this.plugin.getServer().getPluginManager().getPlugin("WorldEdit");
      if (var2 != null && var2.isEnabled()) {
         ClassLoader var3 = var2.getClass().getClassLoader();
         Class var4 = Class.forName("com.sk89q.worldedit.WorldEdit", true, var3);
         Class var5 = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter", true, var3);
         Object var6 = var4.getMethod("getInstance").invoke(null);
         Object var7 = var4.getMethod("getSessionManager").invoke(var6);
         Object var8 = var5.getMethod("adapt", Player.class).invoke(null, var1);
         Method var9 = Arrays.stream(var7.getClass().getMethods())
            .filter(var1x -> var1x.getName().equals("getIfPresent") && var1x.getParameterCount() == 1 && var1x.getParameterTypes()[0].isInstance(var8))
            .findFirst()
            .orElseThrow(() -> new NoSuchMethodException("WorldEdit SessionManager.getIfPresent"));
         Object var10 = var9.invoke(var7, var8);
         if (var10 == null) {
            return null;
         }

         Object var11 = var5.getMethod("adapt", World.class).invoke(null, var1.getWorld());
         Method var12 = Arrays.stream(var10.getClass().getMethods())
            .filter(var1x -> var1x.getName().equals("getSelection") && var1x.getParameterCount() == 1 && var1x.getParameterTypes()[0].isInstance(var11))
            .findFirst()
            .orElseThrow(() -> new NoSuchMethodException("WorldEdit LocalSession.getSelection"));
         Object var13 = var12.invoke(var10, var11);
         Object var14 = var13.getClass().getMethod("getMinimumPoint").invoke(var13);
         Object var15 = var13.getClass().getMethod("getMaximumPoint").invoke(var13);
         return new ShardMine.Zone(
            var1.getWorld().getName(),
            this.vectorComponent(var14, "x"),
            this.vectorComponent(var14, "y"),
            this.vectorComponent(var14, "z"),
            this.vectorComponent(var15, "x"),
            this.vectorComponent(var15, "y"),
            this.vectorComponent(var15, "z")
         );
      } else {
         throw new ClassNotFoundException("WorldEdit is not loaded.");
      }
   }

   private int vectorComponent(Object var1, String var2) throws ReflectiveOperationException {
      return ((Number)var1.getClass().getMethod(var2).invoke(var1)).intValue();
   }

   private void reportSelectionError(Player var1, ReflectiveOperationException var2) {
      Throwable var3 = var2 instanceof InvocationTargetException var4 && var4.getCause() != null ? var4.getCause() : var2;
      if (var3.getClass().getName().equals("com.sk89q.worldedit.IncompleteRegionException")) {
         this.message(var1, "selection-missing");
      } else {
         this.plugin.getLogger().log(Level.WARNING, "Could not access the WorldEdit selection API.", var3);
         this.message(var1, "selection-error");
      }
   }

   private void message(CommandSender var1, String var2, String... var3) {
      String var4 = this.formattedMessage(var2, var3);
      if (!var4.isBlank()) {
         var1.sendMessage(CurrencyMessages.colors(var4));
      }
   }

   private String formattedMessage(String var1, String... var2) {
      String var3 = switch (var1) {
         case "no-permission" -> "&cYou do not have permission.";
         case "set-usage" -> "&cUsage: /setshardmine pos1 pos2";
         case "remove-usage" -> "&cUsage: /removeshardmine pos1 pos2";
         case "selection-missing" -> "&cSelect a region with WorldEdit first.";
         case "selection-error" -> "&cCould not read the WorldEdit selection.";
         case "invalid-zone" -> "&cInvalid Shard Mine region.";
         case "duplicate" -> "&eThat Shard Mine region is already set.";
         case "set-started" -> "&eFilling Shard Mine with random Amethyst Blocks and Clusters...";
         case "set-in-progress" -> "&eA Shard Mine region is currently being prepared.";
         case "fill-failed" -> "&cCould not fill the Shard Mine region.";
         case "set" -> "&aShard Mine filled: 70% Amethyst Blocks, 30% Amethyst Clusters.";
         case "removed" -> "&aShard Mine region removed.";
         case "not-found" -> "&cNo matching Shard Mine region was found.";
         case "only-amethyst" -> "&cYou can only mine Amethyst Blocks and Clusters in the Shard Mine.";
         case "no-place" -> "&cYou cannot place blocks in the Shard Mine.";
         case "money-reward" -> "&aYou found ${amount}!";
         case "shard-reward" -> "&dYou found {amount} Shard!";
         case "reward-save-failed" -> "&cYour mining reward could not be saved. Please contact an administrator.";
         default -> "";
      };
      String var6 = this.plugin.getConfig().getString("shardmine.messages." + var1, var3);

      for (byte var7 = 0; var7 + 1 < var2.length; var7 += 2) {
         var6 = var6.replace("{" + var2[var7] + "}", var2[var7 + 1]);
      }

      return var6;
   }

   private static boolean inside(int var0, int var1, int var2, int var3, int var4, int var5, int var6, int var7, int var8) {
      return var0 >= var3 && var0 <= var6 && var1 >= var4 && var1 <= var7 && var2 >= var5 && var2 <= var8;
   }

   private record Settings(
      boolean enabled,
      int resetIntervalSeconds,
      int blocksPerTick,
      BigDecimal moneyAmount,
      double moneyChance,
      int shardMin,
      int shardMax,
      double shardChance,
      List<ShardMine.Zone> zones
   ) {
   }

   private record Zone(String world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
      boolean contains(Block var1) {
         return var1.getWorld().getName().equalsIgnoreCase(this.world)
            && ShardMine.inside(var1.getX(), var1.getY(), var1.getZ(), this.minX, this.minY, this.minZ, this.maxX, this.maxY, this.maxZ);
      }

      long blockCount() {
         long var1 = (long)this.maxX - this.minX + 1L;
         long var3 = (long)this.maxY - this.minY + 1L;
         long var5 = (long)this.maxZ - this.minZ + 1L;
         return Math.multiplyExact(Math.multiplyExact(var1, var3), var5);
      }
   }
}
