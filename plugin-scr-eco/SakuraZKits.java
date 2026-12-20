import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.sakuraz.christmas.api.CandyService;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerRespawnEvent.RespawnReason;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

public final class SakuraZKits extends SakuraZSuiteModule implements Listener {
   private static final Pattern KIT_NAME = Pattern.compile("[a-zA-Z0-9_-]{1,24}");
   private static final String AUTOMATIC_KIT_NAME = "starter";
   private static final NamespacedKey AUTOMATIC_KIT_PENDING = new NamespacedKey("sakurazsuite", "starter_kit_pending");
   private static final int MENU_SIZE = 54;
   private static final int KIT_SLOTS = 45;
   private static final int KIT_STORAGE_SLOTS = 36;
   private static final int KIT_CONTENT_SLOTS = 50;
   private static final int MAX_KITS = 45;
   private static final int BACK_SLOT = 45;
   private static final int SAVE_SLOT = 49;
   private static final int DELETE_SLOT = 53;
   private static final int REPLACE_BACK_SLOT = 53;
   private static final Pattern COOLDOWN_PATTERN = Pattern.compile("([0-9]+)\\s*([smhd])", 2);
   private static final List<String> DEFAULT_KIT_LORE = List.of("", "Status: %status%", "Cooldown: %cooldown%", "Price: %kit_price%", "", "store.icemc.pro");
   private final Map<String, List<ItemStack>> kits = new ConcurrentHashMap<>();
   private final Map<UUID, Boolean> awaitingName = new ConcurrentHashMap<>();
   private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();
   private volatile Map<String, SakuraZKits.KitSettings> kitSettings = Map.of();
   private volatile Map<Integer, SakuraZKits.KitDecoration> kitDecorations = Map.of();
   private BukkitTask cooldownRefreshTask;

   public SakuraZKits(SakuraZSuite var1) {
      super(var1, "Kits");
   }

   @Override
   public void onEnable() {
      this.saveDefaultConfig();
      this.validateConfig();
      this.loadKits();
      this.ensureAutomaticKit();
      this.loadKitEditorConfig();
      this.loadCooldowns();

      for (String var2 : playerVisibleKitNames(this.sortedKitNames())) {
         this.suite.registerKitPermissionOption(var2);
      }

      for (String var5 : List.of("kit", "kiteditor")) {
         PluginCommand var3 = this.getCommand(var5);
         if (var3 == null) {
            throw new IllegalStateException("Missing " + var5 + " command in plugin.yml.");
         }

         var3.setExecutor(this);
         var3.setTabCompleter(this);
      }

      this.getServer().getPluginManager().registerEvents(this, this.suite());
      this.cooldownRefreshTask = this.getServer().getScheduler().runTaskTimer(this.suite(), this::refreshOpenPlayerMenus, 20L, 20L);
   }

   @Override
   public void onDisable() {
      if (this.cooldownRefreshTask != null) {
         this.cooldownRefreshTask.cancel();
         this.cooldownRefreshTask = null;
      }
   }

   @Override
   void reloadModuleConfig() {
      super.reloadModuleConfig();
      this.validateConfig();
      this.loadKitEditorConfig();
   }

   @Override
   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var1 instanceof Player var5) {
         if (var2.getName().equalsIgnoreCase("kit")) {
            if (var4.length != 0) {
               this.message(var5, "usage-kit");
               return true;
            } else {
               this.openPlayerMenu(var5);
               return true;
            }
         } else if (!var5.hasPermission("kiteditor-access")) {
            this.message(var5, "no-permission");
            return true;
         } else if (var4.length != 0) {
            this.message(var5, "usage-editor");
            return true;
         } else {
            this.openEditor(var5);
            return true;
         }
      } else {
         this.message(var1, "player-only");
         return true;
      }
   }

   @Override
   public List<String> onTabComplete(CommandSender var1, Command var2, String var3, String[] var4) {
      return List.of();
   }

   private void openPlayerMenu(Player var1) {
      if (this.clearBypassCooldowns(var1)) {
         SakuraZKits.KitMenu var2 = new SakuraZKits.KitMenu(var1.getUniqueId(), SakuraZKits.MenuType.PLAYER, "", this.text("gui.kit-title", "&8Kits"), false);
         Map var3 = this.resolvedKitSlots();
         Map var4 = kitNamesBySlot(var3);

         for (String var6 : playerVisibleKitNames(this.sortedKitNames())) {
            int var7 = (Integer)var3.get(var6);
            var2.inventory.setItem(var7, this.kitIcon(var6, var1));
         }

         var2.setKitNamesBySlot(var4);
         this.kitDecorations.forEach((var2x, var3x) -> var2.inventory.setItem(var2x, this.decorationIcon(var3x)));
         if (var4.isEmpty() && !this.kitDecorations.containsKey(22)) {
            var2.inventory.setItem(22, this.button("gui.empty", "BARRIER", "&cNo kits available"));
         }

         var1.openInventory(var2.inventory);
      }
   }

   private void openKitPreview(Player var1, String var2, SakuraZKits.KitMenu var3) {
      List var4 = this.kits.get(var2);
      if (var4 == null) {
         this.message(var1, "kit-not-found");
         this.openPlayerMenu(var1);
      } else {
         SakuraZKits.KitMenu var5 = new SakuraZKits.KitMenu(
            var1.getUniqueId(), SakuraZKits.MenuType.PREVIEW, var2, this.text("gui.preview.title", "&8Kit Preview: {kit}").replace("{kit}", var2), false, 54
         );
         var5.returnMenu = var3;
         int var6 = this.previewBackSlot();
         int var7 = 0;

         for (int var8 = 0; var8 < Math.min(50, var4.size()); var8++) {
            if (var7 == var6) {
               var7++;
            }

            ItemStack var9 = (ItemStack)var4.get(var8);
            if (var9 != null && !var9.getType().isAir()) {
               var5.inventory.setItem(var7, var9.clone());
            }

            var7++;
         }

         var5.inventory.setItem(var6, this.button("gui.preview.back", "ARROW", "&eBack"));
         var1.openInventory(var5.inventory);
      }
   }

   private void openBuyConfirmation(Player var1, String var2, SakuraZKits.KitMenu var3) {
      SakuraZKits.KitSettings var4 = this.kitSettings.get(var2);
      if (var4 != null && this.kits.containsKey(var2)) {
         SakuraZKits.KitMenu var5 = new SakuraZKits.KitMenu(
            var1.getUniqueId(),
            SakuraZKits.MenuType.BUY_CONFIRM,
            var2,
            this.text("gui.buy-confirm.title", "&8Confirm Purchase: {kit}").replace("{kit}", var2),
            false,
            this.buyConfirmSize()
         );
         var5.returnMenu = var3;
         var5.purchaseCurrency = var4.currency();
         var5.purchasePrice = var4.price();
         ArrayList var6 = new ArrayList();
         int var7 = this.configuredMenuSlot("gui.buy-confirm.item.slot", 13, var5.inventory.getSize(), var6);
         var6.add(var7);
         int var8 = this.configuredMenuSlot("gui.buy-confirm.confirm.slot", 11, var5.inventory.getSize(), var6);
         var6.add(var8);
         int var9 = this.configuredMenuSlot("gui.buy-confirm.cancel.slot", 15, var5.inventory.getSize(), var6);
         var5.inventory.setItem(var7, this.buyConfirmationItem(var2, var4));
         var5.inventory.setItem(var8, this.button("gui.buy-confirm.confirm", "LIME_DYE", "&aConfirm Purchase"));
         var5.inventory.setItem(var9, this.button("gui.buy-confirm.cancel", "ARROW", "&cCancel"));
         var1.openInventory(var5.inventory);
      } else {
         this.message(var1, "kit-not-found");
         this.openPlayerMenu(var1);
      }
   }

   private ItemStack buyConfirmationItem(String var1, SakuraZKits.KitSettings var2) {
      String var3 = "gui.buy-confirm.item";
      String var4 = this.text(var3 + ".material", "EMERALD");
      Material var5 = Material.matchMaterial(var4);
      if (var5 != null && var5.isItem() && !var5.isAir()) {
         String var6 = formatKitPrice(var2.price());
         String var7 = this.kitCurrencyName(var2.currency(), var2.price());
         ItemStack var8 = new ItemStack(var5);
         ItemMeta var9 = var8.getItemMeta();
         var9.setDisplayName(color(purchaseText(this.text(var3 + ".name", "&a{kit}"), var1, var6, var7)));
         List var10 = this.getConfig().getStringList(var3 + ".lore").stream().map(var3x -> color(purchaseText(var3x, var1, var6, var7))).toList();
         if (!var10.isEmpty()) {
            var9.setLore(SuiteText.lore(var10));
         }

         var8.setItemMeta(var9);
         return var8;
      } else {
         throw new IllegalStateException("Invalid item material at " + var3 + ".material: " + var4);
      }
   }

   private static String purchaseText(String var0, String var1, String var2, String var3) {
      return var0.replace("{kit}", var1).replace("{price}", var2).replace("{currency}", var3);
   }

   private void requestKit(Player var1, String var2, SakuraZKits.KitMenu var3) {
      SakuraZKits.KitSettings var4 = this.kitSettings.get(var2);
      if (var4 != null && requiresMoneyPurchaseConfirmation(var4.currency(), var4.price())) {
         boolean var5 = var1.hasPermission("kit-bypass");
         if (!kitAccessUnlocked(var5, var4.requirePermission(), var1.hasPermission(kitPermission(var2)))) {
            this.claim(var1, var2);
         } else if (!var5 && this.cooldowns.getOrDefault(var1.getUniqueId(), Map.of()).getOrDefault(var2, 0L) > System.currentTimeMillis()) {
            this.claim(var1, var2);
         } else {
            this.openBuyConfirmation(var1, var2, var3);
         }
      } else {
         this.claim(var1, var2);
      }
   }

   private void refreshOpenPlayerMenus() {
      for (Player var2 : this.getServer().getOnlinePlayers()) {
         Inventory var3 = var2.getOpenInventory().getTopInventory();
         if (var3.getHolder() instanceof SakuraZKits.KitMenu var4 && var4.type == SakuraZKits.MenuType.PLAYER && var4.owner.equals(var2.getUniqueId())) {
            var4.kitNamesBySlot.forEach((var3x, var4x) -> var3.setItem(var3x, this.kitIcon(var4x, var2)));
         }
      }
   }

   private void openEditor(Player var1) {
      SakuraZKits.KitMenu var2 = new SakuraZKits.KitMenu(
         var1.getUniqueId(), SakuraZKits.MenuType.EDITOR, "", this.text("gui.editor-title", "&8Kit Editor"), false
      );
      int var3 = 0;
      HashMap var4 = new HashMap();
      ArrayList var5 = new ArrayList();
      if (this.kits.containsKey("starter")) {
         var5.add("starter");
      }

      var5.addAll(playerVisibleKitNames(this.sortedKitNames()));

      for (String var7 : var5) {
         if (var3 >= 45) {
            break;
         }

         var2.inventory.setItem(var3, this.editorKitIcon(var7));
         var4.put(var3++, var7);
      }

      var2.setKitNamesBySlot(var4);
      var2.inventory.setItem(49, this.button("gui.create", "EMERALD", "&aCreate Kit"));
      var1.openInventory(var2.inventory);
   }

   private void ensureAutomaticKit() {
      if (!this.kits.containsKey("starter")) {
         this.kits.put("starter", immutableContents(new ArrayList<>(Collections.nCopies(50, null))));

         try {
            this.saveKits();
         } catch (IOException var2) {
            this.kits.remove("starter");
            throw new IllegalStateException("Could not create the automatic starter kit.", var2);
         }
      }
   }

   static List<String> playerVisibleKitNames(List<String> var0) {
      return var0.stream().filter(var0x -> !"starter".equalsIgnoreCase(var0x)).toList();
   }

   static boolean shouldQueueFirstJoinKit(boolean var0, boolean var1) {
      return !var0 && !var1;
   }

   private void openKitEditor(Player var1, String var2) {
      SakuraZKits.KitSettings var3 = this.kitSettings.get(var2);
      if (var3 == null) {
         throw new IllegalStateException("Missing editor settings for kit " + var2 + ".");
      }

      SakuraZKits.KitMenu var4 = new SakuraZKits.KitMenu(
         var1.getUniqueId(),
         SakuraZKits.MenuType.KIT,
         var2,
         this.text("gui.kit-editor-title", "&8Edit Kit: {kit}").replace("{kit}", var2),
         var3.inventoryReplace()
      );
      ItemStack var5 = this.button("gui.control-filler", "GRAY_STAINED_GLASS_PANE", " ");
      if (var4.inventoryReplace) {
         this.renderReplaceKitEditorFrame(var4.inventory, var5);
      } else {
         for (int var6 = 45; var6 < 54; var6++) {
            var4.inventory.setItem(var6, var5.clone());
         }
      }

      List var11 = this.kits.get(var2);
      if (var11 != null) {
         int var7 = var4.inventoryReplace ? 36 : 45;

         for (int var8 = 0; var8 < Math.min(var7, var11.size()); var8++) {
            ItemStack var9 = (ItemStack)var11.get(var8);
            if (var9 != null && !var9.getType().isAir()) {
               var4.inventory.setItem(var8, var9.clone());
            }
         }

         if (var4.inventoryReplace) {
            for (int var12 = 0; var12 < 5; var12++) {
               int var13 = 45 + var12;
               if (var13 < var11.size()) {
                  ItemStack var10 = (ItemStack)var11.get(var13);
                  if (var10 != null && !var10.getType().isAir()) {
                     var4.inventory.setItem(var13, var10.clone());
                  }
               }
            }
         }
      }

      var4.inventory.setItem(kitBackSlot(var4), this.button("gui.back", "ARROW", "&eBack"));
      if (!var4.inventoryReplace) {
         var4.inventory.setItem(49, this.button("gui.save", "LIME_DYE", "&aSave Kit"));
         var4.inventory.setItem(53, this.button("gui.delete", "BARRIER", "&cDelete Kit"));
      }

      var1.openInventory(var4.inventory);
   }

   private void renderReplaceKitEditorFrame(Inventory var1, ItemStack var2) {
      String[] var3 = new String[]{"helmet", "chestplate", "leggings", "boots", "offhand"};
      String var4 = this.text("gui.inventory-replace.label-material", "PAPER");
      Material var5 = Material.matchMaterial(var4);
      if (var5 != null && var5.isItem() && !var5.isAir()) {
         for (int var6 = 0; var6 < var3.length; var6++) {
            ItemStack var7 = new ItemStack(var5);
            ItemMeta var8 = var7.getItemMeta();
            var8.setDisplayName(color(this.text("gui.inventory-replace.labels." + var3[var6], "&e" + var3[var6])));
            var7.setItemMeta(var8);
            var1.setItem(36 + var6, var7);
         }

         for (int var9 = 41; var9 < 45; var9++) {
            var1.setItem(var9, var2.clone());
         }

         for (int var10 = 50; var10 < 53; var10++) {
            var1.setItem(var10, var2.clone());
         }
      } else {
         throw new IllegalStateException("Invalid item material at gui.inventory-replace.label-material: " + var4);
      }
   }

   private static int kitBackSlot(SakuraZKits.KitMenu var0) {
      return var0.inventoryReplace ? 53 : 45;
   }

   private static int kitSaveSlot(SakuraZKits.KitMenu var0) {
      return 49;
   }

   private static boolean isEditableKitSlot(SakuraZKits.KitMenu var0, int var1) {
      return var0.inventoryReplace ? var1 >= 0 && var1 < 36 || var1 >= 45 && var1 <= 49 : var1 >= 0 && var1 < 45;
   }

   private ItemStack kitIcon(String var1, Player var2) {
      SakuraZKits.KitSettings var3 = this.kitSettings.get(var1);
      List var4 = this.kits.get(var1);
      ItemStack var5 = var3 == null
         ? null
         : (
            var3.icon() == null
               ? (
                  var4 == null
                     ? null
                     : var4.stream().filter(var0 -> var0 != null && !var0.getType().isAir()).findFirst().<ItemStack>map(ItemStack::clone).orElse(null)
               )
               : new ItemStack(var3.icon())
         );
      if (var5 == null) {
         var5 = new ItemStack(Material.CHEST);
      }

      ItemMeta var6 = var5.getItemMeta();
      String var7 = var3 == null ? this.text("gui.kit-name", "&a{kit}") : var3.displayName();
      var6.setDisplayName(color(var7.replace("{kit}", var1)));
      boolean var8 = var2 != null && var2.hasPermission("kit-bypass");
      boolean var9 = var2 == null || var3 == null || kitAccessUnlocked(var8, var3.requirePermission(), var2.hasPermission(kitPermission(var1)));
      String var10 = kitStatusLabel(this.configuredKitStatuses(), var9);
      String var11 = var2 != null && !var8 ? kitCooldownDisplay(var9, var10, this.kitCooldownText(var2, var1)) : this.kitCooldownReadyText();
      List var12 = var3 == null
         ? this.kitLoreTemplate()
         : (var3.hasLoreOverride() ? var3.lore() : (this.hasCustomKitLoreTemplate() ? this.kitLoreTemplate() : var3.lore()));
      String var13 = var3 == null ? "100" : formatKitPrice(var3.price());
      if (var3 != null && !var3.showPrice()) {
         var12 = withoutKitPricePlaceholder(var12);
      } else if (var3 != null && var3.price().signum() > 0 && !hasKitPricePlaceholder(var12)) {
         var12 = withKitPricePlaceholder(
            var12,
            this.text("gui.kit-price-lore", "&7Price: &a%kit_price% {currency}").replace("{currency}", this.kitCurrencyName(var3.currency(), var3.price()))
         );
      }

      ArrayList var14 = new ArrayList<>(renderKitLore(var12, var10, var11, var13).stream().map(SakuraZKits::color).toList());
      if (var2 != null) {
         var14.add(color(this.text("gui.preview.hint", "&7Right-click to preview")));
      }

      var6.setLore(var14.isEmpty() ? null : SuiteText.lore(var14));
      var5.setItemMeta(var6);
      return var5;
   }

   private ItemStack editorKitIcon(String var1) {
      ItemStack var2 = this.kitIcon(var1, null);
      ItemMeta var3 = var2.getItemMeta();
      ArrayList var4 = new ArrayList(var3.hasLore() ? var3.getLore() : List.of());
      var4.add(color(this.text("gui.delete-kit-hint", "&7Right-click to delete")));
      var3.setLore(SuiteText.lore(var4));
      var2.setItemMeta(var3);
      return var2;
   }

   private ItemStack decorationIcon(SakuraZKits.KitDecoration var1) {
      ItemStack var2 = new ItemStack(var1.material());
      ItemMeta var3 = var2.getItemMeta();
      var3.setDisplayName(color(var1.itemName()));
      List var4 = var1.lore().stream().map(SakuraZKits::color).toList();
      var3.setLore(var4.isEmpty() ? null : SuiteText.lore(var4));
      var2.setItemMeta(var3);
      return var2;
   }

   private String kitCooldownText(Player var1, String var2) {
      long var3 = this.cooldowns.getOrDefault(var1.getUniqueId(), Map.of()).getOrDefault(var2, 0L);
      long var5 = var3 - System.currentTimeMillis();
      return var5 > 0L ? formatCooldown(var5, this.kitCooldownFormat()) : this.kitCooldownReadyText();
   }

   private String kitCooldownReadyText() {
      return this.text("gui.cooldown.ready", "Claim now");
   }

   private String kitCooldownFormat() {
      return this.text("gui.cooldown.format", "{days}d {hours}h {minutes}m {seconds}s");
   }

   private List<String> configuredKitStatuses() {
      return parseKitStatusLabels(this.getConfig().get("gui.status"));
   }

   static List<String> parseKitStatusLabels(Object var0) {
      List var1 = parseKitLoreTemplate(var0, "gui.status");
      if (var1.size() != 2) {
         throw new IllegalStateException("gui.status must contain exactly two values: unlocked, then locked.");
      } else {
         return var1;
      }
   }

   static String kitStatusLabel(List<String> var0, boolean var1) {
      return (String)var0.get(var1 ? 0 : 1);
   }

   static String kitCooldownDisplay(boolean var0, String var1, String var2) {
      return var0 ? var2 : var1;
   }

   private List<String> kitLoreTemplate() {
      return parseKitLoreTemplate(this.getConfig().get("gui.kit-lore"), "gui.kit-lore");
   }

   private boolean hasCustomKitLoreTemplate() {
      List var1 = this.kitLoreTemplate();
      Object var2 = this.getConfig().getDefaults() == null ? null : this.getConfig().getDefaults().get("gui.kit-lore");
      List var3 = var2 == null ? DEFAULT_KIT_LORE : parseKitLoreTemplate(var2, "default gui.kit-lore");
      return !var1.equals(var3) && !var1.equals(List.of("&7Click to claim"));
   }

   static List<String> parseKitLoreTemplate(Object var0, String var1) {
      if (var0 instanceof String var7) {
         return List.of(var7);
      } else if (var0 instanceof List var2) {
         ArrayList var3 = new ArrayList(var2.size());

         for (Object var5 : var2) {
            if (!(var5 instanceof String var6)) {
               throw new IllegalStateException(var1 + " must contain only text lore lines.");
            }

            var3.add(var6);
         }

         return List.copyOf(var3);
      } else {
         throw new IllegalStateException(var1 + " must be text or a list of lore lines.");
      }
   }

   static List<String> renderKitLore(List<String> var0, String var1, String var2) {
      return renderKitLore(var0, var1, var2, "");
   }

   static List<String> renderKitLore(List<String> var0, String var1, String var2, String var3) {
      return var0.stream().map(var3x -> var3x.replace("%status%", var1).replace("%cooldown%", var2).replace("%kit_price%", var3)).toList();
   }

   static boolean hasKitPricePlaceholder(List<String> var0) {
      return var0.stream().anyMatch(var0x -> var0x.contains("%kit_price%"));
   }

   static List<String> withoutKitPricePlaceholder(List<String> var0) {
      return var0.stream().filter(var0x -> !var0x.contains("%kit_price%")).toList();
   }

   static List<String> withKitPricePlaceholder(List<String> var0, String var1) {
      if (hasKitPricePlaceholder(var0)) {
         return List.copyOf(var0);
      }

      ArrayList var2 = new ArrayList(var0);
      var2.add(var1);
      return List.copyOf(var2);
   }

   private void beginCreate(Player var1) {
      this.awaitingName.put(var1.getUniqueId(), true);
      var1.closeInventory();
      this.message(var1, "enter-kit-name");
   }

   @EventHandler
   public void onNameInput(AsyncPlayerChatEvent var1) {
      UUID var2 = var1.getPlayer().getUniqueId();
      if (this.awaitingName.remove(var2) != null) {
         var1.setCancelled(true);
         String var3 = var1.getMessage().strip();
         Player var4 = var1.getPlayer();
         Bukkit.getScheduler().runTask(this.suite(), () -> {
            if (var4.isOnline()) {
               if (var3.equalsIgnoreCase("cancel")) {
                  this.message(var4, "create-cancelled");
                  this.openEditor(var4);
               } else if (!KIT_NAME.matcher(var3).matches()) {
                  this.message(var4, "invalid-kit-name");
                  this.openEditor(var4);
               } else {
                  String var3x = var3.toLowerCase(Locale.ROOT);
                  if (this.kits.containsKey(var3x)) {
                     this.message(var4, "kit-exists", "kit", var3x);
                     this.openEditor(var4);
                  } else if (playerVisibleKitNames(this.sortedKitNames()).size() >= 45) {
                     this.message(var4, "kit-limit");
                     this.openEditor(var4);
                  } else {
                     try {
                        this.suite.registerKitPermissionOption(var3x);
                     } catch (RuntimeException var6) {
                        this.getLogger().log(Level.SEVERE, "Could not register permission kit." + var3x + ".", var6);
                        this.message(var4, "save-failed");
                        this.openEditor(var4);
                        return;
                     }

                     this.kits.put(var3x, List.of());

                     try {
                        this.loadKitEditorConfig();
                        this.saveKits();
                     } catch (IOException | RuntimeException var5) {
                        this.kits.remove(var3x);
                        this.getLogger().log(Level.SEVERE, "Could not create kit " + var3x + ".", var5);
                        this.message(var4, "save-failed");
                        this.openEditor(var4);
                        return;
                     }

                     this.message(var4, "kit-created", "kit", var3x);
                     this.openKitEditor(var4, var3x);
                  }
               }
            }
         });
      }
   }

   @EventHandler
   public void onClick(InventoryClickEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof SakuraZKits.KitMenu var2) {
         var1.setCancelled(true);
         if (var1.getWhoClicked() instanceof Player var11 && var2.owner.equals(var11.getUniqueId())) {
            int var12 = var1.getRawSlot();
            if (var2.type != SakuraZKits.MenuType.PLAYER
               && var2.type != SakuraZKits.MenuType.PREVIEW
               && var2.type != SakuraZKits.MenuType.BUY_CONFIRM
               && !var11.hasPermission("kiteditor-access")) {
               var11.closeInventory();
               this.message(var11, "no-permission");
            } else if (var2.type == SakuraZKits.MenuType.KIT) {
               if (var12 == kitBackSlot(var2)) {
                  if (var2.inventoryReplace) {
                     this.saveEditedKit(var11, var2);
                  } else {
                     this.openEditor(var11);
                  }
               } else if (!var2.inventoryReplace && var12 == kitSaveSlot(var2)) {
                  this.saveEditedKit(var11, var2);
               } else if (!var2.inventoryReplace && var12 == 53) {
                  this.confirmKitDeletion(var11, var2.kitName, var2);
               } else {
                  if (isEditableKitSlot(var2, var12) || var12 >= 54 && !var1.isShiftClick()) {
                     var1.setCancelled(false);
                  }
               }
            } else if (var2.type == SakuraZKits.MenuType.PREVIEW) {
               if (var12 == this.previewBackSlot()) {
                  if (var2.returnMenu != null) {
                     var11.openInventory(var2.returnMenu.inventory);
                  } else {
                     this.openPlayerMenu(var11);
                  }
               }
            } else if (var2.type == SakuraZKits.MenuType.BUY_CONFIRM) {
               int var5 = var2.inventory.getSize();
               ArrayList var6 = new ArrayList();
               int var7 = this.configuredMenuSlot("gui.buy-confirm.item.slot", 13, var5, var6);
               var6.add(var7);
               int var8 = this.configuredMenuSlot("gui.buy-confirm.confirm.slot", 11, var5, var6);
               var6.add(var8);
               int var9 = this.configuredMenuSlot("gui.buy-confirm.cancel.slot", 15, var5, var6);
               if (var12 == var8) {
                  SakuraZKits.KitSettings var10 = this.kitSettings.get(var2.kitName);
                  if (var10 == null || !requiresMoneyPurchaseConfirmation(var10.currency(), var10.price())) {
                     this.openPlayerMenu(var11);
                  } else if (!var10.currency().equals(var2.purchaseCurrency) || var10.price().compareTo(var2.purchasePrice) != 0) {
                     this.openBuyConfirmation(var11, var2.kitName, var2.returnMenu);
                  } else if (this.claim(var11, var2.kitName)) {
                     this.openPlayerMenu(var11);
                  }
               } else if (var12 == var9) {
                  if (var2.returnMenu != null) {
                     var11.openInventory(var2.returnMenu.inventory);
                  } else {
                     this.openPlayerMenu(var11);
                  }
               }
            } else if (var2.type == SakuraZKits.MenuType.PLAYER) {
               String var15 = var2.kitNamesBySlot.get(var12);
               if (var15 != null) {
                  if (var1.isRightClick()) {
                     this.openKitPreview(var11, var15, var2);
                  } else {
                     this.requestKit(var11, var15, var2);
                  }

                  if (var11.getOpenInventory().getTopInventory() == var2.inventory) {
                     var2.inventory.setItem(var12, this.kitIcon(var15, var11));
                  }
               }
            } else if (var2.type == SakuraZKits.MenuType.EDITOR) {
               if (var12 == 49) {
                  this.beginCreate(var11);
               } else {
                  String var14 = var2.kitNamesBySlot.get(var12);
                  if (var14 != null) {
                     if (var1.isRightClick()) {
                        this.confirmKitDeletion(var11, var14, var2);
                     } else {
                        this.openKitEditor(var11, var14);
                     }
                  }
               }
            } else if (var2.type == SakuraZKits.MenuType.DELETE_CONFIRM) {
               int var13 = var2.inventory.getSize();
               int var16 = this.deleteConfirmSlot("gui.delete-confirm.confirm.slot", 11, var13);
               int var17 = this.deleteConfirmSlot("gui.delete-confirm.cancel.slot", 15, var13);
               if (var16 == var17) {
                  this.getLogger().warning("Kit delete confirmation slots overlap; using default cancel slot.");
                  var17 = var16 == var13 - 1 ? var16 - 1 : var16 + 1;
               }

               if (var12 == var16) {
                  this.deleteKit(var11, var2.kitName);
               } else if (var12 == var17) {
                  if (var2.returnMenu != null) {
                     var11.openInventory(var2.returnMenu.inventory);
                  } else {
                     this.openEditor(var11);
                  }
               }
            } else if (var12 == 45) {
               this.openEditor(var11);
            } else if (var12 == 49) {
               this.saveEditedKit(var11, var2);
            } else if (var12 == 53) {
               this.confirmKitDeletion(var11, var2.kitName, var2);
            }
         }
      }
   }

   @EventHandler
   public void onDrag(InventoryDragEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof SakuraZKits.KitMenu var2) {
         if (var2.type != SakuraZKits.MenuType.KIT) {
            var1.setCancelled(true);
         } else {
            if (var1.getRawSlots().stream().anyMatch(var1x -> !isEditableKitSlot(var2, var1x))) {
               var1.setCancelled(true);
            }

            if (!var2.owner.equals(var1.getWhoClicked().getUniqueId())
               || !(var1.getWhoClicked() instanceof Player var5 && var5.hasPermission("kiteditor-access"))) {
               var1.setCancelled(true);
            }
         }
      }
   }

   @EventHandler
   public void onQuit(PlayerQuitEvent var1) {
      this.awaitingName.remove(var1.getPlayer().getUniqueId());
   }

   @EventHandler
   public void onJoin(PlayerJoinEvent var1) {
      Player var2 = var1.getPlayer();
      PersistentDataContainer var3 = var2.getPersistentDataContainer();
      boolean var4 = var3.has(AUTOMATIC_KIT_PENDING, PersistentDataType.BYTE);
      if (shouldQueueFirstJoinKit(var2.hasPlayedBefore(), var4)) {
         var3.set(AUTOMATIC_KIT_PENDING, PersistentDataType.BYTE, (byte)1);
      }

      if (var3.has(AUTOMATIC_KIT_PENDING, PersistentDataType.BYTE)) {
         this.scheduleAutomaticKit(var2);
      }
   }

   @EventHandler
   public void onRespawn(PlayerRespawnEvent var1) {
      if (shouldQueueRespawnKit(var1.getRespawnReason())) {
         Player var2 = var1.getPlayer();
         var2.getPersistentDataContainer().set(AUTOMATIC_KIT_PENDING, PersistentDataType.BYTE, (byte)1);
         this.scheduleAutomaticKit(var2);
      }
   }

   static boolean shouldQueueRespawnKit(RespawnReason var0) {
      return var0 == RespawnReason.DEATH;
   }

   private void scheduleAutomaticKit(Player var1) {
      this.getServer().getScheduler().runTaskLater(this.suite(), () -> {
         if (var1.isOnline()) {
            this.deliverAutomaticKit(var1);
         }
      }, 1L);
   }

   private boolean deliverAutomaticKit(Player var1) {
      List var2 = this.kits.get("starter");
      if (var2 != null && !var2.stream().allMatch(SakuraZKits::isKitItemEmpty)) {
         this.giveKitContents(var1, var2, true);
         var1.getPersistentDataContainer().remove(AUTOMATIC_KIT_PENDING);
         return true;
      } else {
         return false;
      }
   }

   private static String kitPermission(String var0) {
      return "kit." + var0;
   }

   static boolean kitAccessUnlocked(boolean var0, boolean var1, boolean var2) {
      return var0 || !var1 || var2;
   }

   static boolean requiresMoneyPurchaseConfirmation(String var0, BigDecimal var1) {
      return "money".equalsIgnoreCase(var0) && var1 != null && var1.signum() > 0;
   }

   private boolean clearBypassCooldowns(Player var1) {
      if (!var1.hasPermission("kit-bypass")) {
         return true;
      }

      UUID var2 = var1.getUniqueId();
      Map var3 = this.cooldowns.remove(var2);
      if (var3 == null) {
         return true;
      }

      try {
         this.saveCooldowns();
         return true;
      } catch (IOException var5) {
         this.cooldowns.put(var2, var3);
         this.getLogger().log(Level.SEVERE, "Could not clear old kit cooldowns for bypass player " + var2 + ".", var5);
         this.message(var1, "save-failed");
         return false;
      }
   }

   private boolean claim(Player var1, String var2) {
      List var3 = this.kits.get(var2);
      if (var3 == null) {
         this.message(var1, "kit-not-found");
         return false;
      }

      SakuraZKits.KitSettings var4 = this.kitSettings.get(var2);
      if (var4 == null) {
         throw new IllegalStateException("Missing editor settings for kit " + var2 + ".");
      }

      boolean var5 = var1.hasPermission("kit-bypass");
      if (var5 && !this.clearBypassCooldowns(var1)) {
         return false;
      }

      if (!kitAccessUnlocked(var5, var4.requirePermission(), var1.hasPermission(kitPermission(var2)))) {
         this.message(var1, "no-kit-permission", "kit", var2);
         return false;
      }

      long var6 = 0L;
      boolean var8 = !var5 && var4.cooldownMillis() > 0L;
      if (!var5) {
         long var9 = System.currentTimeMillis();
         long var11 = this.cooldowns.getOrDefault(var1.getUniqueId(), Map.of()).getOrDefault(var2, 0L);
         if (var11 > var9) {
            this.message(var1, "kit-cooldown", "kit", var2, "time", formatCooldownMessageTime(var11 - var9));
            return false;
         }

         if (var8) {
            try {
               var6 = Math.addExact(var9, var4.cooldownMillis());
            } catch (ArithmeticException var14) {
               this.getLogger().log(Level.SEVERE, "Kit cooldown is too large for " + var2 + ".", var14);
               this.message(var1, "save-failed");
               return false;
            }
         }
      }

      if (!this.chargeKit(var1, var2, var4)) {
         return false;
      }

      if (var8) {
         Map var16 = this.cooldowns.computeIfAbsent(var1.getUniqueId(), var0 -> new HashMap<>());
         Long var10 = var16.put(var2, var6);

         try {
            this.saveCooldowns();
         } catch (IOException var15) {
            if (var10 == null) {
               var16.remove(var2);
            } else {
               var16.put(var2, var10);
            }

            if (var16.isEmpty()) {
               this.cooldowns.remove(var1.getUniqueId());
            }

            this.getLogger().log(Level.SEVERE, "Could not persist cooldown for kit " + var2 + ".", var15);
            if (!this.refundKitPrice(var1.getUniqueId(), var4, var15)) {
               this.message(var1, "payment-recovery-failed", "kit", var2);
            } else if (var4.price().signum() > 0) {
               this.message(var1, "payment-refunded", "kit", var2);
            }

            this.message(var1, "save-failed");
            return false;
         }
      }

      this.giveKitContents(var1, var3, var4.inventoryReplace());
      if (var4.price().signum() > 0) {
         this.message(
            var1, "kit-purchased", "kit", var2, "price", formatKitPrice(var4.price()), "currency", this.kitCurrencyName(var4.currency(), var4.price())
         );
      } else {
         this.message(var1, "kit-claimed", "kit", var2);
      }

      return true;
   }

   private void giveKitContents(Player var1, List<ItemStack> var2, boolean var3) {
      if (var3) {
         SakuraZKits.KitInventoryMerge var4 = mergeKitInventory(
            var1.getInventory().getStorageContents(),
            var1.getInventory().getArmorContents(),
            var1.getInventory().getItemInOffHand(),
            var2,
            SakuraZKits::isKitItemEmpty,
            SakuraZKits::copyKitItem
         );
         var1.getInventory().setStorageContents((ItemStack[])var4.storage());
         var1.getInventory().setArmorContents((ItemStack[])var4.armor());
         var1.getInventory().setItemInOffHand((ItemStack)var4.offhand());
         this.giveOverflow(var1, var4.overflow());
      } else {
         for (ItemStack var5 : var2) {
            if (var5 != null && !var5.getType().isAir()) {
               for (ItemStack var7 : var1.getInventory().addItem(new ItemStack[]{var5.clone()}).values()) {
                  var1.getWorld().dropItemNaturally(var1.getLocation(), var7);
               }
            }
         }
      }
   }

   private boolean chargeKit(Player var1, String var2, SakuraZKits.KitSettings var3) {
      BigDecimal var4 = var3.price();
      if (var4.signum() == 0) {
         return true;
      }

      UUID var5 = var1.getUniqueId();
      String var6 = var3.currency();

      try {
         switch (var6) {
            case "money":
            case "shard":
               int var14 = var6.equals("money") ? 0 : 1;
               if (!kitPriceAffordable(var4, this.suite.currencies().managerBalance(var5, var14))) {
                  this.message(var1, "insufficient-funds", "kit", var2, "price", formatKitPrice(var4), "currency", this.kitCurrencyName(var6, var4));
                  return false;
               }

               this.suite.currencies().adjustManagerBalance(var5, var14, "REMOVE", var4);
               break;
            case "candy":
               CandyService var9 = (CandyService)this.getServer().getServicesManager().load(CandyService.class);
               if (var9 == null) {
                  throw new IllegalStateException("Candy service is unavailable.");
               }

               long var10 = var4.longValueExact();
               if (!var9.spendCandy(var5, var10)) {
                  this.message(var1, "insufficient-funds", "kit", var2, "price", formatKitPrice(var4), "currency", this.kitCurrencyName(var6, var4));
                  return false;
               }
               break;
            default:
               throw new IllegalStateException("Unsupported kit currency: " + var6);
         }

         return true;
      } catch (IllegalArgumentException var12) {
         if ("Balance cannot be negative.".equals(var12.getMessage())) {
            this.message(var1, "insufficient-funds", "kit", var2, "price", formatKitPrice(var4), "currency", this.kitCurrencyName(var6, var4));
            return false;
         } else {
            throw var12;
         }
      } catch (IOException | ArithmeticException | IllegalStateException var13) {
         this.getLogger().log(Level.SEVERE, "Could not charge " + var6 + " for kit " + var2 + " from " + var1.getUniqueId() + ".", var13);
         this.message(var1, "payment-failed", "kit", var2);
         return false;
      }
   }

   private boolean refundKitPrice(UUID var1, SakuraZKits.KitSettings var2, IOException var3) {
      if (var2.price().signum() == 0) {
         return true;
      }

      try {
         switch (var2.currency()) {
            case "money":
               this.suite.currencies().adjustManagerBalance(var1, 0, "ADD", var2.price());
               break;
            case "shard":
               this.suite.currencies().adjustManagerBalance(var1, 1, "ADD", var2.price());
               break;
            case "candy":
               CandyService var6 = (CandyService)this.getServer().getServicesManager().load(CandyService.class);
               if (var6 == null) {
                  throw new IllegalStateException("Candy service is unavailable for refund.");
               }

               var6.addCandy(var1, var2.price().longValueExact());
               break;
            default:
               throw new IllegalStateException("Unsupported kit currency: " + var2.currency());
         }

         return true;
      } catch (IOException | RuntimeException var7) {
         var3.addSuppressed(var7);
         this.getLogger().log(Level.SEVERE, "Kit payment refund failed for " + var1 + " after a cooldown save error.", var3);
         return false;
      }
   }

   private String kitCurrencyName(String var1, BigDecimal var2) {
      return switch (var1) {
         case "money" -> this.suite.currencies().currencyLabel(0, false);
         case "shard" -> this.suite.currencies().currencyLabel(1, var2.compareTo(BigDecimal.ONE) > 0);
         case "candy" -> "Candy";
         default -> var1;
      };
   }

   static <T> SakuraZKits.KitInventoryMerge<T> mergeKitInventory(T[] var0, T[] var1, T var2, List<T> var3, Predicate<T> var4, UnaryOperator<T> var5) {
      if (var0 != null && var1 != null && var3 != null && var4 != null && var5 != null && var0.length == 36 && var1.length == 4) {
         Object[] var6 = copyItems(var0, var4, var5);
         Object[] var7 = copyItems(var1, var4, var5);
         Object var8 = var5.apply(var2);
         ArrayList var9 = new ArrayList();

         for (int var10 = 0; var10 < 36; var10++) {
            Object var11 = kitItemAt(var3, var10);
            if (!var4.test(var11)) {
               if (var4.test(var6[var10])) {
                  var6[var10] = var5.apply(var11);
               } else {
                  var9.add(var5.apply(var11));
               }
            }
         }

         for (int var14 = 36; var14 < 45; var14++) {
            Object var16 = kitItemAt(var3, var14);
            if (!var4.test(var16)) {
               var9.add(var5.apply(var16));
            }
         }

         int[] var15 = new int[]{3, 2, 1, 0};

         for (int var17 = 0; var17 < var15.length; var17++) {
            Object var12 = kitItemAt(var3, 45 + var17);
            if (!var4.test(var12)) {
               int var13 = var15[var17];
               if (var4.test(var7[var13])) {
                  var7[var13] = var5.apply(var12);
               } else {
                  var9.add(var5.apply(var12));
               }
            }
         }

         Object var18 = kitItemAt(var3, 49);
         if (!var4.test(var18)) {
            if (var4.test(var8)) {
               var8 = var5.apply(var18);
            } else {
               var9.add(var5.apply(var18));
            }
         }

         return new SakuraZKits.KitInventoryMerge<>((T[])var6, (T[])var7, (T)var8, List.copyOf(var9));
      } else {
         throw new IllegalArgumentException("Expected 36 storage slots and four armor slots.");
      }
   }

   private void giveOverflow(Player var1, List<ItemStack> var2) {
      for (ItemStack var4 : var2) {
         for (ItemStack var6 : var1.getInventory().addItem(new ItemStack[]{var4}).values()) {
            var1.getWorld().dropItemNaturally(var1.getLocation(), var6);
         }
      }
   }

   private static <T> T kitItemAt(List<T> var0, int var1) {
      return (T)(var1 < var0.size() ? var0.get(var1) : null);
   }

   private static <T> T[] copyItems(T[] var0, Predicate<T> var1, UnaryOperator<T> var2) {
      Object[] var3 = (Object[])var0.clone();

      for (int var4 = 0; var4 < var0.length; var4++) {
         var3[var4] = var1.test(var0[var4]) ? null : var2.apply(var0[var4]);
      }

      return (T[])var3;
   }

   private static boolean isKitItemEmpty(ItemStack var0) {
      return var0 == null || var0.getType().isAir();
   }

   private static ItemStack copyKitItem(ItemStack var0) {
      return isKitItemEmpty(var0) ? null : var0.clone();
   }

   private void saveEditedKit(Player var1, SakuraZKits.KitMenu var2) {
      if (!this.kits.containsKey(var2.kitName)) {
         this.message(var1, "kit-not-found");
         this.openEditor(var1);
      } else {
         List var3 = this.kits.get(var2.kitName);
         int var4 = var2.inventoryReplace ? 50 : Math.max(45, var3.size());
         ArrayList var5 = new ArrayList(Collections.nCopies(var4, null));
         int var6 = var2.inventoryReplace ? 36 : 45;

         for (int var7 = 0; var7 < var6; var7++) {
            ItemStack var8 = var2.inventory.getItem(var7);
            var5.set(var7, var8 != null && !var8.getType().isAir() ? var8.clone() : null);
         }

         for (int var10 = var6; var10 < 45; var10++) {
            if (var2.inventoryReplace) {
               if (var10 < var3.size()) {
                  var5.set(var10, copyKitItem((ItemStack)var3.get(var10)));
               }
            } else {
               ItemStack var14 = var2.inventory.getItem(var10);
               var5.set(var10, var14 != null && !var14.getType().isAir() ? var14.clone() : null);
            }
         }

         if (var2.inventoryReplace) {
            for (int var11 = 0; var11 < 5; var11++) {
               ItemStack var15 = var2.inventory.getItem(45 + var11);
               var5.set(45 + var11, var15 != null && !var15.getType().isAir() ? var15.clone() : null);
            }
         } else {
            for (int var12 = 45; var12 < var4; var12++) {
               var5.set(var12, copyKitItem((ItemStack)var3.get(var12)));
            }
         }

         List var13 = this.kits.put(var2.kitName, immutableContents(var5));

         try {
            this.saveKits();
         } catch (IOException var9) {
            this.kits.put(var2.kitName, var13);
            this.getLogger().log(Level.SEVERE, "Could not save kit " + var2.kitName + ".", var9);
            this.message(var1, "save-failed");
            return;
         }

         if ("starter".equals(var2.kitName)) {
            this.retryPendingAutomaticKits();
         }

         this.message(var1, "kit-saved", "kit", var2.kitName);
         this.openEditor(var1);
      }
   }

   private void retryPendingAutomaticKits() {
      for (Player var2 : this.getServer().getOnlinePlayers()) {
         if (var2.getPersistentDataContainer().has(AUTOMATIC_KIT_PENDING, PersistentDataType.BYTE)) {
            this.deliverAutomaticKit(var2);
         }
      }
   }

   private void confirmKitDeletion(Player var1, String var2, SakuraZKits.KitMenu var3) {
      if ("starter".equals(var2)) {
         this.message(var1, "automatic-kit-protected");
         if (var3 != null) {
            var1.openInventory(var3.inventory);
         } else {
            this.openEditor(var1);
         }
      } else if (!this.kits.containsKey(var2)) {
         this.message(var1, "kit-not-found");
         if (var3 != null) {
            var1.openInventory(var3.inventory);
         } else {
            this.openEditor(var1);
         }
      } else {
         int var4 = this.deleteConfirmSize();
         SakuraZKits.KitMenu var5 = new SakuraZKits.KitMenu(
            var1.getUniqueId(),
            SakuraZKits.MenuType.DELETE_CONFIRM,
            var2,
            this.text("gui.delete-confirm.title", "&8Delete Kit: {kit}").replace("{kit}", var2),
            false,
            var4
         );
         var5.returnMenu = var3;
         int var6 = this.deleteConfirmSlot("gui.delete-confirm.confirm.slot", 11, var4);
         int var7 = this.deleteConfirmSlot("gui.delete-confirm.cancel.slot", 15, var4);
         if (var6 == var7) {
            this.getLogger().warning("Kit delete confirmation slots overlap; using default cancel slot.");
            var7 = var6 == var4 - 1 ? var6 - 1 : var6 + 1;
         }

         var5.inventory.setItem(var6, this.button("gui.delete-confirm.confirm", "LIME_DYE", "&aConfirm Delete"));
         var5.inventory.setItem(var7, this.button("gui.delete-confirm.cancel", "ARROW", "&cKeep Kit"));
         var1.openInventory(var5.inventory);
      }
   }

   private int deleteConfirmSize() {
      int var1 = this.getConfig().getInt("gui.delete-confirm.size", 27);
      if (var1 >= 9 && var1 <= 54 && var1 % 9 == 0) {
         return var1;
      }

      this.getLogger().warning("Invalid gui.delete-confirm.size; using 27.");
      return 27;
   }

   private int deleteConfirmSlot(String var1, int var2, int var3) {
      int var4 = this.getConfig().getInt(var1, var2);
      if (var4 >= 0 && var4 < var3) {
         return var4;
      }

      this.getLogger().warning("Invalid " + var1 + "; using a default slot.");
      return Math.min(var3 - 1, var2);
   }

   private int previewBackSlot() {
      int var1 = this.getConfig().getInt("gui.preview.back.slot", 53);
      if (var1 >= 0 && var1 < 54) {
         return var1;
      }

      this.getLogger().warning("Invalid gui.preview.back.slot; using 53.");
      return 53;
   }

   private int buyConfirmSize() {
      int var1 = this.getConfig().getInt("gui.buy-confirm.size", 27);
      if (var1 >= 9 && var1 <= 54 && var1 % 9 == 0) {
         return var1;
      }

      this.getLogger().warning("Invalid gui.buy-confirm.size; using 27.");
      return 27;
   }

   private int configuredMenuSlot(String var1, int var2, int var3, List<Integer> var4) {
      int var5 = this.getConfig().getInt(var1, var2);
      if (var5 >= 0 && var5 < var3 && !var4.contains(var5)) {
         return var5;
      }

      this.getLogger().warning("Invalid or conflicting " + var1 + "; using an available slot.");

      for (int var6 = 0; var6 < var3; var6++) {
         if (!var4.contains(var6)) {
            return var6;
         }
      }

      throw new IllegalStateException("No available GUI slot for " + var1 + ".");
   }

   private void deleteKit(Player var1, String var2) {
      if ("starter".equals(var2)) {
         this.message(var1, "automatic-kit-protected");
         this.openEditor(var1);
      } else {
         List var3 = this.kits.remove(var2);
         if (var3 == null) {
            this.message(var1, "kit-not-found");
            this.openEditor(var1);
         } else {
            try {
               this.saveKits();
            } catch (IOException var5) {
               this.kits.put(var2, var3);
               this.getLogger().log(Level.SEVERE, "Could not delete kit " + var2 + ".", var5);
               this.message(var1, "save-failed");
               return;
            }

            this.message(var1, "kit-deleted", "kit", var2);
            this.openEditor(var1);
         }
      }
   }

   private void loadKits() {
      File var1 = new File(this.getDataFolder(), "kits.yml");
      if (var1.isFile()) {
         YamlConfiguration var2 = new YamlConfiguration();

         try {
            var2.load(var1);
         } catch (IOException | InvalidConfigurationException var14) {
            throw new IllegalStateException("Kit data could not be loaded; existing data was not modified.", var14);
         }

         ConfigurationSection var3 = var2.getConfigurationSection("kits");
         if (var3 != null) {
            for (String var5 : var3.getKeys(false)) {
               String var6 = var5.toLowerCase(Locale.ROOT);
               if (!KIT_NAME.matcher(var6).matches()) {
                  throw new IllegalStateException("Invalid kit name in kits.yml: " + var5);
               }

               ConfigurationSection var7 = var3.getConfigurationSection(var5 + ".items");
               ArrayList var8 = new ArrayList(Collections.nCopies(50, null));
               if (var7 != null) {
                  for (String var10 : var7.getKeys(false)) {
                     int var11;
                     try {
                        var11 = Integer.parseInt(var10);
                     } catch (NumberFormatException var13) {
                        throw new IllegalStateException("Invalid slot in kit " + var5 + ": " + var10, var13);
                     }

                     if (var11 < 0 || var11 >= 50) {
                        throw new IllegalStateException("Invalid slot in kit " + var5 + ": " + var11);
                     }

                     ItemStack var12 = var7.getItemStack(var10);
                     if (var12 == null || var12.getType().isAir()) {
                        throw new IllegalStateException("Invalid item in kit " + var5 + " slot " + var11);
                     }

                     var8.set(var11, var12.clone());
                  }
               }

               if (this.kits.putIfAbsent(var6, immutableContents(var8)) != null) {
                  throw new IllegalStateException("Duplicate kit name in kits.yml: " + var6);
               }
            }

            int var15 = 45 + (this.kits.containsKey("starter") ? 1 : 0);
            if (this.kits.size() > var15) {
               throw new IllegalStateException("kits.yml contains more than " + var15 + " kits, which the current editor cannot display.");
            }
         }
      }
   }

   private void loadKitEditorConfig() {
      this.saveResource("kiteditor.yml", false);
      File var1 = new File(this.getDataFolder(), "kiteditor.yml");
      YamlConfiguration var2 = new YamlConfiguration();

      try {
         var2.load(var1);
      } catch (IOException | InvalidConfigurationException var36) {
         throw new IllegalStateException("Kit editor settings could not be loaded; existing settings were not modified.", var36);
      }

      SuiteText.expandNewlines(var2);
      String var3 = var2.getString("defaults.displayname", "&a{kit}");
      String var4 = var2.getString("defaults.cooldown", "0s");
      String var5 = var2.getString("defaults.icon", "AUTO");
      boolean var6 = false;
      if (!var2.contains("defaults.require-permission")) {
         var2.set("defaults.require-permission", true);
         var6 = true;
      }

      if (!var2.contains("defaults.show-price")) {
         var2.set("defaults.show-price", true);
         var6 = true;
      }

      if (!var2.contains("defaults.inventory_replace")) {
         var2.set("defaults.inventory_replace", false);
         var6 = true;
      }

      if (!var2.contains("defaults.currency")) {
         var2.set("defaults.currency", "money");
         var6 = true;
      }

      if (!var2.contains("defaults.price")) {
         var2.set("defaults.price", 100);
         var6 = true;
      }

      if (!var2.isBoolean("defaults.require-permission")) {
         throw new IllegalStateException("defaults.require-permission must be true or false in kiteditor.yml.");
      }

      if (!var2.isBoolean("defaults.show-price")) {
         throw new IllegalStateException("defaults.show-price must be true or false in kiteditor.yml.");
      }

      if (!var2.isBoolean("defaults.inventory_replace")) {
         throw new IllegalStateException("defaults.inventory_replace must be true or false in kiteditor.yml.");
      }

      boolean var7 = var2.getBoolean("defaults.require-permission");
      boolean var8 = var2.getBoolean("defaults.show-price");
      boolean var9 = var2.getBoolean("defaults.inventory_replace");
      String var10 = parseKitCurrency(var2.getString("defaults.currency"), "defaults.currency");
      BigDecimal var11 = validateKitPriceCurrency(var10, parseKitPrice(var2.get("defaults.price"), "defaults.price"), "defaults.price");
      if (!var2.contains("defaults.lore")) {
         var2.set("defaults.lore", DEFAULT_KIT_LORE);
         var6 = true;
      }

      List var12 = configStringList(var2, "defaults.lore");
      if (!var2.contains("defaults.slot")) {
         var2.set("defaults.slot", -1);
         var6 = true;
      }

      int var13 = parseKitSlot(var2.get("defaults.slot", -1), "defaults.slot");
      if (var13 != -1) {
         throw new IllegalStateException("defaults.slot must be -1; set a fixed slot per kit in kiteditor.yml.");
      }

      if (var3 != null && !var3.isBlank()) {
         long var14 = parseCooldown(var4, "default");

         try {
            Math.addExact(System.currentTimeMillis(), var14);
         } catch (ArithmeticException var35) {
            throw new IllegalStateException("Default kit cooldown is too large.", var35);
         }

         parseIcon(var5, "defaults.icon");
         HashMap var16 = new HashMap();

         for (String var18 : this.sortedKitNames()) {
            String var19 = "kits." + var18;
            if (!var2.contains(var19 + ".displayname")) {
               var2.set(var19 + ".displayname", var3);
               var6 = true;
            }

            if (!var2.contains(var19 + ".cooldown")) {
               var2.set(var19 + ".cooldown", var4);
               var6 = true;
            }

            if (!var2.contains(var19 + ".icon")) {
               var2.set(var19 + ".icon", var5);
               var6 = true;
            }

            if (!var2.contains(var19 + ".slot")) {
               var2.set(var19 + ".slot", var13);
               var6 = true;
            }

            if (!var2.contains(var19 + ".require-permission")) {
               var2.set(var19 + ".require-permission", var7);
               var6 = true;
            }

            if (!var2.contains(var19 + ".show-price")) {
               var2.set(var19 + ".show-price", var8);
               var6 = true;
            }

            if (!var2.contains(var19 + ".inventory_replace")) {
               var2.set(var19 + ".inventory_replace", var9);
               var6 = true;
            }

            if (!var2.contains(var19 + ".currency")) {
               var2.set(var19 + ".currency", var10);
               var6 = true;
            }

            if (!var2.contains(var19 + ".price")) {
               var2.set(var19 + ".price", var11);
               var6 = true;
            }

            if (!var2.isBoolean(var19 + ".require-permission")) {
               throw new IllegalStateException(var19 + ".require-permission must be true or false.");
            }

            if (!var2.isBoolean(var19 + ".show-price")) {
               throw new IllegalStateException(var19 + ".show-price must be true or false.");
            }

            if (!var2.isBoolean(var19 + ".inventory_replace")) {
               throw new IllegalStateException(var19 + ".inventory_replace must be true or false.");
            }

            String var20 = var2.getString(var19 + ".displayname");
            if (var20 != null && !var20.isBlank()) {
               String var21 = var2.getString(var19 + ".cooldown");
               long var22 = parseCooldown(var21, var18);

               try {
                  Math.addExact(System.currentTimeMillis(), var22);
               } catch (ArithmeticException var34) {
                  throw new IllegalStateException("Cooldown is too large for kit " + var18 + ": " + var21, var34);
               }

               String var24 = var2.getString(var19 + ".icon");
               if (var24 != null && !var24.isBlank()) {
                  Material var25 = parseIcon(var24, "kit " + var18);
                  int var26 = parseKitSlot(var2.get(var19 + ".slot"), var19 + ".slot");
                  boolean var27 = var2.getBoolean(var19 + ".require-permission");
                  boolean var28 = var2.getBoolean(var19 + ".show-price");
                  String var29 = parseKitCurrency(var2.getString(var19 + ".currency"), var19 + ".currency");
                  BigDecimal var30 = validateKitPriceCurrency(var29, parseKitPrice(var2.get(var19 + ".price"), var19 + ".price"), var19 + ".price");
                  boolean var31 = var2.getBoolean(var19 + ".inventory_replace");
                  boolean var32 = var2.contains(var19 + ".lore");
                  List var33 = var32 ? configStringList(var2, var19 + ".lore") : var12;
                  var16.put(var18, new SakuraZKits.KitSettings(var20, var22, var25, var26, var33, var32, var27, var28, var29, var30, var31));
                  continue;
               }

               throw new IllegalStateException("Missing icon for kit " + var18 + " in kiteditor.yml.");
            }

            throw new IllegalStateException("Missing displayname for kit " + var18 + " in kiteditor.yml.");
         }

         List var37 = playerVisibleKitNames(this.sortedKitNames());
         HashMap var38 = new HashMap();
         var37.forEach(var2x -> var38.put(var2x, ((SakuraZKits.KitSettings)var16.get(var2x)).slot()));
         Map var39 = resolveKitSlots(var37, var38);
         if (!var2.contains("items")) {
            var2.set("items.item.material", "PAPER");
            var2.set("items.item.item_name", "&eDecoration");
            var2.set("items.item.lore", List.of("&7Customize this item in kiteditor.yml"));
            var2.set("items.item.slot", 4);
            var6 = true;
         }

         ConfigurationSection var40 = var2.getConfigurationSection("items");
         if (var40 == null) {
            throw new IllegalStateException("items must be a section of decorative item settings in kiteditor.yml.");
         }

         HashMap var41 = new HashMap();
         HashMap var42 = new HashMap();

         for (String var44 : var40.getKeys(false).stream().sorted().toList()) {
            if (!KIT_NAME.matcher(var44).matches()) {
               throw new IllegalStateException("Invalid decoration id in kiteditor.yml: " + var44);
            }

            String var46 = "items." + var44;
            if (var40.getConfigurationSection(var44) == null) {
               throw new IllegalStateException(var46 + " must be a section.");
            }

            if (!var2.contains(var46 + ".material")) {
               var2.set(var46 + ".material", "PAPER");
               var6 = true;
            }

            if (!var2.contains(var46 + ".item_name")) {
               var2.set(var46 + ".item_name", "&f" + var44);
               var6 = true;
            }

            if (!var2.contains(var46 + ".lore")) {
               var2.set(var46 + ".lore", List.of());
               var6 = true;
            }

            if (!var2.contains(var46 + ".slot")) {
               var2.set(var46 + ".slot", -1);
               var6 = true;
            }

            Material var48 = parseDecorationMaterial(var2.getString(var46 + ".material"), var46 + ".material");
            if (!var2.isString(var46 + ".item_name")) {
               throw new IllegalStateException(var46 + ".item_name must be text.");
            }

            String var50 = var2.getString(var46 + ".item_name");
            List var52 = configStringList(var2, var46 + ".lore");
            int var54 = parseKitSlot(var2.get(var46 + ".slot"), var46 + ".slot");
            var41.put(var44, var54);
            var42.put(var44, new SakuraZKits.KitDecoration(var48, var50, var52));
         }

         Map var43 = resolveKitDecorationSlots(var41, var39);
         HashMap var45 = new HashMap();

         for (Entry var49 : var43.entrySet()) {
            String var51 = (String)var49.getKey();
            int var53 = (Integer)var49.getValue();
            if ((Integer)var41.get(var51) == -1) {
               var2.set("items." + var51 + ".slot", var53);
               var6 = true;
            }

            var45.put(var53, (SakuraZKits.KitDecoration)var42.get(var51));
         }

         if (var6) {
            this.saveKitEditorConfig(var1, var2);
         }

         this.kitSettings = Map.copyOf(var16);
         this.kitDecorations = Map.copyOf(var45);
      } else {
         throw new IllegalStateException("defaults.displayname cannot be blank in kiteditor.yml.");
      }
   }

   private static List<String> configStringList(YamlConfiguration var0, String var1) {
      if (var0.get(var1) instanceof List var3) {
         ArrayList var4 = new ArrayList(var3.size());

         for (Object var6 : var3) {
            if (!(var6 instanceof String var7)) {
               throw new IllegalStateException(var1 + " must contain only text lore lines.");
            }

            var4.add(var7);
         }

         return List.copyOf(var4);
      } else {
         throw new IllegalStateException(var1 + " must be a list of lore lines.");
      }
   }

   private Map<String, Integer> resolvedKitSlots() {
      HashMap var1 = new HashMap();
      List var2 = playerVisibleKitNames(this.sortedKitNames());
      var2.forEach(var2x -> var1.put(var2x, this.kitSettings.get(var2x).slot()));
      return resolveKitSlots(var2, var1);
   }

   static Map<String, Integer> resolveKitSlots(List<String> var0, Map<String, Integer> var1) {
      boolean[] var2 = new boolean[45];

      for (String var4 : var0) {
         int var5 = var1.getOrDefault(var4, -1);
         if (var5 != -1 && (var5 < 0 || var5 >= 45)) {
            throw new IllegalStateException("Invalid configured /kit slot for " + var4 + ": " + var5);
         }

         if (var5 >= 0) {
            if (var2[var5]) {
               throw new IllegalStateException("Duplicate configured /kit slot: " + var5);
            }

            var2[var5] = true;
         }
      }

      HashMap var8 = new HashMap();
      int var9 = 0;

      for (String var6 : var0) {
         int var7 = var1.getOrDefault(var6, -1);
         if (var7 < 0) {
            while (var9 < 45 && var2[var9]) {
               var9++;
            }

            if (var9 >= 45) {
               throw new IllegalStateException("No free /kit menu slot remains for " + var6 + ".");
            }

            var7 = var9;
            var2[var9] = true;
            var9++;
         }

         var8.put(var6, var7);
      }

      return var8;
   }

   static Map<String, Integer> resolveKitDecorationSlots(Map<String, Integer> var0, Map<String, Integer> var1) {
      boolean[] var2 = new boolean[45];

      for (int var4 : var1.values()) {
         var2[var4] = true;
      }

      List var9 = var0.keySet().stream().sorted().toList();

      for (String var5 : var9) {
         int var6 = (Integer)var0.get(var5);
         if (var6 != -1) {
            if (var6 < 0 || var6 >= 45) {
               throw new IllegalStateException("Invalid decoration slot for " + var5 + ": " + var6 + " (use 0-44 or -1).");
            }

            if (var2[var6]) {
               throw new IllegalStateException("Duplicate /kit slot for decoration " + var5 + ": " + var6);
            }

            var2[var6] = true;
         }
      }

      HashMap var11 = new HashMap();
      int var12 = 0;

      for (String var7 : var9) {
         int var8 = (Integer)var0.get(var7);
         if (var8 == -1) {
            while (var12 < 45 && var2[var12]) {
               var12++;
            }

            if (var12 >= 45) {
               throw new IllegalStateException("No free /kit menu slot remains for decoration " + var7 + ".");
            }

            var8 = var12;
            var2[var12] = true;
            var12++;
         }

         var11.put(var7, var8);
      }

      return Map.copyOf(var11);
   }

   static Map<Integer, String> kitNamesBySlot(Map<String, Integer> var0) {
      HashMap var1 = new HashMap();
      var0.forEach((var1x, var2) -> {
         String var3 = var1.put(var2, var1x);
         if (var3 != null) {
            throw new IllegalStateException("Duplicate configured /kit slot: " + var2);
         }
      });
      return Map.copyOf(var1);
   }

   static int parseKitSlot(Object var0, String var1) {
      if (var0 instanceof Number var2 && var2.doubleValue() == var2.longValue()) {
         long var3 = var2.longValue();
         if (var3 == -1L || var3 >= 0L && var3 < 45L) {
            return (int)var3;
         } else {
            throw new IllegalStateException(var1 + " must be an integer from 0 to 44, or -1 for automatic placement.");
         }
      } else {
         throw new IllegalStateException(var1 + " must be an integer from 0 to 44, or -1 for automatic placement.");
      }
   }

   static String parseKitCurrency(String var0, String var1) {
      if (var0 == null) {
         throw new IllegalStateException(var1 + " must be money, shard, or candy.");
      } else {
         String var2 = var0.strip().toLowerCase(Locale.ROOT);
         if (!List.of("money", "shard", "candy").contains(var2)) {
            throw new IllegalStateException(var1 + " must be money, shard, or candy.");
         } else {
            return var2;
         }
      }
   }

   static BigDecimal parseKitPrice(Object var0, String var1) {
      if (var0 instanceof Number var2) {
         try {
            BigDecimal var3 = new BigDecimal(var2.toString());
            if (var3.signum() < 0) {
               throw new NumberFormatException("negative");
            } else {
               return var3.stripTrailingZeros();
            }
         } catch (NumberFormatException var4) {
            throw new IllegalStateException(var1 + " must be a non-negative number.", var4);
         }
      } else {
         throw new IllegalStateException(var1 + " must be a non-negative number.");
      }
   }

   static BigDecimal validateKitPriceCurrency(String var0, BigDecimal var1, String var2) {
      if (var0.equals("money") && var1.stripTrailingZeros().scale() > 2) {
         throw new IllegalStateException(var2 + " must have at most two decimal places for money.");
      } else if (!var0.equals("money") && var1.stripTrailingZeros().scale() > 0) {
         throw new IllegalStateException(var2 + " must be a whole number for " + var0 + ".");
      } else {
         return var1;
      }
   }

   static boolean kitPriceAffordable(BigDecimal var0, BigDecimal var1) {
      return var0.signum() == 0 || var1.compareTo(var0) >= 0;
   }

   static String formatKitPrice(BigDecimal var0) {
      return CompactAmount.format(var0);
   }

   private static Material parseIcon(String var0, String var1) {
      if (var0 == null || var0.isBlank()) {
         throw new IllegalStateException("Missing icon at " + var1 + " in kiteditor.yml.");
      } else if (var0.equalsIgnoreCase("AUTO")) {
         return null;
      } else {
         Material var2 = Material.matchMaterial(var0);
         if (var2 != null && var2.isItem() && !var2.isAir()) {
            return var2;
         } else {
            throw new IllegalStateException("Invalid icon material at " + var1 + ": " + var0);
         }
      }
   }

   private static Material parseDecorationMaterial(String var0, String var1) {
      if (var0 != null && !var0.isBlank()) {
         Material var2 = Material.matchMaterial(var0);
         if (var2 != null && var2.isItem() && !var2.isAir()) {
            return var2;
         } else {
            throw new IllegalStateException("Invalid decoration material at " + var1 + ": " + var0);
         }
      } else {
         throw new IllegalStateException("Missing decoration material at " + var1 + " in kiteditor.yml.");
      }
   }

   static long parseCooldown(String var0, String var1) {
      if (var0 == null) {
         throw new IllegalStateException("Missing cooldown for kit " + var1 + ".");
      }

      String var2 = var0.strip();
      Matcher var3 = COOLDOWN_PATTERN.matcher(var2);
      long var4 = 0L;
      int var6 = 0;
      boolean var7 = false;
      HashSet var8 = new HashSet();

      try {
         while (var3.find()) {
            if (!var2.substring(var6, var3.start()).isBlank()) {
               throw new IllegalStateException("Invalid cooldown for kit " + var1 + ": " + var0 + " (use 0s or durations such as 1h 30m).");
            }

            long var9 = Long.parseLong(var3.group(1));
            char var11 = var3.group(2).toLowerCase(Locale.ROOT).charAt(0);
            if (!var8.add(var11)) {
               throw new IllegalStateException("Invalid cooldown for kit " + var1 + ": " + var0 + " (each time unit may appear only once).");
            }
            long var12 = switch (var11) {
               case 'd' -> 86400000L;
               case 'h' -> 3600000L;
               case 'm' -> 60000L;
               case 's' -> 1000L;
               default -> throw new IllegalStateException("Unsupported cooldown unit in " + var0);
            };
            var4 = Math.addExact(var4, Math.multiplyExact(var9, var12));
            var6 = var3.end();
            var7 = true;
         }
      } catch (NumberFormatException var14) {
         throw new IllegalStateException("Invalid cooldown for kit " + var1 + ": " + var0, var14);
      } catch (ArithmeticException var15) {
         throw new IllegalStateException("Cooldown is too large for kit " + var1 + ": " + var0, var15);
      }

      if (var7 && var2.substring(var6).isBlank()) {
         return var4;
      } else {
         throw new IllegalStateException("Invalid cooldown for kit " + var1 + ": " + var0 + " (use 0s or durations such as 1h 30m).");
      }
   }

   private void saveKitEditorConfig(File var1, YamlConfiguration var2) {
      Path var3 = var1.toPath();
      Path var4 = var3.resolveSibling("kiteditor.yml.tmp");

      try {
         var2.save(var4.toFile());

         try {
            Files.move(var4, var3, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
         } catch (AtomicMoveNotSupportedException var14) {
            Files.move(var4, var3, StandardCopyOption.REPLACE_EXISTING);
         }
      } catch (IOException var15) {
         throw new IllegalStateException("Could not save kiteditor.yml; existing settings were not replaced.", var15);
      } finally {
         try {
            Files.deleteIfExists(var4);
         } catch (IOException var13) {
            this.getLogger().warning("Could not remove temporary Kits config file: " + var4);
         }
      }
   }

   private void loadCooldowns() {
      File var1 = new File(this.getDataFolder(), "cooldowns.yml");
      if (var1.isFile()) {
         YamlConfiguration var2 = new YamlConfiguration();

         try {
            var2.load(var1);
         } catch (IOException | InvalidConfigurationException var19) {
            throw new IllegalStateException("Kit cooldown data could not be loaded; existing data was not modified.", var19);
         }

         ConfigurationSection var3 = var2.getConfigurationSection("players");
         if (var3 != null) {
            long var4 = System.currentTimeMillis();
            HashMap var6 = new HashMap();

            for (String var8 : var3.getKeys(false)) {
               UUID var9;
               try {
                  var9 = UUID.fromString(var8);
               } catch (IllegalArgumentException var18) {
                  throw new IllegalStateException("Invalid player UUID in cooldowns.yml: " + var8, var18);
               }

               ConfigurationSection var10 = var3.getConfigurationSection(var8);
               if (var10 != null) {
                  HashMap var11 = new HashMap();

                  for (String var13 : var10.getKeys(false)) {
                     if (this.kits.containsKey(var13)) {
                        if (!(var10.get(var13) instanceof Number var15)) {
                           throw new IllegalStateException("Invalid cooldown timestamp for " + var8 + "/" + var13 + ".");
                        }

                        long var16 = var15.longValue();
                        if (var16 > var4) {
                           var11.put(var13, var16);
                        }
                     }
                  }

                  if (!var11.isEmpty()) {
                     var6.put(var9, var11);
                  }
               }
            }

            this.cooldowns.clear();
            this.cooldowns.putAll(var6);
         }
      }
   }

   private void saveCooldowns() throws IOException {
      YamlConfiguration var1 = new YamlConfiguration();
      var1.set("version", 1);
      long var2 = System.currentTimeMillis();
      this.cooldowns.forEach((var4x, var5x) -> var5x.forEach((var5xx, var6) -> {
         if (var6 > var2 && this.kits.containsKey(var5xx)) {
            var1.set("players." + var4x + "." + var5xx, var6);
         }
      }));
      Path var4 = new File(this.getDataFolder(), "cooldowns.yml").toPath();
      Path var5 = var4.resolveSibling("cooldowns.yml.tmp");
      var1.save(var5.toFile());

      try {
         Files.move(var5, var4, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException var10) {
         Files.move(var5, var4, StandardCopyOption.REPLACE_EXISTING);
      } finally {
         Files.deleteIfExists(var5);
      }
   }

   static String formatCooldown(long var0) {
      return formatCooldown(var0, "{days}d {hours}h {minutes}m");
   }

   static String formatCooldownMessageTime(long var0) {
      return formatCooldown(var0, "{days}d {hours}h {minutes}m {seconds}s");
   }

   static String formatCooldown(long var0, String var2) {
      long var3 = var0 / 1000L + (var0 % 1000L == 0L ? 0 : 1);
      long var5 = var3 / 86400L;
      long var7 = var3 % 86400L / 3600L;
      long var9 = var3 % 3600L / 60L;
      long var11 = var3 % 60L;
      if (!var2.contains("{seconds}")) {
         long var13 = var0 / 60000L + (var0 % 60000L == 0L ? 0 : 1);
         if (var13 < 1L) {
            var13 = 1L;
         }

         var5 = var13 / 1440L;
         var7 = var13 % 1440L / 60L;
         var9 = var13 % 60L;
      }

      return var2.replace("{days}", Long.toString(var5))
         .replace("{hours}", String.format(Locale.ROOT, "%02d", var7))
         .replace("{minutes}", String.format(Locale.ROOT, "%02d", var9))
         .replace("{seconds}", String.format(Locale.ROOT, "%02d", var11));
   }

   private void saveKits() throws IOException {
      YamlConfiguration var1 = new YamlConfiguration();
      var1.set("version", 1);

      for (String var3 : this.sortedKitNames()) {
         List var4 = this.kits.get(var3);
         var1.createSection("kits." + var3 + ".items");

         for (int var5 = 0; var5 < var4.size(); var5++) {
            ItemStack var6 = (ItemStack)var4.get(var5);
            if (var6 != null && !var6.getType().isAir()) {
               var1.set("kits." + var3 + ".items." + var5, var6);
            }
         }
      }

      Path var12 = new File(this.getDataFolder(), "kits.yml").toPath();
      Path var13 = var12.resolveSibling("kits.yml.tmp");
      var1.save(var13.toFile());

      try {
         Files.move(var13, var12, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException var10) {
         Files.move(var13, var12, StandardCopyOption.REPLACE_EXISTING);
      } finally {
         Files.deleteIfExists(var13);
      }
   }

   private static List<ItemStack> immutableContents(List<ItemStack> var0) {
      return Collections.unmodifiableList(new ArrayList<>(var0));
   }

   private List<String> sortedKitNames() {
      return this.kits.keySet().stream().sorted(Comparator.naturalOrder()).toList();
   }

   private ItemStack button(String var1, String var2, String var3) {
      String var4 = this.getConfig().getString(var1 + ".material", var2);
      Material var5 = Material.matchMaterial(var4);
      if (var5 != null && var5.isItem() && !var5.isAir()) {
         ItemStack var6 = new ItemStack(var5);
         ItemMeta var7 = var6.getItemMeta();
         var7.setDisplayName(color(this.text(var1 + ".name", var3)));
         List var8 = this.getConfig().getStringList(var1 + ".lore").stream().map(SakuraZKits::color).toList();
         if (!var8.isEmpty()) {
            var7.setLore(SuiteText.lore(var8));
         }

         var6.setItemMeta(var7);
         return var6;
      } else {
         throw new IllegalStateException("Invalid item material at " + var1 + ".material: " + var4);
      }
   }

   private void validateConfig() {
      this.kitLoreTemplate();
      this.configuredKitStatuses();
      if (this.kitCooldownReadyText().isBlank()) {
         throw new IllegalStateException("gui.cooldown.ready cannot be blank.");
      }

      if (this.kitCooldownFormat().isBlank()) {
         throw new IllegalStateException("gui.cooldown.format cannot be blank.");
      }

      for (String var2 : List.of(
         "gui.create",
         "gui.save",
         "gui.back",
         "gui.delete",
         "gui.empty",
         "gui.preview.back",
         "gui.buy-confirm.item",
         "gui.buy-confirm.confirm",
         "gui.buy-confirm.cancel",
         "gui.delete-confirm.confirm",
         "gui.delete-confirm.cancel"
      )) {
         this.button(var2, "PAPER", " ");
      }

      this.deleteConfirmSize();
      this.previewBackSlot();
      int var3 = this.buyConfirmSize();
      ArrayList var4 = new ArrayList();
      var4.add(this.configuredMenuSlot("gui.buy-confirm.item.slot", 13, var3, var4));
      var4.add(this.configuredMenuSlot("gui.buy-confirm.confirm.slot", 11, var3, var4));
      var4.add(this.configuredMenuSlot("gui.buy-confirm.cancel.slot", 15, var3, var4));
      this.button("gui.control-filler", "GRAY_STAINED_GLASS_PANE", " ");
   }

   private String text(String var1, String var2) {
      return this.getConfig().getString(var1, var2);
   }

   private void message(CommandSender var1, String var2, String... var3) {
      String var4 = this.text("messages." + var2, "&cMissing Kits message: " + var2);

      for (byte var5 = 0; var5 + 1 < var3.length; var5 += 2) {
         var4 = var4.replace("{" + var3[var5] + "}", var3[var5 + 1]);
      }

      var1.sendMessage(color(var4));
   }

   private static String color(String var0) {
      return CurrencyMessages.colors(var0);
   }

   private static Component component(String var0) {
      return LegacyComponentSerializer.legacySection().deserialize(color(var0));
   }

   private record KitDecoration(Material material, String itemName, List<String> lore) {
      KitDecoration(Material material, String itemName, List<String> lore) {
         lore = List.copyOf(lore);
         this.material = material;
         this.itemName = itemName;
         this.lore = lore;
      }
   }

   record KitInventoryMerge<T>(T[] storage, T[] armor, T offhand, List<T> overflow) {
   }

   private static final class KitMenu implements InventoryHolder {
      private final UUID owner;
      private final SakuraZKits.MenuType type;
      private final String kitName;
      private final boolean inventoryReplace;
      private final Inventory inventory;
      private SakuraZKits.KitMenu returnMenu;
      private String purchaseCurrency;
      private BigDecimal purchasePrice;
      private Map<Integer, String> kitNamesBySlot = Map.of();

      KitMenu(UUID var1, SakuraZKits.MenuType var2, String var3, String var4, boolean var5) {
         this(var1, var2, var3, var4, var5, var2 == SakuraZKits.MenuType.PLAYER ? 45 : (var2 == SakuraZKits.MenuType.DELETE_CONFIRM ? 27 : 54));
      }

      KitMenu(UUID var1, SakuraZKits.MenuType var2, String var3, String var4, boolean var5, int var6) {
         this.owner = var1;
         this.type = var2;
         this.kitName = var3;
         this.inventoryReplace = var5;
         this.inventory = Bukkit.createInventory(this, var6, SakuraZKits.component(var4));
      }

      public Inventory getInventory() {
         return this.inventory;
      }

      void setKitNamesBySlot(Map<Integer, String> var1) {
         this.kitNamesBySlot = Map.copyOf(var1);
      }
   }

   private record KitSettings(
      String displayName,
      long cooldownMillis,
      Material icon,
      int slot,
      List<String> lore,
      boolean hasLoreOverride,
      boolean requirePermission,
      boolean showPrice,
      String currency,
      BigDecimal price,
      boolean inventoryReplace
   ) {
   }

   private enum MenuType {
      PLAYER,
      PREVIEW,
      BUY_CONFIRM,
      EDITOR,
      KIT,
      DELETE_CONFIRM;
   }
}
