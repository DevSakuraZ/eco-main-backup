import java.io.IOException;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

final class SaleTransaction {
   static void settle(Map<UUID, BigDecimal[]> var0, UUID var1, BigDecimal var2, Runnable var3, Runnable var4, PaymentTransfer.Save var5) throws IOException {
      if (var2.signum() > 0 && var2.scale() <= 2) {
         BigDecimal[] var6 = (BigDecimal[])var0.get(var1);
         BigDecimal[] var7 = var6 == null ? new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO} : (BigDecimal[])var6.clone();
         var7[0] = CompactAmount.addPreservingInfinity(var7[0], var2);

         try {
            var3.run();
            var0.put(var1, var7);
            var5.run();
         } catch (IOException | RuntimeException var11) {
            if (var6 == null) {
               var0.remove(var1);
            } else {
               var0.put(var1, var6);
            }

            try {
               var4.run();
            } catch (RuntimeException var10) {
               var11.addSuppressed(var10);
            }

            throw var11;
         }
      } else {
         throw new IllegalArgumentException("Invalid sale total");
      }
   }
}
