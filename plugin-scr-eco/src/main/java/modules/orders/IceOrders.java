import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.logging.Level;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.block.ShulkerBox;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitRunnable;

final class IceOrders implements Listener, CommandExecutor, TabCompleter {
   private final IceCurrencies plugin;
   final OrderBook<ItemStack> book = new OrderBook<>();
   final Map<UUID, List<ItemStack>> buffers = new HashMap<>();
   private final Map<UUID, IceOrders.Delivery> deliveries = new HashMap<>();
   private final Map<UUID, IceOrders.Draft> drafts = new HashMap<>();
   private final Map<UUID, UUID> dialogs = new HashMap<>();
   private YamlConfiguration config;
   private long lifetime;
   private long retention;
   private long completedRetention;
   private long maxAmount;
   private int limit;
   private Set<String> blocked;
   private boolean stopping;

   IceOrders(IceCurrencies var1, YamlConfiguration var2) {
      this.plugin = var1;
      this.load();
      ConfigurationSection var3 = var2.getConfigurationSection("_orders.entries");
      if (var3 != null) {
         for (String var5 : var3.getKeys(false)) {
            ConfigurationSection var6 = var3.getConfigurationSection(var5);
            ArrayList<OrderBook.Batch<ItemStack>> var7 = new ArrayList<>();
            ConfigurationSection var8 = var6.getConfigurationSection("items");
            if (var8 != null) {
               for (String var10 : var8.getKeys(false)) {
                  ItemStack var11 = var8.getItemStack(var10 + ".item");
                  if (var11 == null || var11.getType().isAir() || var11.getAmount() != 1) {
                     throw new IllegalStateException("Invalid order item " + var5);
                  }

                  var7.add(new OrderBook.Batch<>(UUID.fromString(var10), var11.clone(), var8.getLong(var10 + ".count")));
               }
            }

            Material var18 = Material.matchMaterial(var6.getString("material", ""));
            if (var18 == null || !var18.isItem() || var18.isAir()) {
               throw new IllegalStateException("Invalid order material " + var5);
            }

            Map<String, Integer> var21 = this.readEnchantments(var6.getConfigurationSection("enchantments"), var18);
            OrderBook.Entry<ItemStack> var20 = new OrderBook.Entry<>(
               UUID.fromString(var5),
               UUID.fromString(var6.getString("owner")),
               var6.getString("owner-name", "Player"),
               var18.name(),
               var21,
               var6.getLong("requested"),
               var6.getLong("delivered"),
               new BigDecimal(var6.getString("price")),
               var6.getLong("listed"),
               var6.getLong("expires"),
               var6.getLong("delete-at"),
               OrderBook.Status.valueOf(var6.getString("status")),
               var7
            );

            for (OrderBook.Batch<ItemStack> var12 : var7) {
               Material var19 = Material.valueOf(var20.material());
               if (this.isShulkerBox(var19) ? !this.isShulkerBox(var12.item()) : !this.matchesOrderItem(var12.item(), var20)) {
                  throw new IllegalStateException("Mismatched order collection " + var5);
               }
            }

            this.book.entries.put(var20.id(), var20);
         }
      }

      ConfigurationSection var13 = var2.getConfigurationSection("_orders.buffers");
      if (var13 != null) {
         for (String var15 : var13.getKeys(false)) {
            ArrayList var16 = new ArrayList();

            for (Object var19 : var13.getList(var15, List.of())) {
               if (!(var19 instanceof ItemStack var21) || var21.getType().isAir() || var21.getAmount() < 1) {
                  throw new IllegalStateException("Invalid order recovery buffer " + var15);
               }

               var16.add(var21.clone());
            }

            if (!var16.isEmpty()) {
               this.buffers.put(UUID.fromString(var15), List.copyOf(var16));
            }
         }
      }
   }

   private void load() {
      try {
         YamlConfiguration var1 = CurrencyConfig.load(this.plugin, "Order");
         long var2 = var1.getLong("order-days", 7L);
         long var4 = var1.getLong("collection-days", 90L);
         long var6 = var1.getLong("completed-days", 60L);
         long var8 = var1.getLong("max-amount", 1000000000L);
         int var10 = var1.getInt("max-active-orders", 18);
         if (var2 >= 1L
            && var2 <= 365L
            && var4 >= 1L
            && var4 <= 3650L
            && var6 >= 1L
            && var6 <= 3650L
            && var8 >= 1L
            && var8 <= 1000000000000L
            && var10 >= 1
            && var10 <= 1000) {
            this.lifetime = Math.multiplyExact(var2, 86400000L);
            this.retention = Math.multiplyExact(var4, 86400000L);
            this.completedRetention = Math.multiplyExact(var6, 86400000L);
            this.maxAmount = var8;
            this.limit = var10;
            this.blocked = Set.copyOf(var1.getStringList("blocked-materials"));
            this.config = var1;
         } else {
            throw new IllegalArgumentException("Invalid order limits");
         }
      } catch (Exception var11) {
         throw new IllegalArgumentException("Invalid orders.yml", var11);
      }
   }

   void reloadConfiguration() {
      this.load();
   }

   void start() {
      this.sweep();
      this.plugin.getServer().getScheduler().runTaskTimer(this.plugin.suite(), () -> {
         this.sweep();
         this.refreshExpiredPublicOrders();
      }, 100L, 100L);

      for (Player var2 : Bukkit.getOnlinePlayers()) {
         this.recover(var2);
      }

      this.plugin.getLogger().info("Orders ready: " + this.book.entries.size() + " orders, shared Money escrow.");
   }

   void write(YamlConfiguration var1) {
      var1.set("_orders.version", 1);

      for (OrderBook.Entry<ItemStack> var3 : this.book.entries.values()) {
         String var4 = "_orders.entries." + var3.id() + ".";
         var1.set(var4 + "owner", var3.owner().toString());
         var1.set(var4 + "owner-name", var3.ownerName());
         var1.set(var4 + "material", var3.material());
         var1.set(var4 + "enchantments", var3.enchantments());
         var1.set(var4 + "requested", var3.requested());
         var1.set(var4 + "delivered", var3.delivered());
         var1.set(var4 + "price", var3.price().toPlainString());
         var1.set(var4 + "listed", var3.listed());
         var1.set(var4 + "expires", var3.expires());
         var1.set(var4 + "delete-at", var3.deleteAt());
         var1.set(var4 + "status", var3.status().name());

         for (OrderBook.Batch<ItemStack> var6 : var3.items()) {
            var1.set(var4 + "items." + var6.id() + ".item", var6.item());
            var1.set(var4 + "items." + var6.id() + ".count", var6.count());
         }
      }

      for (Entry var8 : this.buffers.entrySet()) {
         var1.set("_orders.buffers." + var8.getKey(), var8.getValue());
      }
   }

   private Map<String, Integer> readEnchantments(ConfigurationSection var1, Material var2) {
      if (var1 == null) {
         return Map.of();
      }

      LinkedHashMap<String, Integer> var3 = new LinkedHashMap<>();
      ItemStack var4 = new ItemStack(var2);
      for (String var6 : var1.getKeys(false)) {
         NamespacedKey var7 = NamespacedKey.fromString(var6);
         Enchantment var8 = var7 == null ? null : Registry.ENCHANTMENT.get(var7);
         int var9 = var1.getInt(var6, 0);
         if (var8 == null || var9 < 1 || var9 > var8.getMaxLevel() || !var8.canEnchantItem(var4)) {
            throw new IllegalStateException("Invalid order enchantment " + var6 + " for " + var2);
         }

         if (var3.putIfAbsent(var8.getKey().toString(), var9) != null) {
            throw new IllegalStateException("Duplicate order enchantment " + var6);
         }

         for (String var11 : var3.keySet()) {
            if (!var11.equals(var8.getKey().toString())) {
               Enchantment var12 = Registry.ENCHANTMENT.get(NamespacedKey.fromString(var11));
               if (var12 != null && (var8.conflictsWith(var12) || var12.conflictsWith(var8))) {
                  throw new IllegalStateException("Conflicting order enchantments for " + var2);
               }
            }
         }
      }

      return Map.copyOf(var3);
   }

   private Map<String, Integer> enchantmentKeys(Map<Enchantment, Integer> var1) {
      LinkedHashMap<String, Integer> var2 = new LinkedHashMap<>();
      for (Entry<Enchantment, Integer> var4 : var1.entrySet()) {
         var2.put(var4.getKey().getKey().toString(), var4.getValue());
      }
      return Map.copyOf(var2);
   }

   private String orderDisplayName(Material var1, Map<String, Integer> var2) {
      if (var2.isEmpty()) {
         return this.name(var1);
      }

      String var3 = var2.entrySet()
         .stream()
         .map(var0 -> {
            NamespacedKey var1x = NamespacedKey.fromString(var0.getKey());
            Enchantment var2x = var1x == null ? null : Registry.ENCHANTMENT.get(var1x);
            return var2x == null ? var0.getKey() : OrderDialogs.enchantmentName(var2x) + " " + OrderDialogs.roman(var0.getValue());
         })
         .sorted(String.CASE_INSENSITIVE_ORDER)
         .reduce((var0, var1x) -> var0 + ", " + var1x)
         .orElse("");
      return this.name(var1) + " (" + var3 + ")";
   }

   private boolean matchesOrderItem(ItemStack var1, OrderBook.Entry<ItemStack> var2) {
      if (var1 == null || var1.getType() != Material.valueOf(var2.material())) {
         return false;
      }

      for (Entry<String, Integer> var4 : var2.enchantments().entrySet()) {
         NamespacedKey var5 = NamespacedKey.fromString(var4.getKey());
         Enchantment var6 = var5 == null ? null : Registry.ENCHANTMENT.get(var5);
         if (var6 == null || var1.getEnchantmentLevel(var6) != var4.getValue()) {
            return false;
         }
      }

      return true;
   }

   private ItemStack orderItem(Material var1, Map<String, Integer> var2) {
      ItemStack var3 = new ItemStack(var1);
      this.applyOrderEnchantments(var3, var2);
      return var3;
   }

   Map<UUID, List<ItemStack>> bufferSnapshot() {
      return new HashMap<>(this.buffers);
   }

   private boolean allowed(Material var1) {
      return !var1.isLegacy()
         && var1.isItem()
         && !var1.isAir()
         && !this.blocked.contains(var1.name())
         && (!this.config.getBoolean("exclude-spawn-eggs", true) || !var1.name().endsWith("_SPAWN_EGG"));
   }

   private String color(String var1) {
      return CurrencyMessages.format(var1, "", "Money", "", "order");
   }

   private String gui(String var1, String var2) {
      return this.color(this.config.getString("gui." + var1, var2));
   }

   private String legacy(String var1, String var2, String var3) {
      return this.color(this.config.getString("legacy-gui.screens." + var1 + "." + var2, var3));
   }

   private String legacyTitle(String var1, String var2) {
      String var3 = this.config.getString("legacy-gui.screens." + var1 + ".gui-title");
      return this.color(var3 != null && !var3.isBlank() ? var3 : var2);
   }

   private int legacySize(String var1, int var2) {
      int var3 = this.config.getInt("legacy-gui.screens." + var1 + ".size-gui", var2);
      if (var3 >= 9 && var3 <= 54 && var3 % 9 == 0 && (!var1.equals("select-item") || var3 >= 18)) {
         return var3;
      } else {
         throw new IllegalStateException("Invalid legacy GUI size for " + var1 + ": " + var3);
      }
   }

   private int legacySlot(String var1, int var2, int var3, int var4) {
      String var5 = "legacy-gui.screens." + var1 + ".items." + var2 + ".slot";
      if (this.config.contains(var5) && !this.config.isInt(var5)) {
         throw new IllegalStateException("GUI slot at " + var5 + " must be an integer.");
      } else {
         int var6 = this.config.getInt(var5, var3);
         if (var6 >= 0 && var6 < var4) {
            return var6;
         } else {
            throw new IllegalStateException("GUI slot at " + var5 + " must be between 0 and " + (var4 - 1) + ".");
         }
      }
   }

   private ItemStack legacyItem(String var1, int var2, Material var3, String var4, List<String> var5, String... var6) {
      String var7 = "legacy-gui.screens." + var1 + ".items." + var2;
      String var8 = this.config.getString(var7 + ".material", var3.name());
      Material var9 = var8.equalsIgnoreCase("ORDER_ITEM") ? var3 : Material.matchMaterial(var8);
      if (var9 != null && var9.isItem() && !var9.isAir()) {
         String var10 = this.config.getString(var7 + ".name", var4);
         List<String> var11 = this.config.contains(var7 + ".lore") ? this.config.getStringList(var7 + ".lore") : var5;
         return this.button(var9, this.replace(var10, var6), var11.stream().map(var2x -> this.replace(var2x, var6)).toArray(String[]::new));
      } else {
         throw new IllegalStateException("Invalid item material at " + var7 + ".material.");
      }
   }

   private String replace(String var1, String... var2) {
      for (byte var3 = 0; var3 + 1 < var2.length; var3 += 2) {
         var1 = var1.replace("{" + var2[var3] + "}", var2[var3 + 1]);
      }

      return var1;
   }

   private List<String> pickerCategories() {
      List var1 = this.config.getStringList("gui.item-picker.category-order");
      return var1.isEmpty() ? List.of("all", "blocks", "tools", "food", "combat", "potions", "books", "ingredients", "utilities") : var1;
   }

   private int pickerPageSize(IceOrders.Menu var1) {
      int var2 = var1.inventory == null ? this.legacySize("select-item", 54) : var1.inventory.getSize();
      return Math.max(1, var2 - 9);
   }

   private int[] selectItemControlSlots(IceOrders.Menu var1) {
      int var2 = var1.inventory.getSize();
      int var3 = var2 - 9;
      int[] var4 = new int[]{var3, var3 + 2, var3 + 3, var3 + 4, var2 - 1};
      int[] var5 = new int[var4.length];
      HashSet var6 = new HashSet();

      for (int var7 = 0; var7 < var5.length; var7++) {
         var5[var7] = this.legacySlot("select-item", var7, var4[var7], var2);
         if (var5[var7] < var3 || !var6.add(var5[var7])) {
            throw new IllegalStateException("Select Item controls must use unique slots in the bottom row.");
         }
      }

      return var5;
   }

   private String itemCategory(Material var1) {
      String var2 = var1.name();
      if (var1.isBlock()) {
         return "blocks";
      } else if (Set.of("POTION", "SPLASH_POTION", "LINGERING_POTION", "TIPPED_ARROW").contains(var2)) {
         return "potions";
      } else if (Set.of("BOOK", "ENCHANTED_BOOK", "WRITABLE_BOOK", "WRITTEN_BOOK", "KNOWLEDGE_BOOK").contains(var2)) {
         return "books";
      } else if (var1.isEdible()) {
         return "food";
      } else if (var2.endsWith("_SWORD")
         || var2.endsWith("_HELMET")
         || var2.endsWith("_CHESTPLATE")
         || var2.endsWith("_LEGGINGS")
         || var2.endsWith("_BOOTS")
         || Set.of("BOW", "CROSSBOW", "TRIDENT", "SHIELD", "MACE", "ARROW", "SPECTRAL_ARROW").contains(var2)) {
         return "combat";
      } else if (var2.endsWith("_PICKAXE")
         || var2.endsWith("_AXE")
         || var2.endsWith("_SHOVEL")
         || var2.endsWith("_HOE")
         || Set.of("SHEARS", "FISHING_ROD", "FLINT_AND_STEEL", "BRUSH").contains(var2)) {
         return "tools";
      } else {
         return !var2.endsWith("_INGOT")
               && !var2.endsWith("_NUGGET")
               && !var2.startsWith("RAW_")
               && !Set.of(
                     "DIAMOND",
                     "EMERALD",
                     "LAPIS_LAZULI",
                     "QUARTZ",
                     "AMETHYST_SHARD",
                     "FLINT",
                     "STICK",
                     "STRING",
                     "BONE",
                     "GUNPOWDER",
                     "LEATHER",
                     "FEATHER",
                     "CLAY_BALL",
                     "BRICK",
                     "NETHER_STAR"
                  )
                  .contains(var2)
            ? "utilities"
            : "ingredients";
      }
   }

   private List<Material> selectMaterials(IceOrders.Menu var1) {
      String var2 = var1.filter >= 0 && var1.filter < this.pickerCategories().size() ? this.pickerCategories().get(var1.filter) : "all";
      Comparator var3 = Comparator.comparing(this::name, String.CASE_INSENSITIVE_ORDER);
      if (var1.reverseSort) {
         var3 = var3.reversed();
      }

      return Arrays.stream(Material.values())
         .filter(this::allowed)
         .filter(var2x -> var2.equals("all") || this.itemCategory(var2x).equals(var2))
         .filter(var2x -> AuctionSearch.matches(this.name(var2x), false, var1.query))
         .sorted(var3)
         .toList();
   }

   private String name(Material var1) {
      String var2 = this.config.getString("item-names." + var1.name());
      if (var2 != null) {
         return this.color(var2);
      }

      StringBuilder var3 = new StringBuilder();

      for (String var7 : var1.name().toLowerCase(Locale.ROOT).split("_")) {
         if (!var3.isEmpty()) {
            var3.append(' ');
         }

         if (var3.isEmpty() || !var7.equals("of") && !var7.equals("the")) {
            var3.append(Character.toUpperCase(var7.charAt(0))).append(var7.substring(1));
         } else {
            var3.append(var7);
         }
      }

      return var3.toString();
   }

   private String plural(Material var1, long var2) {
      String var4 = this.config.getString("item-plurals." + var1.name());
      if (var4 != null) {
         return this.color(var4);
      }

      String var5 = this.name(var1);
      if (var2 != 1L && !var5.endsWith("s") && !var5.equals("Elytra")) {
         int var6 = var5.indexOf(" of ");
         if (var6 > 0) {
            return var5.substring(0, var6) + "s" + var5.substring(var6);
         } else if (var5.endsWith("y") && !var5.endsWith("ay")) {
            return var5.substring(0, var5.length() - 1) + "ies";
         } else {
            return !var5.endsWith("sh") && !var5.endsWith("ch") && !var5.endsWith("x") ? var5 + "s" : var5 + "es";
         }
      } else {
         return var5;
      }
   }

   private String num(long var1) {
      return CompactAmount.format(BigDecimal.valueOf(var1));
   }

   private String money(BigDecimal var1) {
      return CompactAmount.format(var1);
   }

   private String message(String var1, String... var2) {
      String var3 = this.config.getString("messages." + var1, "&cOrder action failed.");

      for (byte var4 = 0; var4 + 1 < var2.length; var4 += 2) {
         var3 = var3.replace("{" + var2[var4] + "}", var2[var4 + 1]);
      }

      return var3;
   }

   private void msg(Player var1, String var2, String... var3) {
      this.say(var1, this.message(var2, var3));
   }

   private void msgChat(Player var1, String var2, String... var3) {
      var1.sendMessage(this.color(this.message(var2, var3)));
   }

   private void broadcastCreated(Player var1, String var2, String var3, BigDecimal var4) {
      String var5 = this.color(
         this.replace(
            this.config.getString("messages.broadcast-created", "&e{player} created an order for &a{amount} {item} &eat &a${price}&e each."),
            "player",
            var1.getName(),
            "amount",
            var2,
            "item",
            var3,
            "price",
            this.money(var4)
         )
      );

      for (Player var7 : this.plugin.getServer().getOnlinePlayers()) {
         try {
            var7.playSound(var7.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0F, 1.0F);
         } catch (RuntimeException var9) {
            this.plugin.getLogger().log(Level.WARNING, "Could not play Order creation sound for " + var7.getName(), var9);
         }

         if (this.plugin.suite.playerSettingEnabled(var7.getUniqueId(), "notifications.orders-alerts", true)
            && this.plugin.suite.canReceiveFriendTransactions(var7.getUniqueId(), var1.getUniqueId())) {
            var7.sendMessage(var5);
         }
      }
   }

   private void say(Player var1, String var2) {
      var2 = this.color(var2);
      var1.sendMessage(var2);
      var1.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(var2));
   }

   private void action(Player var1, String var2) {
      var1.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(this.color(var2)));
   }

   private void failure(Player var1, Exception var2) {
      if (var2 instanceof IllegalArgumentException) {
         String var3 = var2.getMessage();
         if (Set.of("insufficient-funds", "unavailable", "listing-limit").contains(var3)) {
            if (var3.equals("insufficient-funds")) {
               this.msgChat(var1, var3, "limit", String.valueOf(this.activeOrderLimit(var1)));
            } else {
               this.msg(var1, var3, "limit", String.valueOf(this.activeOrderLimit(var1)));
            }
         } else {
            this.plugin.getLogger().log(Level.WARNING, "Unexpected order action validation failure for " + var1.getName() + ": " + var3, var2);
            this.msg(var1, "action-failed");
         }
      } else {
         this.plugin.getLogger().log(Level.SEVERE, "Order transaction failed and was rolled back", var2);
         this.msg(var1, "save-failed");
      }
   }

   private ItemStack[] copy(ItemStack[] var1) {
      return Arrays.stream(var1).map(var0 -> var0 == null ? null : var0.clone()).toArray(ItemStack[]::new);
   }

   private void savePlayer(Player var1) {
      try {
         var1.saveData();
      } catch (Exception var3) {
         this.plugin.getLogger().log(Level.SEVERE, "Cannot checkpoint order player inventory", var3);
      }
   }

   private void sweep() {
      if (this.book.needsSweep(System.currentTimeMillis())) {
         try {
            this.plugin.orderCommit(() -> this.book.sweep(System.currentTimeMillis(), this.retention, this.plugin::orderCredit));
         } catch (Exception var2) {
            this.plugin.getLogger().log(Level.SEVERE, "Cannot save order expiry/refunds", var2);
         }
      }
   }

   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var1 instanceof Player var5) {
         if (!var5.hasPermission("icecurrencies.order")) {
            this.msg(var5, "no-permission");
            return true;
         }

         if (this.plugin.combatBlocked(var5, "order")) {
            return true;
         }

         if (this.deliveries.containsKey(var5.getUniqueId())) {
            this.msg(var5, "delivery-in-progress");
            this.resume(var5, this.deliveries.get(var5.getUniqueId()));
            return true;
         }

         this.recover(var5);
         if (this.buffers.containsKey(var5.getUniqueId())) {
            return true;
         }

         this.sweep();
         if (var4.length == 2 && var4[0].equals("editdraft")) {
            IceOrders.Draft var7 = this.drafts.get(var5.getUniqueId());
            if (var7 != null && var7.reviewing && var7.token.toString().equals(var4[1])) {
               this.dialogs.remove(var5.getUniqueId());
               this.select(var5, var7);
            }

            return true;
         } else {
            this.drafts.remove(var5.getUniqueId());
            this.dialogs.remove(var5.getUniqueId());
            IceOrders.Menu var6 = new IceOrders.Menu(var5.getUniqueId(), IceOrders.Kind.PUBLIC);
            var6.query = String.join(" ", var4).strip();
            if (var6.query.length() > 80) {
               this.msg(var5, "search-too-long");
               return true;
            } else {
               this.open(var5, var6);
               return true;
            }
         }
      } else {
         var1.sendMessage(this.color(this.config.getString("messages.player-only", "Orders are available in-game.")));
         return true;
      }
   }

   public List<String> onTabComplete(CommandSender var1, Command var2, String var3, String[] var4) {
      return List.of();
   }

   private IceOrders.Menu menu(Player var1, IceOrders.Kind var2, UUID var3) {
      IceOrders.Menu var4 = new IceOrders.Menu(var1.getUniqueId(), var2);
      var4.order = var3;
      return var4;
   }

   private void open(Player var1, IceOrders.Menu var2) {
      if (var1.isOnline() && !this.stopping) {
         this.dialogs.remove(var1.getUniqueId());
         if (var2.kind != IceOrders.Kind.DELIVER) {
            this.returnCursorToInventory(var1);
         }
         int var3 = switch (var2.kind) {
            case SELECT -> this.legacySize("select-item", 54);
            case NEW_ORDER -> this.legacySize("new-order", 27);
            case EDIT, CANCEL, CONFIRM -> 27;
            default -> 54;
            case DELIVER -> 36;
         };
         if (var2.inventory == null) {
            var2.inventory = Bukkit.createInventory(var2, var3, this.title(var2));
         }

         if (var2.kind != IceOrders.Kind.DELIVER) {
            this.render(var1, var2);
         }

         var1.openInventory(var2.inventory);
         if (var1.getOpenInventory().getTopInventory() == var2.inventory) {
            var1.getOpenInventory().setTitle(this.title(var2));
         }
      }
   }

   private void returnCursorToInventory(Player var1) {
      ItemStack var2 = var1.getItemOnCursor();
      if (var2 != null && !var2.getType().isAir()) {
         var1.setItemOnCursor(null);

         for (ItemStack var4 : var1.getInventory().addItem(new ItemStack[]{var2.clone()}).values()) {
            var1.getWorld().dropItemNaturally(var1.getLocation(), var4);
         }

         var1.updateInventory();
      }
   }

   private String title(IceOrders.Menu var1) {
      return switch (var1.kind) {
         case PUBLIC -> this.gui("titles.public", "Orders (Page {page})").replace("{page}", String.valueOf(var1.page + 1));
         case OWN -> this.gui("titles.own", "Orders -> Your Orders");
         case SELECT -> {
            int var2 = Math.max(1, (this.selectMaterials(var1).size() + this.pickerPageSize(var1) - 1) / this.pickerPageSize(var1));
            yield this.legacyTitle("select-item", this.config.getString("gui.titles.select", "ORDERS -> Select Item - {page}/{pages}"))
               .replace("{page}", String.valueOf(var1.page + 1))
               .replace("{pages}", String.valueOf(var2));
         }
         case NEW_ORDER -> this.legacyTitle("new-order", "ORDERS -> New Order");
         case EDIT -> this.gui("titles.edit", "Orders -> Edit Order");
         case CANCEL -> this.gui("titles.cancel", "Orders -> Cancel Order");
         case COLLECT -> this.gui("titles.collect", "Orders -> Collect Items");
         case DELIVER -> this.gui("titles.deliver", "Orders -> Deliver Items");
         case CONFIRM -> this.gui("titles.confirm", "Orders -> Confirm Delivery");
      };
   }

   private ItemStack button(Material var1, String var2, String... var3) {
      ItemStack var4 = new ItemStack(var1);
      ItemMeta var5 = var4.getItemMeta();
      var5.setDisplayName(this.color(var2));
      var5.setLore(SuiteText.formatLore(Arrays.asList(var3), this::color));
      var4.setItemMeta(var5);
      return var4;
   }

   private ItemStack orderIcon(OrderBook.Entry<ItemStack> var1, boolean var2, boolean var3) {
      Material var4 = Material.valueOf(var1.material());
      ArrayList<String> var5 = new ArrayList<>();
      String var6 = this.replace(this.gui("order.owner-item", "&f{item}"), "item", this.name(var4));
      var5.add(this.replace(this.gui("order.owner-title", "&a{owner}'s Order"), "owner", var1.ownerName()));
      var5.add(this.gui("order.owner-price", "&a${price} &feach").replace("{price}", this.money(var1.price())));
      var5.add("");
      var5.add(
         this.gui("order.delivered", "{color}{delivered}/{requested} Delivered")
            .replace("{color}", "&a")
            .replace("{delivered}", this.num(var1.delivered()))
            .replace("{requested}", this.num(var1.requested()))
      );
      var5.add(
         this.replace(
            this.gui("order.paid", "&6${paid}/${total} Paid"),
            "paid",
            this.money(var1.price().multiply(BigDecimal.valueOf(var1.delivered()))),
            "total",
            this.money(var1.total())
         )
      );
      var5.add("");
      if (var2 && var1.status() == OrderBook.Status.COMPLETE) {
         var5.add(this.gui("order.status-line", "&8Order {status}").replace("{status}", this.gui("order.status.complete", "Completed")));
         var5.add(this.gui("order.deletes", "&c{time} Until Order deletes").replace("{time}", this.time(var1.deleteAt() - System.currentTimeMillis())));
      } else if (var2) {
         if (var1.status() != OrderBook.Status.EXPIRED && var1.expires() > System.currentTimeMillis()) {
            var5.add(this.gui("order.expires", "&8{time} Until Order expires").replace("{time}", this.time(var1.expires() - System.currentTimeMillis())));
         } else {
            var5.add(this.gui("order.expired", "&8Expired Until Order expires"));
         }
      } else {
         var5.add(this.replace(this.gui("order.deliver", "&fClick to deliver {owner} {item}"), "owner", var1.ownerName(), "item", this.name(var4)));
         var5.add(this.gui("order.expires", "&8{time} Until Order expires").replace("{time}", this.time(var1.expires() - System.currentTimeMillis())));
         if (var3 && var1.status() == OrderBook.Status.ACTIVE) {
            var5.add(this.gui("order.manager-cancel-lore", "&cShift + right-click to cancel this order"));
         }
      }

      for (Entry<String, Integer> var7 : var1.enchantments().entrySet()) {
         NamespacedKey var8 = NamespacedKey.fromString(var7.getKey());
         Enchantment var9 = var8 == null ? null : Registry.ENCHANTMENT.get(var8);
         if (var9 != null) {
            var5.add("&d" + OrderDialogs.enchantmentName(var9) + " " + OrderDialogs.roman(var7.getValue()));
         }
      }

      ItemStack var10 = this.button(var4, var6, var5.toArray(String[]::new));
      this.applyOrderEnchantments(var10, var1.enchantments());
      return var10;
   }

   private void applyOrderEnchantments(ItemStack var1, Map<String, Integer> var2) {
      if (!var2.isEmpty()) {
         ItemMeta var3 = var1.getItemMeta();
         if (var3 == null) {
            throw new IllegalStateException("Could not apply order enchantments to " + var1.getType());
         }

         for (Entry<String, Integer> var5 : var2.entrySet()) {
            NamespacedKey var6 = NamespacedKey.fromString(var5.getKey());
            Enchantment var7 = var6 == null ? null : Registry.ENCHANTMENT.get(var6);
            if (var7 == null || !var3.addEnchant(var7, var5.getValue(), true)) {
               throw new IllegalStateException("Could not apply order enchantment " + var5.getKey());
            }
         }
         var1.setItemMeta(var3);
      }
   }

   private String time(long var1) {
      long var3 = CountdownTime.remainingMinutes(var1);
      return this.gui("time", "{days}d {hours}h {minutes}m")
         .replace("{days}", String.valueOf(var3 / 1440L))
         .replace("{hours}", String.valueOf(var3 % 1440L / 60L))
         .replace("{minutes}", String.valueOf(var3 % 60L));
   }

   private void refreshExpiredPublicOrders() {
      long var1 = System.currentTimeMillis();

      for (Player var4 : Bukkit.getOnlinePlayers()) {
         Inventory var5 = var4.getOpenInventory().getTopInventory();
         if (var5.getHolder() instanceof IceOrders.Menu var6 && var6.kind == IceOrders.Kind.PUBLIC) {
            boolean var8 = var6.ids
               .values()
               .stream()
               .map(this.book.entries::get)
               .anyMatch(var2 -> var2 == null || var2.status() != OrderBook.Status.ACTIVE || var2.expires() <= var1);
            if (var8) {
               this.refresh(var4, var6);
            }
         }
      }
   }

   private Comparator<OrderBook.Entry<ItemStack>> comparator(int var1) {
      return OrderBook.order(var1);
   }

   private int orderSlots(Player var1) {
      return var1 != null && var1.hasPermission("order.order++") ? 45 : (var1 != null && var1.hasPermission("order.order+") ? 27 : 18);
   }

   private int activeOrderLimit(Player var1) {
      return Math.max(this.limit, this.orderSlots(var1));
   }

   private ItemStack lockedOrderSlot(int var1) {
      String var2 = this.gui(var1 < 27 ? "rank.order-plus" : "rank.order-double-plus", var1 < 27 ? "Order+" : "Order++");
      return this.button(
         Material.RED_STAINED_GLASS_PANE,
         this.gui("locked.name", "&cLocked"),
         this.gui("locked.lore", "&7Buy &b{rank} &7for more order slots").replace("{rank}", var2)
      );
   }

   private void render(IceOrders.Menu var1) {
      this.render(Bukkit.getPlayer(var1.owner), var1);
   }

   private void render(Player var1, IceOrders.Menu var2) {
      var2.revision++;
      var2.inventory.clear();
      var2.ids.clear();
      var2.materials.clear();
      var2.portions = List.of();
      if (var2.kind == IceOrders.Kind.PUBLIC || var2.kind == IceOrders.Kind.OWN) {
         boolean var10 = var2.kind == IceOrders.Kind.OWN;
         List var14 = this.book
            .entries
            .values()
            .stream()
            .filter(
               var2x -> var10 ? var2x.owner().equals(var2.owner) : var2x.status() == OrderBook.Status.ACTIVE && var2x.expires() > System.currentTimeMillis()
            )
            .filter(var2x -> AuctionSearch.matches(this.name(Material.valueOf(var2x.material())), false, var2.query))
            .sorted(this.comparator(var2.filter))
            .toList();
         int var17 = var10 ? this.orderSlots(var1) : 45;
         int var20 = Math.max(1, (var14.size() + var17 - 1) / var17);
         var2.page = Math.max(0, Math.min(var2.page, var20 - 1));
         if (var10) {
            for (int var22 = 0; var22 < var17; var22++) {
               var2.inventory
                  .setItem(
                     var22,
                     this.button(
                        Material.GRAY_STAINED_GLASS_PANE,
                        this.gui("create-order.name", "&fCreate Order"),
                        this.gui("create-order.lore", "&7&oClick to create an order")
                     )
                  );
            }

            for (int var23 = var17; var23 < 45; var23++) {
               var2.inventory.setItem(var23, this.lockedOrderSlot(var23));
            }
         }

         for (int var24 = 0; var24 < var17 && var2.page * var17 + var24 < var14.size(); var24++) {
            OrderBook.Entry var26 = (OrderBook.Entry)var14.get(var2.page * var17 + var24);
            var2.inventory.setItem(var24, this.orderIcon(var26, var10, !var10 && var1.hasPermission("order-manager")));
            var2.ids.put(var24, var26.id());
         }

         this.footer(var2, var20);
      } else if (var2.kind == IceOrders.Kind.NEW_ORDER) {
         this.renderNewOrder(var2);
      } else if (var2.kind == IceOrders.Kind.SELECT) {
         this.renderSelector(var2);
      } else {
         OrderBook.Entry<ItemStack> var3 = this.book.entries.get(var2.order);
         if (var3 == null) {
            if (var2.kind == IceOrders.Kind.CONFIRM) {
               var2.inventory
                  .setItem(
                     11,
                     this.button(Material.RED_STAINED_GLASS_PANE, this.gui("buttons.cancel", "&fCancel"), this.gui("button-lore.go-back", "&fClick to go back"))
                  );
            }
         } else if (var2.kind == IceOrders.Kind.EDIT) {
            for (int var21 : new int[]{0, 1, 2, 9, 11, 18, 19, 20}) {
               var2.inventory.setItem(var21, this.button(Material.GRAY_STAINED_GLASS_PANE, " "));
            }

            var2.inventory.setItem(10, this.orderIcon(var3, true, false));
            if (var3.status() == OrderBook.Status.ACTIVE) {
               var2.inventory
                  .setItem(
                     13,
                     this.button(
                        Material.RED_TERRACOTTA, this.gui("buttons.cancel", "&fCancel"), this.gui("button-lore.cancel-order", "&7&oClick to cancel this order")
                     )
                  );
            }

            int var13 = var3.status() == OrderBook.Status.ACTIVE ? 15 : 13;
            ArrayList<String> var16 = new ArrayList<>(List.of(this.gui("button-lore.collect-items", "&7&oClick to collect items")));
            long var19 = 0L;

            for (OrderBook.Batch<ItemStack> var9 : var3.items()) {
               var19 = Math.addExact(var19, var9.count());
            }

            if (var19 > 0L) {
               var16.add(
                  this.gui("button-lore.item-count", "&7{item} x{amount}")
                     .replace("{item}", this.name(Material.valueOf(var3.material())))
                     .replace("{amount}", this.num(var19))
               );
            }

            var2.inventory.setItem(var13, this.button(Material.CHEST, this.gui("buttons.collect", "&fCollect"), var16.toArray(String[]::new)));
         } else if (var2.kind == IceOrders.Kind.CANCEL) {
            var2.inventory
               .setItem(
                  10,
                  this.button(
                     Material.RED_STAINED_GLASS_PANE, this.gui("buttons.cancel", "&fCancel"), this.gui("button-lore.go-back-short", "&7Click to go back")
                  )
               );
            var2.inventory.setItem(13, this.orderIcon(var3, true, false));
            var2.inventory
               .setItem(
                  16,
                  this.button(
                     Material.LIME_STAINED_GLASS_PANE,
                     this.gui("buttons.confirm", "&fConfirm"),
                     this.gui("button-lore.cancel-order-short", "&7Click to cancel this order"),
                     this.gui("button-lore.refund", "&7Refund: ${amount}").replace("{amount}", this.money(var3.escrow()))
                  )
               );
         } else if (var2.kind == IceOrders.Kind.CONFIRM) {
            var2.inventory
               .setItem(
                  11,
                  this.button(Material.RED_STAINED_GLASS_PANE, this.gui("buttons.cancel", "&fCancel"), this.gui("button-lore.go-back", "&fClick to go back"))
               );
            var2.inventory.setItem(13, this.orderItem(Material.valueOf(var3.material()), var3.enchantments()));
            IceOrders.Delivery var11 = this.deliveries.get(var2.owner);
            long var5 = var11 == null ? 0L : Math.min(var3.remaining(), this.matching(var11, var3));
            var2.inventory
               .setItem(
                  15,
                  this.button(
                     Material.LIME_STAINED_GLASS_PANE,
                     this.gui("buttons.confirm", "&fConfirm"),
                     this.gui("button-lore.deliver-items", "&fClick to deliver items"),
                     this.gui("button-lore.delivery-total", "&7(${amount})")
                        .replace(
                           "{amount}",
                           this.gui("currency-amount", "${amount}").replace("{amount}", this.money(var3.price().multiply(BigDecimal.valueOf(var5))))
                        )
                  )
               );
         } else {
            if (var2.kind == IceOrders.Kind.COLLECT) {
               long var4 = this.book.pages(var3, ItemStack::getMaxStackSize);
               var2.page = (int)Math.max(0L, Math.min(var2.page, var4 - 1L));
               var2.portions = this.book.page(var3, var2.page, ItemStack::getMaxStackSize);

               for (int var6 = 0; var6 < var2.portions.size(); var6++) {
                  OrderBook.Portion var7 = var2.portions.get(var6);
                  ItemStack var8 = ((ItemStack)var7.item()).clone();
                  var8.setAmount(var7.count());
                  var2.inventory.setItem(var6, var8);
               }

               if (var2.page > 0) {
                  var2.inventory
                     .setItem(
                        45,
                        this.button(
                           Material.ARROW,
                           this.gui("buttons.previous-page", "&fPrevious Page"),
                           this.gui("button-lore.previous-page", "&7&oClick to view previous page")
                        )
                     );
               }

               var2.inventory
                  .setItem(
                     51, this.button(Material.EMERALD, this.gui("buttons.sell", "&fSell"), this.gui("button-lore.sell-page", "&7&oClick to sell this page"))
                  );
               var2.inventory
                  .setItem(
                     52, this.button(Material.DROPPER, this.gui("buttons.drop", "&fDrop"), this.gui("button-lore.drop-page", "&7&oClick to drop this page"))
                  );
               if (var2.page + 1 < var4) {
                  var2.inventory
                     .setItem(
                        53,
                        this.button(
                           Material.ARROW, this.gui("buttons.next-page", "&fNext Page"), this.gui("button-lore.next-page", "&7&oClick to view next page")
                        )
                     );
               }
            }
         }
      }
   }

   private void renderNewOrder(IceOrders.Menu var1) {
      IceOrders.Draft var2 = var1.draft;
      if (var2 != null && this.drafts.get(var1.owner) == var2) {
         int var3 = var1.inventory.getSize();
         int[] var4 = new int[5];
         HashSet var5 = new HashSet();

         for (int var6 = 0; var6 < var4.length; var6++) {
            var4[var6] = this.legacySlot("new-order", var6, new int[]{10, 13, 14, 15, 16}[var6], var3);
            if (!var5.add(var4[var6])) {
               throw new IllegalStateException("Duplicate slot in legacy-gui.screens.new-order.items.");
            }
         }

         BigDecimal var7 = var2.price.multiply(BigDecimal.valueOf(var2.amount));
         var1.inventory.setItem(var4[0], this.legacyItem("new-order", 0, Material.RED_STAINED_GLASS_PANE, "&aCANCEL", List.of("&7Click to return")));
         var1.inventory
            .setItem(
               var4[1],
               this.orderDraftIcon(var2)
            );
         var1.inventory
            .setItem(
               var4[2],
               this.legacyItem("new-order", 2, Material.CHEST, "&aAMOUNT", List.of("&7Click to change amount", "&7({amount})"), "amount", this.num(var2.amount))
            );
         var1.inventory
            .setItem(
               var4[3],
               this.legacyItem("new-order", 3, Material.EMERALD, "&aPRICE", List.of("&7Click to change price", "&7(${price})"), "price", this.money(var2.price))
            );
         var1.inventory
            .setItem(
               var4[4],
               this.legacyItem(
                  "new-order",
                  4,
                  Material.LIME_STAINED_GLASS_PANE,
                  "&aCONFIRM",
                  List.of("&7Click to confirm order", "&7(Total: ${total})"),
                  "total",
                  this.money(var7)
               )
            );
      }
   }

   private ItemStack orderDraftIcon(IceOrders.Draft var1) {
      ItemStack var2 = this.legacyItem(
         "new-order", 1, var1.material, "&aITEM", List.of("&7Click to choose item", "&7({item})"), "item", this.name(var1.material)
      );
      this.applyOrderEnchantments(var2, this.enchantmentKeys(var1.enchantments));
      return var2;
   }

   private void renderSelector(IceOrders.Menu var1) {
      List var2 = this.selectMaterials(var1);
      int var3 = this.pickerPageSize(var1);
      int var4 = Math.max(1, (var2.size() + var3 - 1) / var3);
      var1.page = Math.max(0, Math.min(var1.page, var4 - 1));
      int var5 = var1.page * var3;

      for (int var6 = 0; var6 < var3 && var5 + var6 < var2.size(); var6++) {
         Material var7 = (Material)var2.get(var5 + var6);
         var1.inventory
            .setItem(
               var6,
               this.button(
                  var7, this.gui("select-item.name", "&f{item}").replace("{item}", this.name(var7)), this.gui("select-item.lore", "&7&oClick to select item")
               )
            );
         var1.materials.put(var6, var7);
      }

      int[] var14 = this.selectItemControlSlots(var1);
      String var15 = var1.page == 0 ? "back" : "previous-page";
      var1.inventory
         .setItem(
            var14[0],
            this.legacyItem(
               "select-item",
               0,
               Material.ARROW,
               this.gui("item-picker." + var15 + "-name", var1.page == 0 ? "&aBACK" : "&aPREVIOUS PAGE"),
               List.of(this.gui("item-picker." + var15 + "-lore", var1.page == 0 ? "&7Click to return to the new order" : "&7Click to view the previous page"))
            )
         );
      ArrayList var8 = new ArrayList();
      var8.add(
         (var1.reverseSort ? this.gui("item-picker.unselected-color", "&f") : this.gui("item-picker.selected-color", "&a"))
            + this.gui("item-picker.bullet", "•")
            + " "
            + this.gui("item-picker.sort-az", "A-Z")
      );
      var8.add(
         (var1.reverseSort ? this.gui("item-picker.selected-color", "&a") : this.gui("item-picker.unselected-color", "&f"))
            + this.gui("item-picker.bullet", "•")
            + " "
            + this.gui("item-picker.sort-za", "Z-A")
      );
      var1.inventory.setItem(var14[1], this.legacyItem("select-item", 1, Material.HOPPER, this.gui("item-picker.sort-name", "&aSORT"), var8));
      ArrayList var9 = new ArrayList();
      List var10 = this.pickerCategories();

      for (int var11 = 0; var11 < var10.size(); var11++) {
         String var12 = (String)var10.get(var11);
         var9.add(
            (var1.filter == var11 ? this.gui("item-picker.selected-color", "&a") : this.gui("item-picker.unselected-color", "&f"))
               + this.gui("item-picker.bullet", "•")
               + " "
               + this.gui("item-picker.categories." + var12, var12)
         );
      }

      var1.inventory.setItem(var14[2], this.legacyItem("select-item", 2, Material.AMETHYST_SHARD, this.gui("item-picker.filter-name", "&aFILTER"), var9));
      ArrayList var16 = new ArrayList<>(List.of(this.gui("item-picker.search-lore", "&fClick to search")));
      if (!var1.query.isBlank()) {
         var16.add(this.gui("search-query", "&7{query}").replace("{query}", var1.query));
      }

      var1.inventory.setItem(var14[3], this.legacyItem("select-item", 3, Material.OAK_SIGN, this.gui("item-picker.search-name", "&aSEARCH"), var16));
      String var17 = var1.page + 1 < var4 ? this.gui("buttons.next-page", "&aNEXT PAGE") : this.gui("item-picker.last-page-name", "&aLAST PAGE");
      String var13 = var1.page + 1 < var4
         ? this.gui("button-lore.next-page", "&7Click to view the next page")
         : this.gui("item-picker.last-page-lore", "&7There are no more pages");
      var1.inventory.setItem(var14[4], this.legacyItem("select-item", 4, Material.ARROW, var17, List.of(var13)));
   }

   private void footer(IceOrders.Menu var1, int var2) {
      if (var1.page > 0) {
         var1.inventory
            .setItem(
               45,
               this.button(
                  Material.ARROW,
                  this.gui("buttons.previous-page", "&fPrevious Page"),
                  this.gui("button-lore.previous-page", "&7&oClick to view previous page")
               )
            );
      }

      if (var1.kind != IceOrders.Kind.SELECT) {
         String[] var3 = new String[]{
            this.gui("filters.most-per-item", "Most Per Item"),
            this.gui("filters.most-paid", "Most Paid"),
            this.gui("filters.recently-listed", "Recently Listed")
         };
         ArrayList<String> var4 = new ArrayList<>(List.of(this.gui("button-lore.click-to-change", "&7&oClick to change"), ""));

         for (int var5 = 0; var5 < 3; var5++) {
            var4.add((var5 == var1.filter ? this.gui("selected-color", "&f") : this.gui("unselected-color", "&8")) + this.gui("bullet", "•") + " " + var3[var5]);
         }

         var1.inventory.setItem(47, this.button(Material.HOPPER, this.gui("buttons.filter", "&fFilter"), var4.toArray(String[]::new)));
      }

      var1.inventory
         .setItem(48, this.button(Material.AMETHYST_SHARD, this.gui("buttons.refresh", "&fRefresh"), this.gui("button-lore.refresh", "&7&oClick to refresh")));
      var1.inventory
         .setItem(49, this.button(Material.BOOK, this.gui("buttons.orders", "&fOrders"), this.gui("button-lore.orders", "&7Request and deliver items")));
      var1.inventory
         .setItem(
            50,
            this.button(
               Material.OAK_SIGN,
               this.gui("buttons.search", "&fSearch"),
               this.gui("button-lore.search", "&7&oClick to search"),
               var1.query.isBlank() ? "" : this.gui("search-query", "&7{query}").replace("{query}", var1.query)
            )
         );
      var1.inventory
         .setItem(
            51,
            this.button(Material.CHEST, this.gui("buttons.your-orders", "&fYour Orders"), this.gui("button-lore.your-orders", "&7&oClick to view your orders"))
         );
      if (var1.page + 1 < var2) {
         var1.inventory
            .setItem(
               53, this.button(Material.ARROW, this.gui("buttons.next-page", "&fNext Page"), this.gui("button-lore.next-page", "&7&oClick to view next page"))
            );
      }
   }

   private void menuClick(Player var1) {
      boolean var2 = true;
      if (Bukkit.getPluginManager().getPlugin("SakuraMainEconomy") instanceof SakuraZSuite var3) {
         var2 = var3.playerSettingEnabled(var1.getUniqueId(), "notifications.server-sounds", true);
      }

      if (this.config.getBoolean("gui.click.enabled", true) && var2) {
         String var8 = this.config.getString("gui.click.sound", "minecraft:ui.button.click");
         float var9 = (float)this.config.getDouble("gui.click.volume", 0.45);
         float var5 = (float)this.config.getDouble("gui.click.pitch", 1.0);
         if (var8 == null || var8.isBlank() || !Float.isFinite(var9) || var9 < 0.0F || !Float.isFinite(var5) || var5 <= 0.0F) {
            return;
         }

         try {
            var1.playSound(var1.getLocation(), var8, var9, var5);
         } catch (RuntimeException var7) {
            this.plugin.getLogger().log(Level.WARNING, "Could not play Order GUI click sound '" + var8 + "'", var7);
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
   public void click(InventoryClickEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof IceOrders.Menu var2) {
         boolean var12 = var1.isCancelled();
         if (!(var1.getWhoClicked() instanceof Player var4 && var2.owner.equals(var4.getUniqueId()))) {
            var1.setCancelled(true);
         } else if (var2.kind == IceOrders.Kind.DELIVER) {
            IceOrders.Delivery var14 = this.deliveries.get(var2.owner);
            if (!var12 && var14 != null && var14.phase == IceOrders.Phase.DEPOSIT) {
               this.later(() -> {
                  if (this.deliveries.get(var2.owner) == var14) {
                     this.checkpoint(var4, var14);
                  }
               });
            } else {
               var1.setCancelled(true);
            }
         } else {
            var1.setCancelled(true);
            ClickType var13 = var1.getClick();
            boolean var6 = var13 == ClickType.SHIFT_RIGHT && var4.hasPermission("order-manager");
            if (!var12 && var4.hasPermission("icecurrencies.order") && (var13 == ClickType.LEFT || var13 == ClickType.RIGHT || var6)) {
               this.menuClick(var4);
               int var7 = var1.getRawSlot();
               UUID var8 = var2.ids.get(var7);
               Material var9 = var2.materials.get(var7);
               List var10 = var2.portions;
               int var11 = var2.revision;
               this.later(() -> {
                  if (var4.isOnline() && var4.getOpenInventory().getTopInventory() == var2.inventory && var11 == var2.revision) {
                     this.handle(var4, var2, var7, var8, var9, var10, var13);
                  }
               });
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
   public void drag(InventoryDragEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof IceOrders.Menu var2) {
         if (var2.kind == IceOrders.Kind.DELIVER) {
            IceOrders.Delivery var6 = this.deliveries.get(var2.owner);
            if (var6 == null || var6.phase != IceOrders.Phase.DEPOSIT) {
               var1.setCancelled(true);
               return;
            }

            if (!var1.isCancelled() && var1.getWhoClicked() instanceof Player var4) {
               this.later(() -> {
                  if (this.deliveries.get(var2.owner) == var6) {
                     this.checkpoint(var4, var6);
                  }
               });
            }
         } else {
            var1.setCancelled(true);
         }
      }
   }

   private void handle(Player var1, IceOrders.Menu var2, int var3, UUID var4, Material var5, List<OrderBook.Portion<ItemStack>> var6, ClickType var7) {
      if (this.plugin.combatBlocked(var1, "order")) {
         this.combatStarted(var1);
      } else {
         this.sweep();

         try {
            if (var2.kind == IceOrders.Kind.SELECT) {
               int[] var8 = this.selectItemControlSlots(var2);
               if (var3 == var8[0] || var3 == var8[4]) {
                  if (var3 == var8[0] && var2.page == 0) {
                     this.openLegacyNewOrder(var1, var2.draft);
                     return;
                  }

                  List var23 = this.selectMaterials(var2);
                  int var24 = Math.max(1, (var23.size() + this.pickerPageSize(var2) - 1) / this.pickerPageSize(var2));
                  int var25 = var2.page;
                  var2.page = Math.max(0, Math.min(var24 - 1, var2.page + (var3 == var8[0] ? -1 : 1)));
                  if (var2.draft != null) {
                     var2.draft.selectPage = var2.page;
                  }

                  this.refresh(var1, var2);
                  if (var2.page != var25) {
                     IceMenuSounds.page(var1);
                  }

                  return;
               }

               if (var3 == var8[1]) {
                  var2.reverseSort = !var2.reverseSort;
                  var2.page = 0;
                  if (var2.draft != null) {
                     var2.draft.reverseSort = var2.reverseSort;
                  }

                  this.refresh(var1, var2);
                  return;
               }

               if (var3 == var8[2]) {
                  var2.filter = (var2.filter + 1) % this.pickerCategories().size();
                  var2.page = 0;
                  if (var2.draft != null) {
                     var2.draft.category = this.pickerCategories().get(var2.filter);
                     var2.draft.selectPage = 0;
                  }

                  this.refresh(var1, var2);
                  return;
               }

               if (var3 == var8[3]) {
                  this.search(var1, var2);
                  return;
               }
            }

            if ((var3 == 45 || var3 == 53) && (var2.kind == IceOrders.Kind.PUBLIC || var2.kind == IceOrders.Kind.OWN || var2.kind == IceOrders.Kind.COLLECT)) {
               ItemStack var21 = var2.inventory.getItem(var3);
               if (var21 != null && var21.getType() == Material.ARROW) {
                  int var22 = var2.page;
                  var2.page += var3 == 45 ? -1 : 1;
                  this.refresh(var1, var2);
                  if (var2.page != var22) {
                     IceMenuSounds.page(var1);
                  }

                  return;
               }

               return;
            }

            if (var2.kind == IceOrders.Kind.PUBLIC || var2.kind == IceOrders.Kind.OWN) {
               if (var4 != null) {
                  OrderBook.Entry var20 = this.book.entries.get(var4);
                  if (var20 == null) {
                     throw new IllegalArgumentException("This order is no longer available.");
                  }

                  if (var2.kind == IceOrders.Kind.PUBLIC && var7 == ClickType.SHIFT_RIGHT) {
                     if (var1.hasPermission("order-manager")) {
                        this.cancelManagedOrder(var1, var2, var20);
                     }

                     return;
                  }

                  if (var20.owner().equals(var1.getUniqueId())) {
                     this.open(var1, this.menu(var1, IceOrders.Kind.EDIT, var4));
                  } else {
                     this.beginDelivery(var1, var4);
                  }

                  return;
               }

               if (var2.kind == IceOrders.Kind.OWN && var3 >= 0 && var3 < this.orderSlots(var1)) {
                  IceOrders.Draft var19 = new IceOrders.Draft();
                  this.drafts.put(var1.getUniqueId(), var19);
                  if (DialogClientSupport.supportsNativeDialogs(var1)) {
                     this.review(var1, var19);
                  } else {
                     this.openLegacyNewOrder(var1, var19);
                  }

                  return;
               }
            }

            if (var2.kind == IceOrders.Kind.SELECT && var5 != null) {
               if (this.allowed(var5) && this.drafts.get(var1.getUniqueId()) == var2.draft) {
                  var2.draft.material = var5;
                  var2.draft.selectQuery = var2.query;
                  var2.draft.selectPage = var2.page;
                  this.itemChosen(var1, var2.draft);
                  return;
               }

               return;
            }

            if (var2.kind == IceOrders.Kind.NEW_ORDER) {
               IceOrders.Draft var18 = var2.draft;
               if (var18 != null && this.drafts.get(var1.getUniqueId()) == var18) {
                  int var9 = var2.inventory.getSize();
                  int var10 = this.legacySlot("new-order", 0, 10, var9);
                  int var11 = this.legacySlot("new-order", 1, 13, var9);
                  int var12 = this.legacySlot("new-order", 2, 14, var9);
                  int var13 = this.legacySlot("new-order", 3, 15, var9);
                  int var14 = this.legacySlot("new-order", 4, 16, var9);
                  if (var3 == var10) {
                     this.drafts.remove(var1.getUniqueId(), var18);
                     this.open(var1, this.menu(var1, IceOrders.Kind.OWN, null));
                  } else if (var3 == var11) {
                     this.select(var1, var18, var18.selectQuery, var18.selectPage);
                  } else if (var3 == var12) {
                     this.legacyAmount(var1, var18);
                  } else if (var3 == var13) {
                     this.legacyPrice(var1, var18);
                  } else if (var3 == var14) {
                     this.create(var1, var18);
                  }

                  return;
               }

               return;
            }

            if (var2.kind == IceOrders.Kind.EDIT) {
               OrderBook.Entry var17 = this.book.owned(var2.order, var1.getUniqueId());
               if (var3 == 13 && var17.status() == OrderBook.Status.ACTIVE) {
                  this.open(var1, this.menu(var1, IceOrders.Kind.CANCEL, var17.id()));
                  return;
               }

               if (var3 == (var17.status() == OrderBook.Status.ACTIVE ? 15 : 13)) {
                  if (var17.items().isEmpty()) {
                     this.msg(var1, "nothing-collect");
                     return;
                  }

                  this.open(var1, this.menu(var1, IceOrders.Kind.COLLECT, var17.id()));
                  return;
               }

               return;
            }

            if (var2.kind == IceOrders.Kind.CANCEL) {
               if (var3 == 10) {
                  this.open(var1, this.menu(var1, IceOrders.Kind.EDIT, var2.order));
                  return;
               }

               if (var3 == 16) {
                  this.plugin
                     .orderCommit(
                        () -> this.book
                           .close(
                              var2.order, var1.getUniqueId(), System.currentTimeMillis(), this.retention, OrderBook.Status.CANCELLED, this.plugin::orderCredit
                           )
                     );
                  var1.closeInventory();
                  this.msgChat(var1, "cancelled");
                  return;
               }

               return;
            }

            if (var2.kind == IceOrders.Kind.CONFIRM) {
               IceOrders.Delivery var16 = this.deliveries.get(var1.getUniqueId());
               if (var16 == null) {
                  return;
               }

               if (var3 == 11) {
                  var16.phase = IceOrders.Phase.DEPOSIT;
                  this.resume(var1, var16);
               } else if (var3 == 15) {
                  this.confirm(var1, var16);
               }

               return;
            }

            if (var2.kind == IceOrders.Kind.COLLECT) {
               if (var3 >= 0 && var3 < var6.size()) {
                  this.collect(var1, var2, List.of((OrderBook.Portion<ItemStack>)var6.get(var3)), 0);
                  return;
               }

               if (var3 != 51 && var3 != 52) {
                  return;
               }

               if (var6.isEmpty()) {
                  this.msg(var1, var3 == 51 ? "nothing-sell" : "nothing-drop");
                  return;
               }

               this.collect(var1, var2, var6, var3 == 51 ? 1 : 2);
               return;
            }

            switch (var3) {
               case 47:
                  var2.filter = (var2.filter + 1) % 3;
                  var2.page = 0;
               case 48:
                  this.refresh(var1, var2);
                  break;
               case 49:
                  this.open(var1, this.menu(var1, IceOrders.Kind.PUBLIC, null));
                  return;
               case 50:
                  this.search(var1, var2);
                  return;
               case 51:
                  this.open(var1, this.menu(var1, IceOrders.Kind.OWN, null));
                  return;
               default:
                  return;
            }
         } catch (Exception var15) {
            this.failure(var1, var15);
            this.refresh(var1, var2);
         }
      }
   }

   private void cancelManagedOrder(Player var1, IceOrders.Menu var2, OrderBook.Entry<ItemStack> var3) {
      if (var3.status() == OrderBook.Status.ACTIVE && var3.expires() > System.currentTimeMillis()) {
         long var4 = System.currentTimeMillis();

         try {
            this.plugin.orderCommit(() -> this.book.close(var3.id(), var3.owner(), var4, this.retention, OrderBook.Status.CANCELLED, this.plugin::orderCredit));
         } catch (Exception var9) {
            this.failure(var1, var9);
            this.refresh(var1, var2);
            return;
         }

         String var6 = this.name(Material.valueOf(var3.material()));
         String var7 = this.money(var3.escrow());
         this.msgChat(var1, "manager-cancelled", "owner", var3.ownerName(), "item", var6, "refund", var7);
         Player var8 = Bukkit.getPlayer(var3.owner());
         if (var8 != null) {
            this.msgChat(var8, "cancelled-by-manager", "item", var6, "refund", var7);
         }

         this.refresh(var1, var2);
      } else {
         this.msg(var1, "unavailable");
         this.refresh(var1, var2);
      }
   }

   private void refresh(Player var1, IceOrders.Menu var2) {
      if (var1.getOpenInventory().getTopInventory() == var2.inventory) {
         this.render(var1, var2);
         var1.getOpenInventory().setTitle(this.title(var2));
      }
   }

   private void later(Runnable var1) {
      if (!this.stopping && this.plugin.isEnabled()) {
         Bukkit.getScheduler().runTask(this.plugin.suite(), var1);
      }
   }

   private void search(Player var1, IceOrders.Menu var2) {
      UUID var3 = UUID.randomUUID();
      this.dialogs.put(var1.getUniqueId(), var3);
      if (!DialogClientSupport.supportsNativeDialogs(var1)) {
         var1.closeInventory();
      }
      OrderDialogs.searchInput(
         var1,
         this.config,
         var2.query,
         this.config.getStringList("gui.search-sign.lines"),
         this.plugin.searchSignGui(),
         this.config.getString("messages.search-too-long", "&cSearch query is too long."),
         var4 -> this.callback(var1, var3, () -> {
            var2.query = var4 == null ? "" : var4.strip();
            if (var2.query.length() > 80) {
               var2.query = var2.query.substring(0, 80);
            }

            var2.page = 0;
            if (var2.draft != null) {
               var2.draft.selectQuery = var2.query;
               var2.draft.selectPage = 0;
            }

            this.open(var1, var2);
         }),
         () -> this.callback(var1, var3, () -> this.open(var1, var2))
      );
   }

   private void callback(Player var1, UUID var2, Runnable var3) {
      this.callback(var1, var2, var3, false);
   }

   private void callbackPersistent(Player var1, UUID var2, Runnable var3) {
      this.callback(var1, var2, var3, true);
   }

   private void callback(Player var1, UUID var2, Runnable var3, boolean var4) {
      this.later(
         () -> {
            if (var1.isOnline()
               && var2.equals(this.dialogs.get(var1.getUniqueId()))
               && !this.deliveries.containsKey(var1.getUniqueId())
               && var1.hasPermission("icecurrencies.order")) {
               if (this.plugin.combatBlocked(var1, "order")) {
                  this.dialogs.remove(var1.getUniqueId());
                  this.combatStarted(var1);
               } else {
                  if (!var4) {
                     this.dialogs.remove(var1.getUniqueId());
                  }
                  var3.run();
               }
            }
         }
      );
   }

   private void openLegacyNewOrder(Player var1, IceOrders.Draft var2) {
      if (var2 != null && this.drafts.get(var1.getUniqueId()) == var2) {
         IceOrders.Menu var3 = new IceOrders.Menu(var1.getUniqueId(), IceOrders.Kind.NEW_ORDER);
         var3.draft = var2;
         this.open(var1, var3);
      }
   }

   private void openLegacyItemSelect(Player var1, IceOrders.Draft var2, String var3, int var4) {
      IceOrders.Menu var5 = new IceOrders.Menu(var1.getUniqueId(), IceOrders.Kind.SELECT);
      var5.draft = var2;
      var5.query = var3;
      var5.page = var4;
      var5.reverseSort = var2.reverseSort;
      var5.filter = Math.max(0, this.pickerCategories().indexOf(var2.category));
      this.open(var1, var5);
   }

   private void legacyAmount(Player var1, IceOrders.Draft var2) {
      UUID var3 = this.prepare(var1, var2);
      this.plugin
         .searchSignGui()
         .open(
            var1,
            Long.toString(var2.amount),
            this.config.getStringList("gui.amount-sign.lines"),
            this.config.getString("messages.invalid-amount", "&cEnter a valid amount."),
            var4 -> this.callback(var1, var3, () -> {
               try {
                  long var4x = PaymentTransfer.parse(var4 == null ? "" : var4.strip(), 1).longValueExact();
                  if (var4x < 1L || var4x > this.maxAmount) {
                     throw new IllegalArgumentException();
                  }

                  var2.amount = var4x;
                  this.openLegacyNewOrder(var1, var2);
               } catch (Exception var6) {
                  this.msg(var1, "invalid-amount", "max", this.num(this.maxAmount));
                  this.legacyAmount(var1, var2);
               }
            }),
            () -> this.callback(var1, var3, () -> this.openLegacyNewOrder(var1, var2))
         );
   }

   private void legacyPrice(Player var1, IceOrders.Draft var2) {
      UUID var3 = this.prepare(var1, var2);
      this.plugin
         .searchSignGui()
         .open(
            var1,
            var2.price.toPlainString(),
            this.config.getStringList("gui.price-sign.lines"),
            this.config.getString("messages.invalid-price", "&cEnter a valid price."),
            var4 -> this.callback(var1, var3, () -> {
               try {
                  BigDecimal var4x = PaymentTransfer.parse(var4 == null ? "" : var4.strip(), 0);
                  if (var4x.signum() <= 0) {
                     throw new IllegalArgumentException();
                  }

                  var2.price = var4x;
                  this.openLegacyNewOrder(var1, var2);
               } catch (Exception var5) {
                  this.msg(var1, "invalid-price");
                  this.legacyPrice(var1, var2);
               }
            }),
            () -> this.callback(var1, var3, () -> this.openLegacyNewOrder(var1, var2))
         );
   }

   private void select(Player var1, IceOrders.Draft var2) {
      this.select(var1, var2, var2.selectQuery, var2.selectPage);
   }

   private void select(Player var1, IceOrders.Draft var2, String var3) {
      this.select(var1, var2, var3, 0);
   }

   private void select(Player var1, IceOrders.Draft var2, String var3, int var4) {
      if (this.drafts.get(var1.getUniqueId()) == var2) {
         var2.selectQuery = var3 == null ? "" : var3;
         var2.selectPage = Math.max(0, var4);
         if (!DialogClientSupport.supportsNativeDialogs(var1)) {
            this.openLegacyItemSelect(var1, var2, var2.selectQuery, var2.selectPage);
         } else {
            UUID var5 = this.prepare(var1, var2);
            List var6 = Arrays.stream(Material.values())
               .filter(this::allowed)
               .filter(var2x -> AuctionSearch.matches(this.name(var2x), false, var2.selectQuery))
               .sorted(Comparator.comparing(this::name, String.CASE_INSENSITIVE_ORDER))
               .toList();
            OrderDialogs.select(
               var1,
               this.config,
               var2.material,
               var2.selectQuery,
               var2.selectPage,
               var6,
               this::name,
               this.config.getStringList("gui.search-sign.lines"),
               this.plugin.searchSignGui(),
               this.config.getString("messages.search-too-long", "&cSearch query is too long."),
               var4x -> this.callback(var1, var5, () -> this.select(var1, var2, var2.selectQuery, var4x)),
               var4x -> this.callback(var1, var5, () -> {
                  if (this.drafts.get(var1.getUniqueId()) == var2) {
                     String var4xx = var4x == null ? "" : var4x.strip();
                     if (var4xx.length() > 80) {
                        var4xx = var4xx.substring(0, 80);
                     }

                     this.select(var1, var2, var4xx, 0);
                  }
               }),
               var4x -> this.callback(var1, var5, () -> {
                  if (this.drafts.get(var1.getUniqueId()) == var2 && this.allowed(var4x)) {
                     var2.material = var4x;
                     this.itemChosen(var1, var2);
                  }
               }),
               () -> this.callback(var1, var5, () -> this.select(var1, var2, "", 0)),
               () -> this.callback(var1, var5, () -> {
                  if (this.drafts.get(var1.getUniqueId()) == var2) {
                     if (var2.reviewing) {
                        this.review(var1, var2);
                     } else {
                        this.drafts.remove(var1.getUniqueId(), var2);
                        this.closeOrderDialog(var1);
                        this.open(var1, this.menu(var1, IceOrders.Kind.OWN, null));
                     }
                  }
               })
            );
         }
      }
   }

   private void itemChosen(Player var1, IceOrders.Draft var2) {
      var2.enchantments.clear();
      var2.enchantmentNotice = "";
      var2.enchantmentPage = 0;
      List<Enchantment> var3 = this.availableEnchantments(var2.material);
      if (var3.isEmpty()) {
         this.continueAfterEnchantments(var1, var2);
      } else {
         this.enchantments(var1, var2, var3, 0);
      }
   }

   private List<Enchantment> availableEnchantments(Material var1) {
      ItemStack var2 = new ItemStack(var1);
      ArrayList<Enchantment> var3 = new ArrayList<>();
      for (Enchantment var4 : Registry.ENCHANTMENT) {
         if (var4.canEnchantItem(var2)) {
            var3.add(var4);
         }
      }

      var3.sort(
         Comparator.comparingInt((Enchantment var0) -> {
            if (var0.isCursed()) {
               return 0;
            }
            return switch (var0.getKey().getKey()) {
               case "unbreaking" -> 1;
               case "mending" -> 2;
               default -> 3;
            };
         }).thenComparing(var0 -> OrderDialogs.enchantmentName(var0), String.CASE_INSENSITIVE_ORDER)
      );
      return List.copyOf(var3);
   }

   private void enchantments(Player var1, IceOrders.Draft var2, List<Enchantment> var3, int var4) {
      boolean nativeDialog = DialogClientSupport.supportsNativeDialogs(var1);
      UUID var5 = this.prepareDialog(var1, var2);
      var2.enchantmentPage = Math.max(0, var4);
      OrderDialogs.enchantments(
         var1,
         this.config,
         this.orderItem(var2.material, this.enchantmentKeys(var2.enchantments)),
         this.name(var2.material),
         var3,
         var2.enchantments,
         var2.enchantmentPage,
         var2.enchantmentNotice,
         (var6, var7) -> {
            Runnable var8 = () -> {
               if (this.drafts.get(var1.getUniqueId()) == var2) {
                  if (Integer.valueOf(var7).equals(var2.enchantments.get(var6))) {
                     var2.enchantments.remove(var6);
                  } else {
                     if (var2.enchantments.keySet().stream()
                           .anyMatch(existing -> !existing.equals(var6) && (var6.conflictsWith(existing) || existing.conflictsWith(var6)))) {
                           var2.enchantmentNotice = this.config.getString(
                              "gui.dialog.enchantments-conflict-message",
                              "&cCannot add this enchantment!"
                           );
                           this.enchantments(var1, var2, var3, var2.enchantmentPage);
                           return;
                     }

                     var2.enchantments.put(var6, var7);
                  }

                  var2.enchantmentNotice = "";
                  this.enchantments(var1, var2, var3, var2.enchantmentPage);
               }
            };
            if (nativeDialog) {
               this.callbackPersistent(var1, var5, var8);
            } else {
               this.callback(var1, var5, var8);
            }
         },
         var6 -> this.callback(var1, var5, () -> {
            if (this.drafts.get(var1.getUniqueId()) == var2) {
               this.enchantments(var1, var2, var3, var6);
            }
         }),
         () -> this.callback(var1, var5, () -> {
            if (this.drafts.get(var1.getUniqueId()) == var2) {
               var2.enchantments.clear();
               this.select(var1, var2);
            }
         }),
         () -> this.callback(var1, var5, () -> {
            if (this.drafts.get(var1.getUniqueId()) == var2) {
               var2.enchantments.clear();
               this.continueAfterEnchantments(var1, var2);
            }
         }),
         var6 -> {
            Runnable var7 = () -> {
               if (this.drafts.get(var1.getUniqueId()) == var2) {
                  var2.enchantments.clear();
                  var2.enchantments.putAll(var6);
                  this.dialogs.remove(var1.getUniqueId(), var5);
                  this.continueAfterEnchantments(var1, var2);
               }
            };
            if (nativeDialog) {
               this.callbackPersistent(var1, var5, var7);
            } else {
               this.callback(var1, var5, var7);
            }
         }
      );
   }

   private void continueAfterEnchantments(Player var1, IceOrders.Draft var2) {
      if (DialogClientSupport.supportsNativeDialogs(var1)) {
         if (var2.reviewing) {
            this.review(var1, var2);
         } else {
            this.amount(var1, var2);
         }
      } else {
         this.openLegacyNewOrder(var1, var2);
      }
   }

   private UUID prepare(Player var1, IceOrders.Draft var2) {
      if (!DialogClientSupport.supportsNativeDialogs(var1)) {
         this.returnCursorToInventory(var1);
         var1.closeInventory();
      }
      return this.prepareDialog(var1, var2);
   }

   private UUID prepareDialog(Player var1, IceOrders.Draft var2) {
      var2.token = UUID.randomUUID();
      this.dialogs.put(var1.getUniqueId(), var2.token);
      return var2.token;
   }

   private void amount(Player var1, IceOrders.Draft var2) {
      UUID var3 = this.prepare(var1, var2);
      OrderDialogs.input(
         var1,
         this.config,
         "amount-title",
         "How many?",
         this.orderItem(var2.material, this.enchantmentKeys(var2.enchantments)),
         "amount-label",
         "Amount",
         Long.toString(var2.amount),
         "next",
         "Next",
         var4 -> this.callback(var1, var3, () -> {
            try {
               long var4x = PaymentTransfer.parse(var4 == null ? "" : var4.strip(), 1).longValueExact();
               if (var4x < 1L || var4x > this.maxAmount) {
                  throw new IllegalArgumentException();
               }

               var2.amount = var4x;
               if (var2.reviewing) {
                  this.review(var1, var2);
               } else {
                  this.price(var1, var2);
               }
            } catch (Exception var6) {
               this.msg(var1, "invalid-amount", "max", this.num(this.maxAmount));
               this.amount(var1, var2);
            }
         }),
         () -> this.callback(var1, var3, () -> {
            if (var2.reviewing) {
               this.review(var1, var2);
            } else {
               this.select(var1, var2);
            }
         })
      );
   }

   private void price(Player var1, IceOrders.Draft var2) {
      UUID var3 = this.prepare(var1, var2);
      OrderDialogs.input(
         var1,
         this.config,
         "price-title",
         "Price per item",
         this.orderItem(var2.material, this.enchantmentKeys(var2.enchantments)),
         "price-label",
         "Price",
         var2.price.toPlainString(),
         "next",
         "Next",
         var4 -> this.callback(var1, var3, () -> {
            try {
               BigDecimal var4x = PaymentTransfer.parse(var4 == null ? "" : var4.strip(), 0);
               if (var4x.signum() <= 0) {
                  throw new IllegalArgumentException();
               }

               var2.price = var4x;
               this.review(var1, var2);
            } catch (Exception var5) {
               this.msg(var1, "invalid-price");
               this.price(var1, var2);
            }
         }),
         () -> this.callback(var1, var3, () -> {
            if (var2.reviewing) {
               this.review(var1, var2);
            } else {
               this.amount(var1, var2);
            }
         })
      );
   }

   private void review(Player var1, IceOrders.Draft var2) {
      var2.reviewing = true;
      UUID var3 = this.prepare(var1, var2);
      BigDecimal var4 = var2.price.multiply(BigDecimal.valueOf(var2.amount));
      boolean var5 = new BigDecimal(this.plugin.rawValue(var1.getUniqueId(), 0)).compareTo(var4) < 0;
      OrderDialogs.review(
         var1,
         this.config,
         this.orderItem(var2.material, this.enchantmentKeys(var2.enchantments)),
         this.orderDisplayName(var2.material, this.enchantmentKeys(var2.enchantments)),
         this.num(var2.amount),
         this.money(var2.price),
         this.money(var4),
         var5,
         var3,
         () -> this.callback(var1, var3, () -> {
            this.drafts.remove(var1.getUniqueId());
            this.closeOrderDialog(var1);
            this.open(var1, this.menu(var1, IceOrders.Kind.OWN, null));
         }),
         () -> this.callback(var1, var3, () -> this.select(var1, var2)),
         () -> this.callback(var1, var3, () -> this.amount(var1, var2)),
         () -> this.callback(var1, var3, () -> this.price(var1, var2)),
         () -> this.callback(var1, var3, () -> this.create(var1, var2))
      );
   }

   private void create(Player var1, IceOrders.Draft var2) {
      this.sweep();
      if (this.drafts.get(var1.getUniqueId()) == var2
         && this.allowed(var2.material)
         && var2.amount >= 1L
         && var2.amount <= this.maxAmount
         && var2.price.signum() > 0) {
         long var3 = System.currentTimeMillis();
         OrderBook.Entry var5 = new OrderBook.Entry(
            UUID.randomUUID(),
            var1.getUniqueId(),
            var1.getName(),
            var2.material.name(),
            this.enchantmentKeys(var2.enchantments),
            var2.amount,
            0L,
            var2.price,
            var3,
            var3 + this.lifetime,
            0L,
            OrderBook.Status.ACTIVE,
            List.of()
         );

         try {
            this.plugin.orderCommit(() -> this.book.create(var5, this.activeOrderLimit(var1), var2xx -> this.plugin.orderDebit(var1.getUniqueId(), var2xx)));
         } catch (Exception var7) {
            this.failure(var1, var7);
            if (DialogClientSupport.supportsNativeDialogs(var1)) {
               this.review(var1, var2);
            } else {
               this.openLegacyNewOrder(var1, var2);
            }

            return;
         }

         this.drafts.remove(var1.getUniqueId());
         this.closeOrderDialog(var1);
         var1.closeInventory();
         this.broadcastCreated(var1, this.num(var2.amount), this.plural(var2.material, var2.amount), var2.price);
      }
   }

   private void closeOrderDialog(Player var1) {
      if (DialogClientSupport.supportsNativeDialogs(var1)) {
         var1.closeDialog();
      }
   }

   private void beginDelivery(Player var1, UUID var2) {
      OrderBook.Entry var3 = this.book.entries.get(var2);
      if (var3 != null && var3.status() == OrderBook.Status.ACTIVE && var3.expires() > System.currentTimeMillis()) {
         IceOrders.Delivery var4 = new IceOrders.Delivery(var1.getUniqueId(), var2);
         this.deliveries.put(var4.owner, var4);
         this.open(var1, var4.menu);
      } else {
         throw new IllegalArgumentException("This order is no longer accepting items.");
      }
   }

   private List<ItemStack> contents(IceOrders.Delivery var1) {
      ArrayList var2 = new ArrayList();
      if (var1.menu.inventory != null) {
         for (ItemStack var6 : var1.menu.inventory.getContents()) {
            if (var6 != null && !var6.getType().isAir() && var6.getAmount() > 0) {
               var2.add(var6.clone());
            }
         }
      }

      return List.copyOf(var2);
   }

   private List<ItemStack> contentsToReturn(IceOrders.Delivery var1) {
      ArrayList var2 = new ArrayList(this.contents(var1));
      var1.pendingReturns.forEach(var2x -> var2.add(var2x.clone()));
      return List.copyOf(var2);
   }

   private void store(IceOrders.Delivery var1) {
      this.store(var1, var1.pendingReturns);
   }

   private void store(IceOrders.Delivery var1, List<ItemStack> var2) {
      ArrayList var3 = new ArrayList(this.contents(var1));
      var2.forEach(var2x -> var3.add(var2x.clone()));
      List var4 = List.copyOf(var3);
      if (var4.isEmpty()) {
         this.buffers.remove(var1.owner);
      } else {
         this.buffers.put(var1.owner, var4);
      }
   }

   private boolean checkpoint(Player var1, IceOrders.Delivery var2) {
      if (this.contentsToReturn(var2).equals(this.buffers.getOrDefault(var2.owner, List.of()))) {
         return true;
      }

      try {
         this.plugin.orderCommit(() -> this.store(var2));
         this.savePlayer(var1);
         return true;
      } catch (Exception var4) {
         this.failure(var1, var4);
         return false;
      }
   }

   private boolean includeShulkerContents() {
      return this.config.getBoolean("include-shulker-contents", true);
   }

   private boolean isShulkerBox(ItemStack var1) {
      return var1.getType().name().endsWith("SHULKER_BOX");
   }

   private boolean isShulkerBox(Material var1) {
      return var1.name().endsWith("SHULKER_BOX");
   }

   private ItemStack[] shulkerContents(ItemStack var1) {
      if (!this.isShulkerBox(var1) || !(var1.getItemMeta() instanceof BlockStateMeta var2)) {
         return null;
      } else {
         return var2.getBlockState() instanceof ShulkerBox var5 ? this.copy(var5.getInventory().getContents()) : null;
      }
   }

   private ItemStack emptyShulkerBox(ItemStack var1) {
      ItemStack[] var2 = this.shulkerContents(var1);
      if (var2 == null) {
         throw new IllegalStateException("Could not read the shulker box contents.");
      } else if (Arrays.stream(var2).allMatch(var0 -> var0 == null || var0.getType().isAir())) {
         return var1.clone();
      } else {
         return this.updateShulkerContents(var1, new ItemStack[var2.length]);
      }
   }

   private ItemStack updateShulkerContents(ItemStack var1, ItemStack[] var2) {
      ItemStack var3 = var1.clone();
      if (var3.getItemMeta() instanceof BlockStateMeta var4 && var4.getBlockState() instanceof ShulkerBox var5) {
         var5.getInventory().setContents(var2);
         var4.setBlockState(var5);
         var3.setItemMeta(var4);
         return var3;
      } else {
         throw new IllegalStateException("Could not read the shulker box contents.");
      }
   }

   private IceOrders.BoxRemoval removeFromShulker(ItemStack var1, OrderBook.Entry<ItemStack> var2, long var3) {
      ItemStack[] var5 = this.shulkerContents(var1);
      if (var5 != null && var3 > 0L) {
         long var6 = 0L;

         for (int var8 = 0; var8 < var5.length && var6 < var3; var8++) {
            ItemStack var9 = var5[var8];
            if (this.matchesOrderItem(var9, var2)) {
               ItemStack var10 = var9.clone();
               int var11 = (int)Math.min(var3 - var6, var10.getAmount());
               var10.setAmount(var10.getAmount() - var11);
               var5[var8] = var10.getAmount() == 0 ? null : var10;
               var6 = Math.addExact(var6, var11);
            }
         }

         return var6 == 0L ? new IceOrders.BoxRemoval(var1.clone(), 0L) : new IceOrders.BoxRemoval(this.updateShulkerContents(var1, var5), var6);
      } else {
         return new IceOrders.BoxRemoval(var1.clone(), 0L);
      }
   }

   private long matching(IceOrders.Delivery var1, OrderBook.Entry<ItemStack> var2) {
      long var3 = 0L;
      Material var5 = Material.valueOf(var2.material());

      for (ItemStack var7 : this.contents(var1)) {
         if (this.isShulkerBox(var5)) {
            if (this.isShulkerBox(var7)) {
               var3 = Math.addExact(var3, var7.getAmount());
            }
         } else if (this.isShulkerBox(var7)) {
            if (this.includeShulkerContents()) {
               ItemStack[] var8 = this.shulkerContents(var7);
               if (var8 != null) {
                  for (ItemStack var12 : var8) {
                     if (this.matchesOrderItem(var12, var2)) {
                        var3 = Math.addExact(var3, var12.getAmount());
                     }
                  }
               }
            }
         } else if (this.matchesOrderItem(var7, var2)) {
            var3 = Math.addExact(var3, var7.getAmount());
         }
      }

      return var3;
   }

   private void resume(Player var1, IceOrders.Delivery var2) {
      if (var2 != null && var2.phase != IceOrders.Phase.CLOSED && var1.isOnline() && !var1.isDead() && !this.stopping) {
         if (var2.phase != IceOrders.Phase.ANIMATING) {
            var2.handoff = true;

            try {
               this.open(var1, var2.phase == IceOrders.Phase.DEPOSIT ? var2.menu : this.menu(var1, IceOrders.Kind.CONFIRM, var2.order));
            } finally {
               var2.handoff = false;
            }
         }
      }
   }

   @EventHandler
   public void close(InventoryCloseEvent var1) {
      if (var1.getInventory().getHolder() instanceof IceOrders.Menu var2 && var1.getPlayer() instanceof Player var3) {
         IceOrders.Delivery var6 = this.deliveries.get(var3.getUniqueId());
         if (var6 != null && !var6.handoff && var6.phase != IceOrders.Phase.CLOSED && var6.phase != IceOrders.Phase.ANIMATING && !this.stopping) {
            if (var2.kind == IceOrders.Kind.DELIVER) {
               if (this.contents(var6).isEmpty()) {
                  this.deliveries.remove(var6.owner);
                  var6.phase = IceOrders.Phase.CLOSED;
                  this.checkpoint(var3, var6);
                  return;
               }

               var6.phase = IceOrders.Phase.CONFIRM;
               if (!this.checkpoint(var3, var6)) {
                  var6.phase = IceOrders.Phase.DEPOSIT;
               }

               this.later(() -> this.resume(var3, var6));
            } else if (var2.kind == IceOrders.Kind.CONFIRM) {
               var6.phase = IceOrders.Phase.DEPOSIT;
               this.later(() -> this.resume(var3, var6));
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void opening(InventoryOpenEvent var1) {
      if (var1.getPlayer() instanceof Player var2) {
         IceOrders.Delivery var6 = this.deliveries.get(var2.getUniqueId());
         if (var6 != null && !var6.handoff && var6.phase != IceOrders.Phase.CLOSED) {
            if (var1.getInventory() != var6.menu.inventory
               && !(
                  var1.getInventory().getHolder() instanceof IceOrders.Menu var4
                     && var4.kind == IceOrders.Kind.CONFIRM
                     && Objects.equals(var4.order, var6.order)
               )) {
               var1.setCancelled(true);
               this.later(() -> this.resume(var2, var6));
            }
         }
      }
   }

   private void confirm(final Player var1, final IceOrders.Delivery var2) {
      if (var2.phase == IceOrders.Phase.CONFIRM) {
         this.sweep();
         OrderBook.Entry var3 = this.book.entries.get(var2.order);
         if (var3 == null || var3.status() != OrderBook.Status.ACTIVE) {
            this.msg(var1, "unavailable");
            this.returnDelivery(var1, var2);
         } else if (this.matching(var2, var3) == 0L) {
            this.msg(var1, "no-matching");
         } else if (this.checkpoint(var1, var2)) {
            var2.phase = IceOrders.Phase.ANIMATING;
            var2.handoff = true;
            var1.closeInventory();
            var2.handoff = false;
            (new BukkitRunnable() {
                  int step = 0;

                  public void run() {
                     if (IceOrders.this.stopping
                        || !var1.isOnline()
                        || var1.isDead()
                        || IceOrders.this.deliveries.get(var2.owner) != var2
                        || var2.phase != IceOrders.Phase.ANIMATING) {
                        this.cancel();
                        if (var1.isOnline()) {
                           IceMenuSounds.stopOrderDelivery(var1);
                        }
                     } else if (this.step >= 8) {
                        this.cancel();
                        IceMenuSounds.stopOrderDelivery(var1);
                        IceOrders.this.finish(var1, var2);
                     } else {
                        if (this.step % 4 == 0) {
                           IceMenuSounds.orderDelivering(var1);
                        }

                        IceOrders.this.action(
                           var1, IceOrders.this.gui("delivery-animation", "&7Delivering {dots}").replace("{dots}", ".".repeat(this.step % 3 + 1))
                        );
                        this.step++;
                     }
                  }
               })
               .runTaskTimer(this.plugin.suite(), 0L, 5L);
         }
      }
   }

   private void finish(Player var1, IceOrders.Delivery var2) {
      if (this.plugin.combatBlocked(var1, "order")) {
         this.returnDelivery(var1, var2);
      } else {
         this.sweep();
         OrderBook.Entry var3 = this.book.entries.get(var2.order);
         if (var3 != null && var3.status() == OrderBook.Status.ACTIVE) {
            ItemStack[] var4 = this.copy(var2.menu.inventory.getContents());
            Material var5 = Material.valueOf(var3.material());
            ArrayList var6 = new ArrayList();
            boolean var7 = this.isShulkerBox(var5);
            if (var7) {
               try {
                  for (ItemStack var9 : var4) {
                     if (var9 != null && this.isShulkerBox(var9)) {
                        this.addOffered(var6, this.emptyShulkerBox(var9));
                     }
                  }
               } catch (RuntimeException var17) {
                  this.failure(var1, var17);
                  var2.phase = IceOrders.Phase.DEPOSIT;
                  this.resume(var1, var2);
                  return;
               }
            } else if (this.includeShulkerContents()) {
               for (ItemStack var10 : var4) {
                  if (var10 != null) {
                     if (this.isShulkerBox(var10)) {
                        ItemStack[] var11 = this.shulkerContents(var10);
                        if (var11 != null) {
                           for (ItemStack var15 : var11) {
                              if (this.matchesOrderItem(var15, var3)) {
                                 this.addOffered(var6, var15);
                              }
                           }
                        }
                     } else if (this.matchesOrderItem(var10, var3)) {
                        this.addOffered(var6, var10);
                     }
                  }
               }
            } else {
               for (ItemStack var23 : var4) {
                  if (var23 != null && !this.isShulkerBox(var23) && this.matchesOrderItem(var23, var3)) {
                     this.addOffered(var6, var23);
                  }
               }
            }

            long[] var18 = new long[]{0L};
            ArrayList<ItemStack> var19 = new ArrayList<>(var2.pendingReturns);

            try {
               this.plugin
                  .orderCommit(
                     () -> {
                        var18[0] = this.book
                           .deliver(
                              var3.id(),
                              System.currentTimeMillis(),
                              var6,
                              this.plugin::orderCredit,
                              var1.getUniqueId(),
                              ItemStack::isSimilar,
                              this.completedRetention
                           );
                        long var8 = var18[0];
                        ItemStack[] var10x = new ItemStack[var4.length];

                        for (int var11x = 0; var11x < var4.length; var11x++) {
                           ItemStack var12 = var4[var11x];
                           if (var12 != null) {
                              var12 = var12.clone();
                              if (var7) {
                                 if (this.isShulkerBox(var12) && var8 > 0L) {
                                    int var13x = (int)Math.min(var8, var12.getAmount());
                                    ItemStack[] var14x = this.shulkerContents(var12);
                                    if (var14x == null) {
                                       throw new IllegalStateException("Could not read the shulker box contents.");
                                    }

                                    for (int var15x = 0; var15x < var13x; var15x++) {
                                       for (ItemStack var16x : var14x) {
                                          if (var16x != null) {
                                             var19.add(var16x.clone());
                                          }
                                       }
                                    }

                                    var12.setAmount(var12.getAmount() - var13x);
                                    var8 -= var13x;
                                 }
                              } else if (this.isShulkerBox(var12)) {
                                 if (this.includeShulkerContents() && var8 > 0L) {
                                    IceOrders.BoxRemoval var13 = this.removeFromShulker(var12, var3, var8);
                                    var12 = var13.box();
                                    var8 -= var13.count();
                                 }
                              } else if (var8 > 0L && this.matchesOrderItem(var12, var3)) {
                                 int var15x = (int)Math.min(var8, var12.getAmount());
                                 var8 -= var15x;
                                 var12.setAmount(var12.getAmount() - var15x);
                              }

                              if (var12.getAmount() > 0) {
                                 var10x[var11x] = var12;
                              }
                           }
                        }

                        if (var8 != 0L) {
                           throw new IllegalStateException("Order delivery count did not match removed items.");
                        }

                        var2.menu.inventory.setContents(var10x);
                        this.store(var2, var19);
                     }
                  );
            } catch (Exception var16) {
               var2.menu.inventory.setContents(var4);
               this.failure(var1, var16);
               var2.phase = IceOrders.Phase.DEPOSIT;
               this.resume(var1, var2);
               return;
            }

            var2.pendingReturns = List.copyOf(var19);
            IceMenuSounds.orderDelivered(var1);
            BigDecimal var20 = var3.price().multiply(BigDecimal.valueOf(var18[0]));
            this.msgChat(
               var1, "delivered", "amount", this.num(var18[0]), "item", this.plural(Material.valueOf(var3.material()), var18[0]), "paid", this.money(var20)
            );
            Player var22 = Bukkit.getPlayer(var3.owner());
            if (var22 != null) {
               this.msg(
                  var22, "received", "supplier", var1.getName(), "amount", this.num(var18[0]), "item", this.plural(Material.valueOf(var3.material()), var18[0])
               );
               OrderBook.Entry var24 = this.book.entries.get(var3.id());
               if (var24 != null && var24.status() == OrderBook.Status.COMPLETE) {
                  this.msg(var22, "complete", "item", this.name(Material.valueOf(var3.material())));
               }
            }

            this.returnDelivery(var1, var2);
         } else {
            this.msg(var1, "unavailable");
            this.returnDelivery(var1, var2);
         }
      }
   }

   private void addOffered(List<OrderBook.Batch<ItemStack>> var1, ItemStack var2) {
      ItemStack var3 = var2.clone();
      var3.setAmount(1);
      var1.add(new OrderBook.Batch<>(UUID.randomUUID(), var3, var2.getAmount()));
   }

   private void returnDelivery(Player var1, IceOrders.Delivery var2) {
      IceMenuSounds.stopOrderDelivery(var1);
      var2.phase = IceOrders.Phase.CLOSED;
      var2.handoff = true;
      var1.closeInventory();
      var2.handoff = false;
      List var3 = this.contentsToReturn(var2);
      ItemStack[] var4 = this.copy(var2.menu.inventory.getContents());
      if (this.returnItems(var1, var3, () -> {
         this.buffers.remove(var2.owner);
         var2.menu.inventory.clear();
      })) {
         var2.pendingReturns = List.of();
         this.deliveries.remove(var2.owner);
         this.savePlayer(var1);
      } else {
         var2.menu.inventory.setContents(var4);
         var2.phase = IceOrders.Phase.DEPOSIT;
         this.resume(var1, var2);
      }
   }

   private boolean returnItems(Player var1, List<ItemStack> var2, Runnable var3) {
      ItemStack[] var4 = this.copy(var1.getInventory().getStorageContents());
      ArrayList<Item> var5 = new ArrayList<>();

      try {
         this.plugin.orderCommit(() -> {
            for (ItemStack var6 : var2) {
               for (ItemStack var8 : var1.getInventory().addItem(new ItemStack[]{var6.clone()}).values()) {
                  var5.add(this.drop(var1, var8));
               }
            }

            var3.run();
         });
         this.savePlayer(var1);
         return true;
      } catch (Exception var7) {
         var1.getInventory().setStorageContents(var4);
         var5.forEach(Entity::remove);
         this.failure(var1, var7);
         return false;
      }
   }

   private Item drop(Player var1, ItemStack var2) {
      Item var3 = var1.getWorld().dropItem(var1.getEyeLocation().add(0.0, -0.2, 0.0), var2.clone());
      var3.setVelocity(var1.getLocation().getDirection().multiply(0.3));
      var3.setPickupDelay(40);
      return var3;
   }

   private void recover(Player var1) {
      List var2 = this.buffers.get(var1.getUniqueId());
      if (var2 != null) {
         if (this.returnItems(var1, var2, () -> this.buffers.remove(var1.getUniqueId()))) {
            this.msg(var1, "recovered");
         }
      }
   }

   private void collect(Player var1, IceOrders.Menu var2, List<OrderBook.Portion<ItemStack>> var3, int var4) {
      if (!var3.isEmpty()) {
         this.book.owned(var2.order, var1.getUniqueId());
         ItemStack[] var5 = var3.stream().map(var0 -> {
            ItemStack var1x = ((ItemStack)var0.item()).clone();
            var1x.setAmount(var0.count());
            return var1x;
         }).toArray(ItemStack[]::new);
         ItemStack[] var6 = this.copy(var1.getInventory().getStorageContents());
         ArrayList<Item> var7 = new ArrayList<>();
         BigDecimal var8 = var4 == 1 ? this.plugin.orderSellPrice(var5) : BigDecimal.ZERO;

         try {
            this.plugin.orderCommit(() -> {
               this.book.take(var2.order, var1.getUniqueId(), var3);
               if (var4 == 1) {
                  this.plugin.orderCredit(var1.getUniqueId(), var8);
               } else if (var4 == 2) {
                  for (ItemStack var11 : var5) {
                     var7.add(this.drop(var1, var11));
                  }
               } else {
                  for (ItemStack var16 : var5) {
                     ItemStack[] var12 = ShopInventory.fit(var1.getInventory().getStorageContents(), var16, var16.getAmount());
                     if (var12 == null) {
                        throw new IllegalArgumentException("Your inventory is full.");
                     }

                     var1.getInventory().setStorageContents(var12);
                  }
               }
            });
         } catch (Exception var10) {
            var1.getInventory().setStorageContents(var6);
            var7.forEach(Entity::remove);
            this.failure(var1, var10);
            return;
         }

         this.savePlayer(var1);
         if (var4 == 1) {
            this.msg(var1, "sold", "paid", this.money(var8));
            var1.playSound(var1.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0F, 1.0F);
         }

         if (!this.book.entries.containsKey(var2.order)) {
            var1.closeInventory();
            this.open(var1, this.menu(var1, IceOrders.Kind.OWN, null));
         } else {
            this.refresh(var1, var2);
         }
      }
   }

   @EventHandler
   public void join(PlayerJoinEvent var1) {
      this.later(() -> this.recover(var1.getPlayer()));
   }

   @EventHandler
   public void quit(PlayerQuitEvent var1) {
      Player var2 = var1.getPlayer();
      this.drafts.remove(var2.getUniqueId());
      this.dialogs.remove(var2.getUniqueId());
      IceOrders.Delivery var3 = this.deliveries.get(var2.getUniqueId());
      if (var3 != null) {
         this.checkpoint(var2, var3);
         this.returnDelivery(var2, var3);
         this.deliveries.remove(var2.getUniqueId());
      }
   }

   @EventHandler
   public void death(PlayerDeathEvent var1) {
      Player var2 = var1.getEntity();
      IceOrders.Delivery var3 = this.deliveries.remove(var2.getUniqueId());
      this.drafts.remove(var2.getUniqueId());
      this.dialogs.remove(var2.getUniqueId());
      if (var3 != null) {
         this.checkpoint(var2, var3);
         var3.phase = IceOrders.Phase.CLOSED;
         List var4 = this.contents(var3);
         if (var1.getKeepInventory()) {
            ItemStack[] var5 = this.copy(var3.menu.inventory.getContents());
            if (!this.returnItems(var2, var4, () -> {
               this.buffers.remove(var3.owner);
               var3.menu.inventory.clear();
            })) {
               var3.menu.inventory.setContents(var5);
               this.checkpoint(var2, var3);
            }
         } else {
            try {
               this.plugin.orderCommit(() -> {
                  this.buffers.remove(var3.owner);
                  var3.menu.inventory.clear();
               });
               var1.getDrops().addAll(var4);
            } catch (Exception var6) {
               this.failure(var2, var6);
            }
         }
      }
   }

   void combatStarted(Player var1) {
      boolean var2 = this.dialogs.remove(var1.getUniqueId()) != null;
      this.drafts.remove(var1.getUniqueId());
      if (var2) {
         var1.closeDialog();
      }

      IceOrders.Delivery var3 = this.deliveries.get(var1.getUniqueId());
      if (var3 != null) {
         this.returnDelivery(var1, var3);
      }

      if (var1.getOpenInventory().getTopInventory().getHolder() instanceof IceOrders.Menu) {
         var1.closeInventory();
      }
   }

   void shutdown() {
      this.stopping = true;
      this.drafts.clear();
      this.dialogs.clear();

      for (Player var2 : Bukkit.getOnlinePlayers()) {
         IceOrders.Delivery var3 = this.deliveries.get(var2.getUniqueId());
         if (var3 != null) {
            if (!this.checkpoint(var2, var3)) {
               this.plugin.getLogger().severe("Cannot checkpoint delivery for " + var2.getName());
            }

            this.returnDelivery(var2, var3);
         }

         if (var2.getOpenInventory().getTopInventory().getHolder() instanceof IceOrders.Menu) {
            var2.closeInventory();
         }
      }

      this.deliveries.clear();
   }

   private record BoxRemoval(ItemStack box, long count) {
   }

   private static final class Delivery {
      final UUID owner;
      final UUID order;
      final IceOrders.Menu menu;
      IceOrders.Phase phase = IceOrders.Phase.DEPOSIT;
      boolean handoff;
      List<ItemStack> pendingReturns = List.of();

      Delivery(UUID var1, UUID var2) {
         this.owner = var1;
         this.order = var2;
         this.menu = new IceOrders.Menu(var1, IceOrders.Kind.DELIVER);
         this.menu.order = var2;
      }
   }

   private static final class Draft {
      UUID token = UUID.randomUUID();
      Material material = Material.STONE;
      final Map<Enchantment, Integer> enchantments = new LinkedHashMap<>();
      long amount = 1L;
      BigDecimal price = BigDecimal.ONE;
      boolean reviewing;
      String selectQuery = "";
      String category = "all";
      int selectPage;
      int enchantmentPage;
      String enchantmentNotice = "";
      boolean reverseSort;
   }

   private enum Kind {
      PUBLIC,
      OWN,
      SELECT,
      NEW_ORDER,
      EDIT,
      CANCEL,
      COLLECT,
      DELIVER,
      CONFIRM;
   }

   private static final class Menu implements InventoryHolder {
      final UUID owner;
      final IceOrders.Kind kind;
      Inventory inventory;
      int page;
      int filter;
      int revision;
      String query = "";
      String category = "all";
      boolean reverseSort;
      UUID order;
      IceOrders.Draft draft;
      final Map<Integer, UUID> ids = new HashMap<>();
      final Map<Integer, Material> materials = new HashMap<>();
      List<OrderBook.Portion<ItemStack>> portions = List.of();

      Menu(UUID var1, IceOrders.Kind var2) {
         this.owner = var1;
         this.kind = var2;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private enum Phase {
      DEPOSIT,
      CONFIRM,
      ANIMATING,
      CLOSED;
   }
}
