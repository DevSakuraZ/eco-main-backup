import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.Plugin;

final class ShardCrateRewards implements Listener {
   private final IceCurrencies plugin;
   private final Map<Object, ArrayDeque<ShardCrateRewards.Snapshot>> pending = new IdentityHashMap<>();
   private final Map<UUID, Object> pendingRewardMenuOpens = new HashMap<>();
   private Method grantRewardGetter;
   private Method grantPlayerGetter;
   private Method grantedRewardGetter;
   private Method grantedPlayerGetter;
   private Method componentGetter;
   private Method itemsGetter;
   private Method itemStackGetter;
   private Method menuOpenPlayerGetter;
   private Method menuOpenMenuGetter;
   private Method activeMenuGetter;
   private Object menuRegistry;
   private Object itemComponentKey;

   ShardCrateRewards(IceCurrencies var1) {
      this.plugin = var1;
   }

   void register(Plugin var1) {
      try {
         ClassLoader var2 = var1.getClass().getClassLoader();
         Class var3 = Class.forName("su.nightexpress.excellentcrates.api.reward.event.RewardGrantEvent", true, var2);
         Class var4 = Class.forName("su.nightexpress.excellentcrates.api.reward.event.RewardGrantedEvent", true, var2);
         Class var5 = Class.forName("su.nightexpress.excellentcrates.api.reward.Reward", true, var2);
         Class var6 = Class.forName("su.nightexpress.nightcore.api.event.MenuOpenEvent", true, var2);
         Class var7 = Class.forName("su.nightexpress.engine.entity.EntityComponentKey", true, var2);
         Class var8 = Class.forName("su.nightexpress.excellentcrates.api.reward.component.RewardComponentKeys", true, var2);
         Class var9 = Class.forName("su.nightexpress.excellentcrates.api.reward.items.RewardItemsComponent", true, var2);
         Class var10 = Class.forName("su.nightexpress.nightcore.bridge.item.AdaptedItem", true, var2);
         this.menuRegistry = invoke(var1.getClass().getMethod("getMenuRegistry"), var1);
         this.activeMenuGetter = this.menuRegistry.getClass().getMethod("getActiveMenu", Player.class);
         this.grantRewardGetter = var3.getMethod("getReward");
         this.grantPlayerGetter = var3.getMethod("getPlayer");
         this.grantedRewardGetter = var4.getMethod("getReward");
         this.grantedPlayerGetter = var4.getMethod("getPlayer");
         this.componentGetter = var5.getMethod("getComponentOrNull", var7);
         this.itemsGetter = var9.getMethod("getItems");
         this.itemStackGetter = var10.getMethod("getItemStack");
         this.menuOpenPlayerGetter = var6.getMethod("getPlayer");
         this.menuOpenMenuGetter = var6.getMethod("getMenu");
         this.itemComponentKey = var8.getField("ITEMS").get(null);
         this.register(var6.asSubclass(Event.class), EventPriority.LOWEST, true, this::beforeMenuOpen);
         this.register(var3.asSubclass(Event.class), EventPriority.LOWEST, true, this::beforeGrant);
         this.register(var4.asSubclass(Event.class), EventPriority.MONITOR, false, this::afterGrant);
      } catch (ReflectiveOperationException var11) {
         throw new IllegalStateException("ExcellentCrates reward item API is incompatible; Shard crate timers cannot be enabled", var11);
      }
   }

   boolean isRewardMenu(Player var1) {
      Object var2 = invoke(this.activeMenuGetter, this.menuRegistry, var1);
      return var2 == null ? false : isRewardMenuClass(var2.getClass().getName());
   }

   static boolean isRewardMenuClass(String var0) {
      return var0.equals("su.nightexpress.excellentcrates.reward.editor.ui.menu.RewardBrowseMenu")
         || var0.equals("su.nightexpress.excellentcrates.reward.selectable.ui.menu.RewardSelectionMenu")
         || var0.equals("su.nightexpress.excellentcrates.preview.inventory.menu.InventoryPreviewMenu")
         || var0.equals("su.nightexpress.excellentcrates.reward.editor.ui.menu.RewardPreviewMenu")
         || var0.equals("su.nightexpress.excellentcrates.reward.items.editor.ui.menu.RewardItemsMenu");
   }

   boolean consumePendingRewardMenuOpen(Player var1) {
      return this.pendingRewardMenuOpens.remove(var1.getUniqueId()) != null;
   }

   private void beforeMenuOpen(Event var1) {
      Object var2 = invoke(this.menuOpenMenuGetter, var1);
      if (var2 != null && isRewardMenuClass(var2.getClass().getName())) {
         Player var3 = (Player)invoke(this.menuOpenPlayerGetter, var1);
         UUID var4 = var3.getUniqueId();
         Object var5 = new Object();
         this.pendingRewardMenuOpens.put(var4, var5);
         Bukkit.getScheduler().runTask(this.plugin.suite(), () -> this.pendingRewardMenuOpens.remove(var4, var5));
      }
   }

   private void register(Class<? extends Event> var1, EventPriority var2, boolean var3, ShardCrateRewards.EventHandler var4) {
      EventExecutor var5 = (var1x, var2x) -> var4.execute(var2x);
      Bukkit.getPluginManager().registerEvent(var1, this, var2, var5, this.plugin.suite(), var3);
   }

   private void beforeGrant(Event var1) {
      Object var2 = invoke(this.grantRewardGetter, var1);
      Object var3 = invoke(this.componentGetter, var2, this.itemComponentKey);
      if (var3 != null) {
         if (invoke(this.itemsGetter, var3) instanceof Iterable var5) {
            EnumSet var6 = EnumSet.noneOf(ShardItems.Kind.class);

            for (Object var8 : var5) {
               ItemStack var9 = (ItemStack)invoke(this.itemStackGetter, var8);
               ShardItems.Kind var10 = ShardItems.kind(var9);
               if (var10 != null) {
                  var6.add(var10);
               }
            }

            if (!var6.isEmpty()) {
               Player var11 = (Player)invoke(this.grantPlayerGetter, var1);
               ItemStack[] var12 = cloneContents(var11.getInventory().getStorageContents());
               ShardCrateRewards.Snapshot var13 = new ShardCrateRewards.Snapshot(var11, var12, var6);
               this.pending.computeIfAbsent(var2, var0 -> new ArrayDeque<>()).addLast(var13);
               Bukkit.getScheduler().runTask(this.plugin.suite(), () -> this.removePending(var2, var13));
            }
         }
      }
   }

   private void afterGrant(Event var1) {
      Object var2 = invoke(this.grantedRewardGetter, var1);
      ArrayDeque var3 = this.pending.get(var2);
      if (var3 != null) {
         ShardCrateRewards.Snapshot var4 = (ShardCrateRewards.Snapshot)var3.pollLast();
         if (var3.isEmpty()) {
            this.pending.remove(var2);
         }

         Player var5 = (Player)invoke(this.grantedPlayerGetter, var1);
         if (var4 != null && var4.player().getUniqueId().equals(var5.getUniqueId())) {
            ItemStack[] var6 = var5.getInventory().getStorageContents();
            long var7 = System.currentTimeMillis();
            boolean var9 = false;

            for (int var10 = 0; var10 < var6.length; var10++) {
               ItemStack var11 = var6[var10];
               ShardItems.Kind var12 = ShardItems.kind(var11);
               if (var12 != null && var4.kinds().contains(var12)) {
                  ItemStack var13 = var4.contents()[var10];
                  if (var13 == null || ShardItems.kind(var13) != var12 || var11.getAmount() > var13.getAmount()) {
                     var6[var10] = ShardItems.issue(var11, var7);
                     var9 = true;
                  }
               }
            }

            if (var9) {
               var5.getInventory().setStorageContents(var6);
            }
         }
      }
   }

   private void removePending(Object var1, ShardCrateRewards.Snapshot var2) {
      ArrayDeque var3 = this.pending.get(var1);
      if (var3 != null) {
         var3.remove(var2);
         if (var3.isEmpty()) {
            this.pending.remove(var1);
         }
      }
   }

   private static ItemStack[] cloneContents(ItemStack[] var0) {
      ItemStack[] var1 = new ItemStack[var0.length];

      for (int var2 = 0; var2 < var0.length; var2++) {
         var1[var2] = var0[var2] == null ? null : var0[var2].clone();
      }

      return var1;
   }

   private static Object invoke(Method var0, Object var1, Object... var2) {
      try {
         return var0.invoke(var1, var2);
      } catch (ReflectiveOperationException var4) {
         throw new IllegalStateException("ExcellentCrates reward event processing failed", var4);
      }
   }

   @FunctionalInterface
   private interface EventHandler {
      void execute(Event var1);
   }

   private record Snapshot(Player player, ItemStack[] contents, Set<ShardItems.Kind> kinds) {
   }
}
