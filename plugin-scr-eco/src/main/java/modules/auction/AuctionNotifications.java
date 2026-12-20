import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

final class AuctionNotifications {
   private final Map<UUID, String> deferred = new HashMap<>();

   void sold(UUID var1, boolean var2, String var3, Consumer<String> var4, Consumer<String> var5) {
      var4.accept(var3);
      var5.accept(var3);
      if (var2) {
         this.deferred.put(var1, var3);
      } else {
         this.deferred.remove(var1);
      }
   }

   void afterClose(UUID var1, boolean var2, Consumer<String> var3) {
      if (!var2) {
         String var4 = this.deferred.remove(var1);
         if (var4 != null) {
            var3.accept(var4);
         }
      }
   }

   void forget(UUID var1) {
      this.deferred.remove(var1);
   }

   void clear() {
      this.deferred.clear();
   }
}
