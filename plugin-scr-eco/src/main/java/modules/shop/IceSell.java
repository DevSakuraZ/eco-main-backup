import java.math.BigDecimal;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryCloseEvent.Reason;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

public final class IceSell implements Listener, CommandExecutor, TabCompleter {
   static final int GUI_SIZE = 45;
   static final int CONTROL_SLOTS = 9;
   static final int DEPOSIT_SLOTS = 36;
   static final int CONTROL_START = 36;
   static final int CONFIRM_SLOT = 44;
   private final IceCurrencies plugin;
   private volatile IceSell.Settings settings;

   IceSell(IceCurrencies var1) {
      this.plugin = var1;
      this.load();
   }

   SellTooltip.Rates tooltipRates() {
      IceSell.Settings var1 = this.settings;
      return new SellTooltip.Rates(
         var1.prices,
         var1.config.getBoolean("include-container-contents", true),
         var1.config.getBoolean("price-lore.enabled", true),
         var1.config.getString("price-lore.format", "&a$ &f{amount}")
      );
   }

   BigDecimal priceItems(ItemStack[] var1) {
      return SellQuote.total(var1, this.settings.prices, this.settings.config.getBoolean("include-container-contents", true)).amount();
   }

   BigDecimal spawnerSalePrice(Material var1) {
      return this.settings.prices.get(var1.name());
   }

   boolean updatePrice(Material var1, BigDecimal var2) {
      if (var1 != null && var2 != null && var2.signum() > 0 && var2.scale() <= 2) {
         IceSell.Settings var3 = this.settings;
         BigDecimal var4 = var3.prices.get(var1.name());
         if (var4 != null && var4.compareTo(var2) == 0) {
            return false;
         }

         YamlConfiguration var5 = CurrencyConfig.load(this.plugin, "Sell");
         var5.set("prices." + var1.name(), var2.toPlainString());
         this.plugin.saveModuleConfiguration("Sell", var5);
         HashMap var6 = new HashMap<>(var3.prices);
         var6.put(var1.name(), var2);
         IceSell.Settings var7 = new IceSell.Settings(var5, Map.copyOf(var6));
         this.settings = var7;

         for (Player var9 : Bukkit.getOnlinePlayers()) {
            if (var9.getOpenInventory().getTopInventory().getHolder() instanceof IceSell.Menu var10) {
               var10.settings = var7;
            }

            var9.updateInventory();
         }

         return true;
      } else {
         throw new IllegalArgumentException("Sell price must be positive with at most two decimals.");
      }
   }

   boolean sellContainer(Player var1, Inventory var2) {
      IceSell.Settings var3 = this.settings;
      ItemStack[] var4 = Arrays.stream(var2.getContents()).map(var0 -> var0 == null ? null : var0.clone()).toArray(ItemStack[]::new);

      try {
         SellQuote.Quote var5 = SellQuote.total(var4, var3.prices, var3.config.getBoolean("include-container-contents", true));
         if (var5.count() == 0) {
            var1.sendActionBar(this.color(var3.config.getString("messages.axe-empty", "&cThis chest is empty.")));
            return false;
         }

         this.plugin.creditSale(var1.getUniqueId(), var5.amount(), var2::clear, () -> var2.setContents(var4));
         String var6 = this.color(var3.config.getString("messages.axe-sold", "&a$ &f{amount}").replace("{amount}", CompactAmount.format(var5.amount())));

         try {
            var1.sendMessage(var6);
            var1.sendActionBar(var6);
         } catch (RuntimeException var8) {
            this.plugin.getLogger().warning("Sell Axe feedback failed: " + var8.getMessage());
         }

         return true;
      } catch (Exception var9) {
         var1.sendActionBar(this.color(var3.config.getString("messages.axe-failed", "&cSale failed. Your items and balance are unchanged.")));
         this.plugin.getLogger().log(Level.SEVERE, "Chest sale failed; transaction rolled back", var9);
         return false;
      }
   }

   private String color(String var1) {
      return CurrencyMessages.format(var1, "", "Money", "", "sell");
   }

   private void load() {
      try {
         YamlConfiguration var1 = CurrencyConfig.load(this.plugin, "Sell");
         YamlConfiguration var2 = CurrencyConfig.load(this.plugin, "Shop");
         boolean var3 = false;
         HashMap var4 = new HashMap();
         ConfigurationSection var5 = var1.getConfigurationSection("prices");
         if (var5 != null) {
            for (String var7 : var5.getKeys(false)) {
               String var8 = String.valueOf(var5.get(var7));
               BigDecimal var9 = new BigDecimal(var8);
               if (var9.signum() <= 0 || var9.scale() > 2) {
                  throw new IllegalArgumentException("Sell prices must be positive with at most two decimals: " + var7);
               }

               var4.put(var7, var9);
            }
         }

         for (Material var17 : Material.values()) {
            if (!var17.isLegacy() && var17.isItem() && !var17.isAir()) {
               String var10 = var17.name();
               String var11 = "prices." + var10;
               if (!var4.containsKey(var10)) {
                  BigDecimal var12 = SellDefaults.price(var10, var2);
                  var1.set(var11, var12.toPlainString());
                  var4.put(var10, var12);
                  var3 = true;
               }
            }
         }

         Material.valueOf(var1.getString("menu.filler.material", "GRAY_STAINED_GLASS_PANE"));
         Material.valueOf(var1.getString("menu.confirm.material", "LIME_STAINED_GLASS_PANE"));
         if (var3) {
            this.plugin.saveModuleConfiguration("Sell", var1);
         }

         this.settings = new IceSell.Settings(var1, Map.copyOf(var4));
         this.plugin.getLogger().info("Sell GUI ready: " + var4.size() + " item prices.");
      } catch (Exception var13) {
         throw new IllegalArgumentException("Cannot load sell configuration", var13);
      }
   }

   void reloadConfiguration() {
      this.load();

      for (Player var2 : Bukkit.getOnlinePlayers()) {
         var2.updateInventory();
      }
   }

   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var4.length != 0) {
         var1.sendMessage(this.color(this.settings.config.getString("messages.usage", "&cUsage: /sell")));
         return true;
      } else if (!(var1 instanceof Player var5)) {
         var1.sendMessage(this.color(this.settings.config.getString("messages.player-only", "&cOnly players can open the sell menu.")));
         return true;
      } else {
         IceSell.Menu var6 = new IceSell.Menu(var5.getUniqueId(), this.settings);
         var6.inventory = Bukkit.createInventory(var6, 45, this.color(this.settings.config.getString("menu.title", "Sell")));

         for (int var7 = 36; var7 < 44; var7++) {
            var6.inventory.setItem(var7, this.button(this.settings.config, "menu.filler", "GRAY_STAINED_GLASS_PANE", " "));
         }

         var6.inventory.setItem(44, this.button(this.settings.config, "menu.confirm", "LIME_STAINED_GLASS_PANE", "&aSell Items"));
         var5.openInventory(var6.inventory);
         return true;
      }
   }

   public List<String> onTabComplete(CommandSender var1, Command var2, String var3, String[] var4) {
      return List.of();
   }

   private ItemStack button(YamlConfiguration var1, String var2, String var3, String var4) {
      ItemStack var5 = new ItemStack(Material.valueOf(var1.getString(var2 + ".material", var3)));
      ItemMeta var6 = var5.getItemMeta();
      var6.setDisplayName(this.color(var1.getString(var2 + ".name", var4)));
      var6.setLore(SuiteText.formatLore(var1.getStringList(var2 + ".lore"), this::color));
      var5.setItemMeta(var6);
      return var5;
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
   public void click(InventoryClickEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof IceSell.Menu var2) {
         if (var1.getWhoClicked() instanceof Player var9 && var2.owner.equals(var9.getUniqueId()) && !var2.closed && !var2.settling) {
            int var10 = var1.getRawSlot();
            if (var10 >= 36 && var10 < 45) {
               boolean var11 = var1.isCancelled();
               var1.setCancelled(true);
               if (!var11 && var10 == 44 && (var1.getClick() == ClickType.LEFT || var1.getClick() == ClickType.RIGHT)) {
                  this.plugin.getServer().getScheduler().runTask(this.plugin.suite(), () -> {
                     if (var9.isOnline() && var9.getOpenInventory().getTopInventory() == var2.inventory && !var2.closed) {
                        this.settle(var9, var2);
                     }
                  });
               }
            } else if (var1.getAction() == InventoryAction.COLLECT_TO_CURSOR || var1.getClick() == ClickType.MIDDLE) {
               var1.setCancelled(true);
            } else if (!var1.isCancelled()) {
               if (var1.isShiftClick() && var10 >= 45) {
                  var1.setCancelled(true);
                  ItemStack var5 = var1.getCurrentItem();
                  if (var5 == null || ShopInventory.isAir(var5)) {
                     return;
                  }

                  ItemStack[] var6 = this.deposit(var2);

                  for (int var7 = var5.getAmount(); var7 > 0; var7--) {
                     ItemStack[] var8 = ShopInventory.fit(var6, var5, var7);
                     if (var8 != null) {
                        this.put(var2, var8);
                        var5.setAmount(var5.getAmount() - var7);
                        var1.setCurrentItem(var5.getAmount() == 0 ? null : var5);
                        break;
                     }
                  }
               }
            }
         } else {
            var1.setCancelled(true);
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
   public void drag(InventoryDragEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof IceSell.Menu var2
         && (var2.closed || var2.settling || var1.getRawSlots().stream().anyMatch(var0 -> var0 >= 36 && var0 < 45))) {
         var1.setCancelled(true);
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
   public void syncCancelledClick(InventoryClickEvent var1) {
      if (var1.isCancelled() && var1.getView().getTopInventory().getHolder() instanceof IceSell.Menu var2 && var1.getWhoClicked() instanceof Player var3) {
         this.resync(var3, var2);
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
   public void syncCancelledDrag(InventoryDragEvent var1) {
      if (var1.isCancelled() && var1.getView().getTopInventory().getHolder() instanceof IceSell.Menu var2 && var1.getWhoClicked() instanceof Player var3) {
         this.resync(var3, var2);
      }
   }

   private void resync(Player var1, IceSell.Menu var2) {
      if (!var2.syncQueued) {
         var2.syncQueued = true;
         this.plugin.getServer().getScheduler().runTask(this.plugin.suite(), () -> {
            var2.syncQueued = false;
            if (var1.isOnline() && var1.getOpenInventory().getTopInventory() == var2.inventory) {
               var1.updateInventory();
            }
         });
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void close(InventoryCloseEvent var1) {
      if (var1.getInventory().getHolder() instanceof IceSell.Menu var2 && !var2.closed && var1.getPlayer() instanceof Player var3) {
         var2.closed = true;
         if (var1.getReason() == Reason.DISCONNECT && this.plugin.inCombat(var3)) {
            this.returnItems(var3, var2);
         } else {
            if (!this.settle(var3, var2)) {
               this.returnItems(var3, var2);
            }
         }
      }
   }

   private ItemStack[] deposit(IceSell.Menu var1) {
      ItemStack[] var2 = new ItemStack[36];

      for (int var3 = 0; var3 < 36; var3++) {
         ItemStack var4 = var1.inventory.getItem(var3);
         var2[var3] = var4 == null ? null : var4.clone();
      }

      return var2;
   }

   private void put(IceSell.Menu var1, ItemStack[] var2) {
      for (int var3 = 0; var3 < 36; var3++) {
         var1.inventory.setItem(var3, var2[var3]);
      }
   }

   private boolean settle(Player var1, IceSell.Menu var2) {
      if (var2.settling) {
         return false;
      }

      var2.settling = true;

      try {
         ItemStack[] var3 = this.deposit(var2);
         SellQuote.Quote var4 = SellQuote.total(var3, var2.settings.prices, var2.settings.config.getBoolean("include-container-contents", true));
         if (var4.count() == 0) {
            return true;
         }

         this.plugin.creditSellMenuSale(var1.getUniqueId(), var4.amount(), () -> this.put(var2, new ItemStack[36]), () -> this.put(var2, var3));
         String var5 = var2.settings
            .config
            .getString("messages.sold-actionbar", "&aSold {count} items for &f${amount}")
            .replace("{count}", String.valueOf(var4.count()))
            .replace("{amount}", CompactAmount.format(var4.amount()))
            .replace("{amount_raw}", var4.amount().stripTrailingZeros().toPlainString());

         try {
            var1.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(this.color(var5)));
         } catch (RuntimeException var11) {
            this.plugin.getLogger().warning("Could not send sell actionbar: " + var11.getMessage());
         }

         this.saleSound(var1, var2.settings.config);
         return true;
      } catch (Exception var12) {
         var1.sendMessage(this.color(var2.settings.config.getString("messages.failed", "&cSale failed. Your items and balance are unchanged.")));
         this.plugin.getLogger().log(Level.SEVERE, "Sale failed; items and balance restored", var12);
         return false;
      } finally {
         var2.settling = false;
      }
   }

   private void saleSound(Player var1, YamlConfiguration var2) {
      if (var1.isOnline() && var2.getBoolean("sounds.sale-success.enabled", true)) {
         String var3 = var2.getString("sounds.sale-success.sound", "entity.arrow.hit_player");
         if (!var3.isBlank()) {
            float var4 = (float)var2.getDouble("sounds.sale-success.volume", 1.0);
            float var5 = (float)var2.getDouble("sounds.sale-success.pitch", 1.0);
            if (Float.isFinite(var4) && !(var4 < 0.0F) && Float.isFinite(var5) && !(var5 <= 0.0F)) {
               try {
                  var1.playSound(var1.getLocation(), var3, var4, var5);
               } catch (RuntimeException var7) {
                  this.plugin.getLogger().warning("Could not play sell sound: " + var7.getMessage());
               }
            } else {
               this.plugin.getLogger().warning("Invalid sell sound volume/pitch");
            }
         }
      }
   }

   private void returnItems(Player var1, IceSell.Menu var2) {
      ItemStack[] var3 = this.deposit(var2);
      this.put(var2, new ItemStack[36]);

      for (ItemStack var7 : var3) {
         if (var7 != null && !ShopInventory.isAir(var7)) {
            for (ItemStack var9 : var1.getInventory().addItem(new ItemStack[]{var7}).values()) {
               var1.getWorld().dropItemNaturally(var1.getLocation(), var9);
            }
         }
      }
   }

   @EventHandler
   public void death(PlayerDeathEvent var1) {
      Player var2 = var1.getEntity();
      if (var2.getOpenInventory().getTopInventory().getHolder() instanceof IceSell.Menu var3 && !var3.closed) {
         var3.closed = true;
         if (var1.getKeepInventory()) {
            this.returnItems(var2, var3);
         } else {
            for (ItemStack var7 : this.deposit(var3)) {
               if (var7 != null && !ShopInventory.isAir(var7)) {
                  var1.getDrops().add(var7);
               }
            }

            this.put(var3, new ItemStack[36]);
         }
      }
   }

   void prepareCombatLogout(Player var1) {
      if (var1.getOpenInventory().getTopInventory().getHolder() instanceof IceSell.Menu var2 && !var2.closed) {
         var2.closed = true;
         this.returnItems(var1, var2);
         var1.closeInventory();
      }
   }

   void shutdown() {
      for (Player var2 : this.plugin.getServer().getOnlinePlayers()) {
         if (var2.getOpenInventory().getTopInventory().getHolder() instanceof IceSell.Menu var3) {
            if (!var3.closed) {
               var3.closed = true;
               if (!this.settle(var2, var3)) {
                  this.returnItems(var2, var3);
               }
            }

            var2.closeInventory();
         }
      }
   }

   static final class Menu implements InventoryHolder {
      final UUID owner;
      IceSell.Settings settings;
      Inventory inventory;
      boolean settling;
      boolean closed;
      boolean syncQueued;

      Menu(UUID var1, IceSell.Settings var2) {
         this.owner = var1;
         this.settings = var2;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private record Settings(YamlConfiguration config, Map<String, BigDecimal> prices) {
   }
}
