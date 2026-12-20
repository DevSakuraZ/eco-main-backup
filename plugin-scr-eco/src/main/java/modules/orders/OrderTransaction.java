import java.io.IOException;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class OrderTransaction {
   static <T> void commit(
      Map<UUID, BigDecimal[]> var0, AuctionBook<T> var1, OrderBook<T> var2, Map<UUID, List<T>> var3, Runnable var4, PaymentTransfer.Save var5
   ) throws IOException {
      Map var6 = var2.snapshot();
      HashMap var7 = new HashMap(var3);

      try {
         AuctionTransaction.commit(var0, var1, var4, var5);
      } catch (IOException | RuntimeException var9) {
         var2.restore(var6);
         var3.clear();
         var3.putAll(var7);
         throw var9;
      }
   }
}
