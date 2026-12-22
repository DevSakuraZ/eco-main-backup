import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.logging.Level;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

final class SuiteModuleConfig {
   private SuiteModuleConfig() {
   }

   static YamlConfiguration load(SakuraZSuite var0, String var1) {
      var0.migrateLegacyModuleConfig(var1);
      File var2 = var0.getModuleDataFolder(var1);
      if (!var2.isDirectory() && !var2.mkdirs()) {
         throw new IllegalStateException("Could not create module config folder: " + var2);
      }

      File var3 = new File(var2, "config.yml");
      File var4 = new File(var2, "message.yml");
      splitInlineMessages(var3, var4);
      updateWithDefaults(var0, var1, "config.yml", var3);
      updateWithDefaults(var0, var1, "message.yml", var4);
      YamlConfiguration var5 = new YamlConfiguration();
      merge(var5, loadResource(var0, var1, "config.yml"));
      merge(var5, loadResource(var0, var1, "message.yml"));
      if (var1.equalsIgnoreCase("Shop")) {
         omitAdditionalShopPageDefaults(var5);
      }

      YamlConfiguration var6 = new YamlConfiguration();
      merge(var6, var5);
      merge(var6, loadFile(var3));
      merge(var6, loadFile(var4));
      SuiteText.expandNewlines(var6);
      return var6;
   }

   static void save(SakuraZSuite var0, String var1, YamlConfiguration var2) {
      File var3 = var0.getModuleDataFolder(var1);
      File var4 = new File(var3, "config.yml");
      File var5 = new File(var3, "message.yml");
      SuiteModuleConfig.Split var6 = split(var2);
      saveYaml(var6.settings(), var4);
      saveYaml(var6.messages(), var5);
   }

   static YamlConfiguration loadFile(File var0) {
      YamlConfiguration var1 = new YamlConfiguration();

      try {
         var1.load(var0);
         return var1;
      } catch (IOException | InvalidConfigurationException var3) {
         System.err.println("Could not load configuration file " + var0 + ": " + var3.getMessage());
         return var1;
      }
   }

   static void saveYaml(YamlConfiguration var0, File var1) {
      File var2 = var1.getParentFile();
      if (var2 != null && !var2.isDirectory() && !var2.mkdirs()) {
         throw new IllegalStateException("Could not create configuration folder: " + var2);
      }

      try {
         var0.save(var1);
      } catch (IOException var4) {
         throw new IllegalStateException("Could not save configuration file " + var1, var4);
      }
   }

   static void merge(YamlConfiguration var0, YamlConfiguration var1) {
      copySection(var1, var0, "", true);
   }

   static void copyMessages(YamlConfiguration var0, YamlConfiguration var1) {
      copyMessages(var1, var0, "", var1);
   }

   static void copyPath(YamlConfiguration var0, String var1, YamlConfiguration var2, String var3, boolean var4) {
      if (var0.contains(var1, true)) {
         Object var5 = var0.get(var1);
         if (var5 instanceof ConfigurationSection var6) {
            if (var6.getKeys(false).isEmpty()) {
               if (var4 || !var2.contains(var3)) {
                  var2.set(var3, new LinkedHashMap());
               }

               return;
            }

            for (String var8 : var6.getKeys(false)) {
               String var9 = var1 + "." + var8;
               String var10 = var3.isEmpty() ? var8 : var3 + "." + var8;
               copyPath(var0, var9, var2, var10, var4);
            }
         } else if (var4 || !var2.contains(var3)) {
            var2.set(var3, var5);
         }
      }
   }

   private static void splitInlineMessages(File var0, File var1) {
      if (var0.isFile()) {
         YamlConfiguration var2 = loadFile(var0);
         SuiteModuleConfig.Split var3 = split(var2);
         if (!var3.messages().getKeys(true).isEmpty()) {
            YamlConfiguration var4 = new YamlConfiguration();
            if (var1.isFile()) {
               merge(var4, loadFile(var1));
            }

            mergeMissing(var4, var3.messages());
            saveYaml(var3.settings(), var0);
            saveYaml(var4, var1);
         }
      }
   }

   private static void mergeMissing(YamlConfiguration var0, YamlConfiguration var1) {
      copySection(var1, var0, "", false);
   }

   private static void logMissingKeys(SakuraZSuite suite, String moduleName, YamlConfiguration runtime,
                                     YamlConfiguration defaults) {
      for (String key : defaults.getKeys(true)) {
         if (!defaults.isConfigurationSection(key) && !runtime.contains(key, true)) {
            suite.getLogger().log(Level.WARNING,
               "Missing config key in module " + moduleName + ": " + key + " (using bundled default)");
         }
      }
   }

   private static SuiteModuleConfig.Split split(YamlConfiguration var0) {
      YamlConfiguration var1 = new YamlConfiguration();
      YamlConfiguration var2 = new YamlConfiguration();
      splitSection(var0, var1, var2, "", var0);
      return new SuiteModuleConfig.Split(var1, var2);
   }

   private static void splitSection(ConfigurationSection var0, YamlConfiguration var1, YamlConfiguration var2, String var3, YamlConfiguration var4) {
      for (String var6 : var0.getKeys(false)) {
         String var7 = var3.isEmpty() ? var6 : var3 + "." + var6;
         Object var8 = var0.get(var6);
         if (var6.equalsIgnoreCase("message") || var6.equalsIgnoreCase("messages")) {
            copyPath(var4, var7, var2, var7, true);
         } else if (var8 instanceof ConfigurationSection var9) {
            if (var9.getKeys(false).isEmpty()) {
               var1.set(var7, new LinkedHashMap());
            } else {
               splitSection(var9, var1, var2, var7, var4);
            }
         } else {
            var1.set(var7, var8);
         }
      }
   }

   private static void copyMessages(ConfigurationSection var0, YamlConfiguration var1, String var2, YamlConfiguration var3) {
      for (String var5 : var0.getKeys(false)) {
         String var6 = var2.isEmpty() ? var5 : var2 + "." + var5;
         Object var7 = var0.get(var5);
         if (var5.equalsIgnoreCase("message") || var5.equalsIgnoreCase("messages")) {
            copyPath(var3, var6, var1, var6, true);
         } else if (var7 instanceof ConfigurationSection var8) {
            copyMessages(var8, var1, var6, var3);
         }
      }
   }

   private static void copySection(ConfigurationSection var0, YamlConfiguration var1, String var2, boolean var3) {
      for (String var5 : var0.getKeys(false)) {
         String var6 = var2.isEmpty() ? var5 : var2 + "." + var5;
         Object var7 = var0.get(var5);
         if (var7 instanceof ConfigurationSection var8) {
            if (var8.getKeys(false).isEmpty()) {
               if (var3 || !var1.contains(var6)) {
                  var1.set(var6, new LinkedHashMap());
               }
            } else {
               copySection(var8, var1, var6, var3);
            }
         } else if (var3 || !var1.contains(var6)) {
            var1.set(var6, var7);
         }
      }
   }

   private static YamlConfiguration loadResource(SakuraZSuite var0, String var1, String var2) {
      String var3 = "modules/" + var1 + "/" + var2;

      try (InputStream var4 = var0.getResource(var3)) {
         if (var4 == null) {
            var0.getLogger().log(Level.SEVERE, "Bundled module resource is missing: " + var3);
            return new YamlConfiguration();
         }

         YamlConfiguration var5 = new YamlConfiguration();
         var5.load(new InputStreamReader(var4, StandardCharsets.UTF_8));
         SuiteText.expandNewlines(var5);
         return var5;
      } catch (IOException | InvalidConfigurationException var9) {
         throw new IllegalStateException("Could not load bundled module resource " + var3, var9);
      }
   }

   private static void updateWithDefaults(SakuraZSuite var0, String var1, String var2, File var3) {
      YamlConfiguration var4 = loadResource(var0, var1, var2);
      if (var4.getKeys(true).isEmpty()) {
         return;
      }
      if (var3.isFile()) {
         YamlConfiguration var12 = loadFile(var3);
         if (var1.equalsIgnoreCase("Shop") && var2.equalsIgnoreCase("config.yml")) {
            omitAdditionalShopPageDefaults(var4);
         }

         logMissingKeys(var0, var1 + "/" + var2, var12, var4);
         mergeMissing(var12, var4);
         saveYaml(var12, var3);
      } else {
         String var5 = "modules/" + var1 + "/" + var2;

         try (InputStream var6 = var0.getResource(var5)) {
            if (var6 == null) {
               throw new IllegalStateException("Bundled module resource is missing: " + var5);
            }

            File var7 = var3.getParentFile();
            if (var7 != null && !var7.isDirectory() && !var7.mkdirs()) {
               throw new IOException("Could not create module config folder: " + var7);
            }

            Files.copy(var6, var3.toPath());
         } catch (IOException var11) {
            throw new IllegalStateException("Could not save bundled module resource " + var5, var11);
         }
      }
   }

   private static void omitAdditionalShopPageDefaults(YamlConfiguration defaults) {
      ConfigurationSection categories = defaults.getConfigurationSection("categories");
      if (categories == null) {
         return;
      }

      for (String categoryKey : categories.getKeys(false)) {
         ConfigurationSection category = categories.getConfigurationSection(categoryKey);
         if (category == null) {
            continue;
         }

         for (String key : category.getKeys(false)) {
            String pageNumber = key.startsWith("page") && key.length() > 4 ? key.substring(4) : "";
            if (pageNumber.chars().allMatch(character -> character >= '0' && character <= '9')
               && !pageNumber.isEmpty()
               && new BigInteger(pageNumber).compareTo(BigInteger.ONE) > 0) {
               category.set(key, null);
            }
         }
      }
   }

   private record Split(YamlConfiguration settings, YamlConfiguration messages) {
   }
}
