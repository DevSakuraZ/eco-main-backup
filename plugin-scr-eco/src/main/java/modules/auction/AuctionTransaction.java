import java.io.IOException;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class AuctionTransaction {
   static <T> void commit(Map<UUID, BigDecimal[]> var0, AuctionBook<T> var1, Runnable var2, PaymentTransfer.Save var3) throws IOException {
      HashMap var4 = new HashMap();
      var0.forEach((var1x, var2x) -> var4.put(var1x, (BigDecimal[])var2x.clone()));
      Map var5 = var1.snapshot();

      try {
         var2.run();
         var3.run();
      } catch (IOException | RuntimeException var7) {
         var0.clear();
         var0.putAll(var4);
         var1.restore(var5);
         throw var7;
      }
   }
}
