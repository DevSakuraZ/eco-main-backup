import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

final class WorldEditSelection {
   private WorldEditSelection() {
   }

   static WorldEditSelection.Bounds read(Player var0, Plugin var1) throws ReflectiveOperationException {
      Plugin var2 = var1.getServer().getPluginManager().getPlugin("WorldEdit");
      if (var2 == null || !var2.isEnabled()) {
         var2 = var1.getServer().getPluginManager().getPlugin("FastAsyncWorldEdit");
      }

      if (var2 != null && var2.isEnabled()) {
         ClassLoader var3 = var2.getClass().getClassLoader();
         Class var4 = Class.forName("com.sk89q.worldedit.WorldEdit", true, var3);
         Class var5 = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter", true, var3);
         Object var6 = var4.getMethod("getInstance").invoke(null);
         Object var7 = var4.getMethod("getSessionManager").invoke(var6);
         Object var8 = var5.getMethod("adapt", Player.class).invoke(null, var0);
         Method var9 = Arrays.stream(var7.getClass().getMethods())
            .filter(var1x -> var1x.getName().equals("getIfPresent") && var1x.getParameterCount() == 1 && var1x.getParameterTypes()[0].isInstance(var8))
            .findFirst()
            .orElseThrow(() -> new NoSuchMethodException("WorldEdit SessionManager.getIfPresent"));
         Object var10 = var9.invoke(var7, var8);
         if (var10 == null) {
            return null;
         }

         Object var11 = var5.getMethod("adapt", World.class).invoke(null, var0.getWorld());
         Method var12 = Arrays.stream(var10.getClass().getMethods())
            .filter(var1x -> var1x.getName().equals("getSelection") && var1x.getParameterCount() == 1 && var1x.getParameterTypes()[0].isInstance(var11))
            .findFirst()
            .orElseThrow(() -> new NoSuchMethodException("WorldEdit LocalSession.getSelection"));
         Object var13 = var12.invoke(var10, var11);
         Object var14 = var13.getClass().getMethod("getMinimumPoint").invoke(var13);
         Object var15 = var13.getClass().getMethod("getMaximumPoint").invoke(var13);
         return new WorldEditSelection.Bounds(
            var0.getWorld(),
            component(var14, "x"),
            component(var14, "y"),
            component(var14, "z"),
            component(var15, "x"),
            component(var15, "y"),
            component(var15, "z")
         );
      } else {
         throw new NoSuchMethodException("WorldEdit or FastAsyncWorldEdit is unavailable");
      }
   }

   static boolean isIncompleteSelection(Throwable var0) {
      return rootCause(var0).getClass().getName().equals("com.sk89q.worldedit.IncompleteRegionException");
   }

   static Throwable rootCause(Throwable var0) {
      while (var0 instanceof InvocationTargetException var1 && var1.getCause() != null) {
         var0 = var1.getCause();
      }

      return var0;
   }

   private static int component(Object var0, String var1) throws ReflectiveOperationException {
      return ((Number)var0.getClass().getMethod(var1).invoke(var0)).intValue();
   }

   record Bounds(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
   }
}
