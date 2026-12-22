import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.bukkit.configuration.ConfigurationSection;

final class SuiteText {
   private SuiteText() {
   }

   static String expandNewlines(String var0) {
      return var0.replace("\\n", "\n");
   }

   static void expandNewlines(ConfigurationSection var0) {
      for (String var2 : var0.getKeys(false)) {
         Object var3 = var0.get(var2);
         if (var3 instanceof ConfigurationSection var4) {
            expandNewlines(var4);
         } else {
            var0.set(var2, expandNewlineValues(var3));
         }
      }
   }

   private static Object expandNewlineValues(Object var0) {
      if (var0 instanceof String var6) {
         return expandNewlines(var6);
      } else if (!(var0 instanceof List var1)) {
         if (var0 instanceof Map var5) {
            LinkedHashMap var7 = new LinkedHashMap();
            var5.forEach((var1x, var2x) -> var7.put(var1x, expandNewlineValues(var2x)));
            return var7;
         } else {
            return var0;
         }
      } else {
         ArrayList var2 = new ArrayList(var1.size());

         for (Object var4 : var1) {
            var2.add(expandNewlineValues(var4));
         }

         return var2;
      }
   }

   static List<String> lines(String var0) {
      return Arrays.asList(expandNewlines(var0).split("\\R", -1));
   }

   static List<String> lore(Collection<String> var0) {
      return var0.stream().flatMap(var0x -> Arrays.stream(expandNewlines(var0x).split("\\R", -1))).toList();
   }

   static List<String> formatLore(Collection<String> var0, Function<String, String> var1) {
      return var0.stream().<String>map(var1).flatMap(var0x -> Arrays.stream(expandNewlines(var0x).split("\\R", -1))).toList();
   }
}
