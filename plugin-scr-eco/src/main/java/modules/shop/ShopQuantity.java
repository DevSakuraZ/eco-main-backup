import java.math.BigDecimal;
import java.math.RoundingMode;

final class ShopQuantity {
   static BigDecimal total(BigDecimal var0, int var1, int var2) {
      return var0.multiply(BigDecimal.valueOf(var2)).divide(BigDecimal.valueOf(var1), 2, RoundingMode.HALF_UP);
   }

   static int clamp(int var0, int var1) {
      return Math.max(1, Math.min(var1, var0));
   }
}
