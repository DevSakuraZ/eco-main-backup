import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.ListIterator;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.Particle.DustTransition;
import org.bukkit.block.Barrel;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.Container;
import org.bukkit.block.ShulkerBox;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareGrindstoneEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

final class ShardItems implements Listener {
   private static final int EXPIRY_SCAN_INTERVAL_TICKS = 20;
   static final NamespacedKey KIND = new NamespacedKey("icecurrencies", "shard_kind");
   static final NamespacedKey DEADLINE = new NamespacedKey("icecurrencies", "shard_expires");
   static final NamespacedKey TOKEN = new NamespacedKey("icecurrencies", "shard_instance");
   static final NamespacedKey PAUSE_TOTAL = new NamespacedKey("icecurrencies", "shard_pause_total");
   static final NamespacedKey OWNER_PAUSED_AT = new NamespacedKey("icecurrencies", "shard_owner_paused_at");
   static final NamespacedKey OWNER_PAUSE_TOTAL = new NamespacedKey("icecurrencies", "shard_owner_pause_total");
   static final NamespacedKey REDEEM_PAUSED_AT = new NamespacedKey("icecurrencies", "shard_redeem_paused_at");
   static final NamespacedKey REDEEM_PAUSE_TOTAL = new NamespacedKey("icecurrencies", "shard_redeem_pause_total");
   private static final String UNLIMITED_PERMISSION = "unlimited-shard-tools";
   private static final Set<Material> SHARD_MATERIALS = Set.of(
      Material.NETHERITE_PICKAXE,
      Material.NETHERITE_AXE,
      Material.NETHERITE_SHOVEL,
      Material.POTION,
      Material.NETHER_STAR
   );
   static volatile FileConfiguration textConfig;
   static final long LIFETIME = 259200000L;
   private static volatile ShardExpiryClock.State expiryClockState = ShardExpiryClock.initial();
   private final IceCurrencies plugin;
   private final Set<UUID> breaking = new HashSet<>();
   private final Set<UUID> working = new HashSet<>();
   private final Map<UUID, String> heldInstances = new HashMap<>();
   private ShardCrateRewards crateRewards;
   private BukkitTask expiry;
   private List<Player> expiryPlayers = List.of();
   private int expiryTick;

   static String text(String var0, String var1) {
      return CurrencyMessages.colors(textConfig == null ? var1 : textConfig.getString("shard-items." + var0, var1));
   }

   static String shardColor() {
      return text("color", "&#AA55FF");
   }

   ShardItems(IceCurrencies var1) {
      this.plugin = var1;
      textConfig = var1.getConfig();
   }

   void reloadTextConfig() {
      textConfig = this.plugin.getConfig();
   }

   void setCrateRewards(ShardCrateRewards var1) {
      this.crateRewards = var1;
   }

   void start() {
      this.loadExpiryClockState();
      this.plugin.getServer().getPluginManager().registerEvents(this, this.plugin.suite());
      this.expiryPlayers = List.of();
      this.expiryTick = 0;
      this.expiry = Bukkit.getScheduler().runTaskTimer(this.plugin.suite(), this::tickExpiry, 1L, 1L);
   }

   private void tickExpiry() {
      if (this.expiryTick == 0) {
         this.expiryPlayers = new ArrayList<>(Bukkit.getOnlinePlayers());
      }

      int var1 = this.expiryPlayers.size() * this.expiryTick / EXPIRY_SCAN_INTERVAL_TICKS;
      int var2 = this.expiryPlayers.size() * (this.expiryTick + 1) / EXPIRY_SCAN_INTERVAL_TICKS;
      long var3 = System.currentTimeMillis();

      for (int var5 = var1; var5 < var2; var5++) {
         Player var6 = this.expiryPlayers.get(var5);
         if (var6.isOnline()) {
            this.cleanPlayer(var6);
            this.heldSound(var6, var3);
         }
      }

      this.expiryTick++;
      if (this.expiryTick == EXPIRY_SCAN_INTERVAL_TICKS) {
         this.expiryTick = 0;
         this.expiryPlayers = List.of();
      }
   }

   private File expiryClockFile() {
      return new File(this.plugin.getDataFolder(), "shard-self-destruct.yml");
   }

   private boolean inPvpWorld(Player var1) {
      return var1.getWorld().getName().equalsIgnoreCase("pvp");
   }

   private void loadExpiryClockState() {
      File var1 = this.expiryClockFile();
      if (!var1.exists()) {
         ShardExpiryClock.State var13 = ShardExpiryClock.initial();

         try {
            this.saveExpiryClockState(var13);
         } catch (IOException var10) {
            throw new IllegalStateException("Cannot create shard-self-destruct.yml", var10);
         }

         expiryClockState = var13;
      } else {
         YamlConfiguration var2 = new YamlConfiguration();

         try {
            var2.load(var1);
         } catch (IOException | InvalidConfigurationException var12) {
            throw new IllegalStateException("Cannot load shard-self-destruct.yml; refusing to alter item expiration", var12);
         }

         Object var3 = var2.get("paused");
         Object var4 = var2.get("paused-at");
         Object var5 = var2.get("accumulated-paused-millis");
         if (var3 instanceof Boolean var6 && var4 instanceof Number var7 && var5 instanceof Number var8) {
            try {
               expiryClockState = new ShardExpiryClock.State(var6, var7.longValue(), var8.longValue());
            } catch (IllegalArgumentException var11) {
               throw new IllegalStateException("Invalid shard-self-destruct.yml timer state", var11);
            }
         } else {
            throw new IllegalStateException("Invalid shard-self-destruct.yml; expected paused, paused-at, and accumulated-paused-millis");
         }
      }
   }

   private void saveExpiryClockState(ShardExpiryClock.State var1) throws IOException {
      Path var2 = this.expiryClockFile().toPath();
      Path var3 = var2.getParent();
      Files.createDirectories(var3);
      Path var4 = Files.createTempFile(var3, "shard-self-destruct-", ".tmp");
      YamlConfiguration var5 = new YamlConfiguration();
      var5.set("paused", var1.paused());
      var5.set("paused-at", var1.pausedAtMillis());
      var5.set("accumulated-paused-millis", var1.accumulatedPauseMillis());

      try {
         var5.save(var4.toFile());

         try {
            Files.move(var4, var2, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
         } catch (AtomicMoveNotSupportedException var10) {
            Files.move(var4, var2, StandardCopyOption.REPLACE_EXISTING);
         }
      } finally {
         Files.deleteIfExists(var4);
      }
   }

   synchronized boolean setExpiryPaused(boolean var1) throws IOException {
      ShardExpiryClock.State var2 = expiryClockState;
      long var3 = System.currentTimeMillis();
      ShardExpiryClock.State var5 = var1 ? ShardExpiryClock.pause(var2, var3) : ShardExpiryClock.resume(var2, var3);
      if (var5.equals(var2)) {
         return false;
      }

      this.saveExpiryClockState(var5);
      expiryClockState = var5;
      return true;
   }

   boolean expiryPaused() {
      return expiryClockState.paused();
   }

   void stop() {
      if (this.expiry != null) {
         this.expiry.cancel();
      }

      this.expiryPlayers = List.of();
      this.expiryTick = 0;
      this.working.clear();
      this.breaking.clear();
      this.heldInstances.clear();
   }

   void heldSound(Player var1, long var2) {
      UUID var4 = var1.getUniqueId();
      ItemStack var5 = var1.getInventory().getItemInMainHand();
      if (!issued(var5) || expired(var5, var2)) {
         var5 = var1.getInventory().getItemInOffHand();
      }

      String var6 = issued(var5) && !expired(var5, var2) ? token(var5) : null;
      if (var1.isOnline() && var1.getGameMode() != GameMode.SPECTATOR && var6 != null) {
         boolean var7 = !var6.equals(this.heldInstances.put(var4, var6));
         if (var7) {
            this.silenceAmethystBreak(var1);
            var1.playSound(var1.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 0.35F, 1.0F);
         }
      } else {
         this.heldInstances.remove(var4);
      }
   }

   private void refreshHeldSound(Player var1) {
      Bukkit.getScheduler().runTask(this.plugin.suite(), () -> this.heldSound(var1, System.currentTimeMillis()));
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void held(PlayerItemHeldEvent var1) {
      this.refreshHeldSound(var1.getPlayer());
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void swap(PlayerSwapHandItemsEvent var1) {
      this.refreshHeldSound(var1.getPlayer());
   }

   @EventHandler
   public void quit(PlayerQuitEvent var1) {
      this.heldInstances.remove(var1.getPlayer().getUniqueId());
   }

   static ShardItems.Kind kind(ItemStack var0) {
      if (var0 != null && var0.hasItemMeta()) {
         return kind(var0.getItemMeta());
      } else {
         return null;
      }
   }

   private static ShardItems.Kind kind(ItemMeta var0) {
      PersistentDataContainer var1 = var0.getPersistentDataContainer();
      if (var1 == null) {
         return null;
      }

      String var2 = (String)var1.get(KIND, PersistentDataType.STRING);
      if (var2 == null) {
         return null;
      }

      try {
         return ShardItems.Kind.valueOf(var2);
      } catch (IllegalArgumentException var4) {
         return null;
      }
   }

   static long deadline(ItemStack var0) {
      return deadline(var0, System.currentTimeMillis());
   }

   static long deadline(ItemStack var0, long var1) {
      if (kind(var0) == null) {
         return 0L;
      }

      PersistentDataContainer var3 = var0.getItemMeta().getPersistentDataContainer();
      long var4 = (Long)var3.getOrDefault(DEADLINE, PersistentDataType.LONG, 0L);
      long var6 = (Long)var3.getOrDefault(PAUSE_TOTAL, PersistentDataType.LONG, 0L);
      long var8 = ShardExpiryClock.effectiveDeadline(var4, var6, expiryClockState, var1);
      long var10 = (Long)var3.getOrDefault(OWNER_PAUSED_AT, PersistentDataType.LONG, 0L);
      if (var10 > 0L) {
         long var12 = (Long)var3.getOrDefault(OWNER_PAUSE_TOTAL, PersistentDataType.LONG, 0L);
         var8 = Math.addExact(var8, ShardExpiryClock.ownerPauseElapsedMillis(expiryClockState, var10, var12, var1));
      }

      long var16 = (Long)var3.getOrDefault(REDEEM_PAUSED_AT, PersistentDataType.LONG, 0L);
      if (var16 > 0L) {
         long var14 = (Long)var3.getOrDefault(REDEEM_PAUSE_TOTAL, PersistentDataType.LONG, 0L);
         var8 = Math.addExact(var8, ShardExpiryClock.ownerPauseElapsedMillis(expiryClockState, var16, var14, var1));
      }

      return var8;
   }

   static boolean expired(ItemStack var0, long var1) {
      long var3 = deadline(var0, var1);
      return var3 > 0L && var3 <= var1;
   }

   static boolean issued(ItemStack var0) {
      return deadline(var0) > 0L && var0.getItemMeta().getPersistentDataContainer().has(TOKEN, PersistentDataType.STRING);
   }

   static ItemStack prototype(String var0) {
      ShardItems.Kind var1 = ShardItems.Kind.valueOf(var0);
      ItemStack var2 = new ItemStack(var1.material);
      ItemMeta var3 = var2.getItemMeta();
      String var4 = "kinds." + var1.name().toLowerCase(Locale.ROOT);
      var3.setDisplayName(shardColor() + text(var4 + ".name", var1.name));
      var3.getPersistentDataContainer().set(KIND, PersistentDataType.STRING, var1.name());
      ArrayList var5 = new ArrayList();
      if (var1 == ShardItems.Kind.HASTE) {
         PotionMeta var6 = (PotionMeta)var3;
         var6.setColor(Color.fromRGB(166, 88, 210));
         var6.addCustomEffect(new PotionEffect(PotionEffectType.HASTE, 9600, 1), true);
         var5.add(text("haste.level", "§9Haste II (00:08:00)"));
         var5.add("");
         var5.add(shardColor() + text("haste.when-applied", "When Applied:"));
         var5.add(text("haste.mining-speed", "§9+40% Mining Speed"));
         var3.addItemFlags(new ItemFlag[]{ItemFlag.HIDE_ADDITIONAL_TOOLTIP});
         var5.add(text("countdown.haste-initial", "§cSelf Destructs in 3d"));
      } else if (var1 == ShardItems.Kind.BOOSTER_SPAWNER) {
         var5.add(text("booster-spawner.ability", "§7Boosts a placed Spawner"));
         var5.add(text("booster-spawner.effect", "§d20x Cooldown and Drop Rate"));
         var5.add(text("countdown.initial", "§cSelf Destruct: 3d"));
         var3.addEnchant(Enchantment.EFFICIENCY, 5, true);
         var3.addItemFlags(new ItemFlag[]{ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ATTRIBUTES});
      } else {
         var5.add(text(var4 + ".ability", "§7" + var1.ability));
         if (var1.name().contains("PICKAXE") || var1.name().contains("SHOVEL")) {
            var3.addEnchant(var1.silk ? Enchantment.SILK_TOUCH : Enchantment.FORTUNE, var1.silk ? 1 : 3, true);
            var5.add(text(var1.silk ? "enchantments.silk-touch" : "enchantments.fortune", "§7" + (var1.silk ? "Silk Touch" : "Fortune III")));
         }

         var3.addEnchant(Enchantment.EFFICIENCY, 5, true);
         var3.addEnchant(Enchantment.UNBREAKING, 3, true);
         var3.addEnchant(Enchantment.MENDING, 1, true);
         var5.addAll(
            List.of(
               text("enchantments.efficiency", "§7Efficiency V"),
               text("enchantments.unbreaking", "§7Unbreaking III"),
               text("enchantments.mending", "§7Mending"),
               text("countdown.initial", "§cSelf Destruct: 3d")
            )
         );
         var3.addItemFlags(new ItemFlag[]{ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ATTRIBUTES});
      }

      var3.setLore(SuiteText.lore(var5));
      var2.setItemMeta(var3);
      return var2;
   }

   static ItemStack issue(ItemStack var0, long var1) {
      ItemStack var3 = var0.clone();
      if (kind(var3) == null) {
         return var3;
      }

      long var4 = Math.addExact(var1, LIFETIME);
      ItemMeta var6 = var3.getItemMeta();
      var6.getPersistentDataContainer().set(DEADLINE, PersistentDataType.LONG, var4);
      var6.getPersistentDataContainer().set(PAUSE_TOTAL, PersistentDataType.LONG, ShardExpiryClock.pausedMillisAt(expiryClockState, var1));
      var6.getPersistentDataContainer().set(TOKEN, PersistentDataType.STRING, UUID.randomUUID().toString());
      refreshCountdown(var6, var4, var1);
      var3.setItemMeta(var6);
      return var3;
   }

   static ItemStack issue(ItemStack var0, Player var1, long var2) {
      ItemStack var4 = issue(var0, var2);
      return var1.hasPermission("unlimited-shard-tools") ? pauseForUnlimitedInventory(var4, var2) : var4;
   }

   private static ItemStack pauseForUnlimitedInventory(ItemStack var0, long var1) {
      if (!issued(var0)) {
         return var0;
      }

      ItemMeta var3 = var0.getItemMeta();
      PersistentDataContainer var4 = var3.getPersistentDataContainer();
      if (var4.has(REDEEM_PAUSED_AT, PersistentDataType.LONG)) {
         return var0;
      }

      if (var4.has(OWNER_PAUSED_AT, PersistentDataType.LONG)) {
         return var0;
      }

      long var5 = deadline(var0, var1);
      var4.set(OWNER_PAUSED_AT, PersistentDataType.LONG, var1);
      var4.set(OWNER_PAUSE_TOTAL, PersistentDataType.LONG, ShardExpiryClock.pausedMillisAt(expiryClockState, var1));
      refreshCountdown(var3, var5, var1);
      ItemStack var7 = var0.clone();
      var7.setItemMeta(var3);
      return var7;
   }

   private static ItemStack resumeOwnerPause(ItemStack var0, long var1) {
      if (kind(var0) == null) {
         return var0;
      }

      ItemMeta var3 = var0.getItemMeta();
      PersistentDataContainer var4 = var3.getPersistentDataContainer();
      long var5 = (Long)var4.getOrDefault(OWNER_PAUSED_AT, PersistentDataType.LONG, 0L);
      if (var5 <= 0L) {
         return var0;
      }

      long var7 = (Long)var4.getOrDefault(OWNER_PAUSE_TOTAL, PersistentDataType.LONG, 0L);
      long var9 = ShardExpiryClock.ownerPauseElapsedMillis(expiryClockState, var5, var7, var1);
      long var11 = (Long)var4.getOrDefault(DEADLINE, PersistentDataType.LONG, 0L);
      long var13 = (Long)var4.getOrDefault(PAUSE_TOTAL, PersistentDataType.LONG, 0L);
      long var15 = Math.addExact(var11, var9);
      var4.set(DEADLINE, PersistentDataType.LONG, var15);
      var4.remove(OWNER_PAUSED_AT);
      var4.remove(OWNER_PAUSE_TOTAL);
      long var17 = ShardExpiryClock.effectiveDeadline(var15, var13, expiryClockState, var1);
      refreshCountdown(var3, var17, var1);
      ItemStack var19 = var0.clone();
      var19.setItemMeta(var3);
      return var19;
   }

   static boolean redeemRewardPaused(ItemStack var0) {
      return kind(var0) != null && var0.getItemMeta().getPersistentDataContainer().has(REDEEM_PAUSED_AT, PersistentDataType.LONG);
   }

   static ItemStack prepareRedeemReward(ItemStack var0, long var1) {
      if (kind(var0) == null) {
         return var0;
      }

      ItemStack var3 = resumeOwnerPause(var0, var1);
      ItemMeta var4 = var3.getItemMeta();
      PersistentDataContainer var5 = var4.getPersistentDataContainer();
      if (var5.has(REDEEM_PAUSED_AT, PersistentDataType.LONG)) {
         return var3;
      }

      long var6 = Math.addExact(var1, LIFETIME);
      var5.set(DEADLINE, PersistentDataType.LONG, var6);
      var5.set(PAUSE_TOTAL, PersistentDataType.LONG, ShardExpiryClock.pausedMillisAt(expiryClockState, var1));
      var5.set(TOKEN, PersistentDataType.STRING, UUID.randomUUID().toString());
      var5.remove(OWNER_PAUSED_AT);
      var5.remove(OWNER_PAUSE_TOTAL);
      var5.set(REDEEM_PAUSED_AT, PersistentDataType.LONG, var1);
      var5.set(REDEEM_PAUSE_TOTAL, PersistentDataType.LONG, ShardExpiryClock.pausedMillisAt(expiryClockState, var1));
      refreshCountdown(var4, var6, var1);
      ItemStack var8 = var3.clone();
      var8.setItemMeta(var4);
      return var8;
   }

   static ItemStack resumeRedeemReward(ItemStack var0, long var1) {
      if (!redeemRewardPaused(var0)) {
         return var0;
      }

      ItemMeta var3 = var0.getItemMeta();
      PersistentDataContainer var4 = var3.getPersistentDataContainer();
      long var5 = (Long)var4.getOrDefault(REDEEM_PAUSED_AT, PersistentDataType.LONG, 0L);
      long var7 = (Long)var4.getOrDefault(REDEEM_PAUSE_TOTAL, PersistentDataType.LONG, 0L);
      long var9 = ShardExpiryClock.ownerPauseElapsedMillis(expiryClockState, var5, var7, var1);
      long var11 = (Long)var4.getOrDefault(DEADLINE, PersistentDataType.LONG, 0L);
      long var13 = (Long)var4.getOrDefault(PAUSE_TOTAL, PersistentDataType.LONG, 0L);
      long var15 = Math.addExact(var11, var9);
      var4.set(DEADLINE, PersistentDataType.LONG, var15);
      var4.remove(REDEEM_PAUSED_AT);
      var4.remove(REDEEM_PAUSE_TOTAL);
      long var17 = ShardExpiryClock.effectiveDeadline(var15, var13, expiryClockState, var1);
      refreshCountdown(var3, var17, var1);
      ItemStack var19 = var0.clone();
      var19.setItemMeta(var3);
      return var19;
   }

   static String remainingTime(ItemMeta var0, long var1, long var3) {
      boolean var5 = expiryClockState.paused()
         || var0.getPersistentDataContainer().has(OWNER_PAUSED_AT, PersistentDataType.LONG)
         || var0.getPersistentDataContainer().has(REDEEM_PAUSED_AT, PersistentDataType.LONG);
      long remainingMinutes = ShardExpiryClock.remainingMinutes(var1 - var3, var5, LIFETIME);
      long totalHours = remainingMinutes / 60L;
      long days = totalHours / 24L;
      if (days > 0L) {
         String format = text("countdown.time", "{days}d {hours}h");
         long hours = format.contains("{days}") ? totalHours % 24L : totalHours;
         return format
            .replace("{days}", String.valueOf(days))
            .replace("{hours}", String.valueOf(hours))
            .replace("{minutes}", String.valueOf(remainingMinutes % 60L));
      }

      if (totalHours > 0L) {
         return text("countdown.hours-time", "{hours}h {minutes}m")
            .replace("{hours}", String.valueOf(totalHours))
            .replace("{minutes}", String.valueOf(remainingMinutes % 60L));
      }

      return text("countdown.final-hour-time", "{minutes}m").replace("{minutes}", String.valueOf(remainingMinutes));
   }

   static boolean refreshCountdown(ItemMeta var0, long var1, long var3) {
      List var5 = var0.hasLore() ? var0.getLore() : List.of();
      ArrayList var6 = new ArrayList(var5);
      String var7 = text("countdown.format", "§cSelf Destruct: {time}").replace("{time}", remainingTime(var0, var1, var3));
      boolean var8 = false;

      for (int var9 = 0; var9 < var6.size(); var9++) {
         if (ChatColor.stripColor((String)var6.get(var9)).startsWith(text("countdown.match-prefix", "Self Destruct"))) {
            var6.set(var9, var7);
            var8 = true;
         }
      }

      if (!var8) {
         var6.add(var7);
      }

      if (var6.equals(var5)) {
         return false;
      }

      var0.setLore(SuiteText.lore(var6));
      return true;
   }

   static String token(ItemStack var0) {
      return issued(var0) ? (String)var0.getItemMeta().getPersistentDataContainer().get(TOKEN, PersistentDataType.STRING) : null;
   }

   private boolean ready(Player var1) {
      ItemStack var2 = var1.getInventory().getItemInMainHand();
      if (expired(var2, System.currentTimeMillis())) {
         var1.getInventory().setItemInMainHand(null);
         var1.sendActionBar(text("messages.expired", "§cYour Shard item has expired."));
         return false;
      } else {
         return issued(var2) && var1.getGameMode() != GameMode.CREATIVE && var1.getGameMode() != GameMode.SPECTATOR;
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void sellChest(BlockBreakEvent var1) {
      Player var2 = var1.getPlayer();
      if (!this.inPvpWorld(var2)) {
         ItemStack var3 = var2.getInventory().getItemInMainHand();
         if (kind(var3) == ShardItems.Kind.SELL_AXE) {
            BlockState var4 = var1.getBlock().getState();
            if (var4 instanceof Chest || var4 instanceof Barrel || var4 instanceof ShulkerBox) {
               var1.setCancelled(true);
               if (this.ready(var2)) {
                  Inventory var5 = ((Container)var4).getInventory();
                  if (!var5.getViewers().isEmpty()) {
                     var2.sendActionBar(text("messages.close-chest", "§cClose the chest before selling its contents."));
                  } else {
                     this.cleanInventory(var5);
                     if (this.plugin.sellContainer(var2, var5)) {
                        this.stopResonate(var2);
                        this.effects(var1.getBlock());
                     }
                  }
               }
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void expiredBreak(BlockBreakEvent var1) {
      if (expired(var1.getPlayer().getInventory().getItemInMainHand(), System.currentTimeMillis())) {
         var1.setCancelled(true);
         this.ready(var1.getPlayer());
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void mine(BlockBreakEvent var1) {
      Player var2 = var1.getPlayer();
      if (!this.inPvpWorld(var2)) {
         UUID var3 = var2.getUniqueId();
         if (!this.breaking.contains(var3) && !this.working.contains(var3) && this.ready(var2)) {
            ItemStack var4 = var2.getInventory().getItemInMainHand();
            ShardItems.Kind var5 = kind(var4);
            Block var6 = var1.getBlock();
            if (var5 != null && var5 != ShardItems.Kind.HASTE) {
               this.silenceAmethystBreak(var2);
               Bukkit.getScheduler().runTask(this.plugin.suite(), () -> {
                  if (var2.isOnline()) {
                     this.silenceAmethystBreak(var2);
                  }
               });
            }

            List var7;
            if (var5 == ShardItems.Kind.AXE) {
               if (!Tag.LOGS.isTagged(var6.getType()) || !this.hasLeaves(var6)) {
                  return;
               }

               var7 = this.tree(var6);
            } else {
               if (var5 != ShardItems.Kind.PICKAXE_SILK
                  && var5 != ShardItems.Kind.PICKAXE_FORTUNE
                  && var5 != ShardItems.Kind.SHOVEL_SILK
                  && var5 != ShardItems.Kind.SHOVEL_FORTUNE) {
                  return;
               }

               if (!mineable(var5, var6.getType())) {
                  return;
               }

               var7 = new ArrayList();

               for (int[] var9 : plane(var2.getLocation().getYaw())) {
                  Block var10 = this.loadedRelative(var6, var9[0], var9[1], var9[2]);
                  if (var10 != null && mineable(var5, var10.getType())) {
                     var7.add(var10);
                  }
               }
            }

            String var11 = token(var4);
            this.working.add(var3);
            this.stopResonate(var2);
            this.effects(var6);
            Bukkit.getScheduler().runTask(this.plugin.suite(), () -> {
               if (var1.isCancelled()) {
                  this.working.remove(var3);
               } else {
                  this.batch(var2, var6.getWorld(), var11, var5, new ArrayDeque<>(var7));
               }
            });
         }
      }
   }

   static boolean mineable(ShardItems.Kind var0, Material var1) {
      return var0 != ShardItems.Kind.PICKAXE_SILK && var0 != ShardItems.Kind.PICKAXE_FORTUNE
         ? Tag.MINEABLE_SHOVEL.isTagged(var1)
         : var1 == Material.GRAVEL || var1 == Material.DIRT || var1 == Material.GRASS_BLOCK || Tag.MINEABLE_PICKAXE.isTagged(var1);
   }

   static List<int[]> plane(float var0) {
      double var1 = Math.toRadians(var0);
      boolean var3 = Math.abs(Math.cos(var1)) >= Math.abs(Math.sin(var1));
      ArrayList var4 = new ArrayList();

      for (int var5 = -1; var5 <= 1; var5++) {
         for (int var6 = -1; var6 <= 1; var6++) {
            if (var5 != 0 || var6 != 0) {
               var4.add(new int[]{var3 ? var6 : 0, var5, var3 ? 0 : var6});
            }
         }
      }

      return var4;
   }

   private Block loadedRelative(Block var1, int var2, int var3, int var4) {
      int var5 = var1.getX() + var2;
      int var6 = var1.getY() + var3;
      int var7 = var1.getZ() + var4;
      World var8 = var1.getWorld();
      return var6 >= var8.getMinHeight() && var6 < var8.getMaxHeight() && var8.isChunkLoaded(var5 >> 4, var7 >> 4) ? var8.getBlockAt(var5, var6, var7) : null;
   }

   private boolean hasLeaves(Block var1) {
      List<Block> var2 = this.tree(var1);
      var2.add(var1);

      for (Block var4 : var2) {
         for (int var5 = -2; var5 <= 2; var5++) {
            for (int var6 = -2; var6 <= 2; var6++) {
               for (int var7 = -2; var7 <= 2; var7++) {
                  Block var8 = this.loadedRelative(var4, var5, var6, var7);
                  if (var8 != null && var8.getBlockData() instanceof Leaves var9 && !var9.isPersistent()) {
                     return true;
                  }
               }
            }
         }
      }

      return false;
   }

   private List<Block> tree(Block var1) {
      ArrayList var2 = new ArrayList();
      HashSet var3 = new HashSet();
      ArrayDeque var4 = new ArrayDeque();
      var4.add(var1);
      var3.add(var1);

      while (!var4.isEmpty() && var2.size() < 256) {
         Block var5 = (Block)var4.removeFirst();
         if (!var5.equals(var1)) {
            var2.add(var5);
         }

         for (int var6 = -1; var6 <= 1; var6++) {
            for (int var7 = -1; var7 <= 1; var7++) {
               for (int var8 = -1; var8 <= 1; var8++) {
                  Block var9 = this.loadedRelative(var5, var6, var7, var8);
                  if (var9 != null && Tag.LOGS.isTagged(var9.getType()) && var3.size() < 257 && var3.add(var9)) {
                     var4.add(var9);
                  }
               }
            }
         }
      }

      return var2;
   }

   private void batch(Player var1, World var2, String var3, ShardItems.Kind var4, ArrayDeque<Block> var5) {
      UUID var6 = var1.getUniqueId();
      if (var1.isOnline() && var1.getWorld() == var2 && this.ready(var1) && Objects.equals(var3, token(var1.getInventory().getItemInMainHand()))) {
         this.breaking.add(var6);

         try {
            for (int var7 = 0; var7 < 16 && !var5.isEmpty(); var7++) {
               if (!Objects.equals(var3, token(var1.getInventory().getItemInMainHand()))
                  || expired(var1.getInventory().getItemInMainHand(), System.currentTimeMillis())) {
                  var5.clear();
                  break;
               }

               Block var8 = (Block)var5.removeFirst();
               if (var2.isChunkLoaded(var8.getX() >> 4, var8.getZ() >> 4)
                  && (var4 == ShardItems.Kind.AXE ? Tag.LOGS.isTagged(var8.getType()) : mineable(var4, var8.getType()))
                  && !(var8.getState() instanceof Container)
                  && var1.breakBlock(var8)) {
                  this.silenceAmethystBreak(var1);
                  this.effects(var8);
               }
            }
         } finally {
            this.breaking.remove(var6);
         }

         if (var5.isEmpty()) {
            this.working.remove(var6);
         } else {
            Bukkit.getScheduler().runTask(this.plugin.suite(), () -> this.batch(var1, var2, var3, var4, var5));
         }
      } else {
         this.working.remove(var6);
      }
   }

   private void effects(Block var1) {
      Location var2 = var1.getLocation().add(0.5, 0.5, 0.5);
      var1.getWorld().playSound(var2, Sound.BLOCK_AMETHYST_BLOCK_STEP, 0.65F, 1.0F);
      var1.getWorld()
         .spawnParticle(
            Particle.DUST_COLOR_TRANSITION, var2, 12, 0.28, 0.28, 0.28, 0.0, new DustTransition(Color.fromRGB(190, 70, 255), Color.fromRGB(66, 12, 96), 0.45F)
         );
   }

   void silenceAmethystBreak(Player var1) {
      var1.stopSound(Sound.BLOCK_AMETHYST_BLOCK_BREAK);
   }

   void stopResonate(Player var1) {
      var1.stopSound(Sound.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS);
   }

   static ItemStack clean(ItemStack var0, long var1, int var3) {
      return clean(var0, var1, var3, false);
   }

   private static ItemStack clean(ItemStack var0, long var1, int var3, boolean var4) {
      if (var0 != null && !ShopInventory.isAir(var0)) {
         if (var4) {
            if (expired(var0, var1)) {
               return null;
            }

            var0 = pauseForUnlimitedInventory(var0, var1);
         } else {
            var0 = resumeOwnerPause(var0, var1);
            if (expired(var0, var1)) {
               return null;
            }
         }

         if (var3 < 16 && var0.hasItemMeta()) {
            ItemMeta var5 = var0.getItemMeta();
            boolean var6 = issued(var0) && refreshCountdown(var5, deadline(var0, var1), var1);
            ShardItems.Kind var7 = kind(var0);
            String var8 = var7 == null ? "" : "kinds." + var7.name().toLowerCase(Locale.ROOT);
            if (var7 != null
               && var5.hasDisplayName()
               && var7.name.equals(ChatColor.stripColor(var5.getDisplayName()))
               && !var5.getDisplayName().equals(shardColor() + text(var8 + ".name", var7.name))) {
               var5.setDisplayName(shardColor() + text(var8 + ".name", var7.name));
               var6 = true;
            }

            if (var5 instanceof BlockStateMeta var9 && var9.hasBlockState() && var9.getBlockState() instanceof Container var10) {
               ItemStack[] var19 = var10.getInventory().getContents();

               for (int var20 = 0; var20 < var19.length; var20++) {
                  ItemStack var21 = clean(var19[var20], var1, var3 + 1, var4);
                  if (!Objects.equals(var21, var19[var20])) {
                     var19[var20] = var21;
                     var6 = true;
                  }
               }

               if (var6) {
                  var10.getInventory().setContents(var19);
                  var9.setBlockState(var10);
               }
            } else if (var5 instanceof BundleMeta var11) {
               ArrayList var18 = new ArrayList();

               for (ItemStack var14 : var11.getItems()) {
                  ItemStack var15 = clean(var14, var1, var3 + 1, var4);
                  if (var15 != null) {
                     var18.add(var15);
                  }

                  if (!Objects.equals(var14, var15)) {
                     var6 = true;
                  }
               }

               if (var6) {
                  var11.setItems(var18);
               }
            }

            if (var6) {
               ItemStack var17 = var0.clone();
               var17.setItemMeta(var5);
               return var17;
            } else {
               return var0;
            }
         } else {
            return var0;
         }
      } else {
         return var0;
      }
   }

   private void cleanInventory(Inventory var1) {
      this.cleanInventory(var1, false, false);
   }

   private void cleanInventory(Inventory var1, boolean var2) {
      this.cleanInventory(var1, var2, false);
   }

   private static boolean needsCleanupScan(ItemStack var0) {
      if (var0 == null) {
         return false;
      }

      Material var1 = var0.getType();
      if (!SHARD_MATERIALS.contains(var1) && var1 != Material.BUNDLE && !var1.name().endsWith("_SHULKER_BOX")) {
         return false;
      }

      if (!var0.hasItemMeta()) {
         return false;
      }

      ItemMeta var2 = var0.getItemMeta();
      return kind(var2) != null
         || var2 instanceof BundleMeta
         || var2 instanceof BlockStateMeta var3 && var3.hasBlockState() && var3.getBlockState() instanceof Container;
   }

   private void cleanInventory(Inventory var1, boolean var2, boolean var3) {
      long var4 = System.currentTimeMillis();

      for (int var6 = 0; var6 < var1.getSize(); var6++) {
         ItemStack var7 = var1.getItem(var6);
         if (!needsCleanupScan(var7)) {
            continue;
         }

         ItemStack var8 = var3 ? resumeRedeemReward(var7, var4) : var7;
         ItemStack var9 = clean(var8, var4, 0, var2);
         if (!Objects.equals(var7, var9)) {
            var1.setItem(var6, var9);
         }
      }
   }

   private void cleanCratePreview(Inventory var1) {
      for (int var2 = 0; var2 < var1.getSize(); var2++) {
         ItemStack var3 = var1.getItem(var2);
         if (kind(var3) != null && var3.hasItemMeta()) {
            ItemMeta var4 = var3.getItemMeta();
            if (refreshPreviewCountdown(var4)) {
               var3.setItemMeta(var4);
               var1.setItem(var2, var3);
            }
         }
      }
   }

   static boolean refreshPreviewCountdown(ItemMeta var0) {
      List var1 = var0.hasLore() ? var0.getLore() : List.of();
      ArrayList var2 = new ArrayList(var1);
      boolean var3 = false;

      for (int var4 = 0; var4 < var2.size(); var4++) {
         if (ChatColor.stripColor((String)var2.get(var4)).startsWith(text("countdown.match-prefix", "Self Destruct"))) {
            var2.set(var4, text("countdown.initial", "§cSelf Destruct: 3d"));
            var3 = true;
         }
      }

      if (!var3) {
         var2.add(text("countdown.initial", "§cSelf Destruct: 3d"));
      }

      if (var2.equals(var1)) {
         return false;
      }

      var0.setLore(SuiteText.lore(var2));
      return true;
   }

   private void cleanPlayer(Player var1) {
      boolean var2 = var1.hasPermission("unlimited-shard-tools");
      this.cleanPlayerInventory(var1.getInventory(), var2);
      this.cleanInventory(var1.getEnderChest(), false, true);
      Inventory var3 = var1.getOpenInventory().getTopInventory();
      if (this.crateRewards != null && this.crateRewards.isRewardMenu(var1)) {
         this.cleanCratePreview(var3);
      } else {
         this.cleanInventory(var3, false, !SakuraZRedeem.isRedeemItemEditor(var3));
      }

      long var4 = System.currentTimeMillis();
      ItemStack var6 = var1.getItemOnCursor();
      ItemStack var7 = clean(resumeRedeemReward(var6, var4), var4, 0, var2);
      if (!Objects.equals(var6, var7)) {
         var1.setItemOnCursor(var7);
      }
   }

   private void cleanPlayerInventory(Inventory var1, boolean var2) {
      long var3 = System.currentTimeMillis();

      for (int var5 = 0; var5 < var1.getSize(); var5++) {
         ItemStack var6 = var1.getItem(var5);
         if (!needsCleanupScan(var6)) {
            continue;
         }

         ItemStack var7 = clean(resumeRedeemReward(var6, var3), var3, 0, var2);
         if (!Objects.equals(var6, var7)) {
            var1.setItem(var5, var7);
         }
      }
   }

   private void refreshPlayerInventory(Player var1) {
      if (var1.isOnline()) {
         this.cleanPlayer(var1);
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void inventoryClick(InventoryClickEvent var1) {
      if (var1.getWhoClicked() instanceof Player var2) {
         long var9 = System.currentTimeMillis();
         ItemStack var5 = var1.getCurrentItem();
         if (kind(var5) != null) {
            var1.setCurrentItem(resumeOwnerPause(var5, var9));
         }

         ItemStack var6 = var1.getCursor();
         if (kind(var6) != null) {
            var1.setCursor(resumeOwnerPause(var6, var9));
         }

         int var7 = var1.getHotbarButton();
         if (var7 >= 0) {
            ItemStack var8 = var2.getInventory().getItem(var7);
            if (kind(var8) != null) {
               var2.getInventory().setItem(var7, resumeOwnerPause(var8, var9));
            }
         }

         Bukkit.getScheduler().runTask(this.plugin.suite(), () -> this.refreshPlayerInventory(var2));
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void inventoryDrag(InventoryDragEvent var1) {
      if (var1.getWhoClicked() instanceof Player var2) {
         ItemStack var4 = var1.getOldCursor();
         if (kind(var4) != null) {
            var1.setCursor(resumeOwnerPause(var4, System.currentTimeMillis()));
         }

         Bukkit.getScheduler().runTask(this.plugin.suite(), () -> this.refreshPlayerInventory(var2));
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void drop(PlayerDropItemEvent var1) {
      Item var2 = var1.getItemDrop();
      long var3 = System.currentTimeMillis();
      ItemStack var5 = resumeRedeemReward(var2.getItemStack(), var3);
      if (kind(var5) != null) {
         ItemStack var6 = clean(var5, var3, 0, false);
         if (var6 == null) {
            var1.setCancelled(true);
            Bukkit.getScheduler().runTask(this.plugin.suite(), () -> this.refreshPlayerInventory(var1.getPlayer()));
         } else {
            var2.setItemStack(var6);
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void death(PlayerDeathEvent var1) {
      long var2 = System.currentTimeMillis();
      ListIterator var4 = var1.getDrops().listIterator();

      while (var4.hasNext()) {
         ItemStack var5 = (ItemStack)var4.next();
         if (kind(var5) != null) {
            var5 = resumeRedeemReward(var5, var2);
            ItemStack var6 = clean(var5, var2, 0, false);
            if (var6 == null) {
               var4.remove();
            } else {
               var4.set(var6);
            }
         }
      }

      Bukkit.getScheduler().runTask(this.plugin.suite(), () -> this.refreshPlayerInventory(var1.getEntity()));
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void consume(PlayerItemConsumeEvent var1) {
      if (expired(var1.getItem(), System.currentTimeMillis())) {
         var1.setCancelled(true);
         this.cleanPlayer(var1.getPlayer());
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void interact(PlayerInteractEvent var1) {
      if (expired(var1.getItem(), System.currentTimeMillis())) {
         var1.setCancelled(true);
         this.cleanPlayer(var1.getPlayer());
      }
   }

   @EventHandler
   public void open(InventoryOpenEvent var1) {
      if (var1.getPlayer() instanceof Player var2 && this.crateRewards != null && this.crateRewards.consumePendingRewardMenuOpen(var2)) {
         this.cleanCratePreview(var1.getInventory());
      } else {
         this.cleanInventory(var1.getInventory(), false, !SakuraZRedeem.isRedeemItemEditor(var1.getInventory()));
      }
   }

   @EventHandler
   public void join(PlayerJoinEvent var1) {
      this.cleanPlayer(var1.getPlayer());
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void inventoryMove(InventoryMoveItemEvent var1) {
      ItemStack var2 = var1.getItem();
      if (kind(var2) != null) {
         long var3 = System.currentTimeMillis();
         if (var1.getDestination() instanceof PlayerInventory) {
            var2 = resumeRedeemReward(var2, var3);
         }

         ItemStack var5 = clean(var2, var3, 0, false);
         if (var5 == null) {
            var1.setCancelled(true);
            this.cleanInventory(var1.getSource());
         } else {
            var1.setItem(var5);
            Bukkit.getScheduler().runTask(this.plugin.suite(), () -> this.cleanInventory(var1.getSource()));
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void pickup(EntityPickupItemEvent var1) {
      ItemStack var2 = var1.getItem().getItemStack();
      long var3 = System.currentTimeMillis();
      boolean var5 = !issued(var2);
      if (var5 && kind(var2) != null) {
         var2 = issue(var2, var3);
      }

      if (var1.getEntity() instanceof Player) {
         var2 = resumeRedeemReward(var2, var3);
      }

      if (var1.getEntity() instanceof Player var6 && var6.hasPermission("unlimited-shard-tools")) {
         var2 = pauseForUnlimitedInventory(var2, var3);
      } else {
         var2 = resumeOwnerPause(var2, var3);
      }

      if (expired(var2, var3)) {
         var1.setCancelled(true);
         var1.getItem().remove();
      } else {
         var1.getItem().setItemStack(var2);
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void move(InventoryMoveItemEvent var1) {
      if (expired(var1.getItem(), System.currentTimeMillis())) {
         var1.setCancelled(true);
         this.cleanInventory(var1.getSource());
      }
   }

   private boolean tagged(Inventory var1) {
      for (ItemStack var5 : var1.getContents()) {
         if (kind(var5) != null) {
            return true;
         }
      }

      return false;
   }

   @EventHandler
   public void craft(PrepareItemCraftEvent var1) {
      for (ItemStack var5 : var1.getInventory().getMatrix()) {
         if (kind(var5) != null) {
            var1.getInventory().setResult(null);
            return;
         }
      }
   }

   @EventHandler
   public void anvil(PrepareAnvilEvent var1) {
      if (this.tagged(var1.getInventory())) {
         var1.setResult(null);
      }
   }

   @EventHandler
   public void grindstone(PrepareGrindstoneEvent var1) {
      if (this.tagged(var1.getInventory())) {
         var1.setResult(null);
      }
   }

   @EventHandler
   public void smith(PrepareSmithingEvent var1) {
      if (this.tagged(var1.getInventory())) {
         var1.setResult(null);
      }
   }

   @EventHandler(ignoreCancelled = true)
   public void brew(BrewEvent var1) {
      if (this.tagged(var1.getContents())) {
         var1.setCancelled(true);
      }
   }

   enum Kind {
      PICKAXE_SILK(Material.NETHERITE_PICKAXE, "Shard Pickaxe", "Breaks 9 Blocks at Once", true),
      PICKAXE_FORTUNE(Material.NETHERITE_PICKAXE, "Shard Pickaxe", "Breaks 9 Blocks at Once", false),
      AXE(Material.NETHERITE_AXE, "Shard Axe", "Breaks Full Tree", false),
      SELL_AXE(Material.NETHERITE_AXE, "Shard Sell Axe", "Sell Full Chests", false),
      SHOVEL_SILK(Material.NETHERITE_SHOVEL, "Shard Shovel", "Breaks 9 Blocks at Once", true),
      SHOVEL_FORTUNE(Material.NETHERITE_SHOVEL, "Shard Shovel", "Breaks 9 Blocks at Once", false),
      HASTE(Material.POTION, "Shard Potion of Haste", "", false),
      BOOSTER_SPAWNER(Material.NETHER_STAR, "Spawner Booster", "20x Spawner Cooldown and Drops", false);

      final Material material;
      final String name;
      final String ability;
      final boolean silk;

      Kind(Material nullxx, String nullxxx, String nullxxxx, boolean nullxxxxx) {
         this.material = nullxx;
         this.name = nullxxx;
         this.ability = nullxxxx;
         this.silk = nullxxxxx;
      }
   }
}
