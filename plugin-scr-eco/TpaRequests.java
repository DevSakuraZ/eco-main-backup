import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class TpaRequests {
   final Map<UUID, TpaRequests.Request> outgoing = new HashMap<>();

   void put(TpaRequests.Request var1) {
      this.outgoing.put(var1.from, var1);
   }

   TpaRequests.Request find(UUID var1, UUID var2, long var3) {
      return this.outgoing
         .values()
         .stream()
         .filter(var4 -> var4.to.equals(var1) && (var2 == null || var4.from.equals(var2)) && var4.expires > var3)
         .max(Comparator.comparingLong(TpaRequests.Request::created))
         .orElse(null);
   }

   boolean consume(TpaRequests.Request var1, long var2) {
      return var1.expires > var2 && this.outgoing.remove(var1.from, var1);
   }

   void quit(UUID var1) {
      this.outgoing.values().removeIf(var1x -> var1x.from.equals(var1) || var1x.to.equals(var1));
   }

   record Request(UUID from, UUID to, boolean here, long created, long expires) {
   }
}
