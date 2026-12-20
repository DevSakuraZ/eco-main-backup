import java.io.IOException;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

final class SellIncomeTransaction {
   static void settle(Map<UUID, BigDecimal> var0, UUID var1, BigDecimal var2, SellIncomeTransaction.Commit var3) throws IOException {
      if (var2.signum() > 0 && var2.scale() <= 2) {
         BigDecimal var4 = (BigDecimal)var0.get(var1);
         var0.put(var1, (var4 == null ? BigDecimal.ZERO : var4).add(var2));

         try {
            var3.run();
         } catch (IOException | RuntimeException var6) {
            if (var4 == null) {
               var0.remove(var1);
            } else {
               var0.put(var1, var4);
            }

            throw var6;
         }
      } else {
         throw new IllegalArgumentException("Invalid sale total");
      }
   }

   @FunctionalInterface
   interface Commit {
      void run() throws IOException;
   }
}
