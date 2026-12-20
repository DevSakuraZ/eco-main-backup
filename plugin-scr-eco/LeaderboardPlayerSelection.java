import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

final class LeaderboardPlayerSelection {
   private LeaderboardPlayerSelection() {
   }

   static <T> List<T> uniqueByName(Collection<T> var0, Function<T, UUID> var1, Function<T, String> var2, Predicate<T> var3, ToLongFunction<T> var4) {
      LinkedHashMap var5 = new LinkedHashMap();

      for (Object var7 : var0) {
         UUID var8 = (UUID)var1.apply(var7);
         Object var9 = var5.get(var8);
         if (var9 == null || !var3.test(var9) && var3.test(var7)) {
            var5.put(var8, var7);
         }
      }

      LinkedHashMap var13 = new LinkedHashMap();
      HashMap var14 = new HashMap();

      for (Object var16 : var5.values()) {
         String var10 = (String)var2.apply(var16);
         if (var10 != null && !var10.isBlank()) {
            String var11 = var10.toLowerCase(Locale.ROOT);
            Object var12 = var13.get(var11);
            if (var12 == null || preferDuplicate(var16, var12, var1, var3, var4, var14)) {
               var13.put(var11, var16);
            }
         }
      }

      return List.copyOf(var13.values());
   }

   private static <T> boolean preferDuplicate(T var0, T var1, Function<T, UUID> var2, Predicate<T> var3, ToLongFunction<T> var4, Map<UUID, Long> var5) {
      boolean var6 = var3.test(var0);
      boolean var7 = var3.test(var1);
      if (var6 != var7) {
         return var6;
      }

      long var8 = var5.computeIfAbsent((UUID)var2.apply(var0), var2x -> var4.applyAsLong(var0));
      long var10 = var5.computeIfAbsent((UUID)var2.apply(var1), var2x -> var4.applyAsLong(var1));
      return var8 != var10 ? var8 > var10 : ((UUID)var2.apply(var0)).toString().compareTo(((UUID)var2.apply(var1)).toString()) < 0;
   }
}
