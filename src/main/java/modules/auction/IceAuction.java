import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.ShulkerBox;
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
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.InventoryCloseEvent.Reason;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;

public final class IceAuction implements Listener, CommandExecutor, TabCompleter {
   private final IceCurrencies plugin;
   private final AuctionNotifications saleNotices = new AuctionNotifications();
   private boolean stopping;
   final AuctionBook<ItemStack> book = new AuctionBook<>();
   private YamlConfiguration config;
   private long lifetime;
   private long retention;
   private int limit;
   private final Map<UUID, UUID> searches = new ConcurrentHashMap<>();

   IceAuction(IceCurrencies var1, YamlConfiguration var2) {
      this.plugin = var1;
      this.load();
      ConfigurationSection var3 = var2.getConfigurationSection("_auction.entries");
      if (var3 != null) {
         for (String var5 : var3.getKeys(false)) {
            ConfigurationSection var6 = var3.getConfigurationSection(var5);
            ItemStack var7 = var6.getItemStack("item");
            BigDecimal var8 = new BigDecimal(var6.getString("price"));
            if (var7 == null || ShopInventory.isAir(var7) || var7.getAmount() < 1 || var8.signum() <= 0 || var8.scale() > 2) {
               throw new IllegalStateException("Invalid auction entry " + var5);
            }

            AuctionBook.Entry var9 = new AuctionBook.Entry<>(
               UUID.fromString(var5),
               UUID.fromString(var6.getString("owner")),
               var6.getString("owner-name", "Player"),
               var7.clone(),
               var8,
               var6.getLong("listed"),
               var6.getLong("expires"),
               var6.getLong("collect-until"),
               var6.getBoolean("active")
            );
            this.book.entries.put(var9.id(), var9);
         }
      }
   }

   void start() {
      this.plugin.getServer().getScheduler().runTaskTimer(this.plugin.suite(), () -> {
         this.sweep();

         for (Player var2 : this.plugin.getServer().getOnlinePlayers()) {
            if (var2.getOpenInventory().getTopInventory().getHolder() instanceof IceAuction.Menu var3) {
               this.render(var2, var3);
            }
         }
      }, 100L, 100L);
   }

   private void load() {
      try {
         YamlConfiguration var1 = CurrencyConfig.load(this.plugin, "AuctionHouse");
         long var2 = var1.getLong("listing-hours", 24L);
         long var4 = var1.getLong("collection-days", 90L);
         int var6 = var1.getInt("max-active-listings", 18);
         if (var2 >= 1L && var2 <= 8760L && var4 >= 1L && var4 <= 3650L && var6 >= 1 && var6 <= 1000) {
            this.lifetime = Math.multiplyExact(var2, 3600000L);
            this.retention = Math.multiplyExact(var4, 86400000L);
            this.limit = var6;
            this.config = var1;
         } else {
            throw new IllegalArgumentException("Invalid auction duration/limit");
         }
      } catch (Exception var7) {
         throw new IllegalArgumentException("Invalid auction.yml", var7);
      }
   }

   void write(YamlConfiguration var1) {
      var1.set("_auction.version", 1);

      for (AuctionBook.Entry var3 : this.book.entries.values()) {
         String var4 = "_auction.entries." + var3.id() + ".";
         var1.set(var4 + "owner", var3.owner().toString());
         var1.set(var4 + "owner-name", var3.ownerName());
         var1.set(var4 + "item", var3.item());
         var1.set(var4 + "price", var3.price().toPlainString());
         var1.set(var4 + "listed", var3.listed());
         var1.set(var4 + "expires", var3.expires());
         var1.set(var4 + "collect-until", var3.collectUntil());
         var1.set(var4 + "active", var3.active());
      }
   }

   void reloadConfiguration() {
      this.load();
   }

   private int rankSlots(Player var1) {
      return var1.hasPermission("auctionhouse.auction++") ? 45 : (var1.hasPermission("auctionhouse.auction+") ? 27 : 18);
   }

   private int listingLimit(Player var1) {
      return Math.max(this.limit, this.rankSlots(var1));
   }

   private int ownItemsSlots(Player var1) {
      return this.rankSlots(var1);
   }

   private ItemStack lockedSlot(int var1) {
      String var2 = var1 < 27 ? this.gui("rank.auction-plus") : this.gui("rank.auction-double-plus");
      return this.button(Material.RED_STAINED_GLASS_PANE, this.gui("locked-name"), List.of(this.gui("locked-lore").replace("{rank}", var2)));
   }

   private String color(String var1) {
      return CurrencyMessages.format(var1, "", this.plugin.currencyLabel(0, false), "", "ah");
   }

   private String gui(String var1) {
      return this.color(this.config.getString("gui." + var1, var1));
   }

   private void message(Player var1, String var2, boolean var3, String... var4) {
      String var5 = this.config.getString("messages." + var2, "&cAuction action failed.");

      for (byte var6 = 0; var6 + 1 < var4.length; var6 += 2) {
         var5 = var5.replace("{" + var4[var6] + "}", var4[var6 + 1]);
      }

      String var7 = this.color(var5);
      if (var2.equals("sold")) {
         this.saleNotices.sold(var1.getUniqueId(), this.menuOpen(var1), var7, var1::sendMessage, var2x -> this.actionbar(var1, var2x));
      } else {
         if (var3) {
            var1.sendMessage(var7);
         } else {
            this.actionbar(var1, var7);
         }
      }
   }

   private void broadcastListing(Player var1, ItemStack var2, BigDecimal var3) {
      String var4 = this.config
         .getString("messages.broadcast-listed", "&e{player} listed {count} {item} for &a${price} &ein the Auction House.")
         .replace("{player}", var1.getName())
         .replace("{count}", String.valueOf(var2.getAmount()))
         .replace("{item}", this.itemName(var2))
         .replace("{price}", CompactAmount.format(var3));
      String var5 = this.color(var4);

      for (Player var7 : this.plugin.getServer().getOnlinePlayers()) {
         if (!var7.getUniqueId().equals(var1.getUniqueId())) {
            try {
               var7.playSound(var7.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0F, 1.0F);
            } catch (RuntimeException var9) {
               this.plugin.getLogger().log(Level.WARNING, "Could not play Auction listing sound for " + var7.getName(), var9);
            }
         }

         if (this.plugin.suite.playerSettingEnabled(var7.getUniqueId(), "notifications.auction-alerts", true)
            && this.plugin.suite.canReceiveFriendTransactions(var7.getUniqueId(), var1.getUniqueId())) {
            var7.sendMessage(var5);
         }
      }
   }

   private void actionbar(Player var1, String var2) {
      var1.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(var2));
   }

   private boolean menuOpen(Player var1) {
      InventoryType var2 = var1.getOpenInventory().getType();
      return var2 != InventoryType.CRAFTING && var2 != InventoryType.CREATIVE;
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void saleReceiptAfterClose(InventoryCloseEvent var1) {
      if (!this.stopping && this.plugin.isEnabled() && var1.getPlayer() instanceof Player var2) {
         this.plugin.getServer().getScheduler().runTask(this.plugin.suite(), () -> {
            if (!this.stopping && var2.isOnline()) {
               this.saleNotices.afterClose(var2.getUniqueId(), this.menuOpen(var2), var2x -> this.actionbar(var2, var2x));
            }
         });
      }
   }

   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var1 instanceof Player var5) {
         if (!var5.hasPermission("icecurrencies.auction")) {
            this.message(var5, "no-permission", false);
            return true;
         }

         if (var4.length == 0) {
            this.sweep();
            this.open(var5, new IceAuction.Menu(var5.getUniqueId()));
            return true;
         }

         if (var4[0].equalsIgnoreCase("sell")) {
            if (var4.length != 2) {
               this.message(var5, "usage", false);
               return true;
            } else {
               this.list(var5, var4[1]);
               return true;
            }
         } else {
            IceAuction.Menu var6 = new IceAuction.Menu(var5.getUniqueId());
            var6.query = String.join(" ", var4).strip();
            if (var6.query.length() > 80) {
               this.message(var5, "search-too-long", false);
               return true;
            } else {
               this.sweep();
               this.open(var5, var6);
               return true;
            }
         }
      } else {
         var1.sendMessage(this.color(this.config.getString("messages.player-only", "Auction House is available in-game.")));
         return true;
      }
   }

   public List<String> onTabComplete(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var4.length == 1) {
         return List.of("sell").stream().filter(var1x -> var1x.startsWith(var4[0].toLowerCase(Locale.ROOT))).toList();
      } else {
         return var4.length == 2 && var4[0].equalsIgnoreCase("sell")
            ? List.of("1k", "10k", "50k", "10m", "100b").stream().filter(var1x -> var1x.startsWith(var4[1].toLowerCase(Locale.ROOT))).toList()
            : List.of();
      }
   }

   private void sweep() {
      long var1 = System.currentTimeMillis();
      List var3 = this.expiredShardIds(var1);
      if (this.book.needsSweep(var1) || !var3.isEmpty()) {
         try {
            this.plugin.auctionCommit(() -> {
               this.book.sweep(var1, this.retention);
               var3.forEach(this.book.entries::remove);
            });
         } catch (Exception var5) {
            this.plugin.getLogger().log(Level.WARNING, "Cannot save auction expiration", var5);
         }
      }
   }

   List<UUID> expiredShardIds(long var1) {
      return this.book.entries.values().stream().filter(var2 -> ShardItems.expired(var2.item(), var1)).map(AuctionBook.Entry::id).toList();
   }

   private void list(Player var1, String var2) {
      BigDecimal var3;
      try {
         var3 = PaymentTransfer.parse(var2, 0);
      } catch (IllegalArgumentException var14) {
         this.message(var1, "invalid-price", false);
         return;
      }

      this.sweep();
      long var4 = System.currentTimeMillis();
      int var6 = this.listingLimit(var1);
      if (this.book.activeCount(var1.getUniqueId(), var4) >= var6) {
         this.message(var1, "listing-limit", false, "limit", String.valueOf(var6));
      } else {
         int var7 = var1.getInventory().getHeldItemSlot();
         ItemStack var8 = var1.getInventory().getItem(var7);
         if (var8 == null || ShopInventory.isAir(var8) || var8.getAmount() < 1) {
            this.message(var1, "empty-hand", false);
         } else if (ShardItems.expired(var8, var4)) {
            this.message(var1, "shard-expired", true);
         } else {
            ItemStack var9 = var8.clone();
            UUID var10 = UUID.randomUUID();
            AuctionBook.Entry var11 = new AuctionBook.Entry<>(
               var10, var1.getUniqueId(), var1.getName(), var9, var3, var4, var4 + this.lifetime, var4 + this.lifetime + this.retention, true
            );

            try {
               this.plugin.auctionCommit(() -> {
                  if (this.book.activeCount(var1.getUniqueId(), var4) >= var6) {
                     throw new IllegalArgumentException("listing-limit");
                  }

                  this.book.entries.put(var10, var11);
                  var1.getInventory().setItem(var7, null);
               });
            } catch (Exception var13) {
               var1.getInventory().setItem(var7, var9);
               this.failure(var1, var13);
               return;
            }

            this.broadcastListing(var1, var9, var3);
            this.saveInventory(var1);
            IceMenuSounds.listed(var1);
         }
      }
   }

   private void buy(Player var1, UUID var2) {
      this.sweep();
      AuctionBook.Entry var3 = this.book.entries.get(var2);
      long var4 = System.currentTimeMillis();
      if (var3 == null || !var3.active() || var3.expires() <= var4 || ShardItems.expired((ItemStack)var3.item(), var4)) {
         this.message(var1, "unavailable", false);
      } else if (var3.owner().equals(var1.getUniqueId())) {
         this.message(var1, "own-item", false);
      } else {
         ItemStack var6 = ShardItems.clean((ItemStack)var3.item(), var4, 0);
         if (var6 == null) {
            this.message(var1, "unavailable", false);
         } else {
            ItemStack[] var7 = var1.getInventory().getStorageContents();
            ItemStack[] var8 = ShopInventory.fit(var7, var6, var6.getAmount());
            if (var8 == null) {
               this.message(var1, "inventory-full", false);
            } else {
               try {
                  this.plugin.auctionCommit(() -> {
                     this.book.buy(var2, var1.getUniqueId(), System.currentTimeMillis(), var2xx -> {
                        if (ShardItems.expired(var2xx.item(), System.currentTimeMillis())) {
                           throw new IllegalArgumentException("unavailable");
                        }

                        this.plugin.auctionTransfer(var1.getUniqueId(), var2xx.owner(), var2xx.price());
                     });
                     var1.getInventory().setStorageContents(var8);
                  });
               } catch (Exception var10) {
                  var1.getInventory().setStorageContents(var7);
                  this.failure(var1, var10);
                  return;
               }

               this.saveInventory(var1);
               IceMenuSounds.bought(var1);
               this.message(
                  var1,
                  "bought",
                  false,
                  "count",
                  String.valueOf(((ItemStack)var3.item()).getAmount()),
                  "item",
                  this.itemName((ItemStack)var3.item()),
                  "price",
                  CompactAmount.format(var3.price())
               );
               Player var9 = this.plugin.getServer().getPlayer(var3.owner());
               if (var9 != null && var9.isOnline()) {
                  IceMenuSounds.sold(var9);
                  this.message(
                     var9,
                     "sold",
                     false,
                     "buyer",
                     var1.getName(),
                     "count",
                     String.valueOf(((ItemStack)var3.item()).getAmount()),
                     "item",
                     this.itemName((ItemStack)var3.item()),
                     "price",
                     CompactAmount.format(var3.price())
                  );
               }
            }
         }
      }
   }

   private void ownClick(Player var1, UUID var2) {
      this.sweep();
      AuctionBook.Entry var3 = this.book.entries.get(var2);
      if (var3 == null || !var3.owner().equals(var1.getUniqueId())) {
         this.message(var1, "unavailable", false);
      } else {
         if (var3.active()) {
            try {
               this.plugin.auctionCommit(() -> this.book.cancel(var2, var1.getUniqueId(), System.currentTimeMillis(), this.retention));
            } catch (Exception var5) {
               this.failure(var1, var5);
               return;
            }
         }

         this.claim(var1, var2);
      }
   }

   private void claim(Player var1, UUID var2) {
      AuctionBook.Entry var3 = this.book.entries.get(var2);
      if (var3 == null) {
         this.message(var1, "unavailable", false);
      } else {
         ItemStack var4 = ShardItems.clean((ItemStack)var3.item(), System.currentTimeMillis(), 0);
         if (var4 == null) {
            this.message(var1, "unavailable", false);
         } else {
            ItemStack[] var5 = var1.getInventory().getStorageContents();
            ItemStack[] var6 = ShopInventory.fit(var5, var4, var4.getAmount());
            if (var6 == null) {
               this.message(var1, "collection-full", false);
            } else {
               try {
                  this.plugin.auctionCommit(() -> {
                     this.book.claimable(var2, var1.getUniqueId(), System.currentTimeMillis());
                     this.book.entries.remove(var2);
                     var1.getInventory().setStorageContents(var6);
                  });
               } catch (Exception var8) {
                  var1.getInventory().setStorageContents(var5);
                  this.failure(var1, var8);
                  return;
               }

               this.saveInventory(var1);
               this.message(var1, "collected", true);
            }
         }
      }
   }

   private void saveInventory(Player var1) {
      try {
         var1.saveData();
      } catch (RuntimeException var3) {
         this.plugin.getLogger().log(Level.SEVERE, "Auction committed but player inventory flush failed for " + var1.getUniqueId(), var3);
      }
   }

   private void failure(Player var1, Exception var2) {
      if (var2 instanceof IllegalArgumentException) {
         String var3 = var2.getMessage();
         this.message(
            var1,
            Set.of("insufficient-funds", "unavailable", "listing-limit").contains(var3) ? var3 : "save-failed",
            false,
            "limit",
            String.valueOf(this.listingLimit(var1))
         );
      } else {
         this.message(var1, "save-failed", false);
         this.plugin.getLogger().log(Level.SEVERE, "Auction transaction rolled back", var2);
      }
   }

   private String itemName(ItemStack var1) {
      ItemMeta var2 = var1.getItemMeta();
      if (var2.hasItemName()) {
         return ChatColor.stripColor(var2.getItemName());
      }

      if (var2.hasDisplayName()) {
         return ChatColor.stripColor(var2.getDisplayName());
      }

      String var3 = this.config.getString("item-names." + var1.getType().name());
      if (var3 != null) {
         return ChatColor.stripColor(this.color(var3));
      }

      StringBuilder var4 = new StringBuilder();

      for (String var8 : var1.getType().name().toLowerCase(Locale.ROOT).split("_")) {
         if (!var4.isEmpty()) {
            var4.append(' ');
         }

         var4.append(Character.toUpperCase(var8.charAt(0))).append(var8.substring(1));
      }

      return var4.toString();
   }

   private String document(ItemStack var1) {
      StringBuilder var2 = new StringBuilder(var1.getType().name()).append(' ').append(this.itemName(var1));
      ItemMeta var3 = var1.getItemMeta();
      var3.getEnchants().keySet().forEach(var1x -> var2.append(' ').append(var1x.getKey().getKey()));
      if (var3 instanceof EnchantmentStorageMeta var4) {
         var4.getStoredEnchants().keySet().forEach(var1x -> var2.append(' ').append(var1x.getKey().getKey()));
      }

      return var2.toString();
   }

   private String time(long var1) {
      long var3 = CountdownTime.remainingMinutes(var1);
      long var5 = var3 / 1440L;
      long var7 = var3 % 1440L / 60L;
      long var9 = var3 % 60L;
      if (var5 > 0L && var7 == 0L && var9 == 0L) {
         return this.gui("time.days-minutes").replace("{days}", String.valueOf(var5)).replace("{minutes}", String.valueOf(var9));
      } else {
         return var5 > 0L
            ? this.gui("time.days-hours").replace("{days}", String.valueOf(var5)).replace("{hours}", String.valueOf(var7))
            : this.gui("time.hours-minutes").replace("{hours}", String.valueOf(var7)).replace("{minutes}", String.valueOf(var9));
      }
   }

   private ItemStack button(Material var1, String var2, List<String> var3) {
      ItemStack var4 = new ItemStack(var1);
      ItemMeta var5 = var4.getItemMeta();
      var5.setDisplayName(this.color(var2));
      var5.setLore(SuiteText.formatLore(var3, this::color));
      var4.setItemMeta(var5);
      return var4;
   }

   private List<String> filters(int var1) {
      String[] var2 = new String[]{this.gui("filters.lowest-price"), this.gui("filters.highest-price"), this.gui("filters.recently-listed")};
      ArrayList var3 = new ArrayList<>(List.of(this.gui("filters.click-to-change"), ""));

      for (int var4 = 0; var4 < 3; var4++) {
         var3.add((var1 == var4 ? this.gui("selected-color") : this.gui("unselected-color")) + this.gui("filters.bullet") + " " + var2[var4]);
      }

      return var3;
   }

   private void open(Player var1, IceAuction.Menu var2) {
      this.searches.remove(var1.getUniqueId());
      var2.inventory = Bukkit.createInventory(var2, 54, this.gui("title.page").replace("{page}", "1"));
      this.render(var1, var2);
      var1.openInventory(var2.inventory);
      this.render(var1, var2);
   }

   private void render(Player var1, IceAuction.Menu var2) {
      long var3 = System.currentTimeMillis();
      List var5 = this.book
         .entries
         .values()
         .stream()
         .filter(var2x -> !ShardItems.expired(var2x.item(), var3))
         .filter(
            var3x -> var2.scope == 0
               ? var3x.active() && var3x.expires() > var3
               : var3x.owner().equals(var2.owner) && (var3x.active() ? var3x.expires() > var3 : var3x.collectUntil() > var3)
         )
         .filter(var2x -> AuctionSearch.matches(this.document(var2x.item()), var2x.item().getAmount() >= var2x.item().getMaxStackSize(), var2.query))
         .sorted(AuctionBook.order(var2.filter))
         .toList();
      int var6 = var2.scope == 0 ? 45 : this.ownItemsSlots(var1);
      int var7 = Math.max(1, (var5.size() + var6 - 1) / var6);
      var2.page = Math.min(Math.max(0, var2.page), var7 - 1);
      var2.inventory.clear();
      var2.slots.clear();
      if (var2.scope != 0) {
         for (int var8 = var6; var8 < 45; var8++) {
            var2.inventory.setItem(var8, this.lockedSlot(var8));
         }
      }

      for (int var12 = 0; var12 < var6; var12++) {
         int var9 = var2.page * var6 + var12;
         if (var9 >= var5.size()) {
            break;
         }

         AuctionBook.Entry var10 = (AuctionBook.Entry)var5.get(var9);
         ItemStack var11 = this.listingIcon(var1, var10, var3, var2.scope);
         if (var11 != null) {
            var2.inventory.setItem(var12, var11);
            var2.slots.put(var12, var10.id());
         }
      }

      if (var2.page > 0) {
         var2.inventory.setItem(45, this.button(Material.ARROW, this.gui("previous-page.name"), List.of()));
      }

      var2.inventory.setItem(47, this.button(Material.HOPPER, this.gui("filter.name"), this.filters(var2.filter)));
      var2.inventory.setItem(48, this.button(Material.ENDER_CHEST, this.gui("all-items.name"), List.of(this.gui("all-items.lore"))));
      var2.inventory.setItem(49, this.button(Material.ANVIL, this.gui("refresh.name"), List.of(this.gui("refresh.lore"))));
      var2.inventory
         .setItem(
            50,
            this.button(
               Material.OAK_SIGN,
               this.gui("search.name"),
               List.of(this.gui("search.lore"), var2.query.isBlank() ? "" : this.gui("search.query").replace("{query}", var2.query))
            )
         );
      var2.inventory.setItem(51, this.button(Material.CHEST, this.gui("your-items.name"), List.of(this.gui("your-items.lore"))));
      if (var2.page + 1 < var7) {
         var2.inventory.setItem(53, this.button(Material.ARROW, this.gui("next-page.name"), List.of()));
      }

      String var13 = var2.scope == 0 ? this.gui("title.page").replace("{page}", String.valueOf(var2.page + 1)) : this.gui("title.your-items");
      if (var1.getOpenInventory().getTopInventory() == var2.inventory) {
         var1.getOpenInventory().setTitle(var13);
      }
   }

   ItemStack listingIcon(Player var1, AuctionBook.Entry<ItemStack> var2, long var3, int var5) {
      ItemStack var6 = ShardItems.clean((ItemStack)var2.item(), var3, 0);
      if (var6 == null) {
         return null;
      }

      var6 = var6.clone();
      ItemMeta var7 = var6.getItemMeta();
      ArrayList var8 = new ArrayList();
      if (var7.hasLore()) {
         var8.addAll(var7.getLore());
      }

      if (var2.active()) {
         var8.add(this.color(this.gui("listing.price").replace("{price}", CompactAmount.format(var2.price()))));
         if (var5 != 0) {
            var8.add(this.gui("listing.time-left"));
            var8.add(this.color(this.gui("listing.time").replace("{time}", this.time(var2.expires() - var3))));
         } else if (var1.hasPermission("auction-manager")) {
            var8.add(this.gui("listing.manager-cancel-lore"));
         }
      } else {
         var7.setDisplayName(this.gui("listing.unsold-name"));
         var8.add(this.gui("listing.collect"));
         var8.add(this.color(this.gui("listing.delete-time").replace("{time}", this.time(var2.collectUntil() - var3))));
      }

      var7.setLore(SuiteText.lore(var8));
      var6.setItemMeta(var7);
      return var6;
   }

   private void cancelManagedListing(Player var1, IceAuction.Menu var2, UUID var3) {
      this.sweep();
      AuctionBook.Entry var4 = this.book.entries.get(var3);
      if (var4 != null && var4.active() && var4.expires() > System.currentTimeMillis()) {
         try {
            this.plugin.auctionCommit(() -> this.book.cancel(var3, var4.owner(), System.currentTimeMillis(), this.retention));
         } catch (Exception var6) {
            this.failure(var1, var6);
            this.render(var1, var2);
            return;
         }

         this.message(var1, "manager-cancelled", true, "owner", var4.ownerName(), "item", this.itemName((ItemStack)var4.item()));
         Player var5 = this.plugin.getServer().getPlayer(var4.owner());
         if (var5 != null && var5.isOnline()) {
            this.message(var5, "cancelled-by-manager", true, "item", this.itemName((ItemStack)var4.item()));
         }

         this.render(var1, var2);
      } else {
         this.message(var1, "unavailable", false);
         this.render(var1, var2);
      }
   }

   private boolean openShulkerPreview(Player var1, IceAuction.Menu var2, ItemStack var3) {
      if (this.plugin.suite.playerSettingEnabled(var1.getUniqueId(), "general.include-shulker-on-sell", false)
         && var3.getItemMeta() instanceof BlockStateMeta var4
         && var4.hasBlockState()
         && var4.getBlockState() instanceof ShulkerBox var5) {
         IceAuction.ShulkerPreview var10 = new IceAuction.ShulkerPreview(var1.getUniqueId(), var2);
         var10.inventory = Bukkit.createInventory(var10, 27, this.gui("shulker-preview-title"));
         ItemStack[] var7 = var5.getInventory().getContents();

         for (int var8 = 0; var8 < var7.length; var8++) {
            if (var7[var8] != null && !var7[var8].getType().isAir()) {
               var10.inventory.setItem(var8, var7[var8].clone());
            }
         }

         var1.openInventory(var10.inventory);
         IceMenuSounds.shulkerPreviewOpened(var1);
         return true;
      } else {
         return false;
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
   public void click(InventoryClickEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof IceAuction.ShulkerPreview) {
         var1.setCancelled(true);
      } else if (var1.getView().getTopInventory().getHolder() instanceof IceAuction.Menu var2) {
         boolean var8 = var1.isCancelled();
         var1.setCancelled(true);
         ClickType var4 = var1.getClick();
         if (!var8
            && var1.getWhoClicked() instanceof Player var5
            && var5.getUniqueId().equals(var2.owner)
            && (var4 == ClickType.LEFT || var4 == ClickType.RIGHT || var4 == ClickType.SHIFT_RIGHT)) {
            UUID var9 = var2.slots.get(var1.getRawSlot());
            int var7 = var1.getRawSlot();
            this.plugin.getServer().getScheduler().runTask(this.plugin.suite(), () -> {
               if (var5.isOnline() && var5.getOpenInventory().getTopInventory() == var2.inventory) {
                  if (!var5.hasPermission("icecurrencies.auction")) {
                     this.message(var5, "no-permission", false);
                  } else {
                     if (var9 != null) {
                        if (var4 == ClickType.SHIFT_RIGHT) {
                           if (var2.scope == 0 && var5.hasPermission("auction-manager")) {
                              this.cancelManagedListing(var5, var2, var9);
                           }

                           return;
                        }

                        AuctionBook.Entry var8x = this.book.entries.get(var9);
                        if (var4 == ClickType.RIGHT && var8x != null && this.openShulkerPreview(var5, var2, (ItemStack)var8x.item())) {
                           return;
                        }

                        if (var2.scope == 0) {
                           this.buy(var5, var9);
                        } else {
                           IceMenuSounds.click(var5);
                           this.ownClick(var5, var9);
                        }
                     } else {
                        if (var7 == 45 || var7 == 53) {
                           ItemStack var6 = var2.inventory.getItem(var7);
                           if (var6 != null && var6.getType() == Material.ARROW) {
                              int var7x = var2.page;
                              var2.page += var7 == 45 ? -1 : 1;
                              this.render(var5, var2);
                              if (var2.page != var7x) {
                                 IceMenuSounds.page(var5);
                              }

                              return;
                           }

                           return;
                        }

                        switch (var7) {
                           case 47:
                              var2.filter = (var2.filter + 1) % 3;
                              var2.page = 0;
                              break;
                           case 48:
                              var2.scope = 0;
                              var2.query = "";
                              var2.page = 0;
                              break;
                           case 49:
                              this.sweep();
                              break;
                           case 50:
                              IceMenuSounds.click(var5);
                              this.search(var5, var2);
                              return;
                           case 51:
                              var2.scope = 1;
                              var2.page = 0;
                              break;
                           default:
                              return;
                        }

                        IceMenuSounds.click(var5);
                     }

                     this.render(var5, var2);
                  }
               }
            });
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGH)
   public void closeShulkerPreview(InventoryCloseEvent var1) {
      if (var1.getInventory().getHolder() instanceof IceAuction.ShulkerPreview var2
         && var1.getReason() == Reason.PLAYER
         && var1.getPlayer() instanceof Player var3
         && var3.getUniqueId().equals(var2.owner)) {
         this.plugin.getServer().getScheduler().runTask(this.plugin.suite(), () -> {
            if (var3.isOnline() && var3.getOpenInventory().getTopInventory() != var2.inventory) {
               this.render(var3, var2.returnTo);
               IceMenuSounds.shulkerPreviewClosed(var3);
               var3.openInventory(var2.returnTo.inventory);
            }
         });
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
   public void drag(InventoryDragEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof IceAuction.Menu) {
         var1.setCancelled(true);
      }
   }

   private void search(Player var1, IceAuction.Menu var2) {
      UUID var3 = UUID.randomUUID();
      this.searches.put(var1.getUniqueId(), var3);
      var1.closeInventory();
      OrderDialogs.searchInput(
         var1,
         this.config,
         var2.query,
         this.config.getStringList("gui.search-sign.lines"),
         this.plugin.searchSignGui(),
         this.config.getString("messages.search-too-long", "&cSearch query is too long."),
         var4 -> this.resumeSearch(var1, var2, var3, var4),
         () -> this.resumeSearch(var1, var2, var3, var2.query)
      );
   }

   private void resumeSearch(Player var1, IceAuction.Menu var2, UUID var3, String var4) {
      if (var3 != null && this.plugin.isEnabled()) {
         this.plugin.getServer().getScheduler().runTask(this.plugin.suite(), () -> {
            if (var1.isOnline() && var3.equals(this.searches.get(var1.getUniqueId()))) {
               var2.query = var4 == null ? "" : var4.strip();
               if (var2.query.length() > 80) {
                  this.message(var1, "search-too-long", false);
               } else {
                  var2.page = 0;
                  this.open(var1, var2);
               }
            }
         });
      }
   }

   @EventHandler
   public void quit(PlayerQuitEvent var1) {
      this.saleNotices.forget(var1.getPlayer().getUniqueId());
      this.searches.remove(var1.getPlayer().getUniqueId());
   }

   void shutdown() {
      this.stopping = true;
      this.saleNotices.clear();
      this.searches.clear();

      for (Player var2 : this.plugin.getServer().getOnlinePlayers()) {
         if (var2.getOpenInventory().getTopInventory().getHolder() instanceof IceAuction.Menu) {
            var2.closeInventory();
         }
      }
   }

   static final class Menu implements InventoryHolder {
      final UUID owner;
      final UUID token = UUID.randomUUID();
      int page;
      int filter;
      int scope;
      String query = "";
      Inventory inventory;
      final Map<Integer, UUID> slots = new HashMap<>();

      Menu(UUID var1) {
         this.owner = var1;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private static final class ShulkerPreview implements InventoryHolder {
      final UUID owner;
      final IceAuction.Menu returnTo;
      Inventory inventory;

      ShulkerPreview(UUID var1, IceAuction.Menu var2) {
         this.owner = var1;
         this.returnTo = var2;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }
}
