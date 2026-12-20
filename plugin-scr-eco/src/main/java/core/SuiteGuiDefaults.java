import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

public final class SuiteGuiDefaults implements Listener {
   private final Plugin plugin;

   public SuiteGuiDefaults(Plugin var1) {
      this.plugin = var1;
      var1.getServer().getPluginManager().registerEvents(this, var1);
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onInventoryOpen(InventoryOpenEvent var1) {
      Inventory var2 = var1.getInventory();
      if (this.isSuiteInventory(var2)) {
         this.normalize(var2);
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void onInventoryClick(InventoryClickEvent var1) {
      Inventory var2 = var1.getView().getTopInventory();
      if (this.isSuiteInventory(var2)) {
         HumanEntity var3 = var1.getWhoClicked();
         this.plugin.getServer().getScheduler().runTask(this.plugin, () -> {
            if (var3 instanceof Player var3x && var3x.isOnline() && var3x.getOpenInventory().getTopInventory() == var2) {
               this.normalize(var2);
            }
         });
      }
   }

   private boolean isSuiteInventory(Inventory var1) {
      InventoryHolder var2 = var1.getHolder();
      return var2 != null && var2.getClass().getClassLoader() == this.plugin.getClass().getClassLoader();
   }

   private void normalize(Inventory var1) {
      for (int var2 = 0; var2 < var1.getSize(); var2++) {
         ItemStack var3 = var1.getItem(var2);
         if (var3 != null && var3.hasItemMeta()) {
            ItemMeta var4 = var3.getItemMeta();
            boolean var5 = false;
            Component var6 = var4.displayName();
            if (var6 != null) {
               Component var7 = this.nonItalic(var6);
               if (!var7.equals(var6)) {
                  var4.displayName(var7);
                  var5 = true;
               }
            }

            List var13 = var4.lore();
            if (var13 != null) {
               ArrayList var8 = new ArrayList(var13.size());
               boolean var9 = false;

               for (Component var11 : var13) {
                  Component var12 = this.nonItalic(var11);
                  var8.add(var12);
                  var9 |= !var12.equals(var11);
               }

               if (var9) {
                  var4.lore(var8);
                  var5 = true;
               }
            }

            if (var5) {
               var3.setItemMeta(var4);
               var1.setItem(var2, var3);
            }
         }
      }
   }

   private Component nonItalic(Component var1) {
      List var2 = var1.children().stream().map(this::nonItalic).toList();
      return var1.children(var2).decoration(TextDecoration.ITALIC, false);
   }
}
