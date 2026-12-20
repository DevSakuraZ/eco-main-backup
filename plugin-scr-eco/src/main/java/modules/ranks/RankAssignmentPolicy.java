import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

final class RankAssignmentPolicy {
   private RankAssignmentPolicy() {
   }

   static Set<String> assign(Collection<String> var0, SakuraZRanks.RankDefinition var1, Map<String, SakuraZRanks.RankDefinition> var2) {
      if (!var1.stack()) {
         return Set.of(var1.id());
      }

      LinkedHashSet var3 = new LinkedHashSet();

      for (String var5 : var0) {
         SakuraZRanks.RankDefinition var6 = (SakuraZRanks.RankDefinition)var2.get(var5);
         if (var6 != null && var6.stack()) {
            var3.add(var6.id());
         }
      }

      var3.add(var1.id());
      return Set.copyOf(var3);
   }

   static List<String> permissions(Collection<String> var0, Map<String, SakuraZRanks.RankDefinition> var1) {
      TreeMap var2 = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

      for (String var4 : var0) {
         SakuraZRanks.RankDefinition var5 = (SakuraZRanks.RankDefinition)var1.get(var4);
         if (var5 != null) {
            for (String var7 : var5.permissions()) {
               var2.putIfAbsent(var7.toLowerCase(Locale.ROOT), var7);
            }
         }
      }

      return List.copyOf(var2.values());
   }
}
