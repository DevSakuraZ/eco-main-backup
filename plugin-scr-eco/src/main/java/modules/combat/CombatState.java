import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

final class CombatState {
   final Map<UUID, CombatState.Tag> tags = new HashMap<>();

   void hit(UUID var1, UUID var2, long var3, long var5) {
      if (!var1.equals(var2)) {
         long var7 = Math.addExact(var3, var5);
         this.tags.put(var1, new CombatState.Tag(var7, var2));
         this.tags.put(var2, new CombatState.Tag(var7, var1));
      }
   }

   long remaining(UUID var1, long var2) {
      CombatState.Tag var4 = this.tags.get(var1);
      return var4 != null && var4.until > var2 ? (var4.until - var2 + 999L) / 1000L : 0L;
   }

   CombatState.Tag logout(UUID var1, long var2) {
      CombatState.Tag var4 = this.tags.remove(var1);
      return var4 != null && var4.until > var2 ? var4 : null;
   }

   void clear(UUID var1) {
      this.tags.remove(var1);
   }

   static String root(String var0) {
      String var1 = var0.strip().toLowerCase(Locale.ROOT);
      if (var1.startsWith("/")) {
         var1 = var1.substring(1);
      }

      var1 = var1.split("\\s+", 2)[0];
      int var2 = var1.lastIndexOf(58);
      return var2 < 0 ? var1 : var1.substring(var2 + 1);
   }

   record Tag(long until, UUID opponent) {
   }
}
