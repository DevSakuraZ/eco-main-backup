import java.math.BigDecimal;
import java.math.RoundingMode;

final class CandyAmountFormat {
   private static final String[] SUFFIXES = new String[]{"", "K", "M", "B", "T"};
   private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000L);

   private CandyAmountFormat() {
   }

   static String format(long var0) {
      if (var0 < 0L) {
         throw new IllegalArgumentException("Candy amount cannot be negative");
      }

      if (var0 == Long.MAX_VALUE) {
         return "∞";
      }

      if (var0 < 1000L) {
         return Long.toString(var0);
      }

      BigDecimal var2 = BigDecimal.valueOf(var0);
      BigDecimal var3 = BigDecimal.ONE;

      int var4;
      for (var4 = 0; var4 < SUFFIXES.length - 1 && var2.compareTo(var3.multiply(THOUSAND)) >= 0; var4++) {
         var3 = var3.multiply(THOUSAND);
      }

      BigDecimal var5 = var2.divide(var3, 1, RoundingMode.HALF_UP);
      if (var4 < SUFFIXES.length - 1 && var5.compareTo(THOUSAND) >= 0) {
         var3 = var3.multiply(THOUSAND);
         var4++;
         var5 = var2.divide(var3, 1, RoundingMode.HALF_UP);
      }

      return var5.stripTrailingZeros().toPlainString() + SUFFIXES[var4];
   }
}
