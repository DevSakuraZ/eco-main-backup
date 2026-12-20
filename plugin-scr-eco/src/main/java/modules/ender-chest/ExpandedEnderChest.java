import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.flags.StateFlag.State;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.EnderChest;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.Event.Result;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.WorldSaveEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

final class ExpandedEnderChest implements Listener {
   private final IceCurrencies plugin;
   private final NamespacedKey extraKey;
   private final Predicate<Location> enderChestOnlyZone;
   private final Predicate<Block> shardMineBlock;
   private final Map<UUID, ExpandedEnderChest.Storage> open = new HashMap<>();
   private final Map<ExpandedEnderChest.ChestPosition, Integer> animationViewers = new HashMap<>();
   private final Set<UUID> pending = new HashSet<>();
   private boolean stopping;

   ExpandedEnderChest(IceCurrencies var1, StateFlag var2) {
      this(var1, createRegionChecker(var2), var0 -> false);
   }

   ExpandedEnderChest(IceCurrencies var1, StateFlag var2, Predicate<Block> var3) {
      this(var1, createRegionChecker(var2), var3);
   }

   ExpandedEnderChest(IceCurrencies var1, Predicate<Location> var2) {
      this(var1, var2, var0 -> false);
   }

   ExpandedEnderChest(IceCurrencies var1, Predicate<Location> var2, Predicate<Block> var3) {
      this.plugin = var1;
      this.enderChestOnlyZone = Objects.requireNonNull(var2);
      this.shardMineBlock = Objects.requireNonNull(var3);
      this.extraKey = Objects.requireNonNull(NamespacedKey.fromString("iceworldrules:ender_chest_extra_v1"));
   }

   private static Predicate<Location> createRegionChecker(final StateFlag var0) {
      return new Predicate<Location>() {
         private RegionQuery query;

         public boolean test(Location var1) {
            if (this.query == null) {
               this.query = WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery();
            }

            return this.query.getApplicableRegions(BukkitAdapter.adapt(var1)).queryState(null, new StateFlag[]{var0}) == State.ALLOW;
         }
      };
   }

   void start() {
      this.plugin.getServer().getPluginManager().registerEvents(this, this.plugin.suite());
   }

   private boolean isEnderChestOnlyZone(Location var1) {
      return this.enderChestOnlyZone.test(var1);
   }

   static boolean isShulkerBox(Material var0) {
      return var0 == Material.SHULKER_BOX || var0.name().endsWith("_SHULKER_BOX");
   }

   static boolean isShulkerInventory(String var0) {
      return "SHULKER_BOX".equals(var0);
   }

   private static ItemStack copy(ItemStack var0) {
      return var0 == null ? null : var0.clone();
   }

   ExpandedEnderChest.Storage load(Player var1, Location var2) {
      ItemStack[] var3 = new ItemStack[27];
      PersistentDataContainer var4 = var1.getPersistentDataContainer();
      if (var4.has(this.extraKey)) {
         byte[] var5 = (byte[])var4.get(this.extraKey, PersistentDataType.BYTE_ARRAY);
         if (var5 == null) {
            throw new IllegalStateException("Unexpected extra-slot storage type");
         }

         var3 = ItemStack.deserializeItemsFromBytes(var5);
         if (var3.length != 27) {
            throw new IllegalStateException("Invalid extra-slot count: " + var3.length);
         }
      }

      ExpandedEnderChest.Storage var10 = new ExpandedEnderChest.Storage(var1, var2);
      String var6 = this.plugin.getConfig().getString("gui.enderchest-title", "translate:container.enderchest");
      Object var7 = var6.startsWith("translate:")
         ? Component.translatable(var6.substring("translate:".length()))
         : LegacyComponentSerializer.legacyAmpersand().deserialize(var6);
      var10.inventory = Bukkit.createInventory(var10, 54, (Component)var7);
      Inventory var8 = var1.getEnderChest();
      if (var8.getSize() != 27) {
         throw new IllegalStateException("Another plugin already changes Ender Chest size");
      }

      for (int var9 = 0; var9 < 27; var9++) {
         var10.inventory.setItem(var9, copy(var8.getItem(var9)));
         var10.inventory.setItem(var9 + 27, copy(var3[var9]));
      }

      return var10;
   }

   ItemStack[] managerContents(Player var1) {
      if (!var1.isOnline()) {
         throw new IllegalStateException("Player must be online.");
      }

      ExpandedEnderChest.Storage var2 = this.open.get(var1.getUniqueId());
      if (var2 != null) {
         return (ItemStack[])var2.inventory.getContents().clone();
      }

      ItemStack[] var3 = new ItemStack[54];
      Inventory var4 = var1.getEnderChest();
      if (var4.getSize() != 27) {
         throw new IllegalStateException("Another plugin already changes Ender Chest size");
      }

      for (int var5 = 0; var5 < 27; var5++) {
         var3[var5] = copy(var4.getItem(var5));
      }

      ItemStack[] var8 = new ItemStack[27];
      PersistentDataContainer var6 = var1.getPersistentDataContainer();
      if (var6.has(this.extraKey)) {
         byte[] var7 = (byte[])var6.get(this.extraKey, PersistentDataType.BYTE_ARRAY);
         if (var7 == null) {
            throw new IllegalStateException("Unexpected extra-slot storage type");
         }

         var8 = ItemStack.deserializeItemsFromBytes(var7);
         if (var8.length != 27) {
            throw new IllegalStateException("Invalid extra-slot count: " + var8.length);
         }
      }

      for (int var9 = 0; var9 < 27; var9++) {
         var3[var9 + 27] = copy(var8[var9]);
      }

      return var3;
   }

   void saveManagerContents(Player var1, ItemStack[] var2) {
      if (!var1.isOnline()) {
         throw new IllegalStateException("Player must be online.");
      }

      if (var2.length != 54) {
         throw new IllegalArgumentException("Expected 54 Ender Chest slots.");
      }

      ItemStack[] var3 = new ItemStack[27];
      ItemStack[] var4 = new ItemStack[27];

      for (int var5 = 0; var5 < 27; var5++) {
         var3[var5] = copy(var2[var5]);
         var4[var5] = copy(var2[var5 + 27]);
      }

      byte[] var7 = ItemStack.serializeItemsAsBytes(var4);
      var1.getPersistentDataContainer().set(this.extraKey, PersistentDataType.BYTE_ARRAY, var7);
      var1.getEnderChest().setContents(var3);
      ExpandedEnderChest.Storage var6 = this.open.get(var1.getUniqueId());
      if (var6 != null) {
         var6.inventory.setContents(copyItems(var2));
      }
   }

   private static ItemStack[] copyItems(ItemStack[] var0) {
      ItemStack[] var1 = new ItemStack[var0.length];

      for (int var2 = 0; var2 < var0.length; var2++) {
         var1[var2] = copy(var0[var2]);
      }

      return var1;
   }

   void save(ExpandedEnderChest.Storage var1) {
      ItemStack[] var2 = new ItemStack[27];
      ItemStack[] var3 = new ItemStack[27];

      for (int var4 = 0; var4 < 27; var4++) {
         var2[var4] = copy(var1.inventory.getItem(var4));
         var3[var4] = copy(var1.inventory.getItem(var4 + 27));
      }

      byte[] var5 = ItemStack.serializeItemsAsBytes(var3);
      var1.owner.getPersistentDataContainer().set(this.extraKey, PersistentDataType.BYTE_ARRAY, var5);
      var1.owner.getEnderChest().setContents(var2);
   }

   private void flush(ExpandedEnderChest.Storage var1) {
      try {
         this.save(var1);
      } catch (RuntimeException var3) {
         this.plugin.getLogger().log(Level.SEVERE, "Cannot save expanded Ender Chest for " + var1.owner.getUniqueId(), var3);
         throw var3;
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void interact(PlayerInteractEvent var1) {
      if (!this.stopping && var1.getAction() == Action.RIGHT_CLICK_BLOCK && var1.getHand() != null && var1.getClickedBlock() != null) {
         Block var2 = var1.getClickedBlock();
         boolean var3 = this.isEnderChestOnlyZone(var2.getLocation());
         if (var3 && var2.getType() != Material.ENDER_CHEST && !isShulkerBox(var2.getType()) && var2.getState() instanceof InventoryHolder) {
            var1.setCancelled(true);
            var1.setUseInteractedBlock(Result.DENY);
            var1.setUseItemInHand(Result.DENY);
         } else if (var2.getType() == Material.ENDER_CHEST && (var3 || !var1.isCancelled() && var1.useInteractedBlock() != Result.DENY)) {
            Player var4 = var1.getPlayer();
            if (!var4.isSneaking() || !this.hasItem(var4.getInventory().getItemInMainHand()) && !this.hasItem(var4.getInventory().getItemInOffHand())) {
               Material var5 = var1.getClickedBlock().getRelative(BlockFace.UP).getType();
               if (var5 == Material.AIR || !var5.isOccluding()) {
                  var1.setUseInteractedBlock(Result.DENY);
                  var1.setUseItemInHand(Result.DENY);
                  this.queueOpen(var4, var2.getLocation());
               }
            }
         }
      }
   }

   private boolean hasItem(ItemStack var1) {
      return var1 != null && var1.getType() != Material.AIR;
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void opening(InventoryOpenEvent var1) {
      Location var2 = var1.getInventory().getLocation();
      if (!this.stopping
         && var2 != null
         && var1.getInventory().getType() != InventoryType.ENDER_CHEST
         && !isShulkerInventory(var1.getInventory().getType().name())
         && this.isEnderChestOnlyZone(var2)) {
         var1.setCancelled(true);
      } else if (var1.getPlayer() instanceof Player var3) {
         if (!(var1.getInventory().getHolder() instanceof ExpandedEnderChest.Storage var6)) {
            if (!this.stopping && var1.getInventory().getType() == InventoryType.ENDER_CHEST) {
               if (var1.getInventory().equals(var3.getEnderChest())) {
                  if (!var1.isCancelled() || this.isEnderChestOnlyZone(var3.getLocation())) {
                     var1.setCancelled(true);
                     this.queueOpen(var3, var2);
                  }
               }
            }
         } else {
            if (this.stopping || !var6.owner.getUniqueId().equals(var3.getUniqueId())) {
               var1.setCancelled(true);
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void protectBlocks(BlockBreakEvent var1) {
      if (this.isEnderChestOnlyZone(var1.getBlock().getLocation())
         && var1.getPlayer().getGameMode() != GameMode.CREATIVE
         && !this.shardMineBlock.test(var1.getBlock())) {
         var1.setCancelled(true);
      }
   }

   private void queueOpen(Player var1, Location var2) {
      Inventory var3 = var1.getOpenInventory().getTopInventory();
      ExpandedEnderChest.Storage var4 = this.open.get(var1.getUniqueId());
      if (var4 == null || var3 != var4.inventory) {
         if (this.pending.add(var1.getUniqueId())) {
            this.plugin
               .getServer()
               .getScheduler()
               .runTask(
                  this.plugin.suite(),
                  () -> {
                     try {
                        if (!this.stopping && var1.isOnline() && !var1.isDead() && var1.getOpenInventory().getTopInventory() == var3) {
                           ExpandedEnderChest.Storage var4x = this.open.get(var1.getUniqueId());
                           if (var4x != null) {
                              this.flush(var4x);
                           }

                           ExpandedEnderChest.Storage var5 = this.load(var1, var2);
                           if (var1.openInventory(var5.inventory) != null) {
                              this.open.put(var1.getUniqueId(), var5);
                              this.startAnimation(var5);
                           }

                           return;
                        }
                     } catch (RuntimeException var9) {
                        this.plugin.getLogger().log(Level.SEVERE, "Cannot open expanded Ender Chest for " + var1.getUniqueId(), var9);
                        var1.sendMessage(
                           LegacyComponentSerializer.legacyAmpersand()
                              .deserialize(
                                 this.plugin
                                    .getConfig()
                                    .getString("messages.enderchest-open-failed", "&cYour Ender Chest could not be opened. Please contact an administrator.")
                              )
                        );
                        return;
                     } finally {
                        this.pending.remove(var1.getUniqueId());
                     }
                  }
               );
         }
      }
   }

   private void startAnimation(ExpandedEnderChest.Storage var1) {
      Location var2 = var1.animationLocation;
      if (var2 != null && var2.getWorld() != null && var2.getBlock().getType() == Material.ENDER_CHEST) {
         ExpandedEnderChest.ChestPosition var3 = this.position(var2);
         int var4 = this.animationViewers.getOrDefault(var3, 0);
         this.animationViewers.put(var3, var4 + 1);
         var1.animationStarted = true;
         if (var4 == 0 && var2.getBlock().getState() instanceof EnderChest var5) {
            var5.open();
         }
      }
   }

   private void stopAnimation(ExpandedEnderChest.Storage var1) {
      if (var1.animationStarted) {
         var1.animationStarted = false;
         Location var2 = var1.animationLocation;
         if (var2 != null && var2.getWorld() != null) {
            ExpandedEnderChest.ChestPosition var3 = this.position(var2);
            Integer var4 = this.animationViewers.get(var3);
            if (var4 != null) {
               if (var4 > 1) {
                  this.animationViewers.put(var3, var4 - 1);
               } else {
                  this.animationViewers.remove(var3);
                  if (var2.getWorld().isChunkLoaded(var2.getBlockX() >> 4, var2.getBlockZ() >> 4) && var2.getBlock().getState() instanceof EnderChest var5) {
                     var5.close();
                  }
               }
            }
         }
      }
   }

   private ExpandedEnderChest.ChestPosition position(Location var1) {
      return new ExpandedEnderChest.ChestPosition(var1.getWorld().getUID(), var1.getBlockX(), var1.getBlockY(), var1.getBlockZ());
   }

   private void queue(ExpandedEnderChest.Storage var1) {
      if (!this.stopping && !var1.queued) {
         var1.queued = true;
         this.plugin.getServer().getScheduler().runTask(this.plugin.suite(), () -> {
            var1.queued = false;
            if (this.open.get(var1.owner.getUniqueId()) == var1) {
               this.flush(var1);
               if (var1.owner.isOnline() && var1.owner.getOpenInventory().getTopInventory() == var1.inventory) {
                  var1.owner.updateInventory();
               }
            }
         });
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void guardClick(InventoryClickEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof ExpandedEnderChest.Storage var2
         && !var2.owner.getUniqueId().equals(var1.getWhoClicked().getUniqueId())) {
         var1.setCancelled(true);
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void guardDrag(InventoryDragEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof ExpandedEnderChest.Storage var2
         && !var2.owner.getUniqueId().equals(var1.getWhoClicked().getUniqueId())) {
         var1.setCancelled(true);
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void clicked(InventoryClickEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof ExpandedEnderChest.Storage var2) {
         this.queue(var2);
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void dragged(InventoryDragEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof ExpandedEnderChest.Storage var2) {
         this.queue(var2);
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void closed(InventoryCloseEvent var1) {
      if (var1.getInventory().getHolder() instanceof ExpandedEnderChest.Storage var2 && var2.owner.getUniqueId().equals(var1.getPlayer().getUniqueId())) {
         this.flush(var2);
         this.open.remove(var2.owner.getUniqueId(), var2);
         this.stopAnimation(var2);
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void quit(PlayerQuitEvent var1) {
      this.pending.remove(var1.getPlayer().getUniqueId());
      ExpandedEnderChest.Storage var2 = this.open.get(var1.getPlayer().getUniqueId());
      if (var2 != null) {
         this.flush(var2);
         this.open.remove(var1.getPlayer().getUniqueId(), var2);
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void death(PlayerDeathEvent var1) {
      ExpandedEnderChest.Storage var2 = this.open.get(var1.getEntity().getUniqueId());
      if (var2 != null) {
         this.flush(var2);
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void worldSaved(WorldSaveEvent var1) {
      for (ExpandedEnderChest.Storage var3 : new ArrayList<>(this.open.values())) {
         this.flush(var3);
      }
   }

   void stop() {
      this.stopping = true;
      this.pending.clear();

      for (ExpandedEnderChest.Storage var2 : new ArrayList<>(this.open.values())) {
         this.flush(var2);
         var2.owner.closeInventory();
         this.stopAnimation(var2);
      }

      this.open.clear();
      this.animationViewers.clear();
   }

   private record ChestPosition(UUID worldId, int x, int y, int z) {
   }

   static final class Storage implements InventoryHolder {
      final Player owner;
      final Location animationLocation;
      Inventory inventory;
      boolean queued;
      boolean animationStarted;

      Storage(Player var1, Location var2) {
         this.owner = var1;
         this.animationLocation = var2 == null ? null : var2.getBlock().getLocation();
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }
}
