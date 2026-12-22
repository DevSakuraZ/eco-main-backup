import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

final class TabReloadListener {
   private final Object eventBus;
   private final Object handler;
   private final Class<?> eventBusApi;

   private TabReloadListener(Object var1, Object var2, Class<?> var3) {
      this.eventBus = var1;
      this.handler = var2;
      this.eventBusApi = var3;
   }

   static TabReloadListener register(SakuraZChristmas var0, Runnable var1) throws ReflectiveOperationException {
      ClassLoader var2 = var0.getClass().getClassLoader();
      Class var3 = Class.forName("me.neznamy.tab.api.TabAPI", true, var2);
      Object var4 = var3.getMethod("getInstance").invoke(null);
      if (var4 == null) {
         throw new IllegalStateException("TAB API is not initialized");
      }

      Class var5 = Class.forName("me.neznamy.tab.api.event.EventBus", true, var2);
      Class var6 = Class.forName("me.neznamy.tab.api.event.EventHandler", true, var2);
      Class var7 = Class.forName("me.neznamy.tab.api.event.plugin.TabLoadEvent", true, var2);
      Object var8 = var3.getMethod("getEventBus").invoke(var4);
      if (var8 == null) {
         throw new IllegalStateException("TAB event bus is not initialized");
      }

      Object var9 = Proxy.newProxyInstance(var2, new Class[]{var6}, (var2x, var3x, var4x) -> {
         if (var3x.getName().equals("handle")) {
            var0.getServer().getScheduler().runTask(var0.suite(), var1);
            return null;
         } else if (var3x.getName().equals("toString")) {
            return "SakuraZChristmas TAB reload listener";
         } else if (var3x.getName().equals("hashCode")) {
            return System.identityHashCode(var2x);
         } else {
            return var3x.getName().equals("equals") ? var2x == var4x[0] : null;
         }
      });
      var5.getMethod("register", Class.class, var6).invoke(var8, var7, var9);
      return new TabReloadListener(var8, var9, var5);
   }

   void unregister() throws ReflectiveOperationException {
      Method var1 = this.eventBusApi.getMethod("unregister", Object.class);
      var1.invoke(this.eventBus, this.handler);
   }
}
