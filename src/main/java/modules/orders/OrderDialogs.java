import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.ActionButton.Builder;
import io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.event.ClickCallback.Options;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

final class OrderDialogs {
   private static String text(YamlConfiguration var0, String var1, String var2) {
      return var0.getString("gui.dialog." + var1, var2);
   }

   private static int dialogInt(YamlConfiguration var0, String var1, int var2, int var3, int var4) {
      int var5 = var0.getInt("gui.dialog." + var1, var2);
      return Math.max(var3, Math.min(var4, var5));
   }

   private static String dialogText(YamlConfiguration var0, String var1, String var2) {
      String var3 = var0.getString("gui.dialog." + var1, var2);
      return var3 != null && !var3.isBlank() ? var3 : var2;
   }

   private static Component component(String var0, NamedTextColor var1) {
      return LegacyComponentSerializer.legacySection().deserialize(CurrencyMessages.colors(var0)).colorIfAbsent(var1);
   }

   private static Component legacyComponent(String value, NamedTextColor color) {
      return component(value, color).decoration(TextDecoration.ITALIC, false);
   }

   static ActionButton button(Player var0, String var1, NamedTextColor var2, int var3, Consumer<DialogResponseView> var4) {
      return actionButton(var0, component(var1, var2), null, var3, var4);
   }

   private static ActionButton actionButton(Player var0, Component var1, Component var2, int var3, Consumer<DialogResponseView> var4) {
      Builder var5 = ActionButton.builder(var1);
      if (var2 != null) {
         var5.tooltip(var2);
      }

      return var5.width(var3).action(DialogAction.customClick((var2x, var3x) -> {
         if (var3x instanceof Player var4x && var4x.getUniqueId().equals(var0.getUniqueId())) {
            var4.accept(var2x);
         }
      }, (Options)Options.builder().uses(Integer.MAX_VALUE).lifetime(Duration.ofMinutes(30L)).build())).build();
   }

   static ActionButton button(Player var0, YamlConfiguration var1, String var2, NamedTextColor var3, Consumer<DialogResponseView> var4) {
      return button(var0, var2, var3, dialogInt(var1, "button-width", 150, 50, 300), var4);
   }

   static ActionButton button(Player var0, String var1, NamedTextColor var2, Consumer<DialogResponseView> var3) {
      return button(var0, var1, var2, 150, var3);
   }

   static ActionButton itemButton(Player var0, YamlConfiguration var1, Material var2, String var3, Consumer<DialogResponseView> var4) {
      return actionButton(
         var0,
         OrderItemIcons.label(var2, var3),
         component(var3 + "\n" + text(var1, "item-tooltip", "Click to select item"), NamedTextColor.WHITE),
         dialogInt(var1, "item-button-width", 140, 50, 300),
         var4
      );
   }

   static void select(
      Player var0,
      YamlConfiguration var1,
      Material var2,
      String var3,
      int var4,
      List<Material> var5,
      Function<Material, String> var6,
      List<String> var7,
      SearchSignGui var8,
      String var9,
      Consumer<Integer> var10,
      Consumer<String> var11,
      Consumer<Material> var12,
      Runnable var13,
      Runnable var14
   ) {
      int var15 = dialogInt(var1, "item-page-size", 45, 9, 90);
      int var16 = Math.max(1, (var5.size() + var15 - 1) / var15);
      int var17 = Math.max(0, Math.min(var4, var16 - 1));
      int var18 = var17 * var15;
      int var19 = Math.min(var5.size(), var18 + var15);
      if (!DialogClientSupport.supportsNativeDialogs(var0)) {
         ArrayList var24 = new ArrayList();
         if (var17 > 0) {
            var24.add(
               DialogInventoryFallback.Button.action(
                  Material.ARROW, component(text(var1, "previous-page", "Previous Page"), NamedTextColor.WHITE), List.of(), (var2x, var3x) -> {
                     IceMenuSounds.page(var2x);
                     var10.accept(var17 - 1);
                  }
               )
            );
         }

         var24.add(
            DialogInventoryFallback.Button.action(
               Material.COMPASS,
               component(text(var1, "search", "Search"), NamedTextColor.WHITE),
               List.of(),
               (var8x, var9x) -> searchInput(var0, var1, var3, var7, var8, var9, var11, var14)
            )
         );
         var24.add(
            DialogInventoryFallback.Button.action(
               Material.MILK_BUCKET, component(text(var1, "clear-search", "Clear Search"), NamedTextColor.WHITE), List.of(), (var1x, var2x) -> var13.run()
            )
         );
         var24.add(
            DialogInventoryFallback.Button.action(
               Material.ARROW, component(text(var1, "back", "Back"), NamedTextColor.WHITE), List.of(), (var1x, var2x) -> var14.run()
            )
         );

         for (int var26 = var18; var26 < var19; var26++) {
            Material var29 = (Material)var5.get(var26);
            String var30 = (String)var6.apply(var29);
            var24.add(
               DialogInventoryFallback.Button.action(
                  var29,
                  component(var30, NamedTextColor.WHITE),
                  List.of(component(var30 + "\n" + text(var1, "item-tooltip", "Click to select item"), NamedTextColor.GRAY)),
                  (var2x, var3x) -> var12.accept(var29)
               )
            );
         }

         if (var17 + 1 < var16) {
            var24.add(
               DialogInventoryFallback.Button.action(
                  Material.ARROW, component(text(var1, "next-page", "Next Page"), NamedTextColor.WHITE), List.of(), (var2x, var3x) -> {
                     IceMenuSounds.page(var2x);
                     var10.accept(var17 + 1);
                  }
               )
            );
         }

         ArrayList var27 = new ArrayList();
         var27.add(component(text(var1, "select-title", "Select Item"), NamedTextColor.WHITE));
         var27.add(component((String)var6.apply(var2), NamedTextColor.GRAY));
         var27.add(
            component(
               text(var1, "page-indicator", "Page {page}/{pages}").replace("{page}", String.valueOf(var17 + 1)).replace("{pages}", String.valueOf(var16)),
               NamedTextColor.GRAY
            )
         );
         if (var5.isEmpty()) {
            var27.add(component(text(var1, "no-items-found", "No items found."), NamedTextColor.WHITE));
         }

         DialogInventoryFallback.forPlayer(var0)
            .open(var0, component(text(var1, "select-title", "Select Item"), NamedTextColor.WHITE), var27, var24, var1, "select-item");
      } else {
         ArrayList var20 = new ArrayList();
         var20.add(
            button(var0, var1, text(var1, "search", "Search"), NamedTextColor.WHITE, var8x -> searchInput(var0, var1, var3, var7, var8, var9, var11, var14))
         );
         var20.add(button(var0, var1, text(var1, "clear-search", "Clear Search"), NamedTextColor.WHITE, var1x -> var13.run()));
         var20.add(button(var0, var1, text(var1, "back", "Back"), NamedTextColor.WHITE, var1x -> var14.run()));

         for (Material var22 : var5) {
            var20.add(itemButton(var0, var1, var22, (String)var6.apply(var22), var2x -> var12.accept(var22)));
         }

         ArrayList var25 = new ArrayList();
         if (var5.isEmpty()) {
            var25.add(DialogBody.plainMessage(component(text(var1, "no-items-found", "No items found."), NamedTextColor.WHITE)));
         }

         DialogBase var28 = DialogBase.builder(component(text(var1, "select-title", "Select Item"), NamedTextColor.WHITE))
            .body(var25)
            .pause(false)
            .canCloseWithEscape(true)
            .afterAction(DialogAfterAction.NONE)
            .build();
         int var23 = dialogInt(var1, "item-columns", 4, 1, 6);
         var0.showDialog(
            Dialog.create(
               var3x -> ((io.papermc.paper.registry.data.dialog.DialogRegistryEntry.Builder)var3x.empty())
                  .base(var28)
                  .type(DialogType.multiAction(var20).columns(var23).build())
            )
         );
      }
   }

   static void searchInput(
      Player var0, YamlConfiguration var1, String var2, List<String> var3, SearchSignGui var4, String var5, Consumer<String> var6, Runnable var7
   ) {
      if (!DialogClientSupport.supportsNativeDialogs(var0)) {
         var4.open(var0, var2, var3, var5, var6, var7);
      } else {
         input(var0, var1, "search-title", "Search", new ItemStack(Material.OAK_SIGN), "search-label", "Search", var2, "search-action", "Search", var6, var7);
      }
   }

   static void input(
      Player var0,
      YamlConfiguration var1,
      String var2,
      String var3,
      ItemStack var4,
      String var5,
      String var6,
      String var7,
      String var8,
      String var9,
      Consumer<String> var10,
      Runnable var11
   ) {
      if (!DialogClientSupport.supportsNativeDialogs(var0)) {
         List var16 = List.of(new DialogInventoryFallback.Input("value", component(text(var1, var5, var6), NamedTextColor.WHITE), var7, 80));
         List var17 = List.of(
            DialogInventoryFallback.Button.input(
               Material.LIME_DYE,
               component(text(var1, var8, var9), NamedTextColor.GREEN),
               List.of(),
               var16,
               (var1x, var2x) -> var10.accept(var2x.get("value")),
               var11
            ),
            DialogInventoryFallback.Button.action(
               Material.BARRIER, component(text(var1, "cancel", "Cancel"), NamedTextColor.RED), List.of(), (var1x, var2x) -> var11.run()
            )
         );
         DialogInventoryFallback.forPlayer(var0)
            .open(
               var0,
               component(text(var1, var2, var3), NamedTextColor.WHITE),
               List.of(component(text(var1, var5, var6), NamedTextColor.GRAY), component("Current: " + var7, NamedTextColor.GRAY)),
               var17,
               var1,
               "input-" + var2.replace("-title", "")
            );
      } else {
         int var12 = dialogInt(var1, "input-width", 200, 80, 500);
         int var13 = dialogInt(var1, "input-max-length", 80, 1, 256);
         DialogBase var14 = DialogBase.builder(component(text(var1, var2, var3), NamedTextColor.WHITE))
            .body(List.of(DialogBody.item(var4).showTooltip(false).showDecorations(false).width(16).height(16).build()))
            .inputs(
               List.of(
                  DialogInput.text("value", component(text(var1, var5, var6), NamedTextColor.WHITE))
                     .labelVisible(true)
                     .width(var12)
                     .maxLength(var13)
                     .initial(var7)
                     .build()
               )
            )
            .pause(false)
            .canCloseWithEscape(true)
            .afterAction(DialogAfterAction.NONE)
            .build();
         int var15 = dialogInt(var1, "input-columns", 2, 1, 4);
         var0.showDialog(
            Dialog.create(
               var8x -> ((io.papermc.paper.registry.data.dialog.DialogRegistryEntry.Builder)var8x.empty())
                  .base(var14)
                  .type(
                     DialogType.multiAction(
                           List.of(
                              button(var0, var1, text(var1, "cancel", "Cancel"), NamedTextColor.RED, var1xx -> var11.run()),
                              button(var0, var1, text(var1, var8, var9), NamedTextColor.GREEN, var1xx -> var10.accept(var1xx.getText("value")))
                           )
                        )
                        .columns(var15)
                        .build()
                  )
            )
         );
      }
   }

   static void enchantments(
      Player var0,
      YamlConfiguration var1,
      ItemStack var2,
      String var3,
      List<Enchantment> var4,
      Map<Enchantment, Integer> var5,
      int var6,
      String notice,
      BiConsumer<Enchantment, Integer> var7,
      Consumer<Integer> var8,
      Runnable var9,
      Runnable var10,
      Consumer<Map<Enchantment, Integer>> var11
   ) {
      boolean nativeDialog = DialogClientSupport.supportsNativeDialogs(var0);
      String var17 = text(var1, "enchantments-title", "Choose Enchantments");

      if (!nativeDialog) {
         ArrayList<DialogInventoryFallback.Button> var20 = new ArrayList<>();
         Map<Enchantment, List<Integer>> var21 = legacyEnchantmentSlots(var4);
         var20.add(DialogInventoryFallback.Button.displayAt(0, var2.getType(), selectedEnchantLore(var5)));

         for (Enchantment var22 : var4) {
            List<Integer> var23 = var21.getOrDefault(var22, List.of());
            for (int var24 = 1; var24 <= var22.getMaxLevel(); var24++) {
               int var25 = var24;
               boolean var26 = Integer.valueOf(var24).equals(var5.get(var22));
               boolean var27 = var5.keySet().stream()
                  .anyMatch(var28 -> !var28.equals(var22) && (var22.conflictsWith(var28) || var28.conflictsWith(var22)));
               ArrayList<Component> var29 = new ArrayList<>();
               var29.add(legacyComponent(
                  (var22.isCursed() ? "&c" : "&7") + enchantmentName(var22) + " " + roman(var24),
                  var22.isCursed() ? NamedTextColor.RED : NamedTextColor.GRAY
               ));
               if (var26) {
                  var29.add(legacyComponent(text(var1, "enchantment-selected-label", "Selected"), NamedTextColor.GREEN));
               } else if (var27) {
                  var29.add(legacyComponent(text(var1, "enchantment-conflict-message", "Cannot add this enchantment"), NamedTextColor.RED));
               } else {
                  var29.add(legacyComponent(text(var1, "enchantment-option-tooltip", "Click to select"), NamedTextColor.GRAY));
               }

               int var30 = var23.get(var24 - 1);
               var20.add(
                  DialogInventoryFallback.Button.actionAt(
                     var30,
                     Material.ENCHANTED_BOOK,
                     legacyComponent("Enchanted Book", NamedTextColor.YELLOW),
                     var29,
                     (var31, var32) -> var7.accept(var22, var25),
                     true
                  )
               );
            }
         }

         var20.add(
            DialogInventoryFallback.Button.actionAt(
               46,
               Material.RED_STAINED_GLASS_PANE,
               legacyComponent(text(var1, "back-to-items", "Back to Items"), NamedTextColor.WHITE),
               List.of(),
               (var21x, var22x) -> var9.run()
            )
         );
         var20.add(
            DialogInventoryFallback.Button.actionAt(
               52,
               Material.LIME_STAINED_GLASS_PANE,
               legacyComponent(text(var1, "skip-enchantments", "Skip Enchantments"), NamedTextColor.GREEN),
               List.of(),
               (var21x, var22x) -> var10.run()
            )
         );
         var20.add(
            DialogInventoryFallback.Button.actionAt(
               53,
               Material.ARROW,
               legacyComponent(text(var1, "continue-enchantments", "Continue"), NamedTextColor.WHITE),
               List.of(),
               (var21x, var22x) -> var11.accept(Map.copyOf(var5))
            )
         );

         DialogInventoryFallback.forPlayer(var0)
            .open(
               var0,
               legacyComponent(text(var1, "legacy-enchantments-title", "Pick Enchantments"), NamedTextColor.WHITE),
               List.of(),
               var20,
               var1,
               "enchantments"
            );
      } else {
         ArrayList<ActionButton> var20 = new ArrayList<>();
         int labelWidth = dialogInt(var1, "enchantment-label-width", 220, 100, 300);
         int levelWidth = dialogInt(var1, "enchantment-level-width", 55, 30, 100);
         int maxLevel = var4.stream().mapToInt(Enchantment::getMaxLevel).max().orElse(1);
         int columns = maxLevel + 1;
         for (Enchantment enchantment : var4) {
            String enchantmentLabel = enchantmentName(enchantment);
            if (enchantment.getMaxLevel() > 1) {
               enchantmentLabel += " I";
            }
            var20.add(
               actionButton(
                  var0,
                  component(enchantmentLabel, enchantment.isCursed() ? NamedTextColor.RED : NamedTextColor.GRAY),
                  component(enchantmentLabel, NamedTextColor.GRAY),
                  labelWidth,
                  ignored -> {}
               )
            );
            for (int level = 1; level <= maxLevel; level++) {
               if (level > enchantment.getMaxLevel()) {
                  var20.add(actionButton(var0, Component.empty(), null, 1, ignored -> {}));
                  continue;
               }

               boolean selected = Integer.valueOf(level).equals(var5.get(enchantment));
               boolean conflicts = var5.keySet().stream()
                  .anyMatch(other -> !other.equals(enchantment) && (enchantment.conflictsWith(other) || other.conflictsWith(enchantment)));
               int selectedLevel = level;
               Component tooltip = component(enchantmentName(enchantment) + " " + roman(level), NamedTextColor.WHITE);
               if (conflicts) {
                  tooltip = tooltip.append(Component.newline())
                     .append(component(text(var1, "enchantment-conflict-tooltip", "Conflicts with selected enchantment"), NamedTextColor.RED));
               }
               var20.add(
                  actionButton(
                     var0,
                     component((selected ? "&a" : conflicts ? "&c" : "&f") + roman(level), NamedTextColor.WHITE),
                     tooltip,
                     levelWidth,
                     ignored -> var7.accept(enchantment, selectedLevel)
                  )
               );
            }
         }

         int footerWidth = dialogInt(var1, "enchantment-footer-button-width", 160, 50, 300);
         var20.add(button(var0, text(var1, "back-to-items", "Back to Items"), NamedTextColor.WHITE, footerWidth, ignored -> var9.run()));
         var20.add(button(var0, text(var1, "skip-enchantments", "Skip Enchantments"), NamedTextColor.YELLOW, footerWidth, ignored -> var10.run()));
         ActionButton continueButton = button(
            var0,
            text(var1, "continue-enchantments", "Continue"),
            NamedTextColor.GREEN,
            footerWidth,
            ignored -> var11.accept(Map.copyOf(var5))
         );

         DialogBase var26 = DialogBase.builder(component(var17, NamedTextColor.WHITE))
            .body(
               nativeDialogBody(var2, notice)
            )
            .pause(false)
            .canCloseWithEscape(true)
            .afterAction(DialogAfterAction.NONE)
            .build();
         var0.showDialog(
            Dialog.create(
               var28 -> ((io.papermc.paper.registry.data.dialog.DialogRegistryEntry.Builder)var28.empty())
                  .base(var26)
                  .type(DialogType.multiAction(var20, continueButton, columns))
            )
         );
      }
   }

   private static List<Component> selectedEnchantLore(Map<Enchantment, Integer> selected) {
      return selected.entrySet()
         .stream()
         .sorted((first, second) -> enchantmentName(first.getKey()).compareToIgnoreCase(enchantmentName(second.getKey())))
         .map(entry -> legacyComponent(enchantmentName(entry.getKey()) + " " + roman(entry.getValue()), NamedTextColor.GRAY))
         .toList();
   }

   private static Map<Enchantment, List<Integer>> legacyEnchantmentSlots(List<Enchantment> enchantments) {
      Map<Enchantment, List<Integer>> slots = new HashMap<>();
      Set<Integer> used = new HashSet<>();
      List<Enchantment> special = enchantments.stream()
         .filter(enchantment -> enchantment.isCursed()
            || enchantment.getKey().getKey().equals("unbreaking")
            || enchantment.getKey().getKey().equals("mending"))
         .toList();
      List<Enchantment> regular = enchantments.stream().filter(enchantment -> !special.contains(enchantment)).toList();

      if (regular.isEmpty()) {
         int curseIndex = 0;
         for (Enchantment enchantment : special) {
            List<Integer> preferred = switch (enchantment.getKey().getKey()) {
               case "unbreaking" -> List.of(18, 27, 36);
               case "mending" -> List.of(19);
               default -> enchantment.isCursed() ? List.of(3 + 9 * curseIndex++) : List.of();
            };
            slots.put(enchantment, reserveLegacySlots(preferred, enchantment.getMaxLevel(), used));
         }
      } else {
         List<Integer> specialSlots = List.of(18, 19, 27, 28, 36, 37, 20, 29, 38);
         int specialIndex = 0;
         for (Enchantment enchantment : special) {
            List<Integer> preferred = new ArrayList<>();
            while (specialIndex < specialSlots.size() && preferred.size() < enchantment.getMaxLevel()) {
               preferred.add(specialSlots.get(specialIndex++));
            }
            slots.put(enchantment, reserveLegacySlots(preferred, enchantment.getMaxLevel(), used));
         }

         List<Enchantment> highLevel = regular.stream().filter(enchantment -> enchantment.getMaxLevel() >= 4).toList();
         List<Enchantment> lowerLevel = regular.stream().filter(enchantment -> enchantment.getMaxLevel() < 4).toList();
         int column = 3;
         for (Enchantment enchantment : highLevel) {
            List<Integer> preferred = new ArrayList<>();
            for (int level = 0; level < enchantment.getMaxLevel(); level++) {
               preferred.add(level * 9 + column);
            }
            slots.put(enchantment, reserveLegacySlots(preferred, enchantment.getMaxLevel(), used));
            column++;
         }

         List<Integer> lowerSlots = List.of(39, 40, 41, 42, 43, 44, 30, 31, 32, 33, 34, 35);
         int lowerIndex = 0;
         for (Enchantment enchantment : lowerLevel) {
            List<Integer> preferred = new ArrayList<>();
            while (lowerIndex < lowerSlots.size() && preferred.size() < enchantment.getMaxLevel()) {
               preferred.add(lowerSlots.get(lowerIndex++));
            }
            slots.put(enchantment, reserveLegacySlots(preferred, enchantment.getMaxLevel(), used));
         }
      }

      return slots;
   }

   private static List<Integer> reserveLegacySlots(List<Integer> preferred, int count, Set<Integer> used) {
      ArrayList<Integer> reserved = new ArrayList<>(count);
      for (int slot : preferred) {
         if (reserved.size() < count && slot >= 3 && slot < 45 && used.add(slot)) {
            reserved.add(slot);
         }
      }

      for (int slot = 3; reserved.size() < count && slot < 45; slot++) {
         if (used.add(slot)) {
            reserved.add(slot);
         }
      }

      if (reserved.size() != count) {
         throw new IllegalStateException("The legacy enchantment menu does not have enough slots.");
      }

      return List.copyOf(reserved);
   }

   private static List<DialogBody> nativeDialogBody(ItemStack item, String notice) {
      ArrayList<DialogBody> body = new ArrayList<>();
      if (notice != null && !notice.isBlank()) {
         body.add(DialogBody.plainMessage(component(notice, NamedTextColor.RED)));
      }
      body.add(DialogBody.item(item).showTooltip(true).showDecorations(false).width(16).height(16).build());
      return List.copyOf(body);
   }

   static String enchantmentName(Enchantment var0) {
      String[] var1 = var0.getKey().getKey().replace('_', ' ').split(" ");
      StringBuilder var2 = new StringBuilder();
      for (String var4 : var1) {
         if (var2.length() > 0) {
            var2.append(' ');
         }
         var2.append(var4.equalsIgnoreCase("of") ? "of" : var4.substring(0, 1).toUpperCase(Locale.ROOT) + var4.substring(1));
      }
      return var2.toString();
   }

   static String enchantmentSummary(Map<Enchantment, Integer> var0) {
      return var0.entrySet()
         .stream()
         .map(var0x -> enchantmentName(var0x.getKey()) + " " + roman(var0x.getValue()))
         .sorted(String.CASE_INSENSITIVE_ORDER)
         .reduce((var0x, var1x) -> var0x + ", " + var1x)
         .orElse("");
   }

   static String roman(int var0) {
      String[] var1 = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
      return var0 >= 1 && var0 < var1.length ? var1[var0] : Integer.toString(var0);
   }

   static void review(
      Player var0,
      YamlConfiguration var1,
      ItemStack var2,
      String var3,
      String var4,
      String var5,
      String var6,
      boolean var7,
      UUID var8,
      Runnable var9,
      Runnable var10,
      Runnable var11,
      Runnable var12,
      Runnable var13
   ) {
      if (!DialogClientSupport.supportsNativeDialogs(var0)) {
         ArrayList var24 = new ArrayList();
         if (var7) {
            var24.add(component(text(var1, "insufficient-funds", "You don't have enough money to place this order"), NamedTextColor.RED));
         }

         var24.add(component(text(var1, "item-prefix", "Item: ") + var3, NamedTextColor.WHITE));
         var24.add(component(text(var1, "amount-prefix", "Amount: ") + var4, NamedTextColor.WHITE));
         var24.add(
            component(
               text(var1, "price-prefix", "Price: ") + text(var1, "currency-symbol", "$ ") + var5 + text(var1, "each-suffix", " each"), NamedTextColor.WHITE
            )
         );
         var24.add(component(text(var1, "total-prefix", "Total: ") + text(var1, "currency-symbol", "$ ") + var6, NamedTextColor.WHITE));
         List var25 = List.of(
            DialogInventoryFallback.Button.action(
               Material.BARRIER, component(text(var1, "cancel", "Cancel"), NamedTextColor.RED), List.of(), (var1x, var2x) -> var9.run()
            ),
            DialogInventoryFallback.Button.action(
               Material.ITEM_FRAME, component(text(var1, "change-item", "Change Item"), NamedTextColor.WHITE), List.of(), (var1x, var2x) -> var10.run()
            ),
            DialogInventoryFallback.Button.action(
               Material.PAPER, component(text(var1, "change-amount", "Change Amount"), NamedTextColor.WHITE), List.of(), (var1x, var2x) -> var11.run()
            ),
            DialogInventoryFallback.Button.action(
               Material.GOLD_INGOT, component(text(var1, "change-price", "Change Price"), NamedTextColor.WHITE), List.of(), (var1x, var2x) -> var12.run()
            ),
            DialogInventoryFallback.Button.action(
               Material.LIME_DYE, component(text(var1, "create-order", "Create Order"), NamedTextColor.GREEN), List.of(), (var1x, var2x) -> var13.run()
            )
         );
         DialogInventoryFallback.forPlayer(var0)
            .open(
               var0,
               component(text(var1, "review-title", "Review Order") + (var7 ? text(var1, "warning-suffix", "  ⚠") : ""), NamedTextColor.WHITE),
               var24,
               var25,
               var1,
               "review"
            );
      } else {
         ArrayList var14 = new ArrayList();
         int var15 = dialogInt(var1, "review-message-width", 420, 120, 1000);
         if (var7) {
            var14.add(
               DialogBody.plainMessage(
                  component(text(var1, "insufficient-funds", "You don't have enough money to place this order"), NamedTextColor.RED), var15
               )
            );
         }

         ClickEvent var16 = ClickEvent.runCommand("/order editdraft " + var8);
         Component var17 = OrderItemIcons.icon(var2.getType())
            .clickEvent(var16)
            .hoverEvent(
               HoverEvent.showText(
                  component(
                     text(var1, "item-tooltip-title", "&aItem")
                        + "\n"
                        + text(var1, "item-tooltip-instruction", "&fClick to choose item")
                        + "\n"
                        + text(var1, "item-tooltip-item", "&7({item})").replace("{item}", var3),
                     NamedTextColor.WHITE
                  )
               )
            );
         Component var18 = component(text(var1, "item-prefix", "Item: "), NamedTextColor.GRAY)
            .append(component(var3, NamedTextColor.WHITE))
            .clickEvent(var16)
            .hoverEvent(HoverEvent.showText(component(text(var1, "change-item-tooltip", "Click to change item"), NamedTextColor.WHITE)));
         var14.add(DialogBody.plainMessage(var17));
         var14.add(DialogBody.plainMessage(var18));
         var14.add(
            DialogBody.plainMessage(component(text(var1, "amount-prefix", "Amount: "), NamedTextColor.GRAY).append(component(var4, NamedTextColor.WHITE)))
         );
         var14.add(
            DialogBody.plainMessage(
               component(text(var1, "price-prefix", "Price: "), NamedTextColor.GRAY)
                  .append(component(text(var1, "currency-symbol", "$ "), NamedTextColor.GREEN))
                  .append(component(text(var1, "each-suffix", "{price} each").replace("{price}", var5), NamedTextColor.WHITE))
            )
         );
         var14.add(
            DialogBody.plainMessage(
               component(text(var1, "total-prefix", "Total: "), NamedTextColor.GRAY)
                  .append(component(text(var1, "currency-symbol", "$ "), NamedTextColor.GREEN))
                  .append(component(var6, NamedTextColor.WHITE))
            )
         );
         DialogBase var19 = DialogBase.builder(
               component(text(var1, "review-title", "Review Order") + (var7 ? text(var1, "warning-suffix", "  ⚠") : ""), NamedTextColor.WHITE)
            )
            .body(var14)
            .pause(false)
            .canCloseWithEscape(true)
            .afterAction(DialogAfterAction.NONE)
            .build();
         int var20 = dialogInt(var1, "review-button-width", 130, 80, 300);
         int var21 = dialogInt(var1, "review-confirm-width", 150, 80, 300);
         List var22 = List.of(
            button(var0, text(var1, "cancel", "Cancel"), NamedTextColor.RED, var20, var1x -> var9.run()),
            button(var0, text(var1, "change-item", "Change Item"), NamedTextColor.WHITE, var20, var1x -> var10.run()),
            button(var0, text(var1, "change-amount", "Change Amount"), NamedTextColor.WHITE, var20, var1x -> var11.run()),
            button(var0, text(var1, "change-price", "Change Price"), NamedTextColor.WHITE, var20, var1x -> var12.run()),
            button(var0, text(var1, "create-order", "Create Order"), NamedTextColor.GREEN, var21, var1x -> var13.run())
         );
         int var23 = dialogInt(var1, "review-columns", 2, 1, 4);
         var0.showDialog(
            Dialog.create(
               var3x -> ((io.papermc.paper.registry.data.dialog.DialogRegistryEntry.Builder)var3x.empty())
                  .base(var19)
                  .type(DialogType.multiAction(var22).columns(var23).build())
            )
         );
      }
   }
}
