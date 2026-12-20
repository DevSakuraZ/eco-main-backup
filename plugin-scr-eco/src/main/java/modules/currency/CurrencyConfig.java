import org.bukkit.configuration.file.YamlConfiguration;

final class CurrencyConfig {
   private CurrencyConfig() {
   }

   static YamlConfiguration load(IceCurrencies var0, String var1) {
      return var0.loadModuleConfiguration(var1);
   }
}
