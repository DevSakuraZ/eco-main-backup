import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

final class GuideMenus implements CommandExecutor, Listener {
   private final SakuraZSuiteModule plugin;

   GuideMenus(SakuraZSuiteModule var1) {
      this.plugin = var1;
   }

   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var1 instanceof Player var5) {
         this.open(var5, var2.getName().equalsIgnoreCase("rules") ? "rules" : "guide");
         return true;
      } else {
         var1.sendMessage(
            CurrencyMessages.format(this.plugin.getConfig().getString("guide.messages.player-only", "Only players can open this menu."), "", "", "", "")
         );
         return true;
      }
   }

   private void open(Player var1, String var2) {
      String var3 = var2 + ".menu";
      ConfigurationSection var4 = this.plugin.getConfig().getConfigurationSection(var3);
      if (var4 == null) {
         throw new IllegalStateException("Missing menu configuration: " + var3);
      }

      int var5 = var4.getInt("size", 27);
      if (var5 >= 9 && var5 <= 54 && var5 % 9 == 0) {
         ConfigurationSection var6 = var4.getConfigurationSection("items");
         if (var6 == null) {
            throw new IllegalArgumentException("Missing menu items at " + var3 + ".items");
         }

         HashMap var7 = new HashMap();
         GuideMenus.GuideHolder var8 = new GuideMenus.GuideHolder(var7);
         Inventory var9 = Bukkit.createInventory(var8, var5, this.color(var4.getString("title", var2)));
         HashSet var10 = new HashSet();

         for (String var12 : var6.getKeys(false)) {
            ConfigurationSection var13 = var6.getConfigurationSection(var12);
            if (var13 == null) {
               throw new IllegalArgumentException("Invalid menu item at " + var3 + ".items." + var12);
            }

            int var14 = var13.getInt("slot", -1);
            if (var14 >= 0 && var14 < var5 && var10.add(var14)) {
               Material var15 = Material.matchMaterial(var13.getString("material", ""));
               if (var15 != null && !var15.isAir() && var15.isItem()) {
                  ItemStack var16 = new ItemStack(var15);
                  ItemMeta var17 = var16.getItemMeta();
                  var17.setDisplayName(this.color(var13.getString("name", var12)));
                  var17.setLore(SuiteText.formatLore(var13.getStringList("lore"), this::color));
                  var16.setItemMeta(var17);
                  var9.setItem(var14, var16);
                  String var18 = var13.getString("action", "");
                  if (!var18.isBlank()) {
                     var7.put(var14, var18);
                  }
                  continue;
               }

               throw new IllegalArgumentException("Invalid menu item material at " + var3 + ".items." + var12 + ".material");
            }

            throw new IllegalArgumentException("Invalid or duplicate menu slot at " + var3 + ".items." + var12 + ".slot");
         }

         var8.inventory = var9;
         var1.openInventory(var9);
      } else {
         throw new IllegalArgumentException("Invalid menu size at " + var3 + ".size");
      }
   }

   private String color(String var1) {
      return CurrencyMessages.format(var1, "", "", "", "");
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
   public void click(InventoryClickEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof GuideMenus.GuideHolder var2) {
         boolean var6 = var1.isCancelled();
         var1.setCancelled(true);
         if (!var6 && var1.getWhoClicked() instanceof Player var4) {
            int var7 = var1.getRawSlot();
            if (var7 >= 0 && var7 < var2.inventory.getSize()) {
               if ("rules".equalsIgnoreCase(var2.actions.get(var7))) {
                  this.open(var4, "rules");
               }
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
   public void drag(InventoryDragEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof GuideMenus.GuideHolder) {
         var1.setCancelled(true);
      }
   }

   private static final class GuideHolder implements InventoryHolder {
      private final Map<Integer, String> actions;
      private Inventory inventory;

      GuideHolder(Map<Integer, String> var1) {
         this.actions = var1;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }
}
