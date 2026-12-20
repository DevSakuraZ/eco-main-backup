import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.DialogBase.Builder;
import io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.function.Consumer;
import java.util.logging.Level;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickCallback.Options;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.object.ObjectContents;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

public final class IceHomes extends SakuraZSuiteModule implements Listener, CommandExecutor, TabCompleter {
   private HomeStore store;
   private final Map<UUID, IceHomes.MenuToken> menus = new HashMap<>();
   private final Map<UUID, IceHomes.Warmup> warmups = new HashMap<>();
   private final Map<Material, IceHomes.ItemInfo> itemInfo = new EnumMap<>(Material.class);
   private List<Material> icons;
   private static final long MENU_MILLIS = 300000L;

   public IceHomes(SakuraZSuite var1) {
      super(var1, "SakuraZHomes");
   }

   @Override
   public void onEnable() {
      try {
         this.saveDefaultConfig();
         this.store = new HomeStore(this.getDataFolder().toPath().resolve("homes.yml"));
         Properties var1 = new Properties();

         try (InputStreamReader var2 = new InputStreamReader(Objects.requireNonNull(this.getResource("items.properties")), StandardCharsets.UTF_8)) {
            var1.load(var2);
         }

         for (Material var5 : Material.values()) {
            if (!var5.isLegacy() && var5.isItem() && !var5.isAir()) {
               String var6 = var5.getKey().getKey();
               String[] var7 = var1.getProperty(var6, title(var6) + "|item/paper").split("\\|", 2);
               this.itemInfo.put(var5, new IceHomes.ItemInfo(var7[0], var7[1]));
            }
         }

         Set var12 = Set.copyOf(this.getConfig().getStringList("blocked-materials"));
         this.icons = this.itemInfo
            .keySet()
            .stream()
            .filter(
               var2x -> !var12.contains(var2x.name()) && (!this.getConfig().getBoolean("exclude-spawn-eggs", true) || !var2x.name().endsWith("_SPAWN_EGG"))
            )
            .sorted(Comparator.comparing(this::configuredItemName, String.CASE_INSENSITIVE_ORDER))
            .toList();

         for (String var14 : List.of("home", "sethome", "delhome")) {
            this.getCommand(var14).setExecutor(this);
            this.getCommand(var14).setTabCompleter(this);
         }

         this.getServer().getPluginManager().registerEvents(this, this.suite);
         this.getServer()
            .getScheduler()
            .runTaskTimer(this.suite, () -> this.menus.values().removeIf(var0 -> var0.expires() < System.currentTimeMillis()), 1200L, 1200L);
         this.getLogger().info("Loaded homes; " + this.icons.size() + " selectable icons.");
      } catch (Exception var10) {
         this.getLogger().log(Level.SEVERE, "Homes could not load; existing data has been left intact.", var10);
         this.disableSuite("Homes module initialization failed");
      }
   }

   private static String title(String var0) {
      StringBuilder var1 = new StringBuilder();

      for (String var5 : var0.split("_")) {
         if (!var1.isEmpty()) {
            var1.append(' ');
         }

         var1.append(Character.toUpperCase(var5.charAt(0))).append(var5.substring(1));
      }

      return var1.toString();
   }

   private String itemName(Material var1) {
      return this.itemInfo.getOrDefault(var1, new IceHomes.ItemInfo(title(var1.name().toLowerCase(Locale.ROOT)), "item/paper")).name();
   }

   private String configuredItemName(Material var1) {
      return this.getConfig().getString("item-names." + var1.name(), this.itemName(var1));
   }

   private Component configuredItemLore(Material var1, String var2) {
      String var3 = this.getConfig().getString("item-lore." + var1.name(), this.getConfig().getString("gui.icon-tooltip", "{item}\nClick to use this icon"));
      return this.configuredUi(var3, "item", var2);
   }

   private List<Component> configuredItemLoreLines(Material var1, String var2) {
      String var3 = this.getConfig().getString("item-lore." + var1.name(), this.getConfig().getString("gui.icon-tooltip", "{item}\nClick to use this icon"));
      return this.configuredUiLines(var3, "item", var2);
   }

   private Component ui(String var1, String... var2) {
      return this.configuredUi(this.getConfig().getString("gui." + var1, var1), var2);
   }

   private List<Component> uiLines(String var1, String... var2) {
      return this.configuredUiLines(this.getConfig().getString("gui." + var1, var1), var2);
   }

   private List<Component> configuredUiLines(String var1, String... var2) {
      for (byte var3 = 0; var3 + 1 < var2.length; var3 += 2) {
         var1 = var1.replace("{" + var2[var3] + "}", var2[var3 + 1]);
      }

      return SuiteText.lines(var1).stream().map(DialogInventoryFallback::text).toList();
   }

   private Component configuredUi(String var1, String... var2) {
      Component var3 = LegacyComponentSerializer.legacyAmpersand().deserialize(SuiteText.expandNewlines(var1));

      for (byte var4 = 0; var4 + 1 < var2.length; var4 += 2) {
         String var5 = "{" + var2[var4] + "}";
         String var6 = var2[var4 + 1];
         var3 = var3.replaceText(var2x -> var2x.matchLiteral(var5).replacement(Component.text(var6)));
      }

      return var3;
   }

   private Material material(HomeStore.Home var1) {
      Material var2 = Material.matchMaterial(var1.icon());
      return var2 != null && this.icons.contains(var2) ? var2 : Material.WHITE_BED;
   }

   private Component label(Material var1, String var2) {
      IceHomes.ItemInfo var3 = this.itemInfo.getOrDefault(var1, new IceHomes.ItemInfo(var2, "item/paper"));
      return Component.object(
            ObjectContents.sprite(Key.key(var3.sprite().startsWith("block/") ? "minecraft:blocks" : "minecraft:items"), Key.key("minecraft:" + var3.sprite()))
         )
         .append(LegacyComponentSerializer.legacyAmpersand().deserialize(" " + var2));
   }

   private Component message(String var1, String... var2) {
      String var3 = switch (var1) {
         case "locked" -> "&cLocked. Requires {rank}.";
         case "no-home" -> "&cNo saved home matches {target}.";
         case "no-saved-homes" -> "&cYou have no saved homes. Use /sethome <slot> to create one.";
         case "slot-exists" -> "&cSlot {slot} is already occupied by {name}.";
         case "ambiguous-home-name" -> "&cMore than one home matches {name}. Rename one to make the name unique.";
         case "usage-home" -> "&eUsage: /home <name>";
         case "usage-sethome" -> "&eUsage: /sethome <slot>";
         case "usage-delete" -> "&eUsage: /delhome [name]";
         default -> this.getConfig().getString("messages.missing", "&cMissing message: {key}").replace("{key}", var1);
      };
      String var10 = this.getConfig().getString("messages." + var1);
      if (var10 == null || var10.equals(var1)) {
         var10 = var3;
      }

      Component var11 = LegacyComponentSerializer.legacyAmpersand().deserialize(SuiteText.expandNewlines(var10));

      for (byte var6 = 0; var6 + 1 < var2.length; var6 += 2) {
         String var7 = "{" + var2[var6] + "}";
         String var8 = var2[var6 + 1];
         TextComponent var9 = var1.equals("locked") && var2[var6].equals("rank") ? Component.text(var8, NamedTextColor.AQUA) : Component.text(var8);
         var11 = var11.replaceText(var2x -> var2x.matchLiteral(var7).replacement(var9));
      }

      return var11;
   }

   private void tell(Player var1, String var2, String... var3) {
      var1.sendMessage(this.message(var2, var3));
   }

   private void notify(Player var1, String var2, String... var3) {
      Component var4 = this.message(var2, var3);
      var1.sendMessage(var4);
      var1.sendActionBar(var4);
   }

   private void notifyActionBar(Player var1, String var2, String... var3) {
      var1.sendActionBar(this.message(var2, var3));
   }

   private void playHomeSound(Player var1, String var2) {
      String var3 = "sounds." + var2;
      if (this.getConfig().getBoolean(var3 + ".enabled", true)) {
         String var4 = switch (var2) {
            case "click" -> "ui.button.click";
            case "rename" -> "entity.villager.work_cartographer";
            default -> "entity.enderman.teleport";
         };
         String var10 = this.getConfig().getString(var3 + ".sound", var4);
         if (var10 != null && !var10.isBlank()) {
            float var11 = (float)this.getConfig().getDouble(var3 + ".volume", 1.0);
            float var7 = (float)this.getConfig().getDouble(var3 + ".pitch", 1.0);
            if (Float.isFinite(var11) && !(var11 < 0.0F) && Float.isFinite(var7) && !(var7 <= 0.0F)) {
               try {
                  var1.playSound(var1.getLocation(), var10, var11, var7);
               } catch (IllegalArgumentException var9) {
                  this.getLogger().warning("Cannot play home sound: " + var10);
               }
            } else {
               this.getLogger().warning("Invalid home sound settings: " + var3);
            }
         }
      }
   }

   private void renamed(Player var1, String var2) {
      this.playHomeSound(var1, "rename");
      this.notify(var1, "renamed", "name", var2);
   }

   private IceHomes.MenuToken token(Player var1) {
      IceHomes.MenuToken var2 = new IceHomes.MenuToken(UUID.randomUUID(), System.currentTimeMillis() + 300000L);
      this.menus.put(var1.getUniqueId(), var2);
      return var2;
   }

   private ActionButton button(Player var1, IceHomes.MenuToken var2, Component var3, Component var4, int var5, Consumer<DialogResponseView> var6) {
      return this.button(var1, var2, var3, var4, var5, true, var6);
   }

   private ActionButton button(Player var1, IceHomes.MenuToken var2, Component var3, Component var4, int var5, boolean var6, Consumer<DialogResponseView> var7) {
      return ActionButton.builder(var3)
         .tooltip(var4)
         .width(var5)
         .action(
            DialogAction.customClick(
               (var5x, var6x) -> {
                  if (this.isEnabled() && var6x instanceof Player var7x && var7x.getUniqueId().equals(var1.getUniqueId())) {
                     this.getServer()
                        .getScheduler()
                        .runTask(
                           this.suite,
                           () -> {
                              if (var1.isOnline()
                                 && var1.hasPermission("icehomes.use")
                                 && var2.expires() >= System.currentTimeMillis()
                                 && this.menus.remove(var1.getUniqueId(), var2)) {
                                 try {
                                    if (var6) {
                                       this.playHomeSound(var1, "click");
                                    }

                                    var7.accept(var5x);
                                 } finally {
                                    if (!this.menus.containsKey(var1.getUniqueId())) {
                                       var1.closeDialog();
                                    }
                                 }
                              }
                           }
                        );
                  }
               },
               (Options)Options.builder().uses(1).lifetime(Duration.ofMillis(300000L)).build()
            )
         )
         .build();
   }

   private ActionButton button(Player var1, IceHomes.MenuToken var2, String var3, int var4, Runnable var5) {
      return this.button(var1, var2, Component.text(var3), null, var4, var1x -> var5.run());
   }

   private Builder base(Component var1, Material var2) {
      Builder var3 = DialogBase.builder(var1).pause(false).canCloseWithEscape(true).afterAction(DialogAfterAction.NONE);
      if (var2 != null) {
         var3.body(List.of(DialogBody.item(new ItemStack(var2)).showTooltip(false).showDecorations(false).width(16).height(16).build()));
      }

      return var3;
   }

   private void show(Player var1, DialogBase var2, List<ActionButton> var3, int var4, ActionButton var5) {
      io.papermc.paper.registry.data.dialog.type.MultiActionType.Builder var6 = DialogType.multiAction(var3).columns(var4);
      if (var5 != null) {
         var6.exitAction(var5);
      }

      var1.showDialog(Dialog.create(var2x -> ((io.papermc.paper.registry.data.dialog.DialogRegistryEntry.Builder)var2x.empty()).base(var2).type(var6.build())));
   }

   private DialogInventoryFallback.Button fallbackAction(Material var1, Component var2, List<Component> var3, DialogInventoryFallback.Action var4) {
      return DialogInventoryFallback.Button.action(var1, var2, this.fallbackLore(var3), (var2x, var3x) -> {
         this.playHomeSound(var2x, "click");
         var4.run(var2x, var3x);
      });
   }

   private DialogInventoryFallback.Button fallbackAction(
      Material var1, Component var2, List<Component> var3, DialogInventoryFallback.Action var4, DialogInventoryFallback.Action var5
   ) {
      return this.fallbackAction(var1, var2, var3, var4, var5, true, true);
   }

   private DialogInventoryFallback.Button fallbackAction(
      Material var1, Component var2, List<Component> var3, DialogInventoryFallback.Action var4, DialogInventoryFallback.Action var5, boolean var6, boolean var7
   ) {
      return DialogInventoryFallback.Button.action(var1, var2, this.fallbackLore(var3), (var3x, var4x) -> {
         if (var6) {
            this.playHomeSound(var3x, "click");
         }

         var4.run(var3x, var4x);
      }, var5 == null ? null : (var3x, var4x) -> {
         if (var7) {
            this.playHomeSound(var3x, "click");
         }

         var5.run(var3x, var4x);
      });
   }

   private DialogInventoryFallback.Button fallbackInput(
      Material var1, Component var2, List<Component> var3, List<DialogInventoryFallback.Input> var4, DialogInventoryFallback.Action var5, Runnable var6
   ) {
      return DialogInventoryFallback.Button.input(var1, var2, this.fallbackLore(var3), var4, var5, var6);
   }

   private List<Component> fallbackLore(List<Component> var1) {
      ArrayList var2 = new ArrayList();

      for (Component var4 : var1) {
         String var5 = LegacyComponentSerializer.legacySection().serialize(var4);
         var2.addAll(DialogInventoryFallback.lore(List.of(var5)));
      }

      return List.copyOf(var2);
   }

   private void openFallback(Player var1, String var2, Component var3, List<Component> var4, List<DialogInventoryFallback.Button> var5) {
      DialogInventoryFallback.forPlugin(this.suite).open(var1, var3, this.fallbackLore(var4), var5, this.getConfig(), var2);
   }

   private void closeScreen(Player var1) {
      if (DialogClientSupport.supportsNativeDialogs(this.suite, var1)) {
         var1.closeDialog();
      } else {
         DialogInventoryFallback.forPlugin(this.suite).close(var1);
      }
   }

   @Override
   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var1 instanceof Player var5) {
         if (!var5.hasPermission("icehomes.use")) {
            this.tell(var5, "no-permission");
            return true;
         }

         String var6 = var2.getName().toLowerCase(Locale.ROOT);
         if (var6.equals("home")) {
            if (var4.length == 0) {
               this.homes(var5);
               return true;
            }

            IceHomes.HomeEntry var11 = this.resolveHome(var5, commandTarget(var4), "usage-home");
            if (var11 != null) {
               this.menus.remove(var5.getUniqueId());
               this.teleport(var5, var11.slot(), var11.home());
            }

            return true;
         } else if (var6.equals("sethome")) {
            if (var4.length == 1 && var4[0].matches("[0-9]+")) {
               int var10;
               try {
                  var10 = Integer.parseInt(var4[0]);
               } catch (NumberFormatException var9) {
                  this.tell(var5, "usage-sethome");
                  return true;
               }

               if (var10 < 1 || var10 > 90) {
                  this.tell(var5, "usage-sethome");
                  return true;
               } else if (var10 > this.homeLimit(var5)) {
                  this.locked(var5, var10);
                  return true;
               } else {
                  HomeStore.Home var8 = this.store.get(var5.getUniqueId(), var10);
                  if (var8 != null) {
                     this.tell(var5, "slot-exists", "slot", String.valueOf(var10), "name", var8.name());
                     return true;
                  } else {
                     this.set(var5, var10);
                     return true;
                  }
               }
            } else {
               this.tell(var5, "usage-sethome");
               return true;
            }
         } else if (var6.equals("delhome")) {
            if (var4.length == 0) {
               this.deleteHomes(var5);
               return true;
            }

            IceHomes.HomeEntry var7 = this.resolveHome(var5, commandTarget(var4), "usage-delete");
            if (var7 != null) {
               this.menus.remove(var5.getUniqueId());
               this.confirmDelete(var5, var7.slot(), var7.home(), true);
            }

            return true;
         } else {
            return false;
         }
      } else {
         var1.sendMessage(this.message("player-only"));
         return true;
      }
   }

   @Override
   public List<String> onTabComplete(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var1 instanceof Player var5 && var5.hasPermission("icehomes.use")) {
         String var6 = var2.getName().toLowerCase(Locale.ROOT);
         if (var6.equals("sethome")) {
            return List.of();
         }

         if (!var6.equals("home") && !var6.equals("delhome")) {
            return List.of();
         }

         String var7 = String.join(" ", var4).strip();
         if (var7.startsWith("\"")) {
            var7 = var7.substring(1);
         }

         if (var7.endsWith("\"")) {
            var7 = var7.substring(0, var7.length() - 1);
         }

         String var8 = var7.toLowerCase(Locale.ROOT);
         LinkedHashSet<String> var9 = new LinkedHashSet<>();

         for (IceHomes.HomeEntry var11 : this.savedHomes(var5)) {
            var9.add(var11.home().name());
         }

         return var9.stream().filter(var1x -> var1x.toLowerCase(Locale.ROOT).startsWith(var8)).toList();
      } else {
         return List.of();
      }
   }

   private static String commandTarget(String[] var0) {
      String var1 = String.join(" ", var0).strip();
      if (var1.length() >= 2 && var1.startsWith("\"") && var1.endsWith("\"")) {
         var1 = var1.substring(1, var1.length() - 1).strip();
      }

      return var1;
   }

   private List<IceHomes.HomeEntry> savedHomes(Player var1) {
      int var2 = this.homeLimit(var1);
      return this.store
         .getAll(var1.getUniqueId())
         .entrySet()
         .stream()
         .filter(var1x -> var1x.getKey() <= var2)
         .sorted(Entry.comparingByKey())
         .map(var0 -> new IceHomes.HomeEntry(var0.getKey(), var0.getValue()))
         .toList();
   }

   private IceHomes.HomeEntry resolveHome(Player var1, String var2, String var3) {
      if (var2.isEmpty()) {
         this.tell(var1, var3);
         return null;
      } else {
         List var4 = this.store
            .findByName(var1.getUniqueId(), var2)
            .stream()
            .filter(var2x -> var2x.getKey() <= this.homeLimit(var1))
            .map(var0 -> new IceHomes.HomeEntry(var0.getKey(), var0.getValue()))
            .toList();
         if (var4.isEmpty()) {
            this.tell(var1, "no-home", "target", var2);
            return null;
         } else if (var4.size() > 1) {
            this.tell(var1, "ambiguous-home-name", "name", var2);
            return null;
         } else {
            return (IceHomes.HomeEntry)var4.get(0);
         }
      }
   }

   private int homeSlotLimit(String var1, String var2, int var3) {
      String var4 = "home-slot-limits." + var1;
      String var5 = var2 == null ? null : "home-slot-limits." + var2;
      if (!this.getConfig().contains(var4) && var5 != null && this.getConfig().contains(var5)) {
         var4 = var5;
      }

      if (this.getConfig().contains(var4) && !this.getConfig().isInt(var4)) {
         throw new IllegalStateException(var4 + " must be an integer.");
      } else {
         int var6 = this.getConfig().getInt(var4, var3);
         if (var6 >= 1 && var6 <= 90) {
            return var6;
         } else {
            throw new IllegalStateException(var4 + " must be between 1 and 90.");
         }
      }
   }

   private int[] homeSlotLimits() {
      int[] var1 = new int[]{
         this.homeSlotLimit("default", null, 6),
         this.homeSlotLimit("home-plus", "ice-plus", 18),
         this.homeSlotLimit("home-double-plus", "ice-double-plus", 36),
         this.homeSlotLimit("home-triple-plus", "ice-triple-plus", 45)
      };
      if (var1[0] <= var1[1] && var1[1] <= var1[2] && var1[2] <= var1[3]) {
         return var1;
      } else {
         throw new IllegalStateException("home-slot-limits must not decrease between permission tiers.");
      }
   }

   private int homeLimit(Player var1) {
      int[] var2 = this.homeSlotLimits();
      return var1.hasPermission("homes.home+++")
         ? var2[3]
         : (var1.hasPermission("homes.home++") ? var2[2] : (var1.hasPermission("homes.home+") ? var2[1] : var2[0]));
   }

   private String requiredHomeRank(int var1) {
      int[] var2 = this.homeSlotLimits();
      return var1 <= var2[1]
         ? this.getConfig().getString("gui.rank-labels.home-plus", "Home+")
         : (
            var1 <= var2[2]
               ? this.getConfig().getString("gui.rank-labels.home-double-plus", "Home++")
               : this.getConfig().getString("gui.rank-labels.home-triple-plus", "Home+++")
         );
   }

   private void locked(Player var1, int var2) {
      this.notifyActionBar(var1, "locked", "rank", this.requiredHomeRank(var2));
   }

   private void homes(Player var1) {
      if (!DialogClientSupport.supportsNativeDialogs(this.suite, var1)) {
         ArrayList var11 = new ArrayList();
         int var12 = this.homeLimit(var1);
         int var13 = this.homeSlotLimits()[3];

         for (int var14 = 1; var14 <= var13; var14++) {
            int var15 = var14;
            HomeStore.Home var16 = this.store.get(var1.getUniqueId(), var15);
            if (var15 > var12) {
               String var17 = this.requiredHomeRank(var15);
               var11.add(
                  this.fallbackAction(
                     Material.BARRIER,
                     this.ui("locked-home").color(NamedTextColor.RED),
                     List.of(this.ui("locked-home-tooltip", "rank", var17)),
                     (var2x, var3x) -> this.locked(var2x, var15)
                  )
               );
            } else {
               Material var18 = var16 == null ? Material.WHITE_BED : this.material(var16);
               Object var19 = var16 == null ? this.ui("new-home").color(NamedTextColor.GRAY) : Component.text(var16.name());
               List var10 = var16 == null ? this.uiLines("new-home-tooltip") : this.uiLines("legacy-manage-home-tooltip");
               var11.add(this.fallbackAction(var18, (Component)var19, var10, (var3x, var4x) -> {
                  if (this.current(var3x, var15, var16)) {
                     if (var16 == null) {
                        this.set(var3x, var15);
                     } else {
                        this.teleport(var3x, var15, var16);
                     }
                  }
               }, (var3x, var4x) -> {
                  if (this.current(var3x, var15, var16)) {
                     if (var16 == null) {
                        this.set(var3x, var15);
                     } else {
                        this.manage(var3x, var15, var16);
                     }
                  }
               }, var16 == null, true));
            }
         }

         this.openFallback(var1, "homes", this.ui("homes-title"), List.of(this.ui("new-home-tooltip")), var11);
      } else {
         int var2 = this.homeLimit(var1);
         IceHomes.MenuToken var3 = this.token(var1);
         ArrayList var4 = new ArrayList();

         for (int var5 = 1; var5 <= var2; var5++) {
            int var6 = var5;
            HomeStore.Home var7 = this.store.get(var1.getUniqueId(), var6);
            Component var8 = var7 == null ? this.ui("new-home").color(NamedTextColor.GRAY) : this.label(this.material(var7), var7.name());
            Component var9 = var7 == null ? this.ui("new-home-tooltip") : this.ui("manage-home-tooltip", "name", var7.name());
            var4.add(this.button(var1, var3, var8, var9, 90, var4x -> {
               if (this.current(var1, var6, var7)) {
                  if (var7 == null) {
                     this.set(var1, var6);
                  } else {
                     this.manage(var1, var6, var7);
                  }
               }
            }));
         }

         this.show(var1, this.base(this.ui("homes-title"), Material.WHITE_BED).build(), var4, 6, null);
      }
   }

   private void deleteHomes(Player var1) {
      List<IceHomes.HomeEntry> var2 = this.savedHomes(var1);
      if (var2.isEmpty()) {
         this.emptyHomes(var1, "delete-homes-title");
      } else if (!DialogClientSupport.supportsNativeDialogs(this.suite, var1)) {
         ArrayList var11 = new ArrayList();

         for (IceHomes.HomeEntry var13 : var2) {
            int var14 = var13.slot();
            HomeStore.Home var15 = var13.home();
            var11.add(
               this.fallbackAction(
                  this.material(var15), Component.text(var15.name()), List.of(this.ui("delete-home-tooltip", "name", var15.name())), (var3x, var4x) -> {
                     if (this.current(var3x, var14, var15)) {
                        this.confirmDelete(var3x, var14, var15, true);
                     }
                  }
               )
            );
         }

         this.openFallback(var1, "delete-homes", this.ui("delete-homes-title"), List.of(), var11);
      } else {
         IceHomes.MenuToken var3 = this.token(var1);
         ArrayList var4 = new ArrayList();

         for (IceHomes.HomeEntry var6 : var2) {
            int var7 = var6.slot();
            HomeStore.Home var8 = var6.home();
            Component var9 = this.label(this.material(var8), var8.name());
            Component var10 = this.ui("delete-home-tooltip", "name", var8.name());
            var4.add(this.button(var1, var3, var9, var10, 90, var4x -> {
               if (this.current(var1, var7, var8)) {
                  this.confirmDelete(var1, var7, var8, true);
               }
            }));
         }

         this.show(var1, this.base(this.ui("delete-homes-title"), Material.WHITE_BED).build(), var4, 6, null);
      }
   }

   private void emptyHomes(Player var1, String var2) {
      if (!DialogClientSupport.supportsNativeDialogs(this.suite, var1)) {
         this.openFallback(
            var1,
            "empty-homes",
            this.ui(var2),
            List.of(this.message("no-saved-homes")),
            List.of(this.fallbackAction(Material.BARRIER, this.ui("close-button"), List.of(), (var0, var1x) -> {}))
         );
      } else {
         IceHomes.MenuToken var3 = this.token(var1);
         DialogBase var4 = this.base(this.ui(var2), null).body(List.of(DialogBody.plainMessage(this.message("no-saved-homes")))).build();
         this.show(var1, var4, List.of(this.button(var1, var3, this.ui("close-button"), null, 90, var0 -> {})), 1, null);
      }
   }

   private boolean current(Player var1, int var2, HomeStore.Home var3) {
      if (var2 > this.homeLimit(var1)) {
         this.locked(var1, var2);
         return false;
      }

      if (Objects.equals(this.store.get(var1.getUniqueId(), var2), var3)) {
         return true;
      }

      this.tell(var1, "stale");
      return false;
   }

   private boolean save(Player var1, int var2, HomeStore.Home var3, HomeStore.Home var4) {
      if (var2 > this.homeLimit(var1)) {
         this.locked(var1, var2);
         return false;
      }

      try {
         if (!this.store.replace(var1.getUniqueId(), var2, var3, var4)) {
            this.tell(var1, "stale");
            return false;
         } else {
            this.syncHomes(var1.getUniqueId());
            return true;
         }
      } catch (IOException var6) {
         this.getLogger().log(Level.SEVERE, "Could not save homes", var6);
         this.tell(var1, "save-failed");
         return false;
      }
   }

   public List<IceHomes.ManagerHome> managerHomes(UUID var1) {
      if (this.store == null) {
         throw new IllegalStateException("Homes are not loaded.");
      } else {
         return this.store
            .getAll(var1)
            .entrySet()
            .stream()
            .sorted(Entry.comparingByKey())
            .map(
               var0 -> {
                  HomeStore.Home var1x = var0.getValue();
                  return new IceHomes.ManagerHome(
                     var0.getKey(), var1x.generation(), var1x.name(), var1x.icon(), var1x.world(), var1x.x(), var1x.y(), var1x.z(), var1x.yaw(), var1x.pitch()
                  );
               }
            )
            .toList();
      }
   }

   public boolean isManagedHomeCurrent(UUID var1, int var2, UUID var3) {
      if (this.store == null) {
         throw new IllegalStateException("Homes are not loaded.");
      }

      HomeStore.Home var4 = this.store.get(var1, var2);
      return var4 != null && var4.generation().equals(var3);
   }

   public boolean deleteManagedHome(UUID var1, int var2, UUID var3) throws IOException {
      if (this.store == null) {
         throw new IllegalStateException("Homes are not loaded.");
      } else {
         HomeStore.Home var4 = this.store.get(var1, var2);
         if (var4 != null && var4.generation().equals(var3) && this.store.replace(var1, var2, var4, null)) {
            this.syncHomes(var1);
            return true;
         } else {
            return false;
         }
      }
   }

   Map<UUID, Map<Integer, PlayerDataStore.HomeCoordinates>> dataHomeSnapshot() {
      HashMap var1 = new HashMap();
      this.store.snapshot().forEach((var1x, var2) -> var1.put(var1x, dataCoordinates((Map<Integer, HomeStore.Home>)var2)));
      return Map.copyOf(var1);
   }

   Map<Integer, PlayerDataStore.HomeCoordinates> dataHomes(UUID var1) {
      return dataCoordinates(this.store.getAll(var1));
   }

   private static Map<Integer, PlayerDataStore.HomeCoordinates> dataCoordinates(Map<Integer, HomeStore.Home> var0) {
      HashMap var1 = new HashMap();
      var0.forEach((var1x, var2) -> var1.put(var1x, new PlayerDataStore.HomeCoordinates(var2.x(), var2.y(), var2.z())));
      return Map.copyOf(var1);
   }

   private void syncHomes(UUID var1) {
      try {
         this.suite.playerDataStore().replaceHomes(var1, this.dataHomes(var1));
      } catch (SQLException var3) {
         this.getLogger().log(Level.SEVERE, "Could not mirror homes into Modules/Data/data.db for " + var1, var3);
      }
   }

   private void set(Player var1, int var2) {
      Location var3 = var1.getLocation();
      String var4 = this.getConfig().getString("defaults.home-name", "Home {slot}").replace("{slot}", String.valueOf(var2));
      HomeStore.Home var5 = new HomeStore.Home(
         UUID.randomUUID(), var4, "WHITE_BED", var3.getWorld().getUID(), var3.getX(), var3.getY(), var3.getZ(), var3.getYaw(), var3.getPitch()
      );
      if (this.save(var1, var2, null, var5)) {
         this.notify(var1, "set");
      }
   }

   private void manage(Player var1, int var2, HomeStore.Home var3) {
      if (this.current(var1, var2, var3)) {
         if (!DialogClientSupport.supportsNativeDialogs(this.suite, var1)) {
            List var6 = List.of(this.fallbackAction(Material.ENDER_PEARL, this.ui("teleport-button"), List.of(), (var3x, var4x) -> {
               if (this.current(var3x, var2, var3)) {
                  this.teleport(var3x, var2, var3);
               }
            }, null, false, false), this.fallbackAction(Material.ITEM_FRAME, this.ui("change-icon-button"), List.of(), (var3x, var4x) -> {
               if (this.current(var3x, var2, var3)) {
                  this.chooseIcon(var3x, var2, var3, "");
               }
            }), this.fallbackAction(Material.NAME_TAG, this.ui("rename-button"), List.of(), (var3x, var4x) -> {
               if (this.current(var3x, var2, var3)) {
                  this.rename(var3x, var2, var3);
               }
            }), this.fallbackAction(Material.RED_DYE, this.ui("delete-button").color(NamedTextColor.RED), List.of(), (var3x, var4x) -> {
               if (this.current(var3x, var2, var3)) {
                  this.confirmDelete(var3x, var2, var3);
               }
            }), this.fallbackAction(Material.ARROW, this.ui("back-button"), List.of(), (var1x, var2x) -> this.homes(var1x)));
            this.openFallback(var1, "manage-home", Component.text(var3.name()), List.of(), var6);
         } else {
            IceHomes.MenuToken var4 = this.token(var1);
            List var5 = List.of(
               this.button(var1, var4, this.ui("teleport-button"), null, 150, false, var4x -> {
                  if (this.current(var1, var2, var3)) {
                     this.teleport(var1, var2, var3);
                  }
               }),
               this.button(
                  var1,
                  var4,
                  this.ui("change-icon-button"),
                  this.ui("change-icon-tooltip", "item", this.configuredItemName(this.material(var3))),
                  150,
                  var4x -> {
                     if (this.current(var1, var2, var3)) {
                        this.chooseIcon(var1, var2, var3, "");
                     }
                  }
               ),
               this.button(var1, var4, this.ui("rename-button"), null, 150, var4x -> {
                  if (this.current(var1, var2, var3)) {
                     this.rename(var1, var2, var3);
                  }
               }),
               this.button(var1, var4, this.ui("delete-button").color(NamedTextColor.RED), null, 150, var4x -> {
                  if (this.current(var1, var2, var3)) {
                     this.confirmDelete(var1, var2, var3);
                  }
               })
            );
            this.show(
               var1,
               this.base(Component.text(var3.name()), this.material(var3)).build(),
               var5,
               2,
               this.button(var1, var4, this.ui("back-button"), null, 150, var2x -> this.homes(var1))
            );
         }
      }
   }

   private void confirmDelete(Player var1, int var2, HomeStore.Home var3) {
      this.confirmDelete(var1, var2, var3, false);
   }

   private void confirmDelete(Player var1, int var2, HomeStore.Home var3, boolean var4) {
      if (!DialogClientSupport.supportsNativeDialogs(this.suite, var1)) {
         List var9 = List.of(this.fallbackAction(Material.BARRIER, this.ui("cancel-button"), List.of(), (var4x, var5x) -> {
            if (this.current(var4x, var2, var3)) {
               if (var4) {
                  this.deleteHomes(var4x);
               } else {
                  this.manage(var4x, var2, var3);
               }
            }
         }), this.fallbackAction(Material.RED_DYE, this.ui("confirm-button").color(NamedTextColor.RED), List.of(), (var3x, var4x) -> {
            if (this.save(var3x, var2, var3, null)) {
               IceHomes.Warmup var5x = this.warmups.get(var3x.getUniqueId());
               if (var5x != null && var5x.slot == var2) {
                  this.cancel(var5x);
               }

               this.notify(var3x, "deleted");
            }
         }));
         this.openFallback(
            var1,
            "delete-confirm",
            this.ui("delete-confirm-title", "name", var3.name()).color(NamedTextColor.RED),
            List.of(this.ui("slot-label", "slot", String.valueOf(var2))),
            var9
         );
      } else {
         IceHomes.MenuToken var5 = this.token(var1);
         ActionButton var6 = this.button(var1, var5, this.ui("cancel-button"), null, 150, var5x -> {
            if (this.current(var1, var2, var3)) {
               if (var4) {
                  this.deleteHomes(var1);
               } else {
                  this.manage(var1, var2, var3);
               }
            }
         });
         ActionButton var7 = this.button(var1, var5, this.ui("confirm-button").color(NamedTextColor.RED), null, 150, var4x -> {
            if (this.save(var1, var2, var3, null)) {
               IceHomes.Warmup var5x = this.warmups.get(var1.getUniqueId());
               if (var5x != null && var5x.slot == var2) {
                  this.cancel(var5x);
               }

               this.notify(var1, "deleted");
            }
         });
         DialogBase var8 = this.base(this.ui("delete-confirm-title", "name", var3.name()).color(NamedTextColor.RED), null)
            .body(List.of(DialogBody.plainMessage(this.ui("slot-label", "slot", String.valueOf(var2)))))
            .build();
         this.show(var1, var8, List.of(var6, var7), 2, null);
      }
   }

   private void rename(Player var1, int var2, HomeStore.Home var3) {
      if (!DialogClientSupport.supportsNativeDialogs(this.suite, var1)) {
         this.suite
            .searchSignGui()
            .open(
               var1,
               var3.name(),
               this.getConfig().getStringList("gui.rename-sign.lines"),
               this.getConfig().getString("messages.invalid-name", "&cUse a name with 1-40 characters."),
               var4x -> {
                  String var5x = var4x == null ? "" : var4x.strip();
                  if (!HomeStore.validName(var5x)) {
                     this.tell(var1, "invalid-name");
                     if (this.current(var1, var2, var3)) {
                        this.rename(var1, var2, var3);
                     }
                  } else {
                     if (this.save(var1, var2, var3, var3.renamed(var5x))) {
                        this.renamed(var1, var5x);
                     }
                  }
               },
               () -> {
                  if (this.current(var1, var2, var3)) {
                     this.manage(var1, var2, var3);
                  }
               }
            );
      } else {
         IceHomes.MenuToken var4 = this.token(var1);
         TextDialogInput var5 = DialogInput.text("name", this.ui("new-name-label")).initial(var3.name()).maxLength(40).width(220).build();
         ActionButton var6 = this.button(var1, var4, this.ui("save-button"), null, 150, var4x -> {
            String var5x = var4x.getText("name");
            if (var5x != null) {
               var5x = var5x.strip();
            }

            if (!HomeStore.validName(var5x)) {
               this.tell(var1, "invalid-name");
               if (this.current(var1, var2, var3)) {
                  this.rename(var1, var2, var3);
               }
            } else {
               if (this.save(var1, var2, var3, var3.renamed(var5x))) {
                  this.renamed(var1, var5x);
               }
            }
         });
         ActionButton var7 = this.button(var1, var4, this.ui("cancel-button"), null, 150, var4x -> {
            if (this.current(var1, var2, var3)) {
               this.manage(var1, var2, var3);
            }
         });
         this.show(var1, this.base(this.ui("rename-title"), null).inputs(List.of(var5)).build(), List.of(var6, var7), 1, null);
      }
   }

   private void chooseIcon(Player var1, int var2, HomeStore.Home var3, String var4) {
      if (!DialogClientSupport.supportsNativeDialogs(this.suite, var1)) {
         ArrayList var11 = new ArrayList();
         var11.add(
            this.fallbackAction(
               Material.COMPASS,
               this.ui("search-button"),
               List.of(),
               (var4x, var5x) -> this.suite
                  .searchSignGui()
                  .open(
                     var4x,
                     var4,
                     this.getConfig().getStringList("gui.icon-search-sign.lines"),
                     this.getConfig().getString("messages.search-too-long", "&cSearch query must be 80 characters or fewer."),
                     var4xx -> {
                        if (this.current(var4x, var2, var3)) {
                           this.chooseIcon(var4x, var2, var3, var4xx == null ? "" : var4xx.strip());
                        }
                     },
                     () -> {
                        if (this.current(var4x, var2, var3)) {
                           this.manage(var4x, var2, var3);
                        }
                     }
                  )
            )
         );
         var11.add(this.fallbackAction(Material.WHITE_BED, this.ui("default-icon-button"), List.of(), (var3x, var4x) -> {
            if (this.save(var3x, var2, var3, var3.icon("WHITE_BED"))) {
               this.manage(var3x, var2, this.store.get(var3x.getUniqueId(), var2));
            }
         }));
         var11.add(this.fallbackAction(Material.ARROW, this.ui("back-button"), List.of(), (var3x, var4x) -> {
            if (this.current(var3x, var2, var3)) {
               this.manage(var3x, var2, var3);
            }
         }));
         String var12 = var4.toLowerCase(Locale.ROOT).replace('_', ' ');

         for (Material var15 : this.icons) {
            if (this.configuredItemName(var15).toLowerCase(Locale.ROOT).contains(var12)
               || var15.name().toLowerCase(Locale.ROOT).replace('_', ' ').contains(var12)) {
               String var16 = this.configuredItemName(var15);
               var11.add(this.fallbackAction(var15, Component.text(var16), this.configuredItemLoreLines(var15, var16), (var4x, var5x) -> {
                  if (this.save(var4x, var2, var3, var3.icon(var15.name()))) {
                     this.manage(var4x, var2, this.store.get(var4x.getUniqueId(), var2));
                  }
               }));
            }
         }

         this.openFallback(var1, "choose-icon", this.ui("choose-icon-title"), List.of(), var11);
      } else {
         IceHomes.MenuToken var5 = this.token(var1);
         ArrayList var6 = new ArrayList();
         var6.add(this.button(var1, var5, this.ui("search-button"), null, 140, var4x -> {
            if (this.current(var1, var2, var3)) {
               String var5x = var4x.getText("search");
               this.chooseIcon(var1, var2, var3, var5x == null ? "" : var5x.strip());
            }
         }));
         var6.add(this.button(var1, var5, this.ui("default-icon-button"), null, 140, var4x -> {
            if (this.save(var1, var2, var3, var3.icon("WHITE_BED"))) {
               this.manage(var1, var2, this.store.get(var1.getUniqueId(), var2));
            }
         }));
         var6.add(this.button(var1, var5, this.ui("back-button"), null, 140, var4x -> {
            if (this.current(var1, var2, var3)) {
               this.manage(var1, var2, var3);
            }
         }));
         String var7 = var4.toLowerCase(Locale.ROOT).replace('_', ' ');

         for (Material var9 : this.icons) {
            if (this.configuredItemName(var9).toLowerCase(Locale.ROOT).contains(var7) || var9.name().toLowerCase(Locale.ROOT).replace('_', ' ').contains(var7)) {
               String var10 = this.configuredItemName(var9);
               var6.add(this.button(var1, var5, this.label(var9, var10), this.configuredItemLore(var9, var10), 140, var5x -> {
                  if (this.save(var1, var2, var3, var3.icon(var9.name()))) {
                     this.manage(var1, var2, this.store.get(var1.getUniqueId(), var2));
                  }
               }));
            }
         }

         Builder var14 = this.base(this.ui("choose-icon-title"), this.material(var3))
            .inputs(List.of(DialogInput.text("search", this.ui("search-label")).initial(var4).maxLength(80).width(240).build()));
         if (var6.size() == 3) {
            var14.body(
               List.of(
                  DialogBody.item(new ItemStack(this.material(var3))).showTooltip(false).showDecorations(false).width(16).height(16).build(),
                  DialogBody.plainMessage(this.ui("no-items-found"))
               )
            );
         }

         this.show(var1, var14.build(), var6, 4, null);
      }
   }

   private void teleport(Player var1, int var2, HomeStore.Home var3) {
      if (var1.isDead()) {
         this.tell(var1, "failed");
      } else if (this.warmups.containsKey(var1.getUniqueId())) {
         this.tell(var1, "pending");
      } else {
         World var4 = this.getServer().getWorld(var3.world());
         if (var4 == null) {
            this.tell(var1, "missing-world");
         } else {
            Location var5 = new Location(var4, var3.x(), var3.y(), var3.z(), var3.yaw(), var3.pitch());
            IceHomes.Warmup var6 = new IceHomes.Warmup(var1, var2, var3, var5);
            this.warmups.put(var1.getUniqueId(), var6);
            this.closeScreen(var1);
            int[] var7 = new int[]{Math.max(0, Math.min(60, this.getConfig().getInt("teleport-countdown-seconds", 5)))};
            if (var7[0] == 0) {
               this.performTeleport(var6, var5);
            } else {
               var1.sendActionBar(this.message("countdown", "seconds", String.valueOf(var7[0])));
               var6.task = this.getServer().getScheduler().runTaskTimer(this.suite, () -> {
                  if (this.warmups.get(var1.getUniqueId()) == var6) {
                     if (!this.valid(var6)) {
                        this.cancel(var6);
                     } else if (--var7[0] > 0) {
                        var1.sendActionBar(this.message("countdown", "seconds", String.valueOf(var7[0])));
                     } else {
                        var6.task.cancel();
                        this.performTeleport(var6, var5);
                     }
                  }
               }, 20L, 20L);
            }
         }
      }
   }

   private void performTeleport(IceHomes.Warmup var1, Location var2) {
      var1.teleporting = true;

      try {
         var1.player.teleportAsync(var2, TeleportCause.PLUGIN).whenComplete((var2x, var3) -> {
            if (this.isEnabled()) {
               this.getServer().getScheduler().runTask(this.suite, () -> {
                  if (this.warmups.remove(var1.player.getUniqueId(), var1) && var1.player.isOnline()) {
                     if (!var1.cancelled) {
                        if (var3 == null && Boolean.TRUE.equals(var2x)) {
                           var1.player.setFallDistance(0.0F);
                           this.playHomeSound(var1.player, "teleport");
                           this.notifyActionBar(var1.player, "teleported", "name", var1.home.name());
                        } else {
                           this.notifyActionBar(var1.player, "failed");
                        }
                     }
                  }
               });
            }
         });
      } catch (RuntimeException var4) {
         var1.teleporting = false;
         this.cancel(var1);
         this.tell(var1.player, "failed");
         this.getLogger().log(Level.WARNING, "Home teleport failed", var4);
      }
   }

   private boolean valid(IceHomes.Warmup var1) {
      HomeStore.Home var2 = this.store.get(var1.player.getUniqueId(), var1.slot);
      return !var1.cancelled
         && var1.player.isOnline()
         && !var1.player.isDead()
         && var1.player.hasPermission("icehomes.use")
         && var1.slot <= this.homeLimit(var1.player)
         && var2 != null
         && var2.generation().equals(var1.home.generation())
         && this.getServer().getWorld(var1.home.world()) != null;
   }

   private void cancel(IceHomes.Warmup var1) {
      if (this.warmups.get(var1.player.getUniqueId()) == var1 && !var1.cancelled) {
         var1.cancelled = true;
         if (var1.task != null) {
            var1.task.cancel();
         }

         if (!var1.teleporting) {
            this.warmups.remove(var1.player.getUniqueId(), var1);
         }

         if (var1.player.isOnline()) {
            var1.player.sendActionBar(Component.empty());
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void beforeTeleport(PlayerTeleportEvent var1) {
      IceHomes.Warmup var2 = this.warmups.get(var1.getPlayer().getUniqueId());
      if (var2 != null) {
         boolean var3 = var2.teleporting && var1.getCause() == TeleportCause.PLUGIN && var2.destination.equals(var1.getTo());
         if (var3 && (var2.cancelled || !this.valid(var2))) {
            var1.setCancelled(true);
            this.cancel(var2);
         }
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void externalTeleport(PlayerTeleportEvent var1) {
      IceHomes.Warmup var2 = this.warmups.get(var1.getPlayer().getUniqueId());
      if (var2 != null) {
         if (var2.teleporting && var1.getCause() == TeleportCause.PLUGIN && var2.destination.equals(var1.getTo())) {
            var2.arrived = true;
         } else {
            this.cancel(var2);
         }
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void move(PlayerMoveEvent var1) {
      if (!(var1 instanceof PlayerTeleportEvent) && var1.getTo() != null) {
         Location var2 = var1.getFrom();
         Location var3 = var1.getTo();
         if (var2.getWorld() != var3.getWorld() || var2.getX() != var3.getX() || var2.getY() != var3.getY() || var2.getZ() != var3.getZ()) {
            IceHomes.Warmup var4 = this.warmups.get(var1.getPlayer().getUniqueId());
            if (var4 != null && !var4.cancelled && !var4.arrived) {
               this.cancel(var4);
               var1.getPlayer().sendActionBar(this.message("moved"));
            }
         }
      }
   }

   @EventHandler
   public void quit(PlayerQuitEvent var1) {
      this.menus.remove(var1.getPlayer().getUniqueId());
      IceHomes.Warmup var2 = this.warmups.get(var1.getPlayer().getUniqueId());
      if (var2 != null) {
         this.cancel(var2);
      }
   }

   @EventHandler
   public void death(PlayerDeathEvent var1) {
      this.menus.remove(var1.getEntity().getUniqueId());
      IceHomes.Warmup var2 = this.warmups.get(var1.getEntity().getUniqueId());
      if (var2 != null) {
         this.cancel(var2);
      }
   }

   @Override
   public void onDisable() {
      for (IceHomes.Warmup var2 : new ArrayList<>(this.warmups.values())) {
         this.cancel(var2);
      }

      this.warmups.clear();
      this.menus.clear();
   }

   private record HomeEntry(int slot, HomeStore.Home home) {
   }

   private record ItemInfo(String name, String sprite) {
   }

   public record ManagerHome(int slot, UUID generation, String name, String icon, UUID world, double x, double y, double z, float yaw, float pitch) {
   }

   private record MenuToken(UUID id, long expires) {
   }

   private static final class Warmup {
      final Player player;
      final int slot;
      final HomeStore.Home home;
      final Location destination;
      BukkitTask task;
      boolean teleporting;
      boolean cancelled;
      boolean arrived;

      Warmup(Player var1, int var2, HomeStore.Home var3, Location var4) {
         this.player = var1;
         this.slot = var2;
         this.home = var3;
         this.destination = var4;
      }
   }
}
