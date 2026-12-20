import me.neznamy.tab.api.TabAPI;
import me.neznamy.tab.api.event.plugin.TabLoadEvent;
import me.neznamy.tab.api.placeholder.PlaceholderManager;

final class CurrencyTabIntegration {
   private CurrencyTabIntegration() {
   }

   static void register(IceCurrencies var0) {
      registerPlaceholders(var0);
      TabAPI.getInstance().getEventBus().register(TabLoadEvent.class, var1 -> registerPlaceholders(var0));
   }

   private static void registerPlaceholders(IceCurrencies var0) {
      PlaceholderManager var1 = TabAPI.getInstance().getPlaceholderManager();
      var1.registerPlayerPlaceholder("%money%", 1000, var1x -> var0.tabValue(var1x.getUniqueId(), 0));
      var1.registerPlayerPlaceholder("%shard%", 1000, var1x -> var0.tabValue(var1x.getUniqueId(), 1));
      if (var0.hasKeyall()) {
         var1.registerServerPlaceholder("%keyall_time%", 1000, var0::keyallTimeRemaining);
      }
   }
}
