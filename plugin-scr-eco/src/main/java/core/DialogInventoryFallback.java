import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;

public final class DialogInventoryFallback implements Listener {
   private static final int DEFAULT_SIZE = 54;
   private static final Map<Plugin, DialogInventoryFallback> INSTANCES = new WeakHashMap<>();
   private static final Pattern HEX_COLOR = Pattern.compile("(?i)&#([0-9a-f]{6})");
   private static final Pattern LEGACY_COLOR = Pattern.compile("(?i)&([0-9a-fk-or])");
   private final Plugin plugin;
   private final Map<UUID, DialogInventoryFallback.Menu> menus = new HashMap<>();
   private final Map<UUID, DialogInventoryFallback.InputSession> inputSessions = new ConcurrentHashMap<>();

   private DialogInventoryFallback(Plugin var1) {
      this.plugin = var1;
      var1.getServer().getPluginManager().registerEvents(this, var1);
   }

   public static synchronized DialogInventoryFallback forPlugin(Plugin var0) {
      return INSTANCES.computeIfAbsent(var0, DialogInventoryFallback::new);
   }

   public static DialogInventoryFallback forPlayer(Player var0) {
      PluginManager var1 = var0.getServer().getPluginManager();

      for (String var3 : List.of("SakuraZSuite", "SakuraZCurrencies", "SakuraZHomes", "SakuraZManager", "SakuraZTeam", "SakuraZTPA", "SakuraZRTPQueue")) {
         Plugin var4 = var1.getPlugin(var3);
         if (var4 != null && var4.isEnabled()) {
            return forPlugin(var4);
         }
      }

      throw new IllegalStateException("Could not find an enabled plugin to own the dialog fallback.");
   }

   public static Component text(String var0) {
      String var1 = SuiteText.expandNewlines(Objects.requireNonNull(var0, "value"));
      Matcher var2 = HEX_COLOR.matcher(var1);
      StringBuffer var3 = new StringBuffer();

      while (var2.find()) {
         String var4 = var2.group(1);
         StringBuilder var5 = new StringBuilder("§x");

         for (int var6 = 0; var6 < var4.length(); var6++) {
            var5.append('§').append(var4.charAt(var6));
         }

         var2.appendReplacement(var3, Matcher.quoteReplacement(var5.toString()));
      }

      var2.appendTail(var3);
      Matcher var7 = LEGACY_COLOR.matcher(var3.toString());
      StringBuffer var8 = new StringBuffer();

      while (var7.find()) {
         var7.appendReplacement(var8, Matcher.quoteReplacement("§" + var7.group(1)));
      }

      var7.appendTail(var8);
      return LegacyComponentSerializer.legacySection().deserialize(var8.toString()).decoration(TextDecoration.ITALIC, false);
   }

   public static List<Component> lore(List<String> var0) {
      ArrayList var1 = new ArrayList();

      for (String var3 : var0) {
         for (String var5 : SuiteText.lines(var3)) {
            var1.add(text(var5));
         }
      }

      return List.copyOf(var1);
   }

   public void open(Player var1, Component var2, List<Component> var3, List<DialogInventoryFallback.Button> var4) {
      this.open(var1, var2, var3, var4, null, null);
   }

   public void open(Player var1, Component var2, List<Component> var3, List<DialogInventoryFallback.Button> var4, FileConfiguration var5, String var6) {
      this.open(var1, var2, null, var3, var4, var5, var6);
   }

   public void open(
      Player var1, Component var2, Component var3, List<Component> var4, List<DialogInventoryFallback.Button> var5, FileConfiguration var6, String var7
   ) {
      UUID var8 = var1.getUniqueId();
      this.inputSessions.remove(var8);
      DialogInventoryFallback.Menu var9 = this.menus.get(var8);
      ConfigurationSection var10 = var6 == null ? null : var6.getConfigurationSection("legacy-gui.defaults");
      ConfigurationSection var11 = var6 != null && var7 != null ? var6.getConfigurationSection("legacy-gui.screens." + var7) : null;
      DialogInventoryFallback.Menu var12 = new DialogInventoryFallback.Menu(var8, var2, var3, List.copyOf(var4), List.copyOf(var5), var10, var11);
      DialogInventoryFallback.Layout var13 = this.layout(var12);
      DialogInventoryFallback.Menu var14 = var12;
      if (var9 != null) {
         this.menus.remove(var8, var9);
         if (var9.inventory != null && var1.getOpenInventory().getTopInventory() == var9.inventory && var9.inventory.getSize() == var13.size()) {
            var9.update(var12);
            var14 = var9;
         }
      }

      this.menus.put(var8, var14);
      this.showPage(var1, var14);
      int var15 = this.intValue(var14, "timeout-seconds", 0);
      if (var15 > 0) {
         long var16 = Math.min(20L * var15, 72000L);
         DialogInventoryFallback.Menu var18 = var14;
         long var19 = var14.revision;
         this.plugin
            .getServer()
            .getScheduler()
            .runTaskLater(
               this.plugin,
               () -> {
                  if (var18.revision == var19
                     && this.menus.remove(var8, var18)
                     && var1.isOnline()
                     && var1.getOpenInventory().getTopInventory().equals(var18.inventory)) {
                     var1.closeInventory();
                  }
               },
               var16
            );
      }
   }

   public void close(Player var1) {
      UUID var2 = var1.getUniqueId();
      this.inputSessions.remove(var2);
      DialogInventoryFallback.Menu var3 = this.menus.remove(var2);
      if (var3 != null && var1.getOpenInventory().getTopInventory().equals(var3.inventory)) {
         var1.closeInventory();
      }
   }

   private void showPage(Player var1, DialogInventoryFallback.Menu var2) {
      DialogInventoryFallback.Layout var3 = this.layout(var2);
      Component var4 = this.configuredText(var2, "gui-title", var2.title);
      if (var2.inventory != null && var2.inventory.getSize() == var3.size()) {
         var2.inventory.clear();
      } else {
         var2.inventory = Bukkit.createInventory(var2, var3.size(), var4);
      }

      if (this.booleanValue(var2, "filler.enabled", true)) {
         ItemStack var5 = this.configuredItem(var2, "filler", Material.GRAY_STAINED_GLASS_PANE, text(" "), List.of());

         for (int var7 : var3.fillerSlots()) {
            var2.inventory.setItem(var7, var5);
         }
      }

      int var17 = var3.contentSlots().size();
      int var18 = var2.page * var17;
      int var19 = Math.min(var2.buttons.size(), var18 + var17);
      var2.visibleButtonIndices.clear();
      ArrayList var8 = new ArrayList();

      for (int var9 = var18; var9 < var19; var9++) {
         int var10 = var9 - var18;
         DialogInventoryFallback.Button var11 = var2.buttons.get(var9);
         String var12 = "items." + var10;
         Material var13 = this.material(var2, var12 + ".material", var11.material());
         Component var14 = this.configuredText(var2, var12 + ".name", var11.label());
         List var15 = this.configuredLore(var2, var12 + ".lore", var11.lore());
         int var16 = var11.slot() >= 0 ? var11.slot() : var3.contentSlots().get(var10);
         boolean var20 = var11.slot() >= 0 || this.contains(var2, var12 + ".slot");
         if (this.contains(var2, var12 + ".slot")) {
            var16 = this.intValue(var2, var12 + ".slot", var16);
         }

         if (var20 ? var16 < 0 || var16 >= var3.size() || var8.contains(var16)
            : !this.validSlot(var3, var16, var3.previousSlot(), var3.nextSlot(), var3.bodySlot()) || var8.contains(var16)) {
            this.plugin.getLogger().warning("Invalid legacy GUI item slot " + var16 + " in screen '" + this.screenName(var2) + "'; using its default slot.");
            var16 = var3.contentSlots().get(var10);
         }

         if (var8.contains(var16)) {
            var16 = var3.contentSlots()
               .stream()
               .filter(var1x -> !var8.contains(var1x))
               .findFirst()
               .orElseThrow(() -> new IllegalArgumentException("Legacy GUI screen '" + this.screenName(var2) + "' has overlapping item slots."));
         }

         var8.add(var16);
         var2.visibleButtonIndices.put(var16, var9);
         var2.inventory.setItem(var16, this.item(var13, var14, var15));
      }

      if (var3.bodySlot() >= 0) {
         if (!var2.body.isEmpty()) {
            var2.inventory
               .setItem(
                  var3.bodySlot(),
                  this.item(this.material(var2, "body.material", Material.BOOK), this.bodyName(var2), this.configuredLore(var2, "body.lore", var2.body))
               );
         } else {
            var2.inventory.setItem(var3.bodySlot(), this.configuredItem(var2, "close", Material.BARRIER, text("Close"), List.of()));
         }
      }

      if (var2.page > 0) {
         var2.inventory.setItem(var3.previousSlot(), this.configuredItem(var2, "previous", Material.ARROW, text("Previous page"), List.of()));
      }

      if (var19 < var2.buttons.size()) {
         var2.inventory.setItem(var3.nextSlot(), this.configuredItem(var2, "next", Material.ARROW, text("Next page"), List.of()));
      }

      String var5 = LegacyComponentSerializer.legacySection().serialize(var4);
      if (var1.getOpenInventory().getTopInventory() != var2.inventory) {
         var1.openInventory(var2.inventory);
      } else if (!var1.getOpenInventory().getTitle().equals(var5)) {
         var1.getOpenInventory().setTitle(var5);
      }
   }

   private DialogInventoryFallback.Layout layout(DialogInventoryFallback.Menu var1) {
      int var2 = this.intValue(var1, "size-gui", 54);
      if (var2 < 9 || var2 > 54 || var2 % 9 != 0) {
         this.plugin.getLogger().warning("Invalid legacy GUI size " + var2 + " in screen '" + this.screenName(var1) + "'; using 54.");
         var2 = 54;
      }

      int var3 = var2 >= 18 ? var2 - 9 : var2;
      int var4 = var2 >= 18 ? var2 - 5 : var2 / 2;
      int var5 = var2 >= 18 ? var2 - 9 : Math.max(0, var2 - 2);
      int var6 = var2 - 1;
      int var7 = this.booleanValue(var1, "body.enabled", true) ? this.slotValue(var1, "body.slot", var4, var2) : -1;
      int var8 = this.slotValue(var1, "previous.slot", var5, var2);
      int var9 = this.slotValue(var1, "next.slot", var6, var2);
      boolean var10 = var2 == this.defaultSize(var1);
      List var11 = var1.screen != null && var1.screen.isList("filler.slots")
         ? new ArrayList(var1.screen.getIntegerList("filler.slots"))
         : (var10 ? this.integerList(var1, "filler.slots") : null);
      if (var11 == null) {
         var11 = new ArrayList();

         for (int var12 = var3; var12 < var2; var12++) {
            var11.add(var12);
         }
      }

      var11 = this.validSlots(var11, var2);
      List<Integer> var15 = var1.screen != null && var1.screen.isList("content-slots")
         ? new ArrayList(var1.screen.getIntegerList("content-slots"))
         : (var10 ? this.integerList(var1, "content-slots") : null);
      if (var15 == null) {
         var15 = new ArrayList();

         for (int var13 = 0; var13 < var3; var13++) {
            var15.add(var13);
         }
      }

      var15 = this.validSlots(var15, var2);
      var15.removeIf(var3x -> var3x == var7 || var3x == var8 || var3x == var9);
      if (var15.isEmpty()) {
         for (int var17 = 0; var17 < var3; var17++) {
            if (var17 != var7 && var17 != var8 && var17 != var9) {
               var15.add(var17);
            }
         }
      }

      if (var15.isEmpty()) {
         throw new IllegalArgumentException("Legacy GUI screen '" + this.screenName(var1) + "' has no available content slots.");
      } else {
         return new DialogInventoryFallback.Layout(var2, List.copyOf(var15), List.copyOf(var11), var8, var9, var7);
      }
   }

   private int defaultSize(DialogInventoryFallback.Menu var1) {
      return var1.defaults == null ? 54 : var1.defaults.getInt("size-gui", 54);
   }

   private boolean validSlot(DialogInventoryFallback.Layout var1, int var2, int var3, int var4, int var5) {
      return var2 >= 0 && var2 < var1.size() && var2 != var3 && var2 != var4 && var2 != var5;
   }

   private List<Integer> validSlots(List<Integer> var1, int var2) {
      ArrayList var3 = new ArrayList();

      for (int var5 : var1) {
         if (var5 >= 0 && var5 < var2 && !var3.contains(var5)) {
            var3.add(var5);
         }
      }

      return var3;
   }

   private int slotValue(DialogInventoryFallback.Menu var1, String var2, int var3, int var4) {
      int var5 = var1.screen != null && var1.screen.contains(var2)
         ? var1.screen.getInt(var2, var3)
         : (var4 == this.defaultSize(var1) ? this.intValue(var1, var2, var3) : var3);
      if (var5 >= 0 && var5 < var4) {
         return var5;
      }

      this.plugin.getLogger().warning("Invalid legacy GUI slot " + var5 + " for '" + var2 + "' in screen '" + this.screenName(var1) + "'; using " + var3 + ".");
      return var3;
   }

   private ItemStack configuredItem(DialogInventoryFallback.Menu var1, String var2, Material var3, Component var4, List<Component> var5) {
      return this.item(
         this.material(var1, var2 + ".material", var3), this.configuredText(var1, var2 + ".name", var4), this.configuredLore(var1, var2 + ".lore", var5)
      );
   }

   private Component bodyName(DialogInventoryFallback.Menu var1) {
      if (var1.screen != null && var1.screen.contains("body.name")) {
         String var2 = var1.screen.getString("body.name", "");
         if (!var2.isBlank()) {
            return text(var2);
         }
      }

      return var1.bodyTitle == null ? this.configuredText(var1, "body.name", text("Details")) : var1.bodyTitle;
   }

   private ItemStack item(Material var1, Component var2, List<Component> var3) {
      ItemStack var4 = new ItemStack(var1);
      ItemMeta var5 = var4.getItemMeta();
      if (var2 != null) {
         var5.displayName(var2);
      }

      if (!var3.isEmpty()) {
         var5.lore(var3);
      }

      var4.setItemMeta(var5);
      return var4;
   }

   private Material material(DialogInventoryFallback.Menu var1, String var2, Material var3) {
      String var4 = this.stringValue(var1, var2, null);
      if (var4 != null && !var4.isBlank()) {
         Material var5 = Material.matchMaterial(var4);
         if (var5 != null && !var5.isAir()) {
            return var5;
         }

         this.plugin.getLogger().warning("Invalid legacy GUI material '" + var4 + "'; using " + var3 + ".");
         return var3;
      } else {
         return var3;
      }
   }

   private Component configuredText(DialogInventoryFallback.Menu var1, String var2, Component var3) {
      String var4 = this.stringValue(var1, var2, null);
      return var4 != null && !var4.isBlank() ? text(var4) : var3;
   }

   private List<Component> configuredLore(DialogInventoryFallback.Menu var1, String var2, List<Component> var3) {
      Object var4 = this.value(var1, var2);
      if (var4 == null) {
         return var3;
      } else if (var4 instanceof List var5) {
         List var6 = var5.stream().map(Objects::toString).toList();
         return lore(var6);
      } else {
         return lore(List.of(Objects.toString(var4)));
      }
   }

   private String stringValue(DialogInventoryFallback.Menu var1, String var2, String var3) {
      if (var1.screen != null && var1.screen.contains(var2)) {
         return var1.screen.getString(var2, var3);
      } else {
         return var1.defaults == null ? var3 : var1.defaults.getString(var2, var3);
      }
   }

   private int intValue(DialogInventoryFallback.Menu var1, String var2, int var3) {
      if (var1.screen != null && var1.screen.contains(var2)) {
         return var1.screen.getInt(var2, var3);
      } else {
         return var1.defaults == null ? var3 : var1.defaults.getInt(var2, var3);
      }
   }

   private boolean booleanValue(DialogInventoryFallback.Menu var1, String var2, boolean var3) {
      if (var1.screen != null && var1.screen.contains(var2)) {
         return var1.screen.getBoolean(var2, var3);
      } else {
         return var1.defaults == null ? var3 : var1.defaults.getBoolean(var2, var3);
      }
   }

   private boolean contains(DialogInventoryFallback.Menu var1, String var2) {
      return var1.screen != null && var1.screen.contains(var2) || var1.defaults != null && var1.defaults.contains(var2);
   }

   private Object value(DialogInventoryFallback.Menu var1, String var2) {
      if (var1.screen != null && var1.screen.contains(var2)) {
         return var1.screen.get(var2);
      } else {
         return var1.defaults == null ? null : var1.defaults.get(var2);
      }
   }

   private List<Integer> integerList(DialogInventoryFallback.Menu var1, String var2) {
      if (var1.screen != null && var1.screen.isList(var2)) {
         return new ArrayList<>(var1.screen.getIntegerList(var2));
      } else {
         return var1.defaults != null && var1.defaults.isList(var2) ? new ArrayList<>(var1.defaults.getIntegerList(var2)) : null;
      }
   }

   private String screenName(DialogInventoryFallback.Menu var1) {
      return var1.screen == null ? "default" : var1.screen.getName();
   }

   private void beginInput(Player var1, DialogInventoryFallback.Button var2, DialogInventoryFallback.Menu var3) {
      int var4 = Math.max(1, Math.min(3600, this.intValue(var3, "input.timeout-seconds", 60)));
      DialogInventoryFallback.InputSession var5 = new DialogInventoryFallback.InputSession(
         var1.getUniqueId(),
         var2,
         System.currentTimeMillis() + var4 * 1000L,
         this.stringValue(var3, "input.prompt", "Type your response in chat, or type cancel to stop."),
         this.stringValue(var3, "input.current-value", "&7Current value: {value}"),
         this.stringValue(var3, "input.cancelled", "&7Input cancelled."),
         this.stringValue(var3, "input.expired", "&cInput expired."),
         this.stringValue(var3, "input.too-long", "&cThat input is too long. Maximum: {maximum}.")
      );
      this.inputSessions.put(var5.owner, var5);
      this.prompt(var1, var5);
      this.plugin.getServer().getScheduler().runTaskLater(this.plugin, () -> {
         if (this.inputSessions.remove(var5.owner, var5)) {
            Player var3x = this.plugin.getServer().getPlayer(var5.owner);
            if (var3x != null) {
               var3x.sendMessage(text(var5.expiredMessage));
               if (var2.cancel() != null) {
                  var2.cancel().run();
               }
            }
         }
      }, var4 * 20L);
   }

   private void prompt(Player var1, DialogInventoryFallback.InputSession var2) {
      DialogInventoryFallback.Input var3 = var2.button.inputs().get(var2.inputIndex);
      var1.sendMessage(var3.label());
      if (!var3.initial().isBlank()) {
         var1.sendMessage(text(var2.currentFormat.replace("{value}", var3.initial())));
      }

      var1.sendMessage(text(var2.prompt));
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onInventoryClick(InventoryClickEvent var1) {
      if (var1.getWhoClicked() instanceof Player var2) {
         DialogInventoryFallback.Menu var11 = this.menus.get(var2.getUniqueId());
         if (var11 != null && var1.getView().getTopInventory().equals(var11.inventory)) {
            var1.setCancelled(true);
            var1.setCursor(new ItemStack(Material.AIR));
            if (var11.owner.equals(var2.getUniqueId()) && var1.getClickedInventory() == var11.inventory) {
               DialogInventoryFallback.Layout var4 = this.layout(var11);
               int var5 = var1.getRawSlot();
               if (var5 == var4.previousSlot() && var11.page > 0) {
                  this.changePage(var2, var11, var11.page - 1);
               } else if (var5 == var4.nextSlot() && (var11.page + 1) * var4.contentSlots().size() < var11.buttons.size()) {
                  this.changePage(var2, var11, var11.page + 1);
               } else if (var4.bodySlot() >= 0 && var5 == var4.bodySlot() && var11.body.isEmpty()) {
                  this.close(var2);
               } else {
                  Integer var6 = var11.visibleButtonIndices.get(var5);
                  if (var6 != null) {
                     if (var6 < var11.buttons.size()) {
                        DialogInventoryFallback.Button var7 = var11.buttons.get(var6);
                        if (!var7.interactive()) {
                           return;
                        }

                        DialogInventoryFallback.Action var8 = var7.action();
                        if (var7.rightClickAction() != null) {
                           if (var1.isRightClick()) {
                              var8 = var7.rightClickAction();
                           } else if (!var1.isLeftClick()) {
                              return;
                           }
                        }

                        if (var7.inputs().isEmpty()) {
                           long var9 = var11.revision;
                           var8.run(var2, Map.of());
                           if (!var7.keepOpenOnClick()
                              && var11.revision == var9
                              && this.menus.remove(var11.owner, var11)
                              && var2.getOpenInventory().getTopInventory() == var11.inventory) {
                              var2.closeInventory();
                           }
                        } else {
                           var2.closeInventory();
                           this.beginInput(var2, var7, var11);
                        }
                     }
                  }
               }
            }
         }
      }
   }

   private void changePage(Player var1, DialogInventoryFallback.Menu var2, int var3) {
      this.playConfiguredSound(var1, var2, "sounds.page-change");
      var2.page = var3;
      this.showPage(var1, var2);
   }

   private void playConfiguredSound(Player var1, DialogInventoryFallback.Menu var2, String var3) {
      boolean var4 = var3.equals("sounds.page-change");
      if (this.booleanValue(var2, var3 + ".enabled", var4)) {
         String var5 = this.stringValue(var2, var3 + ".sound", var4 ? "minecraft:item.book.page_turn" : "");
         if (var5 != null && !var5.isBlank()) {
            float var6 = (float)(var2.screen == null ? 1.0 : var2.screen.getDouble(var3 + ".volume", 1.0));
            float var7 = (float)(var2.screen == null ? 1.0 : var2.screen.getDouble(var3 + ".pitch", 1.0));
            if (Float.isFinite(var6) && !(var6 < 0.0F) && Float.isFinite(var7) && !(var7 <= 0.0F)) {
               try {
                  var1.playSound(var1.getLocation(), var5, var6, var7);
               } catch (IllegalArgumentException var9) {
                  this.plugin.getLogger().warning("Cannot play legacy GUI sound: " + var5);
               }
            } else {
               this.plugin.getLogger().warning("Invalid legacy GUI sound settings at " + var3 + ".");
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onChat(AsyncPlayerChatEvent var1) {
      Player var2 = var1.getPlayer();
      DialogInventoryFallback.InputSession var3 = this.inputSessions.get(var2.getUniqueId());
      if (var3 != null) {
         var1.setCancelled(true);
         String var4 = var1.getMessage().strip();
         this.plugin.getServer().getScheduler().runTask(this.plugin, () -> this.processInput(var2, var3, var4));
      }
   }

   private void processInput(Player var1, DialogInventoryFallback.InputSession var2, String var3) {
      if (!this.inputSessions.containsKey(var2.owner) || var2.expiresAt < System.currentTimeMillis()) {
         this.inputSessions.remove(var2.owner, var2);
      } else if (var3.equalsIgnoreCase("cancel")) {
         this.inputSessions.remove(var2.owner, var2);
         var1.sendMessage(text(var2.cancelMessage));
         if (var2.button.cancel() != null) {
            var2.button.cancel().run();
         }
      } else {
         DialogInventoryFallback.Input var4 = var2.button.inputs().get(var2.inputIndex);
         if (var3.length() > var4.maxLength()) {
            var1.sendMessage(text(var2.tooLongFormat.replace("{maximum}", Integer.toString(var4.maxLength()))));
            this.prompt(var1, var2);
         } else {
            var2.values.put(var4.key(), var3);
            var2.inputIndex++;
            if (var2.inputIndex < var2.button.inputs().size()) {
               this.prompt(var1, var2);
            } else {
               if (this.inputSessions.remove(var2.owner, var2)) {
                  var2.button.action().run(var1, Map.copyOf(var2.values));
               }
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onInventoryDrag(InventoryDragEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof DialogInventoryFallback.Menu) {
         var1.setCancelled(true);
      }
   }

   @EventHandler
   public void onInventoryClose(InventoryCloseEvent var1) {
      if (var1.getPlayer() instanceof Player var2) {
         DialogInventoryFallback.Menu var4 = this.menus.get(var2.getUniqueId());
         if (var4 != null && var1.getInventory().equals(var4.inventory)) {
            this.menus.remove(var2.getUniqueId(), var4);
         }
      }
   }

   @EventHandler
   public void onQuit(PlayerQuitEvent var1) {
      this.menus.remove(var1.getPlayer().getUniqueId());
      this.inputSessions.remove(var1.getPlayer().getUniqueId());
   }

   @FunctionalInterface
   public interface Action {
      void run(Player var1, Map<String, String> var2);
   }

   public record Button(
      Material material,
      Component label,
      List<Component> lore,
      List<DialogInventoryFallback.Input> inputs,
      DialogInventoryFallback.Action action,
      Runnable cancel,
      DialogInventoryFallback.Action rightClickAction,
      int slot,
      boolean interactive,
      boolean keepOpenOnClick
   ) {
      public Button(
         Material material,
         Component label,
         List<Component> lore,
         List<DialogInventoryFallback.Input> inputs,
         DialogInventoryFallback.Action action,
         Runnable cancel,
         DialogInventoryFallback.Action rightClickAction
      ) {
         this(material, label, lore, inputs, action, cancel, rightClickAction, -1, true, false);
      }

      public Button(
         Material material,
         Component label,
         List<Component> lore,
         List<DialogInventoryFallback.Input> inputs,
         DialogInventoryFallback.Action action,
         Runnable cancel,
         DialogInventoryFallback.Action rightClickAction,
         int slot,
         boolean interactive
      ) {
         this(material, label, lore, inputs, action, cancel, rightClickAction, slot, interactive, false);
      }

      public Button(
         Material material,
         Component label,
         List<Component> lore,
         List<DialogInventoryFallback.Input> inputs,
         DialogInventoryFallback.Action action,
         Runnable cancel,
         DialogInventoryFallback.Action rightClickAction,
         int slot,
         boolean interactive,
         boolean keepOpenOnClick
      ) {
         Objects.requireNonNull(material, "material");
         lore = List.copyOf(lore);
         inputs = List.copyOf(inputs);
         Objects.requireNonNull(action, "action");
         if (slot < -1) {
            throw new IllegalArgumentException("slot must be -1 or a valid inventory slot");
         }

         this.material = material;
         this.label = label;
         this.lore = lore;
         this.inputs = inputs;
         this.action = action;
         this.cancel = cancel;
         this.rightClickAction = rightClickAction;
         this.slot = slot;
         this.interactive = interactive;
         this.keepOpenOnClick = keepOpenOnClick;
      }

      public static DialogInventoryFallback.Button action(Material var0, Component var1, List<Component> var2, DialogInventoryFallback.Action var3) {
         return action(var0, var1, var2, var3, null);
      }

      public static DialogInventoryFallback.Button actionAt(
         int slot, Material material, Component label, List<Component> lore, DialogInventoryFallback.Action action
      ) {
         return actionAt(slot, material, label, lore, action, false);
      }

      public static DialogInventoryFallback.Button actionAt(
         int slot, Material material, Component label, List<Component> lore, DialogInventoryFallback.Action action, boolean keepOpenOnClick
      ) {
         return new DialogInventoryFallback.Button(material, label, lore, List.of(), action, null, null, slot, true, keepOpenOnClick);
      }

      public static DialogInventoryFallback.Button displayAt(int slot, Material material, List<Component> lore) {
         return new DialogInventoryFallback.Button(material, null, lore, List.of(), (player, values) -> {}, null, null, slot, false, false);
      }

      public static DialogInventoryFallback.Button action(
         Material var0, Component var1, List<Component> var2, DialogInventoryFallback.Action var3, DialogInventoryFallback.Action var4
      ) {
         return new DialogInventoryFallback.Button(var0, var1, var2, List.of(), var3, null, var4);
      }

      public static DialogInventoryFallback.Button input(
         Material var0, Component var1, List<Component> var2, List<DialogInventoryFallback.Input> var3, DialogInventoryFallback.Action var4, Runnable var5
      ) {
         if (var3.isEmpty()) {
            throw new IllegalArgumentException("An input button needs at least one input");
         } else {
            return new DialogInventoryFallback.Button(var0, var1, var2, var3, var4, var5, null);
         }
      }
   }

   public record Input(String key, Component label, String initial, int maxLength) {
      public Input(String key, Component label, String initial, int maxLength) {
         Objects.requireNonNull(key, "key");
         Objects.requireNonNull(label, "label");
         Objects.requireNonNull(initial, "initial");
         if (maxLength < 1) {
            throw new IllegalArgumentException("maxLength must be positive");
         }

         this.key = key;
         this.label = label;
         this.initial = initial;
         this.maxLength = maxLength;
      }
   }

   private static final class InputSession {
      private final UUID owner;
      private final DialogInventoryFallback.Button button;
      private final Map<String, String> values = new HashMap<>();
      private final long expiresAt;
      private final String prompt;
      private final String currentFormat;
      private final String cancelMessage;
      private final String expiredMessage;
      private final String tooLongFormat;
      private int inputIndex;

      private InputSession(UUID var1, DialogInventoryFallback.Button var2, long var3, String var5, String var6, String var7, String var8, String var9) {
         this.owner = var1;
         this.button = var2;
         this.expiresAt = var3;
         this.prompt = var5;
         this.currentFormat = var6;
         this.cancelMessage = var7;
         this.expiredMessage = var8;
         this.tooLongFormat = var9;

         for (DialogInventoryFallback.Input var11 : var2.inputs()) {
            this.values.put(var11.key(), var11.initial());
         }
      }
   }

   private record Layout(int size, List<Integer> contentSlots, List<Integer> fillerSlots, int previousSlot, int nextSlot, int bodySlot) {
   }

   private static final class Menu implements InventoryHolder {
      private final UUID owner;
      private Component title;
      private Component bodyTitle;
      private List<Component> body;
      private List<DialogInventoryFallback.Button> buttons;
      private ConfigurationSection defaults;
      private ConfigurationSection screen;
      private final Map<Integer, Integer> visibleButtonIndices = new HashMap<>();
      private int page;
      private long revision;
      private Inventory inventory;

      private Menu(
         UUID var1,
         Component var2,
         Component var3,
         List<Component> var4,
         List<DialogInventoryFallback.Button> var5,
         ConfigurationSection var6,
         ConfigurationSection var7
      ) {
         this.owner = var1;
         this.title = var2;
         this.bodyTitle = var3;
         this.body = var4;
         this.buttons = var5;
         this.defaults = var6;
         this.screen = var7;
      }

      private void update(DialogInventoryFallback.Menu var1) {
         this.title = var1.title;
         this.bodyTitle = var1.bodyTitle;
         this.body = var1.body;
         this.buttons = var1.buttons;
         this.defaults = var1.defaults;
         this.screen = var1.screen;
         this.page = 0;
         this.revision++;
         this.visibleButtonIndices.clear();
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }
}
