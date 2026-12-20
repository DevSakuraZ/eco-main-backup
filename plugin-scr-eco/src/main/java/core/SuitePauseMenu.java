import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction;
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry.Builder;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.function.Consumer;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickCallback.Options;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

final class SuitePauseMenu {
   private static final String PACK_NAME = "SakuraZSuiteSettings";
   private static final String DIALOG_ID = "sakurazsuite:ice_main_menu";
   private static final List<String> BUTTONS = List.of(
      "homes", "rtp", "auction", "rtp-queue", "friends", "orders", "shard-shop", "sell", "pay", "teleport", "stats", "leaderboards", "settings"
   );
   private static final List<String> SETTINGS_CATEGORIES = List.of("chat", "notifications", "pvp", "visuals", "privacy", "scoreboard", "general");
   private static final String PACK_META = "{\n  \"pack\": {\n    \"description\": \"SakuraMainEconomy pause menu\",\n    \"min_format\": [94, 1],\n    \"max_format\": [107, 1]\n  }\n}\n";

   private SuitePauseMenu() {
   }

   static void install(SakuraZSuite var0, YamlConfiguration var1) throws IOException {
      String var2 = requiredText(var1, "pause-menu.button-title");
      Path var3 = worldPath(var0);
      Path var4 = var3.resolve("datapacks").resolve("SakuraZSuiteSettings");
      Path var5 = var4.resolve("data/sakurazsuite/dialog/ice_main_menu.json");
      Path var6 = var4.resolve("data/minecraft/tags/dialog/pause_screen_additions.json");
      Files.createDirectories(var5.getParent());
      Files.createDirectories(var6.getParent());
      Files.writeString(
         var4.resolve("pack.mcmeta"),
         "{\n  \"pack\": {\n    \"description\": \"SakuraMainEconomy pause menu\",\n    \"min_format\": [94, 1],\n    \"max_format\": [107, 1]\n  }\n}\n",
         StandardCharsets.UTF_8
      );
      Files.writeString(var5, dialogJson(var1, var2), StandardCharsets.UTF_8);
      Files.writeString(var6, "{\n  \"values\": [\"%s\"]\n}\n".formatted("sakurazsuite:ice_main_menu"), StandardCharsets.UTF_8);
      var0.getLogger().info("Installed pause-menu dialog '" + var2 + "' in " + var3.getFileName());
   }

   static void showMainMenu(SakuraZSuite var0, Player var1) {
      YamlConfiguration var2 = var0.settingsConfig();
      if (var2 == null) {
         throw new IllegalStateException("Settings configuration is not available.");
      }

      ArrayList var3 = new ArrayList();

      for (String var5 : BUTTONS) {
         String var6 = requiredText(var2, "pause-menu.buttons." + var5);
         String var7 = configuredCommand(var2, var5);
         var3.add(ActionButton.builder(Component.text(var6)).width(150).action(DialogAction.customClick((var3x, var4) -> {
            if (var4 instanceof Player var5x && var5x.getUniqueId().equals(var1.getUniqueId()) && var7 != null) {
               var0.getServer().getScheduler().runTask(var0, () -> {
                  if (var0.isEnabled() && var5x.isOnline()) {
                     var5x.performCommand(var7.substring(1));
                  }
               });
            }
         }, (Options)Options.builder().uses(Integer.MAX_VALUE).lifetime(Duration.ofMinutes(30L)).build())).build());
      }

      DialogBase var8 = DialogBase.builder(Component.text(requiredText(var2, "pause-menu.dialog-title")))
         .pause(false)
         .canCloseWithEscape(true)
         .afterAction(DialogAfterAction.NONE)
         .build();
      var1.showDialog(Dialog.create(var2x -> ((Builder)var2x.empty()).base(var8).type(DialogType.multiAction(var3).columns(2).build())));
   }

   static void showSettings(SakuraZSuite var0, Player var1) {
      YamlConfiguration var2 = var0.settingsConfig();
      if (var2 == null) {
         throw new IllegalStateException("Settings configuration is not available.");
      }

      if (!DialogClientSupport.supportsNativeDialogs(var0, var1)) {
         showLegacySettings(var0, var1, var2);
      } else {
         Component var3 = configuredText(var2, "settings-dialog.title", "Settings");
         Component var4 = configuredText(var2, "settings-dialog.description", "Choose a category to change your Economy SMP Settings");
         int var5 = var2.getInt("settings-dialog.columns", 2);
         int var6 = var2.getInt("settings-dialog.button-width", 220);
         int var7 = var2.getInt("settings-dialog.description-width", 350);
         if (var5 >= 1 && var5 <= 5 && var6 >= 1 && var6 <= 1024 && var7 >= 1 && var7 <= 1024) {
            ArrayList var8 = new ArrayList();

            for (String var10 : SETTINGS_CATEGORIES) {
               var8.add(settingsActionButton(var0, var1, settingsLabel(var2, var10, true), var6, var2x -> showSettingsPage(var0, var2x, var10)));
            }

            var8.add(settingsActionButton(var0, var1, settingsLabel(var2, "back", true), var6, var1x -> showMainMenu(var0, var1x)));
            DialogBase var11 = DialogBase.builder(var3)
               .body(List.of(DialogBody.plainMessage(var4, var7)))
               .pause(false)
               .canCloseWithEscape(true)
               .afterAction(DialogAfterAction.NONE)
               .build();
            var1.showDialog(Dialog.create(var3x -> ((Builder)var3x.empty()).base(var11).type(DialogType.multiAction(var8).columns(var5).build())));
         } else {
            throw new IllegalArgumentException("Invalid Settings dialog layout configuration.");
         }
      }
   }

   private static void showLegacySettings(SakuraZSuite var0, Player var1, YamlConfiguration var2) {
      String var3 = "SETTINGS-MENU";
      ConfigurationSection var4 = var2.getConfigurationSection(var3 + ".BUTTONS");
      if (var4 != null && !var4.getKeys(false).isEmpty()) {
         int var5 = var2.getInt(var3 + ".SIZE", 54);
         if (var5 >= 9 && var5 <= 54 && var5 % 9 == 0) {
            Component var6 = configuredText(var2, var3 + ".TITLE", "Settings");
            ArrayList var7 = new ArrayList();
            ArrayList var8 = new ArrayList();
            YamlConfiguration var9 = new YamlConfiguration();
            String var10 = "legacy-gui.screens.settings-menu";
            var9.set(var10 + ".gui-title", var2.getString(var3 + ".TITLE", "Settings"));
            var9.set(var10 + ".size-gui", var5);
            var9.set(var10 + ".body.enabled", false);
            var9.set(var10 + ".filler.enabled", false);
            int var11 = 0;

            for (String var13 : var4.getKeys(false)) {
               String var14 = var3 + ".BUTTONS." + var13;
               if (var2.getBoolean(var14 + ".ENABLED", true)) {
                  String var15 = requiredText(var2, var14 + ".SETTING");
                  int var16 = var15.indexOf(46);
                  if (var16 > 0 && var16 != var15.length() - 1) {
                     String var17 = var15.substring(0, var16);
                     String var18 = var15.substring(var16 + 1);
                     if (!SETTINGS_CATEGORIES.contains(var17)) {
                        throw new IllegalArgumentException("Unknown Settings category at " + var14 + ".SETTING.");
                     }

                     String var19 = "settings-dialog.pages." + var17 + ".settings." + var18;
                     if (!var2.isConfigurationSection(var19)) {
                        throw new IllegalArgumentException("Unknown Settings entry at " + var14 + ".SETTING.");
                     }

                     List var20 = configuredOptions(var2, var19);
                     String var21 = var2.getString(var19 + ".default");
                     String var22 = currentSetting(var0, var1, var17, var18, var19, var20);
                     String var23 = settingValueLabel(var2, var22);
                     String var24 = var2.getString(var14 + ".DISPLAY-NAME", var2.getString(var19 + ".label", var18)).replace("{status}", var23);
                     List var25 = var2.getStringList(var14 + ".LORE");
                     if (var25.isEmpty()) {
                        var25 = List.of("&7Currently: {status}");
                     }

                     List var26 = DialogInventoryFallback.lore(var25.stream().map(var1x -> var1x.replace("{status}", var23)).toList());
                     Material var27 = configuredMaterial(var2, var19 + ".material", Material.PAPER);
                     Material var28 = configuredMaterial(var2, var14 + ".MATERIAL", var27);
                     String var29 = var14 + ".SLOT";
                     if (var2.contains(var29) && !var2.isInt(var29)) {
                        throw new IllegalArgumentException("Settings button slot must be an integer at " + var29 + ".");
                     }

                     int var30 = var2.getInt(var29, var11);
                     if (var30 >= 0 && var30 < var5) {
                        var8.add(var30);
                        var9.set(var10 + ".items." + var11 + ".slot", var30);
                        var7.add(DialogInventoryFallback.Button.action(var28, DialogInventoryFallback.text(var24), var26, (var5x, var6x) -> {
                           playLegacySettingsClick(var0, var5x);
                           cycleSetting(var0, var5x, var17, var18, var20, var21);
                        }));
                        var11++;
                        continue;
                     }

                     throw new IllegalArgumentException("Settings button slot at " + var29 + " must be between 0 and " + (var5 - 1) + ".");
                  }

                  throw new IllegalArgumentException("Invalid Settings reference at " + var14 + ".SETTING.");
               }
            }

            if (var7.size() > var5 - 2) {
               throw new IllegalArgumentException("All legacy Settings buttons must fit on one page.");
            }

            int var31 = -1;
            int var32 = -1;

            for (int var33 = 0; var33 < var5 && (var31 < 0 || var32 < 0); var33++) {
               if (!var8.contains(var33)) {
                  if (var31 < 0) {
                     var31 = var33;
                  } else {
                     var32 = var33;
                  }
               }
            }

            if (var32 < 0) {
               throw new IllegalArgumentException("Legacy Settings menu needs two unused slots for inventory controls.");
            }

            var9.set(var10 + ".previous.slot", var31);
            var9.set(var10 + ".next.slot", var32);
            ArrayList var34 = new ArrayList();

            for (int var35 = 0; var35 < var5; var35++) {
               if (var35 != var31 && var35 != var32) {
                  var34.add(var35);
               }
            }

            var9.set(var10 + ".content-slots", var34);
            DialogInventoryFallback.forPlugin(var0).open(var1, var6, List.of(), var7, var9, "settings-menu");
         } else {
            throw new IllegalArgumentException("Invalid legacy Settings menu size: " + var5);
         }
      } else {
         throw new IllegalArgumentException("No legacy Settings buttons are configured.");
      }
   }

   private static void showSettingsPage(SakuraZSuite var0, Player var1, String var2) {
      YamlConfiguration var3 = var0.settingsConfig();
      if (var3 == null) {
         throw new IllegalStateException("Settings configuration is not available.");
      }

      String var4 = "settings-dialog.pages." + var2;
      ConfigurationSection var5 = var3.getConfigurationSection(var4 + ".settings");
      if (var5 != null && !var5.getKeys(false).isEmpty()) {
         String var6 = requiredText(var3, "settings-dialog.categories." + var2 + ".label");
         Component var7 = configuredText(var3, var4 + ".title", var6);
         String var8 = var3.getString(var4 + ".description", "");
         List var9 = var8.isBlank() ? List.of() : List.of(configuredText(var3, var4 + ".description", var8));
         int var10 = var3.getInt(var4 + ".columns", 1);
         int var11 = var3.getInt(var4 + ".button-width", var3.getInt("settings-dialog.button-width", 220));
         int var12 = var3.getInt(var4 + ".description-width", var3.getInt("settings-dialog.description-width", 350));
         if (var10 >= 1 && var10 <= 5 && var11 >= 1 && var11 <= 1024 && var12 >= 1 && var12 <= 1024) {
            ArrayList var13 = new ArrayList(var5.getKeys(false));
            if (!DialogClientSupport.supportsNativeDialogs(var0, var1)) {
               ArrayList var19 = new ArrayList();

               for (String var22 : var13) {
                  String var23 = var4 + ".settings." + var22;
                  List var24 = configuredOptions(var3, var23);
                  var19.add(
                     DialogInventoryFallback.Button.action(
                        configuredMaterial(var3, var23 + ".material", Material.PAPER),
                        settingLabel(var3, var23, currentSetting(var0, var1, var2, var22, var23, var24)),
                        List.of(),
                        (var6x, var7x) -> {
                           playLegacySettingsClick(var0, var6x);
                           cycleSetting(var0, var6x, var2, var22, var24, var3.getString(var23 + ".default"));
                        }
                     )
                  );
               }

               var19.add(
                  DialogInventoryFallback.Button.action(
                     configuredMaterial(var3, "settings-dialog.back.material", Material.ARROW),
                     settingsLabel(var3, "back", false),
                     List.of(),
                     (var1x, var2x) -> {
                        playLegacySettingsClick(var0, var1x);
                        showSettings(var0, var1x);
                     }
                  )
               );
               DialogInventoryFallback.forPlugin(var0).open(var1, var7, var9, var19);
            } else {
               ArrayList var14 = new ArrayList();

               for (String var16 : var13) {
                  String var17 = var4 + ".settings." + var16;
                  List var18 = configuredOptions(var3, var17);
                  var14.add(
                     settingsActionButton(
                        var0,
                        var1,
                        settingLabel(var3, var17, currentSetting(var0, var1, var2, var16, var17, var18)),
                        var11,
                        var6x -> cycleSetting(var0, var6x, var2, var16, var18, var3.getString(var17 + ".default"))
                     )
                  );
               }

               var14.add(settingsActionButton(var0, var1, settingsLabel(var3, "back", true), var11, var1x -> showSettings(var0, var1x)));
               DialogBase var20 = DialogBase.builder(var7)
                  .body(var9.isEmpty() ? List.of() : List.of(DialogBody.plainMessage((Component)var9.get(0), var12)))
                  .pause(false)
                  .canCloseWithEscape(true)
                  .afterAction(DialogAfterAction.NONE)
                  .build();
               var1.showDialog(Dialog.create(var3x -> ((Builder)var3x.empty()).base(var20).type(DialogType.multiAction(var14).columns(var10).build())));
            }
         } else {
            throw new IllegalArgumentException("Invalid Settings page layout configuration for " + var2 + ".");
         }
      } else {
         throw new IllegalArgumentException("No Settings entries are configured for category " + var2 + ".");
      }
   }

   private static ActionButton settingsActionButton(SakuraZSuite var0, Player var1, Component var2, int var3, Consumer<Player> var4) {
      return ActionButton.builder(var2).width(var3).action(DialogAction.customClick((var3x, var4x) -> {
         if (var4x instanceof Player var5 && var5.getUniqueId().equals(var1.getUniqueId())) {
            var0.getServer().getScheduler().runTask(var0, () -> {
               if (var0.isEnabled() && var5.isOnline()) {
                  var4.accept(var5);
               }
            });
         }
      }, (Options)Options.builder().uses(Integer.MAX_VALUE).lifetime(Duration.ofMinutes(30L)).build())).build();
   }

   private static void playLegacySettingsClick(SakuraZSuite var0, Player var1) {
      YamlConfiguration var2 = Objects.requireNonNull(var0.settingsConfig(), "Settings configuration is not available.");
      String var3 = "sounds.click";
      if (var2.getBoolean(var3 + ".enabled", true)) {
         String var4 = var2.getString(var3 + ".sound", "ui.button.click");
         if (var4 != null && !var4.isBlank()) {
            float var5 = (float)var2.getDouble(var3 + ".volume", 0.8);
            float var6 = (float)var2.getDouble(var3 + ".pitch", 1.0);
            if (Float.isFinite(var5) && !(var5 < 0.0F) && Float.isFinite(var6) && !(var6 <= 0.0F)) {
               try {
                  var1.playSound(var1.getLocation(), var4, var5, var6);
               } catch (IllegalArgumentException var8) {
                  var0.getLogger().warning("Cannot play Settings click sound: " + var4);
               }
            } else {
               var0.getLogger().warning("Invalid Settings click sound settings.");
            }
         }
      }
   }

   private static List<String> configuredOptions(YamlConfiguration var0, String var1) {
      List var2 = var0.getStringList(var1 + ".options");
      String var3 = var0.getString(var1 + ".default");
      if (!var2.isEmpty() && var3 != null && var2.contains(var3)) {
         return var2;
      } else {
         throw new IllegalArgumentException("Invalid Settings options or default at " + var1 + ".");
      }
   }

   private static String currentSetting(SakuraZSuite var0, Player var1, String var2, String var3, String var4, List<String> var5) {
      String var6 = Objects.requireNonNull(configuredSettingDefault(var0.settingsConfig(), var4));
      String var7 = var0.managesSettingsPreference(var2, var3)
         ? var0.managedSettingsPreference(var1.getUniqueId(), var2, var3)
         : var0.playerSetting(var1.getUniqueId(), var0.settingStorageKey(var2, var3), var6);
      return matchingOption(var5, var7, var6);
   }

   private static String configuredSettingDefault(YamlConfiguration var0, String var1) {
      return var0.getString(var1 + ".default");
   }

   private static Component settingLabel(YamlConfiguration var0, String var1, String var2) {
      String var3 = requiredText(var0, var1 + ".label");
      return DialogInventoryFallback.text(var3 + ": " + settingValueLabel(var0, var2));
   }

   private static String settingValueLabel(YamlConfiguration var0, String var1) {
      String var2 = "settings-dialog.values.";
      String var3 = var0.getString(var2 + var1);
      Boolean var4 = booleanOption(var1);
      if (var3 == null && var4 != null) {
         String var5 = var4 ? "ON" : "OFF";
         String var6 = var4 ? "true" : "false";
         var3 = var0.getString(var2 + var5, var0.getString(var2 + var6, var1));
      }

      if (var3 == null) {
         var3 = var1;
      }

      return var3;
   }

   private static void cycleSetting(SakuraZSuite var0, Player var1, String var2, String var3, List<String> var4, String var5) {
      String var6 = "preferences." + var0.settingStorageKey(var2, var3);
      String var7 = var0.managesSettingsPreference(var2, var3)
         ? var0.managedSettingsPreference(var1.getUniqueId(), var2, var3)
         : var0.playerSetting(var1.getUniqueId(), var0.settingStorageKey(var2, var3), var5);
      var7 = matchingOption(var4, var7, var5);
      int var8 = var4.indexOf(var7);
      String var9 = (String)var4.get((var8 < 0 ? 0 : var8 + 1) % var4.size());
      if (var0.managesSettingsPreference(var2, var3)) {
         if (!var0.setManagedSettingsPreference(var1, var2, var3, var9)) {
            return;
         }
      } else {
         try {
            var0.playerSettings().set(var1.getUniqueId(), var6, var9);
         } catch (IOException var11) {
            var0.getLogger().log(Level.SEVERE, "Could not save Settings preference " + var6 + " for " + var1.getName(), var11);
            var1.sendMessage(configuredText(var0.settingsConfig(), "settings-dialog.save-error", "Could not save your settings."));
            return;
         }

         var0.applyPlayerSetting(var1, var2, var3, var9);
      }

      if (DialogClientSupport.supportsNativeDialogs(var0, var1)) {
         showSettingsPage(var0, var1, var2);
      } else {
         showLegacySettings(var0, var1, var0.settingsConfig());
      }
   }

   private static String matchingOption(List<String> var0, String var1, String var2) {
      if (var1 == null) {
         return var2;
      }

      for (String var4 : var0) {
         if (var4.equalsIgnoreCase(var1) || booleanOption(var4) != null && booleanOption(var4).equals(booleanOption(var1))) {
            return var4;
         }
      }

      return var2;
   }

   private static Boolean booleanOption(String var0) {
      if (var0.equalsIgnoreCase("ON") || var0.equalsIgnoreCase("TRUE")) {
         return Boolean.TRUE;
      } else {
         return !var0.equalsIgnoreCase("OFF") && !var0.equalsIgnoreCase("FALSE") ? null : Boolean.FALSE;
      }
   }

   private static Component settingsLabel(YamlConfiguration var0, String var1, boolean var2) {
      String var3 = "settings-dialog." + (var1.equals("back") ? "back" : "categories." + var1);
      String var4 = requiredText(var0, var3 + ".label");
      String var5 = var0.getString(var3 + ".icon", "");
      if (var5 != null && !var5.isBlank()) {
         Material var6 = Material.matchMaterial(var5);
         if (var6 == null || var6.isAir()) {
            return DialogInventoryFallback.text(var5 + " " + var4);
         } else {
            return (Component)(var2
               ? ((TextComponent)Component.empty().append(OrderItemIcons.icon(var6))).append(Component.text(" " + var4))
               : Component.text(var4));
         }
      } else {
         return DialogInventoryFallback.text(var4);
      }
   }

   private static Material configuredMaterial(YamlConfiguration var0, String var1, Material var2) {
      String var3 = var0.getString(var1);
      if (var3 != null && !var3.isBlank()) {
         Material var4 = Material.matchMaterial(var3);
         if (var4 != null && !var4.isAir()) {
            return var4;
         } else {
            throw new IllegalArgumentException("Invalid Settings dialog material at " + var1 + ": " + var3);
         }
      } else {
         return var2;
      }
   }

   private static Component configuredText(YamlConfiguration var0, String var1, String var2) {
      String var3 = var0.getString(var1, var2);
      if (var3 != null && !var3.isBlank()) {
         return DialogInventoryFallback.text(var3);
      } else {
         throw new IllegalArgumentException("Settings value " + var1 + " must not be empty.");
      }
   }

   private static Path worldPath(SakuraZSuite var0) throws IOException {
      Path var1 = var0.getServer().getWorldContainer().toPath();
      Path var2 = var1.resolve("server.properties");
      String var3 = "world";
      if (Files.isRegularFile(var2)) {
         Properties var4 = new Properties();

         try (InputStream var5 = Files.newInputStream(var2)) {
            var4.load(var5);
         }

         var3 = var4.getProperty("level-name", var3).strip();
      }

      Path var10 = Path.of(var3);
      return (var10.isAbsolute() ? var10 : var1.resolve(var10)).normalize();
   }

   private static String dialogJson(YamlConfiguration var0, String var1) {
      String var2 = jsonString(requiredText(var0, "pause-menu.dialog-title"));
      List var3 = BUTTONS.stream().map(var1x -> actionJson(var0, var1x)).toList();
      return "{\n  \"type\": \"minecraft:multi_action\",\n  \"title\": {\"text\": \"%s\"},\n  \"external_title\": {\"text\": \"%s\"},\n  \"after_action\": \"close\",\n  \"columns\": 2,\n  \"actions\": [\n    %s\n  ]\n}\n"
         .formatted(var2, jsonString(var1), String.join(",\n    ", var3));
   }

   private static String actionJson(YamlConfiguration var0, String var1) {
      String var2 = jsonString(requiredText(var0, "pause-menu.buttons." + var1));
      String var3 = configuredCommand(var0, var1);
      String var4 = var3 == null ? "" : "  ,\"action\": {\"type\": \"minecraft:run_command\", \"command\": \"%s\"}\n".formatted(jsonString(var3));
      return "{\"label\": {\"text\": \"%s\"}%s}\n".formatted(var2, var4).strip();
   }

   private static String configuredCommand(YamlConfiguration var0, String var1) {
      String var2 = "pause-menu.actions." + var1;
      if (!var0.contains(var2)) {
         return null;
      } else {
         String var3 = var0.getString(var2);
         if (var3 != null && !var3.isBlank() && var3.strip().startsWith("/")) {
            return var3.strip();
         } else {
            throw new IllegalArgumentException("Settings value " + var2 + " must be a slash command.");
         }
      }
   }

   private static String requiredText(YamlConfiguration var0, String var1) {
      String var2 = var0.getString(var1);
      if (var2 != null && !var2.isBlank()) {
         return var2.strip();
      } else {
         throw new IllegalArgumentException("Settings value " + var1 + " must not be empty.");
      }
   }

   private static String jsonString(String var0) {
      StringBuilder var1 = new StringBuilder(var0.length());

      for (char var5 : var0.toCharArray()) {
         switch (var5) {
            case '\b':
               var1.append("\\b");
               break;
            case '\t':
               var1.append("\\t");
               break;
            case '\n':
               var1.append("\\n");
               break;
            case '\f':
               var1.append("\\f");
               break;
            case '\r':
               var1.append("\\r");
               break;
            case '"':
               var1.append("\\\"");
               break;
            case '\\':
               var1.append("\\\\");
               break;
            default:
               if (var5 < ' ') {
                  var1.append(String.format("\\u%04x", Integer.valueOf(var5)));
               } else {
                  var1.append(var5);
               }
         }
      }

      return var1.toString();
   }
}
