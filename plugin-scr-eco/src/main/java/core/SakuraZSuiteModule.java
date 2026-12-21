import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.CopyOption;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Objects;
import java.util.logging.Logger;
import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.PluginDescriptionFile;

abstract class SakuraZSuiteModule implements CommandExecutor, TabCompleter {
   protected final SakuraZSuite suite;
   private final String moduleName;
   private FileConfiguration config;
   private boolean enabled;
   private boolean legacyDataMigrated;

   SakuraZSuiteModule(SakuraZSuite var1, String var2) {
      this.suite = Objects.requireNonNull(var1);
      this.moduleName = Objects.requireNonNull(var2);
   }

   public void onLoad() {
   }

   public void onEnable() {
   }

   public void onDisable() {
   }

   void reloadModuleConfig() {
      this.reloadConfig();
      this.onConfigReload();
   }

   protected void onConfigReload() {
   }

   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      return false;
   }

   public List<String> onTabComplete(CommandSender var1, Command var2, String var3, String[] var4) {
      return null;
   }

   final void enable() {
      this.enabled = true;
      this.onEnable();
   }

   final void disable() {
      if (this.enabled) {
         try {
            this.onDisable();
         } finally {
            this.enabled = false;
         }
      }
   }

   final SakuraZSuite suite() {
      return this.suite;
   }

   final String moduleName() {
      return this.moduleName;
   }

   final Server getServer() {
      return this.suite.getServer();
   }

   final Logger getLogger() {
      return this.suite.getLogger();
   }

   final PluginDescriptionFile getDescription() {
      return this.suite.getDescription();
   }

   final String getName() {
      return this.moduleName;
   }

   final boolean isEnabled() {
      return this.enabled && this.suite.isEnabled();
   }

   final PluginCommand getCommand(String var1) {
      return this.suite.getCommand(var1);
   }

   final File getDataFolder() {
      if (!this.legacyDataMigrated) {
         this.suite.migrateLegacyModuleData(this.moduleName);
         this.legacyDataMigrated = true;
      }

      File var1 = this.suite.getModuleDataFolder(this.moduleName);
      if (!var1.isDirectory() && !var1.mkdirs()) {
         throw new IllegalStateException("Could not create module data folder: " + var1);
      } else {
         return var1;
      }
   }

   final InputStream getResource(String var1) {
      if (var1 != null && !var1.isBlank() && !var1.contains("..") && !var1.startsWith("/") && !var1.startsWith("\\")) {
         String var2 = !var1.equals("config.yml") && !var1.equals("message.yml")
            && !(this.moduleName.equals("SakuraZBan") && var1.equals("webhook.yml"))
            && !(this.moduleName.equals("SakuraZVanish") && var1.equals("vanish-webhook.yml"))
            ? this.moduleName
            : this.suite.configFolderName(this.moduleName);
         return this.suite.getResource("modules/" + var2 + "/" + var1);
      } else {
         throw new IllegalArgumentException("Invalid module resource path: " + var1);
      }
   }

   final void saveResource(String var1, boolean var2) {
      File var3 = this.getDataFolder();
      File var4 = new File(var3, var1);

      try (InputStream var5 = this.getResource(var1)) {
         if (var5 == null) {
            throw new IllegalArgumentException("Bundled module resource is missing: " + this.moduleName + "/" + var1);
         }

         if (!var4.exists() || var2) {
            File var6 = var4.getParentFile();
            if (var6 != null && !var6.isDirectory() && !var6.mkdirs()) {
               throw new IOException("Could not create module resource directory: " + var6);
            }

            CopyOption[] var7 = var2 ? new CopyOption[]{StandardCopyOption.REPLACE_EXISTING} : new CopyOption[0];
            Files.copy(var5, var4.toPath(), var7);
         }
      } catch (IOException var10) {
         throw new IllegalStateException("Could not save module resource " + this.moduleName + "/" + var1, var10);
      }
   }

   final void saveDefaultConfig() {
      this.reloadConfig();
   }

   final FileConfiguration getConfig() {
      if (this.config == null) {
         this.reloadConfig();
      }

      return this.config;
   }

   final void reloadConfig() {
      YamlConfiguration var1 = new YamlConfiguration();

      for (String var3 : this.suite.configModuleNames(this.moduleName)) {
         SuiteModuleConfig.merge(var1, SuiteModuleConfig.load(this.suite, var3));
      }

      this.config = var1;
   }

   final void saveConfig() {
      List var1 = this.suite.configModuleNames(this.moduleName);
      if (var1.size() != 1) {
         throw new IllegalStateException("Cannot save an aggregated configuration for " + this.moduleName + "; save the owning module config explicitly.");
      }

      SuiteModuleConfig.save(this.suite, (String)var1.get(0), (YamlConfiguration)this.getConfig());
   }

   final YamlConfiguration loadModuleConfiguration(String var1) {
      return SuiteModuleConfig.load(this.suite, var1);
   }

   final void saveModuleConfiguration(String var1, YamlConfiguration var2) {
      SuiteModuleConfig.save(this.suite, var1, var2);
   }

   final File getModuleDataFolder(String var1) {
      return this.suite.getModuleDataFolder(var1);
   }

   final void disableSuite(String var1) {
      this.getLogger().severe(this.moduleName + " cannot continue: " + var1);
      this.getServer().getPluginManager().disablePlugin(this.suite);
   }
}
