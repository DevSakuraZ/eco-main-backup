import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction;
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry.Builder;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback.Options;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

final class Worth extends SakuraZSuiteModule implements Listener {
   private static final List<String> SORTS = List.of("highest-price", "lowest-price", "name-a-z", "name-z-a");
   private static final List<String> FILTERS = List.of("all", "blocks", "tools", "food", "combat", "potions", "books", "ingredients", "utilities");
   private static final List<String> CONTROLS = List.of("previous", "sort", "refresh", "filter", "next");
   private static final List<Integer> DEFAULT_CONTROL_SLOTS = List.of(-9, -7, -5, -3, -1);
   private static final String PRICE_MANAGER_PERMISSION = "worth-manager";
   private Map<Material, BigDecimal> prices = Map.of();

   Worth(SakuraZSuite var1) {
      super(var1, "Worth");
   }

   @Override
   public void onEnable() {
      this.saveDefaultConfig();
      this.reloadPrices();
      Objects.requireNonNull(this.getCommand("worth"), "Missing worth command in plugin.yml").setExecutor(this);
      this.getServer().getPluginManager().registerEvents(this, this.suite);
   }

   @Override
   void reloadModuleConfig() {
      super.reloadModuleConfig();
      this.reloadPrices();
   }

   @Override
   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var4.length != 0) {
         var1.sendMessage(this.message("usage", "&cUsage: /worth"));
         return true;
      } else if (var1 instanceof Player var5) {
         Worth.WorthMenu var6 = new Worth.WorthMenu(var5.getUniqueId());
         this.render(var5, var6);
         return true;
      } else {
         var1.sendMessage(this.message("player-only", "&cOnly players can open Worth."));
         return true;
      }
   }

   @EventHandler
   public void onInventoryClick(InventoryClickEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof Worth.WorthMenu var2) {
         var1.setCancelled(true);
         if (var1.getWhoClicked() instanceof Player var9
            && var2.owner.equals(var9.getUniqueId())
            && (var1.getClick() == ClickType.LEFT || var1.getClick() == ClickType.RIGHT)) {
            int var10 = var1.getRawSlot();
            if (var10 >= 0 && var10 < var2.inventory.getSize()) {
               String var5 = var2.controlSlots.entrySet().stream().filter(var1x -> var1x.getValue() == var10).map(Map.Entry::getKey).findFirst().orElse(null);
               if (var5 == null) {
                  Material var6 = var2.displayedItems.get(var10);
                  BigDecimal var7 = var6 == null ? null : this.prices.get(var6);
                  if (var7 != null) {
                     if (var9.hasPermission("worth-manager")) {
                        this.openPriceEditor(var9, var2, var6, var7.toPlainString());
                     }
                  }
               } else {
                  if ("previous".equals(var5)) {
                     if (var2.page == 0) {
                        return;
                     }

                     var2.page--;
                     IceMenuSounds.page(var9);
                  } else if ("sort".equals(var5)) {
                     var2.sortIndex = (var2.sortIndex + 1) % SORTS.size();
                     var2.page = 0;
                  } else if ("refresh".equals(var5)) {
                     try {
                        this.reloadPrices();
                        var2.page = 0;
                     } catch (RuntimeException var8) {
                        this.getLogger().log(Level.SEVERE, "Could not refresh Worth prices from Sell config.", var8);
                        var9.sendMessage(this.message("refresh-failed", "&cCould not refresh item prices. Check the console."));
                        return;
                     }
                  } else if ("filter".equals(var5)) {
                     var2.filterIndex = (var2.filterIndex + 1) % FILTERS.size();
                     var2.page = 0;
                  } else {
                     if (!"next".equals(var5)) {
                        return;
                     }

                     if (var2.page + 1 >= var2.pages) {
                        return;
                     }

                     var2.page++;
                     IceMenuSounds.page(var9);
                  }

                  this.getServer().getScheduler().runTask(this.suite, () -> {
                     if (var9.isOnline() && var9.getOpenInventory().getTopInventory().getHolder() == var2) {
                        this.render(var9, var2);
                     }
                  });
               }
            }
         }
      }
   }

   @EventHandler
   public void onInventoryDrag(InventoryDragEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof Worth.WorthMenu) {
         var1.setCancelled(true);
      }
   }

   private void reloadPrices() {
      YamlConfiguration var1 = SuiteModuleConfig.load(this.suite, "Sell");
      LinkedHashMap var2 = new LinkedHashMap();

      for (Material var6 : Material.values()) {
         if (!var6.isLegacy() && var6.isItem() && !var6.isAir()) {
            String var7 = "prices." + var6.name();
            if (var1.contains(var7)) {
               String var8 = var1.getString(var7);

               try {
                  BigDecimal var9 = new BigDecimal(Objects.requireNonNull(var8, var7));
                  if (var9.signum() <= 0 || var9.scale() > 2) {
                     throw new IllegalArgumentException("Expected a positive price with at most two decimals.");
                  }

                  var2.put(var6, var9);
               } catch (RuntimeException var10) {
                  throw new IllegalArgumentException("Invalid Sell price at " + var7 + ": " + var8, var10);
               }
            }
         }
      }

      if (var2.isEmpty()) {
         throw new IllegalStateException("Sell config contains no prices for items on this server version.");
      }

      this.prices = Map.copyOf(var2);
   }

   private void render(Player var1, Worth.WorthMenu var2) {
      int var3 = this.getConfig().getInt("gui.size-gui", 54);
      if (var3 >= 27 && var3 <= 54 && var3 % 9 == 0) {
         Map var4 = this.controlSlots(var3);
         var2.controlSlots = var4;
         ArrayList var5 = new ArrayList();

         for (int var6 = 0; var6 < var3 - 9; var6++) {
            if (!var4.containsValue(var6)) {
               var5.add(var6);
            }
         }

         List var16 = this.entries(FILTERS.get(var2.filterIndex), SORTS.get(var2.sortIndex));
         int var7 = var5.size();
         int var8 = Math.max(1, (var16.size() + var7 - 1) / var7);
         var2.pages = var8;
         var2.page = Math.max(0, Math.min(var2.page, var8 - 1));
         String var9 = this.getConfig()
            .getString("gui.title", "&8Item Prices (Page: {page}/{pages})")
            .replace("{page}", String.valueOf(var2.page + 1))
            .replace("{pages}", String.valueOf(var8));
         var2.inventory = Bukkit.createInventory(var2, var3, this.color(var9));
         int var10 = var2.page * var7;
         int var11 = Math.min(var16.size(), var10 + var7);
         LinkedHashMap var12 = new LinkedHashMap();

         for (int var13 = var10; var13 < var11; var13++) {
            Worth.Entry var14 = (Worth.Entry)var16.get(var13);
            int var15 = (Integer)var5.get(var13 - var10);
            var2.inventory.setItem(var15, this.item(var14));
            var12.put(var15, var14.material());
         }

         var2.displayedItems = Map.copyOf(var12);
         var2.inventory.setItem((Integer)var4.get("previous"), this.control("previous", var2.page > 0));
         var2.inventory.setItem((Integer)var4.get("sort"), this.control("sort", true, this.sortLore(var2.sortIndex)));
         var2.inventory.setItem((Integer)var4.get("refresh"), this.control("refresh", true));
         var2.inventory.setItem((Integer)var4.get("filter"), this.control("filter", true, this.filterLore(var2.filterIndex)));
         var2.inventory.setItem((Integer)var4.get("next"), this.control("next", var2.page + 1 < var8));
         var1.openInventory(var2.inventory);
      } else {
         throw new IllegalArgumentException("Worth gui.size-gui must be a multiple of 9 from 27 to 54.");
      }
   }

   private void openPriceEditor(Player var1, Worth.WorthMenu var2, Material var3, String var4) {
      if (var1.isOnline() && var1.hasPermission("worth-manager")) {
         String var5 = this.prettyName(var3);
         if (!DialogClientSupport.supportsNativeDialogs(this.suite, var1)) {
            var1.closeInventory();
            this.suite
               .searchSignGui()
               .open(
                  var1,
                  var4,
                  this.getConfig().getStringList("gui.price-editor.sign-lines"),
                  this.color(this.getConfig().getString("gui.price-editor.sign-too-long-message", "&cPrice input is too long.")),
                  var4x -> this.saveEditedPrice(var1, var2, var3, var4x),
                  () -> this.reopenMenu(var1, var2)
               );
         } else {
            int var6 = this.boundedConfigInt("gui.price-editor.input-max-length", 40, 1, 256);
            String var7 = this.getConfig().getString("gui.price-editor.dialog-title", "&8Edit Worth: {item}").replace("{item}", var5);
            TextDialogInput var8 = DialogInput.text("price", this.component(this.getConfig().getString("gui.price-editor.input-label", "&7Price per item")))
               .width(this.boundedConfigInt("gui.price-editor.input-width", 200, 80, 500))
               .maxLength(var6)
               .initial(var4.length() <= var6 ? var4 : "")
               .build();
            ActionButton var9 = ActionButton.builder(this.component(this.getConfig().getString("gui.price-editor.save-button", "&aSave")))
               .action(DialogAction.customClick((var4x, var5x) -> {
                  if (var5x instanceof Player var6x && var6x.getUniqueId().equals(var1.getUniqueId())) {
                     String var7x = var4x.getText("price");
                     this.getServer().getScheduler().runTask(this.suite, () -> {
                        if (var6x.isOnline()) {
                           this.saveEditedPrice(var6x, var2, var3, var7x);
                        }
                     });
                  }
               }, (Options)Options.builder().uses(1).build()))
               .build();
            ActionButton var10 = ActionButton.builder(this.component(this.getConfig().getString("gui.price-editor.cancel-button", "&cCancel")))
               .action(DialogAction.customClick((var3x, var4x) -> {
                  if (var4x instanceof Player var5x && var5x.getUniqueId().equals(var1.getUniqueId())) {
                     this.getServer().getScheduler().runTask(this.suite, () -> {
                        if (var5x.isOnline()) {
                           this.reopenMenu(var5x, var2);
                        }
                     });
                  }
               }, (Options)Options.builder().uses(1).build()))
               .build();
            DialogBase var11 = DialogBase.builder(this.component(var7))
               .inputs(List.of(var8))
               .pause(false)
               .canCloseWithEscape(true)
               .afterAction(DialogAfterAction.NONE)
               .build();
            var1.closeInventory();
            var1.showDialog(Dialog.create(var3x -> ((Builder)var3x.empty()).base(var11).type(DialogType.confirmation(var9, var10))));
         }
      }
   }

   private void saveEditedPrice(Player var1, Worth.WorthMenu var2, Material var3, String var4) {
      if (var1.isOnline() && var1.hasPermission("worth-manager")) {
         int var5 = this.boundedConfigInt("gui.price-editor.input-max-length", 40, 1, 256);
         if (var4 != null && var4.length() <= var5) {
            BigDecimal var6;
            try {
               var6 = new BigDecimal(var4.strip()).stripTrailingZeros();
               if (var6.signum() <= 0 || var6.scale() > 2) {
                  throw new IllegalArgumentException("Price must be positive with at most two decimals.");
               }
            } catch (RuntimeException var12) {
               var1.sendMessage(this.message("price-editor-invalid", "&cPrice must be a positive number with up to 2 decimal places."));
               this.openPriceEditor(var1, var2, var3, var4);
               return;
            }

            try {
               if (!this.suite.currencies().updateSellPrice(var3, var6)) {
                  this.reopenMenu(var1, var2);
                  return;
               }
            } catch (RuntimeException var11) {
               this.getLogger().log(Level.SEVERE, "Could not save Worth price for " + var3.name() + ".", var11);
               var1.sendMessage(this.message("price-editor-save-failed", "&cCould not save this worth. Check the console."));
               this.reopenMenu(var1, var2);
               return;
            }

            LinkedHashMap var7 = new LinkedHashMap<>(this.prices);
            var7.put(var3, var6);
            this.prices = Map.copyOf(var7);
            var1.sendMessage(
               this.message("price-editor-updated", "&aUpdated {item} worth to ${price}.", "item", this.prettyName(var3), "price", CompactAmount.format(var6))
            );
            String var8 = this.message(
               "price-editor-broadcast",
               "&e{item} sell price was updated to &a${price} &eby {player}.",
               "item",
               this.prettyName(var3),
               "price",
               CompactAmount.format(var6),
               "player",
               var1.getName()
            );

            for (Player var10 : this.getServer().getOnlinePlayers()) {
               var10.sendMessage(var8);
            }

            this.reopenMenu(var1, var2);
         } else {
            var1.sendMessage(this.color(this.getConfig().getString("gui.price-editor.sign-too-long-message", "&cPrice input is too long.")));
            this.openPriceEditor(var1, var2, var3, this.prices.get(var3).toPlainString());
         }
      } else {
         if (var1.isOnline() && DialogClientSupport.supportsNativeDialogs(this.suite, var1)) {
            var1.closeDialog();
         }
      }
   }

   private void reopenMenu(Player var1, Worth.WorthMenu var2) {
      if (var1.isOnline() && var2.owner.equals(var1.getUniqueId())) {
         if (DialogClientSupport.supportsNativeDialogs(this.suite, var1)) {
            var1.closeDialog();
         }

         this.render(var1, var2);
      }
   }

   private Map<String, Integer> controlSlots(int var1) {
      LinkedHashMap var2 = new LinkedHashMap();

      for (int var3 = 0; var3 < CONTROLS.size(); var3++) {
         String var4 = CONTROLS.get(var3);
         String var5 = "gui.controls." + var4 + ".slot";
         if (this.getConfig().contains(var5) && !this.getConfig().isInt(var5)) {
            throw new IllegalArgumentException("Worth GUI control slot must be an integer: " + var5);
         }

         int var6 = this.getConfig().getInt(var5, DEFAULT_CONTROL_SLOTS.get(var3));
         int var7 = var6 < 0 ? var1 + var6 : var6;
         if (var7 < 0 || var7 >= var1) {
            throw new IllegalArgumentException("Worth GUI control slot is outside the inventory: " + var5);
         }

         if (var2.containsValue(var7)) {
            throw new IllegalArgumentException("Duplicate Worth GUI control slot: " + var5);
         }

         var2.put(var4, var7);
      }

      return var2;
   }

   private List<Worth.Entry> entries(String var1, String var2) {
      ArrayList var3 = new ArrayList();

      for (Map.Entry var5 : this.prices.entrySet()) {
         if (var1.equals("all") || this.category((Material)var5.getKey()).equals(var1)) {
            var3.add(new Worth.Entry((Material)var5.getKey(), (BigDecimal)var5.getValue(), this.prettyName((Material)var5.getKey())));
         }
      }

      Comparator var8 = Comparator.comparing(Worth.Entry::name, String.CASE_INSENSITIVE_ORDER);

      Comparator var9 = switch (var2) {
         case "highest-price" -> Comparator.comparing(Worth.Entry::price).reversed().thenComparing(var8);
         case "lowest-price" -> Comparator.comparing(Worth.Entry::price).thenComparing(var8);
         case "name-a-z" -> var8;
         case "name-z-a" -> var8.reversed();
         default -> throw new IllegalArgumentException("Unknown Worth sort: " + var2);
      };
      var3.sort(var9);
      return var3;
   }

   private String category(Material var1) {
      if (var1.isEdible()) {
         return "food";
      } else if (var1.isBlock()) {
         return "blocks";
      } else {
         String var2 = var1.name();
         if (var2.endsWith("_SWORD")
            || var2.endsWith("_HELMET")
            || var2.endsWith("_CHESTPLATE")
            || var2.endsWith("_LEGGINGS")
            || var2.endsWith("_BOOTS")
            || var2.equals("SHIELD")
            || var2.equals("BOW")
            || var2.equals("CROSSBOW")
            || var2.equals("TRIDENT")
            || var2.equals("MACE")
            || var2.equals("ARROW")
            || var2.equals("SPECTRAL_ARROW")) {
            return "combat";
         } else if (var2.endsWith("_PICKAXE")
            || var2.endsWith("_AXE")
            || var2.endsWith("_SHOVEL")
            || var2.endsWith("_HOE")
            || var2.equals("FISHING_ROD")
            || var2.equals("SHEARS")
            || var2.equals("FLINT_AND_STEEL")
            || var2.equals("BRUSH")) {
            return "tools";
         } else if (var2.contains("POTION") || var2.equals("TIPPED_ARROW")) {
            return "potions";
         } else if (var2.equals("BOOK") || var2.equals("WRITABLE_BOOK") || var2.equals("WRITTEN_BOOK") || var2.equals("ENCHANTED_BOOK")) {
            return "books";
         } else {
            return !var2.equals("BONE")
                  && !var2.equals("STRING")
                  && !var2.equals("FEATHER")
                  && !var2.equals("GUNPOWDER")
                  && !var2.equals("STICK")
                  && !var2.equals("PAPER")
                  && !var2.equals("FLINT")
                  && !var2.equals("CLAY_BALL")
                  && !var2.equals("BRICK")
                  && !var2.equals("NETHER_BRICK")
                  && !var2.equals("PRISMARINE_SHARD")
                  && !var2.equals("PRISMARINE_CRYSTALS")
                  && !var2.equals("INK_SAC")
                  && !var2.equals("GLOW_INK_SAC")
                  && !var2.equals("LEAD")
                  && !var2.equals("RABBIT_FOOT")
                  && !var2.equals("TURTLE_SCUTE")
                  && !var2.equals("SCUTE")
                  && !var2.equals("NAUTILUS_SHELL")
                  && !var2.equals("HEART_OF_THE_SEA")
                  && !var2.equals("ECHO_SHARD")
                  && !var2.equals("BLAZE_POWDER")
                  && !var2.equals("MAGMA_CREAM")
                  && !var2.equals("SPIDER_EYE")
                  && !var2.equals("FERMENTED_SPIDER_EYE")
                  && !var2.equals("HONEYCOMB")
                  && !var2.equals("SUGAR")
                  && !var2.equals("COCOA_BEANS")
                  && !var2.equals("WHEAT")
                  && !var2.equals("NETHER_WART")
                  && !var2.equals("EGG")
                  && !var2.endsWith("_INGOT")
                  && !var2.endsWith("_NUGGET")
                  && !var2.endsWith("_DUST")
                  && !var2.endsWith("_POWDER")
                  && !var2.endsWith("_SHARD")
                  && !var2.endsWith("_CRYSTAL")
                  && !var2.endsWith("_PEARL")
                  && !var2.endsWith("_ROD")
                  && !var2.endsWith("_STRING")
                  && !var2.endsWith("_LEATHER")
                  && !var2.endsWith("_HIDE")
                  && !var2.endsWith("_SCALE")
                  && !var2.endsWith("_MEMBRANE")
                  && !var2.endsWith("_FANG")
                  && !var2.endsWith("_TEAR")
                  && !var2.endsWith("_FRAGMENT")
                  && !var2.endsWith("_SCRAP")
                  && !var2.endsWith("_CLUMP")
                  && !var2.endsWith("_SHELL")
                  && !var2.endsWith("_SLIME_BALL")
                  && !var2.endsWith("_HORN")
                  && !var2.endsWith("_FEATHER")
                  && !var2.endsWith("_BONE")
                  && !var2.endsWith("_WEB")
                  && !var2.endsWith("_SEEDS")
                  && !var2.endsWith("_SEED")
                  && !var2.endsWith("_FIBER")
                  && !var2.endsWith("_FIBRE")
               ? "utilities"
               : "ingredients";
         }
      }
   }

   private ItemStack item(Worth.Entry var1) {
      String var2 = this.getConfig().getString("gui.item.name", "&f{item}").replace("{item}", var1.name());
      String var3 = this.getConfig().getString("gui.item.price-lore", "Worth: &a${price}").replace("{price}", CompactAmount.format(var1.price()));
      return this.namedItem(var1.material().name(), var2, List.of(var3));
   }

   private ItemStack control(String var1, boolean var2) {
      return this.control(var1, var2, this.getConfig().getStringList("gui.controls." + var1 + ".lore"));
   }

   private ItemStack control(String var1, boolean var2, List<String> var3) {
      String var4 = this.getConfig().getString("gui.controls." + var1 + ".material", "BARRIER");
      String var5 = this.getConfig().getString("gui.controls." + var1 + (var2 ? ".name" : ".disabled-name"), var2 ? var1 : "Unavailable");
      if (!var2) {
         var4 = this.getConfig().getString("gui.controls." + var1 + ".disabled-material", "GRAY_DYE");
      }

      return this.namedItem(var4, var5, var3);
   }

   private List<String> sortLore(int var1) {
      return this.optionLore("sort", SORTS, var1);
   }

   private List<String> filterLore(int var1) {
      return this.optionLore("filter", FILTERS, var1);
   }

   private List<String> optionLore(String var1, List<String> var2, int var3) {
      ArrayList var4 = new ArrayList();

      for (int var5 = 0; var5 < var2.size(); var5++) {
         String var6 = (String)var2.get(var5);
         String var7 = this.getConfig().getString("gui.options." + var6, var6);
         String var8 = this.getConfig()
            .getString(var5 == var3 ? "gui.option-lore.selected" : "gui.option-lore.other", var5 == var3 ? "&a• {option}" : "&f• {option}");
         var4.add(var8.replace("{option}", var7));
      }

      return var4;
   }

   private ItemStack namedItem(String var1, String var2, List<String> var3) {
      Material var4 = Material.matchMaterial(var1);
      if (var4 != null && var4.isItem()) {
         ItemStack var5 = new ItemStack(var4);
         ItemMeta var6 = var5.getItemMeta();
         var6.setDisplayName(this.color(var2));
         var6.setLore(var3.stream().map(this::color).toList());
         var5.setItemMeta(var6);
         return var5;
      } else {
         throw new IllegalArgumentException("Invalid Worth GUI item material: " + var1);
      }
   }

   private String message(String var1, String var2, String... var3) {
      String var4 = this.getConfig().getString("messages." + var1, var2);

      for (byte var5 = 0; var5 + 1 < var3.length; var5 += 2) {
         var4 = var4.replace("{" + var3[var5] + "}", var3[var5 + 1]);
      }

      return this.color(var4);
   }

   private String color(String var1) {
      return CurrencyMessages.colors(var1);
   }

   private Component component(String var1) {
      return LegacyComponentSerializer.legacySection().deserialize(this.color(var1));
   }

   private int boundedConfigInt(String var1, int var2, int var3, int var4) {
      return Math.max(var3, Math.min(var4, this.getConfig().getInt(var1, var2)));
   }

   private String prettyName(Material var1) {
      String[] var2 = var1.name().toLowerCase(Locale.ROOT).split("_");
      StringBuilder var3 = new StringBuilder();

      for (String var7 : var2) {
         if (!var3.isEmpty()) {
            var3.append(' ');
         }

         var3.append(Character.toUpperCase(var7.charAt(0))).append(var7.substring(1));
      }

      return var3.toString();
   }

   private record Entry(Material material, BigDecimal price, String name) {
   }

   private static final class WorthMenu implements InventoryHolder {
      private final UUID owner;
      private int page;
      private int sortIndex;
      private int filterIndex;
      private int pages = 1;
      private Map<String, Integer> controlSlots = Map.of();
      private Map<Integer, Material> displayedItems = Map.of();
      private Inventory inventory;

      private WorthMenu(UUID var1) {
         this.owner = var1;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }
}
