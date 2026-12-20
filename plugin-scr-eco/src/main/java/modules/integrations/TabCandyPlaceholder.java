import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.UUID;
import java.util.function.Function;

final class TabCandyPlaceholder {
   private static final String IDENTIFIER = "%candy%";
   private static final int REFRESH_INTERVAL_MILLIS = 1000;
   private final SakuraZChristmas plugin;
   private Object placeholderManager;
   private Object registeredPlaceholder;
   private Class<?> placeholderManagerApi;
   private Class<?> placeholderApi;

   TabCandyPlaceholder(SakuraZChristmas var1) {
      this.plugin = var1;
   }

   boolean register() throws ReflectiveOperationException {
      ClassLoader var1 = this.plugin.getClass().getClassLoader();
      Class var2 = Class.forName("me.neznamy.tab.api.TabAPI", true, var1);
      Object var3 = var2.getMethod("getInstance").invoke(null);
      if (var3 == null) {
         throw new IllegalStateException("TAB API is not initialized");
      }

      this.placeholderManagerApi = Class.forName("me.neznamy.tab.api.placeholder.PlaceholderManager", true, var1);
      this.placeholderApi = Class.forName("me.neznamy.tab.api.placeholder.Placeholder", true, var1);
      this.placeholderManager = var2.getMethod("getPlaceholderManager").invoke(var3);
      Class var4 = Class.forName("me.neznamy.tab.api.TabPlayer", true, var1);
      Method var5 = var4.getMethod("getUniqueId");
      Function var6 = var2x -> {
         try {
            UUID var3x = (UUID)var5.invoke(var2x);
            return CandyAmountFormat.format(this.plugin.getCandyBalance(var3x));
         } catch (IllegalAccessException | InvocationTargetException var4x) {
            throw new IllegalStateException("Could not read the TAB player's UUID", var4x);
         }
      };
      this.registeredPlaceholder = this.placeholderManagerApi
         .getMethod("registerPlayerPlaceholder", String.class, int.class, Function.class)
         .invoke(this.placeholderManager, "%candy%", 1000, var6);
      return this.registeredPlaceholder != null;
   }

   void unregister() throws ReflectiveOperationException {
      if (this.registeredPlaceholder != null) {
         this.placeholderManagerApi.getMethod("unregisterPlaceholder", this.placeholderApi).invoke(this.placeholderManager, this.registeredPlaceholder);
         this.registeredPlaceholder = null;
      }
   }
}
