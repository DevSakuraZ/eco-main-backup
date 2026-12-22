import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Map.Entry;
import java.util.TreeMap;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

public final class IceShop implements Listener, CommandExecutor {
   private final IceCurrencies plugin;
   private final String configName;
   private final boolean singleCategory;
   private final SecretShopStock secretStock;
   private List<IceShop.Category> categories = List.of();
   private long generation;
   private YamlConfiguration layout;
   private final Map<IceShop.ShopReward, String> rewardDisplayCache = new HashMap<>();
   private static final int[] SLOTS = new int[]{10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25};

   public IceShop(IceCurrencies var1) {
      this(var1, "Shop", false);
   }

   IceShop(IceCurrencies plugin, String configName, boolean singleCategory) {
      this.plugin = plugin;
      this.configName = configName;
      this.singleCategory = singleCategory;
      this.secretStock = singleCategory
         ? new SecretShopStock(new File(plugin.getModuleDataFolder(configName), "stock.yml"))
         : null;
      this.load();
   }

   private void load() {
      YamlConfiguration configuration = CurrencyConfig.load(this.plugin, this.configName);
      this.layout = configuration;
      ConfigurationSection categoriesSection = configuration.getConfigurationSection("categories");
      if (categoriesSection == null) {
         throw new IllegalArgumentException("Missing categories");
      }

      ShopLayout.validate(configuration);
      ArrayList<IceShop.Category> loadedCategories = new ArrayList<>();
      HashSet<Integer> mainSlots = new HashSet<>();
      HashSet<String> productIds = new HashSet<>();
      if (configuration.getBoolean("menus.main.back.enabled", false)) {
         mainSlots.add(configuration.getInt("menus.main.back.slot", 18));
      }

      for (String categoryKey : categoriesSection.getKeys(false)) {
         ConfigurationSection categoryConfiguration = categoriesSection.getConfigurationSection(categoryKey);
         if (categoryConfiguration == null) {
            throw new IllegalArgumentException("Invalid shop category: " + categoryKey);
         }

         boolean locked = categoryConfiguration.getBoolean("locked", false);
         String requiredPermission = categoryConfiguration.getString("require-permission", "");
         if (requiredPermission == null) {
            requiredPermission = "";
         }

         requiredPermission = requiredPermission.strip();
         if (categoryKey.equalsIgnoreCase("armor") && requiredPermission.isEmpty()) {
            requiredPermission = "armor-access";
            if (categoryConfiguration.contains("require-permission")) {
               this.plugin.getLogger().warning("Empty require-permission for category armor; using armor-access.");
            }
         }

         IceShop.ShopCurrency categoryCurrency = parseCurrency(
            categoryConfiguration.contains("currency") ? categoryConfiguration.get("currency") : "MONEY",
            "category " + categoryKey
         );
         TreeMap<Integer, ConfigurationSection> pageSections = new TreeMap<>();
         for (String key : categoryConfiguration.getKeys(false)) {
            if (key.startsWith("page") && key.length() > 4 && key.substring(4).chars().allMatch(Character::isDigit)) {
               int pageNumber;
               try {
                  pageNumber = Integer.parseInt(key.substring(4));
               } catch (NumberFormatException exception) {
                  throw new IllegalArgumentException("Invalid shop page name: " + categoryKey + "." + key, exception);
               }

               ConfigurationSection pageConfiguration = categoryConfiguration.getConfigurationSection(key);
               if (pageNumber < 1 || pageConfiguration == null || pageSections.putIfAbsent(pageNumber, pageConfiguration) != null) {
                  throw new IllegalArgumentException("Invalid or duplicate shop page: " + categoryKey + "." + key);
               }
            }
         }

         ArrayList<IceShop.ShopPage> pages = new ArrayList<>();
         if (pageSections.isEmpty()) {
            pages.add(this.loadPage(categoryKey, 1, categoryConfiguration, categoryCurrency, productIds));
         } else {
            if (categoryConfiguration.contains("items") || categoryConfiguration.contains("size") || categoryConfiguration.contains("back-slot")) {
               throw new IllegalArgumentException(
                  "Category " + categoryKey + " cannot mix pageN sections with legacy items, size, or back-slot settings"
               );
            }

            int expectedPageNumber = 1;
            for (Map.Entry<Integer, ConfigurationSection> entry : pageSections.entrySet()) {
               if (entry.getKey() != expectedPageNumber) {
                  throw new IllegalArgumentException("Shop pages must be sequential starting at page1: " + categoryKey);
               }

               pages.add(this.loadPage(categoryKey, expectedPageNumber, entry.getValue(), categoryCurrency, productIds));
               expectedPageNumber++;
            }
         }

         List<IceShop.ShopPage> validatedPages = this.addPaginationSlots(categoryKey, pages);
         int categorySlot = categoryConfiguration.getInt("slot", 11 + loadedCategories.size());
         ShopLayout.claim(mainSlots, categorySlot, configuration.getInt("menus.main.size", 27));
         loadedCategories.add(
            new IceShop.Category(
               categoryConfiguration.getString("title"),
               Material.valueOf(categoryConfiguration.getString("icon")),
               validatedPages,
               categorySlot,
               categoryConfiguration.getString("name", categoryConfiguration.getString("title")),
               categoryConfiguration.getStringList("lore"),
               locked,
               requiredPermission
            )
         );
      }

      if (loadedCategories.isEmpty()) {
         throw new IllegalArgumentException("At least one category is required");
      }
      if (this.singleCategory && loadedCategories.size() != 1) {
         throw new IllegalArgumentException("SecretShop must define exactly one category");
      }

      this.categories = List.copyOf(loadedCategories);
      this.rewardDisplayCache.clear();
      this.generation++;
   }

   private IceShop.ShopPage loadPage(
      String categoryKey,
      int pageNumber,
      ConfigurationSection pageConfiguration,
      IceShop.ShopCurrency categoryCurrency,
      Set<String> productIds
   ) {
      String pageName = categoryKey + ".page" + pageNumber;
      IceShop.ShopCurrency pageCurrency = parseCurrency(
         pageConfiguration.contains("currency") ? pageConfiguration.get("currency") : categoryCurrency,
         "page " + pageName
      );
      List<Map<?, ?>> itemConfigurations = pageConfiguration.getMapList("items");
      ArrayList<IceShop.ShopCurrency> itemCurrencies = new ArrayList<>(itemConfigurations.size());
      boolean missingType = false;
      for (Map<?, ?> itemConfiguration : itemConfigurations) {
         if (!itemConfiguration.containsKey("type")) {
            missingType = true;
         }
         itemCurrencies.add(parseItemCurrency(itemConfiguration, pageCurrency, "item in page " + pageName));
      }

      if (missingType) {
         String currencySource = pageConfiguration.contains("currency") ? "page currency" : "category currency";
         this.plugin
            .getLogger()
            .warning(
               "Shop items in "
                  + pageName
                  + " are missing type; using "
                  + currencySource
                     + ". Add a type to each item in Modules/"
                     + this.configName
                     + "/config.yml."
            );
      }

      if (itemCurrencies.contains(IceShop.ShopCurrency.CANDY) && this.plugin.candyService() == null) {
         throw new IllegalStateException("Candy shop items require the SakuraZChristmas Candy service");
      }

      int size = pageConfiguration.getInt("size", 36);
      ShopLayout.size(size);
      ArrayList<IceShop.Product> products = new ArrayList<>(itemConfigurations.size());

      for (int index = 0; index < itemConfigurations.size(); index++) {
         Map<?, ?> itemConfiguration = itemConfigurations.get(index);
         IceShop.ShopCurrency currency = itemCurrencies.get(index);
         ItemStack item = new ItemStack(Material.valueOf(itemConfiguration.get("material").toString()));
         ItemMeta itemMeta = item.getItemMeta();
         if (item.getType() == Material.TIPPED_ARROW) {
            ((PotionMeta)itemMeta).setBasePotionType(PotionType.SLOW_FALLING);
         }

         if (itemConfiguration.containsKey("entity")) {
            EntityType entity = EntityType.valueOf(itemConfiguration.get("entity").toString());
            String itemName = itemConfiguration.containsKey("item_name") ? itemConfiguration.get("item_name").toString() : null;
            item = this.plugin.suite().sakuraZSpawner().createSpawnerItem(entity, 1, itemName);
         } else {
            item.setItemMeta(itemMeta);
         }

         if (itemConfiguration.containsKey("shard-item")) {
            if (currency != IceShop.ShopCurrency.SHARD) {
               throw new IllegalArgumentException("Shard items require Shard currency");
            }

            item = ShardItems.prototype(itemConfiguration.get("shard-item").toString());
         }

         if (itemConfiguration.containsKey("enchantments")) {
            applyEnchantments(item, itemConfiguration.get("enchantments"));
         }

         BigDecimal price = new BigDecimal(itemConfiguration.get("price").toString());
         int amount = Integer.parseInt(itemConfiguration.get("amount").toString());
         IceShop.ShopReward reward = parseReward(itemConfiguration, "item in page " + pageName);
         if (reward.type() != IceShop.ShopRewardType.NONE && amount != 1) {
            throw new IllegalArgumentException("Shop reward products must have amount: 1");
         }

         if (ShardItems.kind(item) != null && amount != 1) {
            throw new IllegalArgumentException("Shard tools must be sold individually");
         }

         if (price.signum() <= 0
            || price.scale() > 2
            || currency != IceShop.ShopCurrency.MONEY && price.stripTrailingZeros().scale() > 0
            || amount < 1
            || amount > 64) {
            throw new IllegalArgumentException("Invalid item price or amount");
         }

         if (currency == IceShop.ShopCurrency.CANDY) {
            try {
               price.longValueExact();
            } catch (ArithmeticException exception) {
               throw new IllegalArgumentException("Candy shop prices must be whole numbers within the supported range.", exception);
            }
         }

         int slot = itemConfiguration.containsKey("slot")
            ? Integer.parseInt(itemConfiguration.get("slot").toString())
            : SLOTS[products.size() % SLOTS.length];
         String stockId = "";
         int stockLimit = -1;
         int playerLimit = -1;
         if (this.singleCategory) {
            stockId = Objects.toString(itemConfiguration.get("id"), "").strip();
            if (!stockId.matches("[A-Za-z0-9_-]{1,64}") || !productIds.add(stockId)) {
               throw new IllegalArgumentException("SecretShop item IDs must be unique and use letters, numbers, '-' or '_': " + stockId);
            }
            stockLimit = positiveLimit(itemConfiguration.get("stock"), "stock", pageName);
            playerLimit = positiveLimit(itemConfiguration.get("limit-per-player"), "limit-per-player", pageName);
         }
         Object configuredLore = itemConfiguration.get("lore");
         List<String> lore = configuredLore instanceof List<?> loreList
            ? loreList.stream().map(Object::toString).toList()
            : (
               configuredLore instanceof String loreText
                  ? SuiteText.lines(loreText)
                  : this.layout.getStringList("menus.category.item-lore")
            );
         products.add(
            new IceShop.Product(
               item,
               price,
               amount,
               slot,
               lore,
               itemConfiguration.containsKey("name") ? itemConfiguration.get("name").toString() : item.getType().name().replace('_', ' '),
               currency,
               reward,
               stockId,
               stockLimit,
               playerLimit
            )
         );
      }

      int backSlot = pageConfiguration.contains("back-slot")
         ? pageConfiguration.getInt("back-slot")
         : (
            itemCurrencies.contains(IceShop.ShopCurrency.SHARD)
               ? this.layout.getInt("menus.category.shard-back.slot", 27)
               : this.slot("category", "back")
         );
      return new IceShop.ShopPage(size, backSlot, List.copyOf(products), -1);
   }

   private static int positiveLimit(Object value, String key, String pageName) {
      if (value == null) {
         throw new IllegalArgumentException("Missing " + key + " for SecretShop item in " + pageName);
      }

      int limit;
      try {
         limit = new BigDecimal(value.toString()).intValueExact();
      } catch (NumberFormatException | ArithmeticException exception) {
         throw new IllegalArgumentException("SecretShop " + key + " must be a positive whole number in " + pageName, exception);
      }

      if (limit < 1) {
         throw new IllegalArgumentException("SecretShop " + key + " must be positive in " + pageName);
      }
      return limit;
   }

   private List<IceShop.ShopPage> addPaginationSlots(String categoryKey, List<IceShop.ShopPage> pages) {
      ArrayList<IceShop.ShopPage> configuredPages = new ArrayList<>(pages.size());
      for (int pageIndex = 0; pageIndex < pages.size(); pageIndex++) {
         IceShop.ShopPage page = pages.get(pageIndex);
         HashSet<Integer> occupiedSlots = new HashSet<>();
         ShopLayout.claim(occupiedSlots, page.backSlot(), page.size());
         for (IceShop.Product product : page.items()) {
            ShopLayout.claim(occupiedSlots, product.slot(), page.size());
         }

         int nextSlot = -1;
         if (pages.size() > 1) {
            ArrayList<Integer> availableBottomRowSlots = new ArrayList<>();
            for (int slot = page.size() - 9; slot < page.size(); slot++) {
               if (!occupiedSlots.contains(slot)) {
                  availableBottomRowSlots.add(slot);
               }
            }

            boolean hasNextPage = pageIndex < pages.size() - 1;
            if (hasNextPage && availableBottomRowSlots.isEmpty()) {
               throw new IllegalArgumentException(
                  "Not enough free slots in the bottom row for pagination in " + categoryKey + ".page" + (pageIndex + 1)
               );
            }

            if (hasNextPage) {
               nextSlot = availableBottomRowSlots.get(availableBottomRowSlots.size() - 1);
               ShopLayout.claim(occupiedSlots, nextSlot, page.size());
            }
         }

         configuredPages.add(new IceShop.ShopPage(page.size(), page.backSlot(), page.items(), nextSlot));
      }

      return List.copyOf(configuredPages);
   }

   void reloadConfiguration() {
      this.load();
   }

   private static IceShop.ShopCurrency parseCurrency(Object var0, String var1) {
      String var2 = Objects.toString(var0, "").strip();
      if (var2.isEmpty()) {
         throw new IllegalArgumentException("Missing item type for " + var1);
      }

      try {
         return IceShop.ShopCurrency.valueOf(var2.toUpperCase(Locale.ROOT));
      } catch (IllegalArgumentException var4) {
         throw new IllegalArgumentException("Unknown item type " + var2 + " for " + var1, var4);
      }
   }

   static IceShop.ShopCurrency parseItemCurrency(Map<?, ?> var0, IceShop.ShopCurrency var1, String var2) {
      Object var3 = var0.containsKey("type") ? var0.get("type") : var1.name();
      return parseCurrency(var3, var2);
   }

   static IceShop.ShopReward parseReward(Map<?, ?> var0, String var1) {
      boolean var2 = rewardFlag(var0, "buy-rank", var1);
      boolean var3 = rewardFlag(var0, "buy-key", var1);
      if (var2 && var3) {
         throw new IllegalArgumentException("A shop product cannot grant both a rank and a key: " + var1);
      }

      if (!var2 && !var3) {
         return IceShop.ShopReward.none();
      }

      if (var2) {
         String var10 = Objects.toString(var0.get("rank"), "").strip().toLowerCase(Locale.ROOT);
         if (var10.isEmpty()) {
            throw new IllegalArgumentException("Missing rank for " + var1);
         }

         long var5 = 0L;
         if (var0.containsKey("temp")) {
            String var7 = Objects.toString(var0.get("temp"), "").strip();

            try {
               var5 = BanDuration.parseSeconds(var7);
            } catch (IllegalArgumentException var9) {
               throw new IllegalArgumentException("Invalid temporary rank duration for " + var1 + ": " + var7, var9);
            }

            if (var5 <= 0L) {
               throw new IllegalArgumentException("Temporary rank duration must be positive for " + var1);
            }
         }

         return new IceShop.ShopReward(IceShop.ShopRewardType.RANK, var10, var5);
      } else {
         String var4 = Objects.toString(var0.get("key-id"), "").strip().toLowerCase(Locale.ROOT);
         if (var4.isEmpty()) {
            throw new IllegalArgumentException("Missing key-id for " + var1);
         } else if (var0.containsKey("temp")) {
            throw new IllegalArgumentException("The temp option can only be used with buy-rank: true (" + var1 + ")");
         } else {
            return new IceShop.ShopReward(IceShop.ShopRewardType.KEY, var4, 0L);
         }
      }
   }

   private static boolean rewardFlag(Map<?, ?> var0, String var1, String var2) {
      if (!var0.containsKey(var1)) {
         return false;
      } else if (var0.get(var1) instanceof Boolean var4) {
         return var4;
      } else {
         throw new IllegalArgumentException(var1 + " must be true or false for " + var2);
      }
   }

   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (this.singleCategory) {
         return this.secretShopCommand(var1, var2, var4);
      }

      if (var1 instanceof Player var5 && this.plugin.combatBlocked(var5, "shop")) {
         return true;
      }

      if (var4.length != 0) {
         var1.sendMessage(this.color(this.layout.getString("messages.usage", "&cUsage: /{command}").replace("{command}", var2.getName())));
         return true;
      }

      if (var1 instanceof Player var7) {
         if (var2.getName().equalsIgnoreCase("shardshop")) {
            int var6 = shardCategoryIndex(this.categories);
            if (var6 < 0) {
               var1.sendMessage(this.color(this.layout.getString("messages.shardshop-unavailable", "The Shard shop is not configured.")));
               return true;
            }

            if (!this.canOpen(var7, this.categories.get(var6))) {
               this.denyCategory(var7, this.categories.get(var6));
               return true;
            }

            this.open(var7, 1, var6, 0, 0, 1);
         } else {
            this.open(var7, 0, 0, 0, 0, 1);
         }
      } else {
         var1.sendMessage(this.color(this.layout.getString("messages.player-only")));
      }

      return true;
   }

   private boolean secretShopCommand(CommandSender sender, Command command, String[] args) {
      if (args.length == 0 && sender instanceof Player player) {
         if (!player.hasPermission("secretshop.admin")) {
            player.sendMessage(this.color(this.layout.getString("messages.no-permission", "&cYou do not have permission to do this.")));
            return true;
         }
         this.openSecretShop(player);
         return true;
      }

      if (args.length == 2 && args[0].equalsIgnoreCase("open")) {
         Player target = this.plugin.getServer().getPlayerExact(args[1]);
         if (target == null) {
            sender.sendMessage(this.color(this.layout.getString("messages.player-not-found", "&cThat player is not online.")));
         } else {
            this.openSecretShop(target);
         }
         return true;
      }

      sender.sendMessage(
         this.color(this.layout.getString("messages.usage", "&cUsage: /secretshop").replace("{command}", command.getName()))
      );
      return true;
   }

   private void openSecretShop(Player player) {
      if (this.plugin.combatBlocked(player, "shop")) {
         return;
      }
      this.open(player, 1, 0, 0, 0, 1);
   }

   static int shardCategoryIndex(List<IceShop.Category> var0) {
      for (int var1 = 0; var1 < var0.size(); var1++) {
         if (((IceShop.Category)var0.get(var1))
            .pages()
            .stream()
            .flatMap(var0x -> var0x.items().stream())
            .anyMatch(var0x -> var0x.currency() == IceShop.ShopCurrency.SHARD)) {
            return var1;
         }
      }

      return -1;
   }

   private ItemStack button(Material var1, String var2, String... var3) {
      ItemStack var4 = new ItemStack(var1);
      ItemMeta var5 = var4.getItemMeta();
      var5.setDisplayName(this.color(var2));
      var5.setLore(SuiteText.formatLore(Arrays.asList(var3), this::color));
      var4.setItemMeta(var5);
      return var4;
   }

   private boolean canOpen(Player var1, IceShop.Category var2) {
      return !var2.locked() && (var2.requirePermission().isEmpty() || var1.hasPermission(var2.requirePermission()));
   }

   private ItemStack categoryButton(Player var1, IceShop.Category var2) {
      if (this.canOpen(var1, var2)) {
         return this.button(var2.icon(), var2.name(), var2.lore().toArray(String[]::new));
      }

      String var3 = "menus.category.locked";
      String var4 = this.layout.getString(var3 + ".name").replace("{category}", var2.name());
      String[] var5 = this.layout
         .getStringList(var3 + ".lore")
         .stream()
         .map(var1x -> var1x.replace("{category}", var2.name()).replace("{permission}", var2.requirePermission()))
         .toArray(String[]::new);
      return this.button(Material.valueOf(this.layout.getString(var3 + ".material")), var4, var5);
   }

   private void denyCategory(Player var1, IceShop.Category var2) {
      String var3 = var2.locked() ? "messages.category-locked" : "messages.category-permission-required";
      String var4 = var2.locked() ? "&cThe {category} shop is currently locked." : "&cYou need {permission} to access the {category} shop.";
      String var5 = this.layout.getString(var3, var4).replace("{category}", var2.name()).replace("{permission}", var2.requirePermission());
      var1.sendMessage(this.color(var5));
      this.purchaseSound(var1, false);
   }

   private String color(String var1) {
      return CurrencyMessages.format(var1, "", "", "", "");
   }

   static Map<NamespacedKey, Integer> parseEnchantments(Object var0) {
      if (!(var0 instanceof Map<?, ?> var1)) {
         throw new IllegalArgumentException("Item enchantments must be a mapping of keys to integer levels");
      } else {
         LinkedHashMap<NamespacedKey, Integer> var2 = new LinkedHashMap<>();

         for (Entry<?, ?> var4 : var1.entrySet()) {
            if (var4.getKey() instanceof String var5 && var4.getValue() instanceof Number var6) {
               String var14 = var5.trim().toLowerCase(Locale.ROOT);

               NamespacedKey var8;
               try {
                  var8 = var14.indexOf(58) >= 0 ? NamespacedKey.fromString(var14) : NamespacedKey.minecraft(var14);
               } catch (IllegalArgumentException var12) {
                  throw new IllegalArgumentException("Invalid shop enchantment key: " + var5, var12);
               }

               if (var8 == null) {
                  throw new IllegalArgumentException("Invalid shop enchantment key: " + var5);
               }

               int var9;
               try {
                  var9 = new BigDecimal(var6.toString()).intValueExact();
               } catch (NumberFormatException | ArithmeticException var11) {
                  throw new IllegalArgumentException("Invalid level for shop enchantment " + var5, var11);
               }

               if (var9 >= 1 && var9 <= 255) {
                  if (var2.putIfAbsent(var8, var9) != null) {
                     throw new IllegalArgumentException("Duplicate shop enchantment key: " + var5);
                  }
                  continue;
               }

               throw new IllegalArgumentException("Shop enchantment level must be between 1 and 255: " + var5);
            }

            throw new IllegalArgumentException("Item enchantments must use string keys and numeric levels");
         }

         return var2;
      }
   }

   private static void applyEnchantments(ItemStack var0, Object var1) {
      Map<NamespacedKey, Integer> var2 = parseEnchantments(var1);
      if (!var2.isEmpty()) {
         ItemMeta var3 = var0.getItemMeta();
         if (var3 == null) {
            throw new IllegalArgumentException("Cannot enchant shop item without item metadata: " + var0.getType());
         }

         for (Entry<NamespacedKey, Integer> var5 : var2.entrySet()) {
            Enchantment var6 = Registry.ENCHANTMENT.get(var5.getKey());
            if (var6 == null) {
               throw new IllegalArgumentException("Unknown shop enchantment: " + var5.getKey());
            }

            if (!var3.addEnchant(var6, var5.getValue(), true)) {
               throw new IllegalArgumentException("Cannot apply shop enchantment: " + var5.getKey());
            }
         }

         var0.setItemMeta(var3);
      }
   }

   static String formatShopPrice(String var0, BigDecimal var1) {
      return var0.replace("{amount}", CompactAmount.format(var1));
   }

   private String price(Player var1, IceShop.Product var2, BigDecimal var3) {
      if (var1.hasPermission("unlimited-shop")) {
         var3 = BigDecimal.ZERO;
      }

      String var4 = var2.currency.name().toLowerCase(Locale.ROOT);

      String var5 = switch (var2.currency) {
         case MONEY -> "${amount}";
         case SHARD -> "{amount} Shards";
         case CANDY -> "{amount} Candy";
      };
      return formatShopPrice(this.layout.getString("currency-format." + var4, var5), var3);
   }

   private List<String> itemLore(ItemStack var1, List<String> var2) {
      ArrayList var3 = new ArrayList();
      if (ShardItems.kind(var1) != null && var1.getItemMeta().hasLore()) {
         var3.addAll(var1.getItemMeta().getLore());
      }

      var3.addAll(var2);
      return SuiteText.lore(var3);
   }

   private List<String> productLore(Player var1, List<String> var2, IceShop.Product var3, int var4) {
      ArrayList<String> var5 = new ArrayList<>(this.lore(var1, var2, var3, var4));
      if (this.secretStock != null) {
         int globalRemaining = this.secretStock.globalRemaining(var3.stockId(), var3.stockLimit());
         int playerRemaining = this.secretStock.playerRemaining(var3.stockId(), var3.playerLimit(), var1.getUniqueId());
         String stockPath = globalRemaining == 0
            ? "stock.lore.out-of-stock"
            : (playerRemaining == 0 ? "stock.lore.limit-reached" : "stock.lore.available");
         for (String line : this.layout.getStringList(stockPath)) {
            var5.add(
               this.color(
                  line.replace("{stock}", Integer.toString(globalRemaining))
                     .replace("{limit}", Integer.toString(playerRemaining))
               )
            );
         }
      }

      if (var3.reward().type() == IceShop.ShopRewardType.NONE) {
         return var5;
      }

      String var6 = this.rewardDisplay(var3.reward());
      String var7;
      if (var3.reward().type() == IceShop.ShopRewardType.KEY) {
         var7 = this.layout.getString("menus.category.reward-lore.key", "&7Key: &f{key_display}");
      } else {
         var7 = this.layout.getString("menus.category.reward-lore.rank", "&7Rank: &f{rank_prefix}");
      }

      var5.add(this.color(formatRewardLore(var7, var3.reward(), var6)));
      return SuiteText.lore(var5);
   }

   static String formatRewardLore(String var0, IceShop.ShopReward var1, String var2) {
      return switch (var1.type()) {
         case NONE -> var0;
         case RANK -> var0.replace("{rank_prefix}", var2).replace("{rank}", var1.id());
         case KEY -> var0.replace("{key_display}", var2).replace("{key_id}", var1.id());
      };
   }

   private String rewardDisplay(IceShop.ShopReward var1) {
      return this.rewardDisplayCache.computeIfAbsent(var1, this::resolveRewardDisplay);
   }

   private String resolveRewardDisplay(IceShop.ShopReward var1) {
      if (var1.type() == IceShop.ShopRewardType.KEY) {
         if (this.plugin.suite().module("SakuraZRedeem") instanceof SakuraZRedeem var8 && var8.isEnabled()) {
            try {
               return var8.shopKeyDisplayName(var1.id());
            } catch (IllegalArgumentException | IllegalStateException | LinkageError var5) {
               this.plugin.getLogger().log(Level.WARNING, "Could not read the display name for Shop key '" + var1.id() + "'.", var5);
            }
         } else {
            this.plugin.getLogger().warning("SakuraZRedeem is unavailable; using the key ID as Shop display text for " + var1.id() + ".");
         }

         return var1.id();
      } else {
         if (this.plugin.suite().module("SakuraZRanks") instanceof SakuraZRanks var3 && var3.isEnabled()) {
            try {
               return var3.managerRanks()
                  .stream()
                  .filter(var1x -> var1x.id().equalsIgnoreCase(var1.id()))
                  .findFirst()
                  .map(var0 -> var0.prefix().isBlank() ? var0.displayName() : var0.prefix())
                  .orElseGet(() -> {
                     this.plugin.getLogger().warning("Could not find Shop rank '" + var1.id() + "' in SakuraZRanks; using the rank ID as display text.");
                     return var1.id();
                  });
            } catch (LinkageError var6) {
               this.plugin.getLogger().log(Level.WARNING, "Could not read the prefix for Shop rank '" + var1.id() + "'.", var6);
            }
         } else {
            this.plugin.getLogger().warning("SakuraZRanks is unavailable; using the rank ID as Shop display text for " + var1.id() + ".");
         }

         return var1.id();
      }
   }

   private BigDecimal total(IceShop.Product var1, int var2) {
      return ShopQuantity.total(var1.price, var1.amount, var2);
   }

   private int maxPurchaseQuantity(Player player, IceShop.Product product) {
      int max = maxPurchaseQuantity(product.item().getMaxStackSize(), product.reward());
      if (this.secretStock != null) {
         max = Math.min(
            max,
            this.secretStock.available(
               product.stockId(),
               product.stockLimit(),
               product.playerLimit(),
               player.getUniqueId()
            )
         );
      }
      return max;
   }

   static int maxPurchaseQuantity(int var0, IceShop.ShopReward var1) {
      return var1.type() == IceShop.ShopRewardType.NONE ? var0 : 1;
   }

   private List<String> lore(Player var1, List<String> var2, IceShop.Product var3, int var4) {
      return SuiteText.formatLore(
         var2,
         var4x -> this.color(
            var4x.replace("{item}", this.displayName(var3))
               .replace("{amount}", String.valueOf(var3.amount))
               .replace("{quantity}", String.valueOf(var4))
               .replace("{items}", String.valueOf(var4))
               .replace("{price}", this.price(var1, var3, var3.price))
               .replace("{total}", this.price(var1, var3, this.total(var3, var4)))
         )
      );
   }

   private ItemStack control(String var1, String var2) {
      String var3 = "menus." + var1 + "." + var2;
      return this.button(
         Material.valueOf(this.layout.getString(var3 + ".material")),
         this.layout.getString(var3 + ".name"),
         this.layout.getStringList(var3 + ".lore").toArray(String[]::new)
      );
   }

   private ItemStack paginationButton(String direction, int targetPage, int pageCount) {
      String path = "menus.category.pagination." + direction;
      String defaultName = direction.equals("previous") ? "&ePrevious page" : "&eNext page";
      String name = this.layout.getString(path + ".name", defaultName)
         .replace("{page}", Integer.toString(targetPage))
         .replace("{pages}", Integer.toString(pageCount));
      String[] lore = this.layout.getStringList(path + ".lore")
         .stream()
         .map(line -> line.replace("{page}", Integer.toString(targetPage)).replace("{pages}", Integer.toString(pageCount)))
         .toArray(String[]::new);
      return this.button(Material.valueOf(this.layout.getString(path + ".material", "ARROW")), name, lore);
   }

   private int slot(String var1, String var2) {
      return this.layout.getInt("menus." + var1 + "." + var2 + ".slot");
   }

   private String quantityTitle(IceShop.Product var1) {
      StringBuilder var2 = new StringBuilder();

      for (String var6 : ChatColor.stripColor(this.color(this.displayName(var1))).strip().toLowerCase(Locale.ROOT).split("\\s+")) {
         if (!var6.isEmpty()) {
            if (!var2.isEmpty()) {
               var2.append(' ');
            }

            var2.append(Character.toUpperCase(var6.charAt(0))).append(var6.substring(1));
         }
      }

      return this.color(this.layout.getString("menus.quantity.title", "Buying {item}").replace("{item}", var2.toString()));
   }

   private String rewardConfirmTitle(Player var1, IceShop.Product var2, int var3) {
      return this.color(
         this.layout
            .getString("menus.reward-confirm.title", "&8Confirm {item}")
            .replace("{item}", this.displayName(var2))
            .replace("{quantity}", String.valueOf(var3))
            .replace("{total}", this.price(var1, var2, this.total(var2, var3)))
      );
   }

   static String productDisplayName(String var0, IceShop.ShopReward var1, String var2) {
      return var1.type() == IceShop.ShopRewardType.NONE ? var0 : var2;
   }

   String displayName(IceShop.Product var1) {
      return productDisplayName(var1.name(), var1.reward(), var1.reward().type() == IceShop.ShopRewardType.NONE ? "" : this.rewardDisplay(var1.reward()));
   }

   ItemStack displayItem(IceShop.Product var1) {
      ItemStack var2 = var1.item().clone();
      ItemMeta var3 = var2.getItemMeta();
      var3.setDisplayName(this.color(this.displayName(var1)));
      var2.setItemMeta(var3);
      return var2;
   }

   private void open(Player player, int menuPage, int categoryIndex, int categoryPageIndex, int productIndex, int quantity) {
      IceShop.Category category = this.categories.get(categoryIndex);
      if (menuPage > 0 && !this.canOpen(player, category)) {
         this.denyCategory(player, category);
         return;
      }

      IceShop.ShopPage shopPage = category.pages().get(categoryPageIndex);
      IceShop.Product product = menuPage >= 2 ? shopPage.items().get(productIndex) : null;
      boolean reuseInventory = menuPage == 2
         && player.getOpenInventory().getTopInventory().getHolder() instanceof IceShop.Menu existingMenu
         && existingMenu.owner == this
         && existingMenu.page == 2
         && existingMenu.category == categoryIndex
         && existingMenu.categoryPage == categoryPageIndex
         && existingMenu.product == productIndex
         && existingMenu.generation == this.generation;
      IceShop.Menu menu = reuseInventory
         ? (IceShop.Menu)player.getOpenInventory().getTopInventory().getHolder()
         : new IceShop.Menu(this, menuPage, categoryIndex, categoryPageIndex, productIndex, quantity, this.generation);
      menu.quantity = quantity;

      if (!reuseInventory) {
         int size = menuPage == 1
            ? shopPage.size()
            : this.layout.getInt(menuPage == 0 ? "menus.main.size" : (menuPage == 3 ? "menus.reward-confirm.size" : "menus.quantity.size"), 27);
         String title = menuPage == 0
            ? this.layout.getString("menus.main.title")
            : (
               menuPage == 1
                  ? category.title()
                  : (menuPage == 3 ? this.rewardConfirmTitle(player, product, quantity) : this.quantityTitle(product))
            );
         menu.inventory = Bukkit.createInventory(menu, size, this.color(title));
      }

      if (menuPage == 0) {
         for (IceShop.Category categoryButton : this.categories) {
            menu.inventory.setItem(categoryButton.slot(), this.categoryButton(player, categoryButton));
         }

         if (this.layout.getBoolean("menus.main.back.enabled", false)) {
            menu.inventory.setItem(this.slot("main", "back"), this.control("main", "back"));
         }
      } else if (menuPage == 1) {
         for (IceShop.Product pageProduct : shopPage.items()) {
            ItemStack displayedItem = this.displayItem(pageProduct);
            displayedItem.setAmount(Math.min(pageProduct.amount(), displayedItem.getMaxStackSize()));
            ItemMeta meta = displayedItem.getItemMeta();
            meta.setLore(this.itemLore(pageProduct.item(), this.productLore(player, pageProduct.lore(), pageProduct, 1)));
            displayedItem.setItemMeta(meta);
            menu.inventory.setItem(pageProduct.slot(), displayedItem);
         }

         menu.inventory.setItem(
            shopPage.backSlot(),
            categoryPageIndex > 0
               ? this.paginationButton("previous", categoryPageIndex, category.pages().size())
               : this.control("category", "back")
         );

         if (shopPage.nextSlot() >= 0) {
            menu.inventory.setItem(
               shopPage.nextSlot(),
               this.paginationButton("next", categoryPageIndex + 2, category.pages().size())
            );
         }
      } else if (menuPage == 2) {
         menu.inventory.clear();
         ItemStack preview = this.displayItem(product);
         preview.setAmount(Math.min(quantity, preview.getMaxStackSize()));
         ItemMeta meta = preview.getItemMeta();
         ArrayList<String> previewLore = new ArrayList<>();
         String amountLore = this.layout.getString("menus.quantity.amount-lore", "&7Amount: &f{quantity}");
         if (quantity > 1 && !amountLore.isBlank()) {
            previewLore.add(amountLore);
         }

         previewLore.addAll(this.layout.getStringList("menus.quantity.preview-lore"));
         meta.setLore(
            this.itemLore(
               product.item(),
               this.productLore(
                  player,
                  ShardItems.kind(product.item()) != null ? this.layout.getStringList("menus.quantity.shard-total-lore") : previewLore,
                  product,
                  quantity
               )
            )
         );
         preview.setItemMeta(meta);
         menu.inventory.setItem(this.layout.getInt("menus.quantity.preview-slot"), preview);

         for (String buttonName : List.of("subtract-stack", "subtract-large", "subtract", "add", "add-large", "add-stack", "back", "buy")) {
            if ((this.maxPurchaseQuantity(player, product) != 1 || !buttonName.startsWith("add") && !buttonName.startsWith("subtract"))
               && (quantity != 1 || !buttonName.startsWith("subtract"))) {
               ItemStack button = this.control("quantity", buttonName);
               if (buttonName.startsWith("subtract") || buttonName.startsWith("add")) {
                  button.setAmount(Math.abs(this.layout.getInt("menus.quantity." + buttonName + ".step")));
               }

               ItemMeta buttonMeta = button.getItemMeta();
               buttonMeta.setDisplayName(this.lore(player, List.of(buttonMeta.getDisplayName()), product, quantity).get(0));
               buttonMeta.setLore(this.lore(player, this.layout.getStringList("menus.quantity." + buttonName + ".lore"), product, quantity));
               button.setItemMeta(buttonMeta);
               menu.inventory.setItem(this.slot("quantity", buttonName), button);
            }
         }
      } else {
         ItemStack preview = this.displayItem(product);
         ItemMeta meta = preview.getItemMeta();
         ArrayList<String> previewLore = new ArrayList<>(this.productLore(player, product.lore(), product, quantity));
         previewLore.addAll(this.lore(player, this.layout.getStringList("menus.reward-confirm.preview-lore"), product, quantity));
         meta.setLore(this.itemLore(product.item(), previewLore));
         preview.setItemMeta(meta);
         menu.inventory.setItem(this.layout.getInt("menus.reward-confirm.preview-slot", 13), preview);

         for (String buttonName : List.of("cancel", "confirm")) {
            ItemStack button = this.control("reward-confirm", buttonName);
            ItemMeta buttonMeta = button.getItemMeta();
            buttonMeta.setDisplayName(this.lore(player, List.of(buttonMeta.getDisplayName()), product, quantity).get(0));
            buttonMeta.setLore(this.lore(player, this.layout.getStringList("menus.reward-confirm." + buttonName + ".lore"), product, quantity));
            button.setItemMeta(buttonMeta);
            menu.inventory.setItem(this.layout.getInt("menus.reward-confirm." + buttonName + ".slot"), button);
         }
      }

      if (!reuseInventory) {
         player.openInventory(menu.inventory);
      }
   }

   private void menuSound(Player var1) {
      String var2 = "sounds.menu-click";
      if (this.layout.getBoolean(var2 + ".enabled", true)) {
         String var3 = this.layout.getString(var2 + ".sound", "entity.item.pickup");
         if (!var3.isBlank()) {
            float var4 = (float)this.layout.getDouble(var2 + ".volume", 0.8);
            float var5 = (float)this.layout.getDouble(var2 + ".pitch", 1.0);
            if (Float.isFinite(var4) && !(var4 < 0.0F) && Float.isFinite(var5) && !(var5 <= 0.0F)) {
               try {
                  var1.playSound(var1.getLocation(), var3, var4, var5);
               } catch (IllegalArgumentException var7) {
                  this.plugin.getLogger().warning("Cannot play shop menu sound: " + var3);
               }
            } else {
               this.plugin.getLogger().warning("Invalid shop menu sound settings");
            }
         }
      }
   }

   private void navigate(Player player, int menuPage, int categoryIndex, int categoryPageIndex, int productIndex, int quantity) {
      this.menuSound(player);
      this.open(player, menuPage, categoryIndex, categoryPageIndex, productIndex, quantity);
   }

   private boolean purchase(Player var1, IceShop.Product var2, int var3, BigDecimal var4) {
      boolean reserved = false;
      if (this.secretStock != null) {
         try {
            reserved = this.secretStock.reserve(
               var2.stockId(),
               var1.getUniqueId(),
               var3,
               var2.stockLimit(),
               var2.playerLimit()
            );
         } catch (IOException exception) {
            this.plugin.getLogger().log(Level.SEVERE, "Could not reserve SecretShop stock for " + var2.stockId() + ".", exception);
            this.stockMessage(var1, "messages.stock-save-failed", var2, var3);
            this.purchaseSound(var1, false);
            return false;
         }
         if (!reserved) {
            this.denyStock(var1, var2, var3);
            return false;
         }
      }

      boolean purchased = false;
      try {
         purchased = this.plugin.buyShopProduct(var1, var2, var3, var4, this.layout, this);
      } finally {
         if (reserved && !purchased) {
            try {
               this.secretStock.release(var2.stockId(), var1.getUniqueId(), var3);
            } catch (IOException exception) {
               this.plugin.getLogger().log(
                  Level.SEVERE,
                  "Could not restore SecretShop stock after a failed purchase for " + var2.stockId() + ".",
                  exception
               );
               this.stockMessage(var1, "messages.stock-recovery-failed", var2, var3);
            }
         }
      }

      boolean var5 = purchased;
      this.purchaseSound(var1, var5);
      return var5;
   }

   private void denyStock(Player player, IceShop.Product product, int quantity) {
      String path = this.secretStock.globalRemaining(product.stockId(), product.stockLimit()) == 0
         ? "messages.out-of-stock"
         : (
            this.secretStock.playerRemaining(product.stockId(), product.playerLimit(), player.getUniqueId()) == 0
               ? "messages.player-limit-reached"
               : "messages.stock-changed"
         );
      this.stockMessage(player, path, product, quantity);
      this.purchaseSound(player, false);
   }

   private void stockMessage(Player player, String path, IceShop.Product product, int quantity) {
      String message = this.layout.getString(path, "&cThis SecretShop item is unavailable.")
         .replace("{item}", this.displayName(product))
         .replace("{quantity}", Integer.toString(quantity))
         .replace("{stock}", Integer.toString(this.secretStock.globalRemaining(product.stockId(), product.stockLimit())))
         .replace(
            "{limit}",
            Integer.toString(this.secretStock.playerRemaining(product.stockId(), product.playerLimit(), player.getUniqueId()))
         );
      player.sendMessage(this.color(message));
   }

   private void refreshOpenStockMenus() {
      for (Player player : this.plugin.getServer().getOnlinePlayers()) {
         Inventory inventory = player.getOpenInventory().getTopInventory();
         if (!(inventory.getHolder() instanceof IceShop.Menu menu) || menu.owner != this) {
            continue;
         }
         if (menu.generation != this.generation) {
            player.closeInventory();
            continue;
         }

         if (menu.page >= 2) {
            IceShop.Product product = this.categories.get(menu.category)
               .pages()
               .get(menu.categoryPage)
               .items()
               .get(menu.product);
            if (this.secretStock.available(
               product.stockId(),
               product.stockLimit(),
               product.playerLimit(),
               player.getUniqueId()
            ) == 0) {
               this.open(player, 1, menu.category, menu.categoryPage, 0, 1);
               continue;
            }
            int quantity = Math.min(menu.quantity, this.maxPurchaseQuantity(player, product));
            this.open(player, menu.page, menu.category, menu.categoryPage, menu.product, quantity);
         } else {
            this.open(player, 1, menu.category, menu.categoryPage, 0, 1);
         }
      }
   }

   private void purchaseSound(Player var1, boolean var2) {
      String var3 = "sounds." + (var2 ? "purchase-success" : "purchase-failed");
      if (this.layout.getBoolean(var3 + ".enabled", true)) {
         String var4 = this.layout.getString(var3 + ".sound", var2 ? "entity.experience_orb.pickup" : "entity.villager.no");
         if (!var4.isBlank()) {
            float var5 = (float)this.layout.getDouble(var3 + ".volume", 1.0);
            float var6 = (float)this.layout.getDouble(var3 + ".pitch", 1.0);
            if (Float.isFinite(var5) && !(var5 < 0.0F) && Float.isFinite(var6) && !(var6 <= 0.0F)) {
               try {
                  var1.playSound(var1.getLocation(), var4, var5, var6);
               } catch (IllegalArgumentException var8) {
                  this.plugin.getLogger().warning("Cannot play shop sound: " + var4);
               }
            } else {
               this.plugin.getLogger().warning("Invalid shop sound volume/pitch: " + var3);
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
   public void click(InventoryClickEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof IceShop.Menu var2 && var2.owner == this) {
         boolean var6 = var1.isCancelled();
         var1.setCancelled(true);
         if (!var6 && var1.getWhoClicked() instanceof Player var4 && var1.getRawSlot() >= 0 && var1.getRawSlot() < var2.inventory.getSize()) {
            if (var1.getClick() == ClickType.LEFT || var1.getClick() == ClickType.RIGHT) {
               if (this.singleCategory || var4.hasPermission("icecurrencies.shop")) {
                  if (var2.generation != this.generation) {
                     this.plugin.getServer().getScheduler().runTask(this.plugin.suite(), () -> var4.closeInventory());
                  } else {
                     int var7 = var1.getRawSlot();
                     this.plugin.getServer().getScheduler().runTask(this.plugin.suite(), () -> this.handle(var4, var2, var7));
                  }
               }
            }
         }
      }
   }

   private void handle(Player player, IceShop.Menu menu, int clickedSlot) {
      if (!player.isOnline() || player.getOpenInventory().getTopInventory() != menu.inventory || this.generation != menu.generation) {
         return;
      }

      if (this.plugin.combatBlocked(player, "shop")) {
         player.closeInventory();
         return;
      }

      IceShop.Category category = this.categories.get(menu.category);
      if (menu.page > 0 && !this.canOpen(player, category)) {
         this.denyCategory(player, category);
         player.closeInventory();
         return;
      }

      if (menu.page == 0) {
         if (this.layout.getBoolean("menus.main.back.enabled", false) && clickedSlot == this.slot("main", "back")) {
            this.menuSound(player);
            player.closeInventory();
            return;
         }

         for (int categoryIndex = 0; categoryIndex < this.categories.size(); categoryIndex++) {
            IceShop.Category selectedCategory = this.categories.get(categoryIndex);
            if (clickedSlot == selectedCategory.slot()) {
               if (!this.canOpen(player, selectedCategory)) {
                  this.denyCategory(player, selectedCategory);
                  return;
               }

               this.navigate(player, 1, categoryIndex, 0, 0, 1);
               return;
            }
         }
      } else if (menu.page == 1) {
         IceShop.ShopPage shopPage = category.pages().get(menu.categoryPage);
         if (clickedSlot == shopPage.backSlot()) {
            if (menu.categoryPage > 0) {
               this.navigate(player, 1, menu.category, menu.categoryPage - 1, 0, 1);
            } else if (this.singleCategory) {
               this.menuSound(player);
               player.closeInventory();
            } else {
               this.navigate(player, 0, 0, 0, 0, 1);
            }
            return;
         }

         if (clickedSlot == shopPage.nextSlot() && menu.categoryPage < category.pages().size() - 1) {
            this.navigate(player, 1, menu.category, menu.categoryPage + 1, 0, 1);
            return;
         }

         for (int productIndex = 0; productIndex < shopPage.items().size(); productIndex++) {
            IceShop.Product product = shopPage.items().get(productIndex);
            if (product.slot() == clickedSlot) {
               if (this.secretStock != null && this.secretStock.available(
                  product.stockId(),
                  product.stockLimit(),
                  product.playerLimit(),
                  player.getUniqueId()
               ) == 0) {
                  this.denyStock(player, product, 1);
                  return;
               }
               int quantity = this.secretStock == null
                  ? product.amount()
                  : Math.min(product.amount(), this.maxPurchaseQuantity(player, product));
               this.navigate(player, 2, menu.category, menu.categoryPage, productIndex, quantity);
               return;
            }
         }
      } else if (menu.page == 2) {
         if (menu.inventory.getItem(clickedSlot) == null) {
            return;
         }

         IceShop.Product product = category.pages().get(menu.categoryPage).items().get(menu.product);
         if (clickedSlot == this.slot("quantity", "back")) {
            this.navigate(player, 1, menu.category, menu.categoryPage, 0, 1);
            return;
         }

         if (clickedSlot == this.slot("quantity", "buy")) {
            if (product.reward().type() != IceShop.ShopRewardType.NONE) {
               this.navigate(player, 3, menu.category, menu.categoryPage, menu.product, menu.quantity);
               return;
            }

            if (this.purchase(player, product, menu.quantity, this.total(product, menu.quantity)) && this.singleCategory) {
               this.refreshOpenStockMenus();
            }
            return;
         }

         int quantityStep = 0;
         for (String buttonName : List.of("subtract-stack", "subtract-large", "subtract", "add", "add-large", "add-stack")) {
            if (clickedSlot == this.slot("quantity", buttonName)) {
               quantityStep = this.layout.getInt("menus.quantity." + buttonName + ".step");
            }
         }

         if (quantityStep != 0) {
            this.navigate(
               player,
               2,
               menu.category,
               menu.categoryPage,
               menu.product,
               ShopQuantity.clamp(menu.quantity + quantityStep, this.maxPurchaseQuantity(player, product))
            );
         }
      } else {
         if (clickedSlot == this.slot("reward-confirm", "cancel")) {
            this.navigate(player, 2, menu.category, menu.categoryPage, menu.product, menu.quantity);
            return;
         }

         if (clickedSlot == this.slot("reward-confirm", "confirm")) {
            IceShop.Product product = category.pages().get(menu.categoryPage).items().get(menu.product);
            if (this.purchase(player, product, menu.quantity, this.total(product, menu.quantity))) {
               if (this.singleCategory) {
                  this.refreshOpenStockMenus();
               } else {
                  player.closeInventory();
               }
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
   public void drag(InventoryDragEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof IceShop.Menu) {
         var1.setCancelled(true);
      }
   }

   record Category(
      String title,
      Material icon,
      List<IceShop.ShopPage> pages,
      int slot,
      String name,
      List<String> lore,
      boolean locked,
      String requirePermission
   ) {
   }

   record ShopPage(int size, int backSlot, List<IceShop.Product> items, int nextSlot) {
   }

   static final class Menu implements InventoryHolder {
      final IceShop owner;
      final int page;
      final int category;
      final int categoryPage;
      final int product;
      int quantity;
      final long generation;
      Inventory inventory;

      Menu(IceShop owner, int page, int category, int categoryPage, int product, int quantity, long generation) {
         this.owner = owner;
         this.page = page;
         this.category = category;
         this.categoryPage = categoryPage;
         this.product = product;
         this.quantity = quantity;
         this.generation = generation;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   record Product(
      ItemStack item,
      BigDecimal price,
      int amount,
      int slot,
      List<String> lore,
      String name,
      IceShop.ShopCurrency currency,
      IceShop.ShopReward reward,
      String stockId,
      int stockLimit,
      int playerLimit
   ) {
   }

   enum ShopCurrency {
      MONEY,
      SHARD,
      CANDY;
   }

   record ShopReward(IceShop.ShopRewardType type, String id, long durationSeconds) {
      static IceShop.ShopReward none() {
         return new IceShop.ShopReward(IceShop.ShopRewardType.NONE, "", 0L);
      }
   }

   enum ShopRewardType {
      NONE,
      RANK,
      KEY;
   }
}
