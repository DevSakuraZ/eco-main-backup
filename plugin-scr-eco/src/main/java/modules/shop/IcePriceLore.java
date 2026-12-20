import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.component.ComponentTypes;
import com.github.retrooper.packetevents.protocol.component.builtin.item.BundleContents;
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemContainerContents;
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemEnchantments;
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemLore;
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemPotionContents;
import com.github.retrooper.packetevents.protocol.item.enchantment.type.EnchantmentType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Client;
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientClickWindow;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientCreativeInventoryAction;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetPlayerInventory;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetSlot;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerWindowItems;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.ShulkerBox;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

final class IcePriceLore implements Listener {
   private final IceCurrencies plugin;
   private final IceSell sell;
   private final Map<UUID, Integer> protectedSlots = new ConcurrentHashMap<>();
   private final Map<UUID, Boolean> cursorOccupied = new ConcurrentHashMap<>();
   private final Set<UUID> cursorRefreshPending = ConcurrentHashMap.newKeySet();
   private final Set<UUID> managerInventories = ConcurrentHashMap.newKeySet();
   private final Set<UUID> sellInventories = ConcurrentHashMap.newKeySet();
   private final Set<UUID> decorated = ConcurrentHashMap.newKeySet();
   private final PacketListenerAbstract listener;
   private BukkitTask cursorRefreshTask;

   IcePriceLore(IceCurrencies var1, IceSell var2) {
      this.plugin = var1;
      this.sell = var2;
      this.listener = new PacketListenerAbstract(PacketListenerPriority.HIGHEST) {
         public void onPacketSend(PacketSendEvent var1) {
            IcePriceLore.this.outgoing(var1);
         }

         public void onPacketReceive(PacketReceiveEvent var1) {
            IcePriceLore.this.incoming(var1);
         }
      };
   }

   void start() {
      this.plugin.getServer().getPluginManager().registerEvents(this, this.plugin.suite());
      PacketEvents.getAPI().getEventManager().registerListener(this.listener);

      for (Player var2 : Bukkit.getOnlinePlayers()) {
         this.remember(var2, var2.getOpenInventory().getTopInventory());
         this.cursorOccupied.put(var2.getUniqueId(), this.hasCursorItem(var2));
      }

      Bukkit.getScheduler().runTaskLater(this.plugin.suite(), () -> {
         for (Player var1 : Bukkit.getOnlinePlayers()) {
            var1.updateInventory();
         }
      }, 1L);
   }

   private boolean hasCursorItem(Player var1) {
      ItemStack var2 = var1.getItemOnCursor();
      return var2 != null && !var2.getType().isAir() && var2.getAmount() > 0;
   }

   private void queueCursorRefresh(Player var1) {
      UUID var2 = var1.getUniqueId();
      this.cursorRefreshPending.add(var2);
      if (this.cursorRefreshTask == null) {
         this.cursorRefreshTask = Bukkit.getScheduler().runTask(this.plugin.suite(), () -> {
            this.cursorRefreshTask = null;

            for (UUID var2x : new HashSet<>(this.cursorRefreshPending)) {
               this.cursorRefreshPending.remove(var2x);
               Player var3 = Bukkit.getPlayer(var2x);
               if (var3 != null) {
                  boolean var4 = this.hasCursorItem(var3);
                  Boolean var5 = this.cursorOccupied.put(var2x, var4);
                  if (var5 == null || var5 != var4) {
                     var3.updateInventory();
                  }
               }
            }
         });
      }
   }

   private void remember(Player var1, Inventory var2) {
      UUID var3 = var1.getUniqueId();
      InventoryHolder var4 = var2.getHolder();
      String var5 = var4 == null ? "" : var4.getClass().getName();
      this.sellInventories.remove(var3);
      if (var4 instanceof ExpandedEnderChest.Storage) {
         this.protectedSlots.remove(var3);
         this.managerInventories.remove(var3);
      } else if (var5.startsWith("SakuraZManager$")) {
         this.protectedSlots.remove(var3);
         this.managerInventories.add(var3);
      } else if (var5.equals("IceSell$Menu")) {
         this.protectedSlots.remove(var3);
         this.managerInventories.remove(var3);
         this.sellInventories.add(var3);
      } else if (var5.startsWith("Ice") && var5.contains("$Menu")) {
         this.managerInventories.remove(var3);
         this.protectedSlots.put(var3, var2.getSize());
      } else if (this.vanillaInventory(var2)) {
         this.managerInventories.remove(var3);
         this.protectedSlots.remove(var3);
      } else {
         this.managerInventories.remove(var3);
         this.protectedSlots.put(var3, var2.getSize());
      }
   }

   private boolean vanillaInventory(Inventory var1) {
      InventoryHolder var2 = var1.getHolder();
      InventoryType var3 = var1.getType();
      if (var3 != InventoryType.PLAYER && var3 != InventoryType.CRAFTING) {
         if (var3 == InventoryType.ENDER_CHEST) {
            return var2 instanceof HumanEntity || var2 == null;
         } else if (var3 == InventoryType.CHEST) {
            return var2 instanceof Chest || var2 instanceof DoubleChest;
         } else {
            return var3 == InventoryType.SHULKER_BOX ? var2 instanceof ShulkerBox : false;
         }
      } else {
         return var2 instanceof HumanEntity || var2 == null;
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void open(InventoryOpenEvent var1) {
      if (var1.getPlayer() instanceof Player var2) {
         this.remember(var2, var1.getInventory());
         this.queueCursorRefresh(var2);
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void click(InventoryClickEvent var1) {
      if (var1.getWhoClicked() instanceof Player var2) {
         this.queueCursorRefresh(var2);
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void drag(InventoryDragEvent var1) {
      if (var1.getWhoClicked() instanceof Player var2) {
         this.queueCursorRefresh(var2);
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void close(InventoryCloseEvent var1) {
      UUID var2 = var1.getPlayer().getUniqueId();
      this.protectedSlots.remove(var2);
      this.managerInventories.remove(var2);
      this.sellInventories.remove(var2);
      if (var1.getPlayer() instanceof Player var3) {
         this.plugin.getServer().getScheduler().runTask(this.plugin.suite(), () -> {
            if (var3.isOnline()) {
               var3.updateInventory();
            }
         });
      }
   }

   @EventHandler
   public void quit(PlayerQuitEvent var1) {
      UUID var2 = var1.getPlayer().getUniqueId();
      this.protectedSlots.remove(var2);
      this.cursorOccupied.remove(var2);
      this.managerInventories.remove(var2);
      this.sellInventories.remove(var2);
      this.decorated.remove(var2);
   }

   private boolean skip(UUID var1, int var2, int var3) {
      if (var2 <= 0) {
         return false;
      }

      if (this.managerInventories.contains(var1)) {
         return true;
      }

      if (this.sellInventories.contains(var1)) {
         return var3 >= 36 && var3 < 45;
      }

      int var4 = this.protectedSlots.getOrDefault(var1, 0);
      return var3 >= 0 && var3 < var4;
   }

   private List<com.github.retrooper.packetevents.protocol.item.ItemStack> contents(com.github.retrooper.packetevents.protocol.item.ItemStack var1) {
      Optional var2 = var1.getComponent(ComponentTypes.CONTAINER);
      if (var2.isPresent()) {
         return ((ItemContainerContents)var2.get()).getItems();
      }

      Optional var3 = var1.getComponent(ComponentTypes.BUNDLE_CONTENTS);
      return var3.isPresent() ? ((BundleContents)var3.get()).getItems() : List.of();
   }

   private List<String> priceVariants(com.github.retrooper.packetevents.protocol.item.ItemStack var1) {
      String var2 = var1.getType().getName().getKey().toUpperCase(Locale.ROOT);
      if (var2.equals("ENCHANTED_BOOK")) {
         Optional var3 = var1.getComponent(ComponentTypes.STORED_ENCHANTMENTS);
         if (var3.isPresent() && !((ItemEnchantments)var3.get()).isEmpty()) {
            return ((ItemEnchantments)var3.get())
               .getEnchantments()
               .entrySet()
               .stream()
               .map(var0 -> "ENCHANTED_BOOK:" + ((EnchantmentType)var0.getKey()).getName().getKey().toUpperCase(Locale.ROOT) + ":" + var0.getValue())
               .toList();
         }
      }

      if (var2.equals("POTION") || var2.equals("SPLASH_POTION") || var2.equals("LINGERING_POTION") || var2.equals("TIPPED_ARROW")) {
         Optional var4 = var1.getComponent(ComponentTypes.POTION_CONTENTS);
         if (var4.isPresent() && ((ItemPotionContents)var4.get()).getPotion() != null) {
            return List.of(SellQuote.potionVariantKey(var2, ((ItemPotionContents)var4.get()).getPotion().getName().getKey()));
         }
      }

      return var2.equals("OMINOUS_BOTTLE")
         ? List.of("OMINOUS_BOTTLE:" + (var1.getComponent(ComponentTypes.OMINOUS_BOTTLE_AMPLIFIER).orElse(0) + 1))
         : List.of();
   }

   com.github.retrooper.packetevents.protocol.item.ItemStack project(com.github.retrooper.packetevents.protocol.item.ItemStack var1, SellTooltip.Rates var2) {
      if (var1 != null && !var1.isEmpty()) {
         try {
            BigDecimal var3 = SellTooltip.total(
               var1,
               var2,
               var0 -> var0.getType().getName().getKey().toUpperCase(Locale.ROOT),
               this::priceVariants,
               var0 -> var0.isEmpty() ? 0 : var0.getAmount(),
               this::contents
            );
            com.github.retrooper.packetevents.protocol.item.ItemStack var4 = var1.copy();
            List var5 = ((ItemLore)var1.getComponentOr(ComponentTypes.LORE, ItemLore.EMPTY)).getLines();
            if (SellTooltip.clean(var5).size() >= 256) {
               return var1;
            }

            ArrayList var6 = new ArrayList<>(SellTooltip.lines(var5, var3, var2.format()));
            Optional var7 = (Optional)var1.getComponents().getPatches().get(ComponentTypes.LORE);
            String var8 = var7 == null ? "default" : (var7.isPresent() ? "present" : "removed");
            Optional var9 = var5.stream().filter(SellTooltip::priceLine).reduce((var0, var1x) -> var1x);
            if (var9.isPresent() && ((Component)var9.get()).insertion().contains("|")) {
               var8 = ((Component)var9.get()).insertion().split("\\|", 2)[1];
            }

            var6.set(var6.size() - 1, ((Component)var6.getLast()).insertion("gpt-smp:sell-value|" + var8));
            var4.setComponent(ComponentTypes.LORE, new ItemLore(var6));
            return var4;
         } catch (IllegalArgumentException var10) {
            return var1;
         }
      } else {
         return var1;
      }
   }

   private void outgoing(PacketSendEvent var1) {
      PacketTypeCommon var2 = var1.getPacketType();
      if (var2 == Server.WINDOW_ITEMS || var2 == Server.SET_SLOT || var2 == Server.SET_PLAYER_INVENTORY || var2 == Server.SET_CURSOR_ITEM) {
         SellTooltip.Rates var3 = this.sell.tooltipRates();
         if (var3.enabled()) {
            UUID var4 = var1.getUser().getUUID();
            if (var4 != null) {
               if (this.plugin.suite().playerSettingEnabled(var4, "visuals.worth-display", true)) {
                  this.decorated.add(var4);
                  if (var2 == Server.WINDOW_ITEMS) {
                     WrapperPlayServerWindowItems var5 = new WrapperPlayServerWindowItems(var1);
                     ArrayList var6 = new ArrayList(var5.getItems());

                     for (int var7 = 0; var7 < var6.size(); var7++) {
                        if (!this.skip(var4, var5.getWindowId(), var7)) {
                           var6.set(var7, this.project((com.github.retrooper.packetevents.protocol.item.ItemStack)var6.get(var7), var3));
                        }
                     }

                     var5.setItems(var6);
                  } else if (var2 == Server.SET_SLOT) {
                     WrapperPlayServerSetSlot var8 = new WrapperPlayServerSetSlot(var1);
                     if (var8.getWindowId() == -1 && var8.getSlot() == -1 || this.skip(var4, var8.getWindowId(), var8.getSlot())) {
                        return;
                     }

                     var8.setItem(this.project(var8.getItem(), var3));
                  } else {
                     if (var2 != Server.SET_PLAYER_INVENTORY) {
                        return;
                     }

                     WrapperPlayServerSetPlayerInventory var9 = new WrapperPlayServerSetPlayerInventory(var1);
                     var9.setStack(this.project(var9.getStack(), var3));
                  }

                  var1.markForReEncode(true);
               }
            }
         }
      }
   }

   com.github.retrooper.packetevents.protocol.item.ItemStack clean(com.github.retrooper.packetevents.protocol.item.ItemStack var1) {
      return this.clean(var1, 0, new int[]{0});
   }

   private com.github.retrooper.packetevents.protocol.item.ItemStack clean(com.github.retrooper.packetevents.protocol.item.ItemStack var1, int var2, int[] var3) {
      if (var2 > 16 || ++var3[0] > 100000) {
         throw new IllegalArgumentException("Container nesting is too large");
      }

      if (var1 != null && !var1.isEmpty()) {
         List var4 = ((ItemLore)var1.getComponentOr(ComponentTypes.LORE, ItemLore.EMPTY)).getLines();
         List var5 = SellTooltip.clean(var4);
         com.github.retrooper.packetevents.protocol.item.ItemStack var6 = var1;
         if (var5.size() != var4.size()) {
            var6 = var1.copy();
            String var7 = var4.stream().filter(SellTooltip::priceLine).reduce((var0, var1x) -> var1x).orElseThrow().insertion();
            if (!var5.isEmpty() || var7.endsWith("|present")) {
               var6.setComponent(ComponentTypes.LORE, new ItemLore(var5));
            } else if (var7.endsWith("|removed")) {
               var6.unsetComponent(ComponentTypes.LORE);
            } else {
               var6.getComponents().getPatches().remove(ComponentTypes.LORE);
            }
         }

         Optional var11 = var1.getComponent(ComponentTypes.CONTAINER);
         if (var11.isPresent()) {
            List var8 = ((ItemContainerContents)var11.get()).getItems();
            List var9 = var8.stream().map(var3x -> this.clean(var3x, var2 + 1, var3)).toList();
            if (IntStream.range(0, var8.size()).anyMatch(var2x -> var8.get(var2x) != var9.get(var2x))) {
               if (var6 == var1) {
                  var6 = var1.copy();
               }

               var6.setComponent(ComponentTypes.CONTAINER, new ItemContainerContents(var9));
            }
         }

         Optional var12 = var1.getComponent(ComponentTypes.BUNDLE_CONTENTS);
         if (var12.isPresent()) {
            List var13 = ((BundleContents)var12.get()).getItems();
            List var10 = var13.stream().map(var3x -> this.clean(var3x, var2 + 1, var3)).toList();
            if (IntStream.range(0, var13.size()).anyMatch(var2x -> var13.get(var2x) != var10.get(var2x))) {
               if (var6 == var1) {
                  var6 = var1.copy();
               }

               var6.setComponent(ComponentTypes.BUNDLE_CONTENTS, new BundleContents(var10));
            }
         }

         return var6;
      } else {
         return var1;
      }
   }

   private void incoming(PacketReceiveEvent var1) {
      UUID var2 = var1.getUser().getUUID();
      if (var2 != null && this.decorated.contains(var2)) {
         if (var1.getPacketType() == Client.CREATIVE_INVENTORY_ACTION) {
            WrapperPlayClientCreativeInventoryAction var3 = new WrapperPlayClientCreativeInventoryAction(var1);

            try {
               var3.setItemStack(this.clean(var3.getItemStack()));
               var1.markForReEncode(true);
            } catch (IllegalArgumentException var6) {
               var1.setCancelled(true);
            }
         } else if (var1.getPacketType() == Client.CLICK_WINDOW) {
            WrapperPlayClientClickWindow var7 = new WrapperPlayClientClickWindow(var1);

            try {
               if (var1.getUser().getClientVersion().isNewerThanOrEquals(ClientVersion.V_1_21_5)) {
                  return;
               }

               this.cleanClick(var7);
               var1.markForReEncode(true);
            } catch (IllegalArgumentException var5) {
               var1.setCancelled(true);
            }
         }
      }
   }

   void cleanClick(WrapperPlayClientClickWindow var1) {
      var1.getSlots().ifPresent(var2 -> {
         HashMap var3 = new HashMap();
         var2.forEach((var2x, var3x) -> var3.put(var2x, this.clean(var3x)));
         var1.setSlots(var3);
      });
      var1.setCarriedItemStack(this.clean(var1.getCarriedItemStack()));
   }

   void stop() {
      if (this.cursorRefreshTask != null) {
         this.cursorRefreshTask.cancel();
         this.cursorRefreshTask = null;
      }

      this.cursorRefreshPending.clear();
      PacketEvents.getAPI().getEventManager().unregisterListener(this.listener);
      HandlerList.unregisterAll(this);
      this.protectedSlots.clear();
      this.cursorOccupied.clear();
      this.managerInventories.clear();
      this.sellInventories.clear();
      this.decorated.clear();

      for (Player var2 : Bukkit.getOnlinePlayers()) {
         var2.updateInventory();
      }
   }
}
