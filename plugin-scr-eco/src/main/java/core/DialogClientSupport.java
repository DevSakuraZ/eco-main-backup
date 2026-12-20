import java.util.UUID;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

public final class DialogClientSupport {
   private static final int FIRST_NATIVE_PROTOCOL = 775;
   private static final Pattern VERSION = Pattern.compile("^(\\d+)\\.(\\d+)(?:\\.(\\d+))?.*");

   private DialogClientSupport() {
   }

   public static boolean supportsNativeDialogs(Player var0) {
      return supportsNativeDialogs(null, var0);
   }

   public static boolean supportsNativeDialogs(Plugin var0, Player var1) {
      return supportsVersion12111(var0, var1);
   }

   public static boolean supportsVersion12111(Plugin var0, Player var1) {
      Plugin var2 = var1.getServer().getPluginManager().getPlugin("ViaVersion");
      if (var2 != null && var2.isEnabled()) {
         try {
            ClassLoader var3 = var2.getClass().getClassLoader();
            Class var9 = Class.forName("com.viaversion.viaversion.api.Via", true, var3);
            Class var5 = Class.forName("com.viaversion.viaversion.api.ViaAPI", true, var3);
            Object var6 = var9.getMethod("getAPI").invoke(null);
            int var7 = (Integer)var5.getMethod("getPlayerVersion", UUID.class).invoke(var6, var1.getUniqueId());
            return supportsProtocol(var7, var3, var2);
         } catch (ReflectiveOperationException | LinkageError var8) {
            Plugin var4 = var0 == null ? var2 : var0;
            var4.getLogger().log(Level.WARNING, "Could not read the client version for 1.21.11 feature support.", var8);
            return false;
         }
      } else {
         return isVersionAtLeast(var1.getServer().getMinecraftVersion(), 1, 21, 11);
      }
   }

   public static boolean supportsProtocol(int var0) {
      return var0 >= 775;
   }

   private static boolean supportsProtocol(int var0, ClassLoader var1, Plugin var2) {
      try {
         Class var3 = Class.forName("com.viaversion.viaversion.api.protocol.version.ProtocolVersion", true, var1);
         Object var4 = var3.getMethod("getProtocol", int.class).invoke(null, var0);
         if (var4 != null) {
            String var5 = (String)var3.getMethod("getName").invoke(var4);
            if (isRecognizedVersion(var5)) {
               return isVersionAtLeast(var5, 1, 21, 11);
            }
         }
      } catch (ReflectiveOperationException | LinkageError var6) {
         var2.getLogger().log(Level.FINE, "Could not resolve protocol " + var0 + " by version name; using its protocol ID.", var6);
      }

      return supportsProtocol(var0);
   }

   private static boolean isRecognizedVersion(String var0) {
      return var0 != null && VERSION.matcher(var0).matches();
   }

   private static boolean isVersionAtLeast(String var0, int var1, int var2, int var3) {
      if (var0 == null) {
         return false;
      } else {
         Matcher var4 = VERSION.matcher(var0);
         if (!var4.matches()) {
            return false;
         } else {
            int var5 = Integer.parseInt(var4.group(1));
            int var6 = Integer.parseInt(var4.group(2));
            int var7 = var4.group(3) == null ? 0 : Integer.parseInt(var4.group(3));
            if (var5 != var1) {
               return var5 > var1;
            } else {
               return var6 != var2 ? var6 > var2 : var7 >= var3;
            }
         }
      }
   }
}
