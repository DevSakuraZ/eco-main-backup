import java.io.IOException;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.logging.Level;
import net.sakuraz.christmas.api.CandyService;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;

public final class SakuraZChristmas extends SakuraZSuiteModule implements CommandExecutor, CandyService {
   private static final List<String> MESSAGE_KEYS = List.of("player-only", "candy-balance");
   private volatile FileConfiguration settings;
   private volatile CandyStore candyStore;
   private CandyExpansion candyExpansion;
   private TabCandyPlaceholder tabCandyPlaceholder;
   private TabReloadListener tabReloadListener;

   public SakuraZChristmas(SakuraZSuite var1) {
      super(var1, "SakuraZChristmas");
   }

   @Override
   public void onEnable() {
      try {
         this.saveDefaultConfig();
         this.settings = this.loadSettings();
         this.candyStore = CandyStore.load(this.getDataFolder().toPath().resolve("data.yml"));
         if (this.getCommand("candy") == null) {
            throw new IllegalStateException("A command is missing from plugin.yml");
         }

         this.getCommand("candy").setExecutor(this);
         this.getServer().getServicesManager().register(CandyService.class, this, this.suite, ServicePriority.Normal);
         this.registerCandyPlaceholder();
         this.registerTabCandyPlaceholder();
         this.registerTabReloadListener();
         this.getLogger().info("Loaded " + this.candyStoreSize() + " Candy balances.");
      } catch (IOException | InvalidConfigurationException | IllegalArgumentException | IllegalStateException var2) {
         this.getLogger().log(Level.SEVERE, "SakuraZChristmas could not start; Candy data was not modified.", var2);
         this.disableSuite("Candy module initialization failed");
      }
   }

   @Override
   public void onDisable() {
      this.getServer().getServicesManager().unregister(CandyService.class, this);
      if (this.tabReloadListener != null) {
         try {
            this.tabReloadListener.unregister();
         } catch (ReflectiveOperationException var3) {
            this.getLogger().log(Level.WARNING, "Could not unregister the TAB reload listener.", var3);
         }

         this.tabReloadListener = null;
      }

      if (this.candyExpansion != null) {
         this.candyExpansion.unregister();
         this.candyExpansion = null;
      }

      if (this.tabCandyPlaceholder != null) {
         try {
            this.tabCandyPlaceholder.unregister();
         } catch (ReflectiveOperationException var2) {
            this.getLogger().log(Level.WARNING, "Could not unregister the TAB %candy% placeholder.", var2);
         }

         this.tabCandyPlaceholder = null;
      }
   }

   private int candyStoreSize() {
      return this.candyStore.size();
   }

   Map<UUID, Long> candyBalanceSnapshot() {
      return this.candyStore.snapshot();
   }

   private FileConfiguration loadSettings() throws IOException, InvalidConfigurationException {
      this.reloadConfig();
      YamlConfiguration var1 = new YamlConfiguration();
      SuiteModuleConfig.merge(var1, (YamlConfiguration)this.getConfig());
      this.validateSettings(var1);
      SuiteModuleConfig.save(this.suite, "Christmas", var1);
      return var1;
   }

   @Override
   void reloadModuleConfig() {
      try {
         this.settings = this.loadSettings();
      } catch (IOException | InvalidConfigurationException | IllegalArgumentException | IllegalStateException var2) {
         throw new IllegalStateException("Could not reload SakuraZChristmas config; the current settings remain active.", var2);
      }
   }

   private void validateSettings(FileConfiguration var1) {
      if (!(var1.get("starting-balance") instanceof Number var3)) {
         throw new IllegalArgumentException("starting-balance must be a whole number");
      } else {
         long var4;
         try {
            var4 = new BigDecimal(var3.toString()).longValueExact();
         } catch (NumberFormatException | ArithmeticException var8) {
            throw new IllegalArgumentException("starting-balance must be a whole number", var8);
         }

         if (var4 < 0L) {
            throw new IllegalArgumentException("starting-balance cannot be negative");
         }

         this.requireString(var1, "currency.name");
         this.requireString(var1, "messages.prefix");

         for (String var7 : MESSAGE_KEYS) {
            this.requireString(var1, "messages." + var7);
         }
      }
   }

   private String requireString(FileConfiguration var1, String var2) {
      String var3 = var1.getString(var2);
      if (var3 == null) {
         throw new IllegalArgumentException("Missing or invalid config value: " + var2);
      } else {
         return var3;
      }
   }

   private void registerCandyPlaceholder() {
      if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
         this.getLogger().info("PlaceholderAPI is not installed; %candy% is unavailable.");
      } else {
         CandyExpansion var1 = new CandyExpansion(this);
         if (!var1.register()) {
            this.getLogger().warning("Could not register %candy%; the PlaceholderAPI identifier 'candy' may already be in use.");
         } else {
            this.candyExpansion = var1;
            this.getLogger().info("Registered PlaceholderAPI placeholder %candy%.");
         }
      }
   }

   private void registerTabCandyPlaceholder() {
      if (this.getServer().getPluginManager().isPluginEnabled("TAB")) {
         TabCandyPlaceholder var1 = new TabCandyPlaceholder(this);

         try {
            if (!var1.register()) {
               this.getLogger().warning("Could not register TAB placeholder %candy%; the identifier 'candy' is already in use.");
               return;
            }

            this.tabCandyPlaceholder = var1;
            this.getLogger().info("Registered TAB placeholder %candy%.");
         } catch (ReflectiveOperationException | IllegalStateException var3) {
            this.getLogger().log(Level.WARNING, "Could not register the TAB %candy% placeholder.", var3);
         }
      }
   }

   private void registerTabReloadListener() {
      if (this.getServer().getPluginManager().isPluginEnabled("TAB")) {
         try {
            this.tabReloadListener = TabReloadListener.register(this, this::registerTabCandyPlaceholder);
         } catch (ReflectiveOperationException | IllegalStateException var2) {
            this.getLogger().log(Level.WARNING, "Could not listen for TAB reloads; %candy% may need the plugin restarted after a TAB reload.", var2);
         }
      }
   }

   @Override
   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var1 instanceof Player var5) {
         this.sendMessage(
            var1,
            "candy-balance",
            Map.of("amount", CandyAmountFormat.format(this.getCandyBalance(var5.getUniqueId())), "currency", this.settings.getString("currency.name", "Candy"))
         );
         return true;
      } else {
         this.sendMessage(var1, "player-only", Map.of());
         return true;
      }
   }

   private void sendMessage(CommandSender var1, String var2, Map<String, String> var3) {
      String var4 = this.settings.getString("messages." + var2, this.settings.getString("messages.missing", "&cMissing message: {key}").replace("{key}", var2));
      var4 = var4.replace("{prefix}", this.settings.getString("messages.prefix", ""));

      for (Entry var6 : var3.entrySet()) {
         var4 = var4.replace("{" + (String)var6.getKey() + "}", (CharSequence)var6.getValue());
      }

      var1.sendMessage(ChatColor.translateAlternateColorCodes('&', HexColorFormat.translate(var4)));
   }

   @Override
   public long getCandyBalance(UUID var1) {
      if (var1 == null) {
         throw new IllegalArgumentException("Player UUID cannot be null");
      } else {
         return this.candyStore.getBalance(var1, this.settings.getLong("starting-balance", 0L));
      }
   }

   public long getCandyBalance(OfflinePlayer var1) {
      if (var1 == null) {
         throw new IllegalArgumentException("Player cannot be null");
      } else {
         return this.getCandyBalance(var1.getUniqueId());
      }
   }

   @Override
   public void setCandyBalance(UUID var1, long var2) throws IOException {
      this.candyStore.setBalance(var1, var2);
      this.syncCandyData(var1);
   }

   @Override
   public long addCandy(UUID var1, long var2) throws IOException {
      long var4 = this.candyStore.addBalance(var1, var2, this.settings.getLong("starting-balance", 0L));
      this.syncCandyData(var1);
      return var4;
   }

   @Override
   public boolean spendCandy(UUID var1, long var2) throws IOException {
      if (var1 == null) {
         throw new IllegalArgumentException("Player UUID cannot be null");
      }

      boolean var4 = this.candyStore.spendBalance(var1, var2, this.settings.getLong("starting-balance", 0L));
      if (var4) {
         this.syncCandyData(var1);
      }

      return var4;
   }

   private void syncCandyData(UUID var1) {
      try {
         this.suite.playerDataStore().syncCandyBalance(var1, this.getCandyBalance(var1));
      } catch (SQLException var3) {
         this.getLogger().log(Level.SEVERE, "Could not mirror Candy balance into Modules/Data/data.db for " + var1, var3);
      }
   }
}
