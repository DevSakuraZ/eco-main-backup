import java.util.Set;
import java.util.UUID;

final class PayReceivePolicy {
   private PayReceivePolicy() {
   }

   static boolean accepts(Set<UUID> var0, UUID var1) {
      return !var0.contains(var1);
   }

   static boolean toggle(Set<UUID> var0, UUID var1) {
      if (var0.remove(var1)) {
         return true;
      }

      var0.add(var1);
      return false;
   }
}
