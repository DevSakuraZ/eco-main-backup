import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import org.bukkit.configuration.file.FileConfiguration;

final class CompactAmount {
   static final BigDecimal INFINITE_BALANCE = new BigDecimal("1E100");
   private static volatile String[] suffixes = new String[]{"", "K", "M", "B", "T"};

   static boolean isInfiniteBalance(BigDecimal var0) {
      return var0 != null && var0.compareTo(INFINITE_BALANCE) == 0;
   }

   static BigDecimal addPreservingInfinity(BigDecimal var0, BigDecimal var1) {
      return isInfiniteBalance(var0) ? var0 : var0.add(var1);
   }

   static BigDecimal subtractPreservingInfinity(BigDecimal var0, BigDecimal var1) {
      return isInfiniteBalance(var0) ? var0 : var0.subtract(var1);
   }

   static void configure(FileConfiguration var0) {
      List<String> var1 = var0.getStringList("amount-format.suffixes");
      if (!var1.isEmpty() && var1.get(0).isEmpty()) {
         suffixes = var1.toArray(String[]::new);
      } else {
         throw new IllegalArgumentException("amount-format.suffixes must begin with an empty string.");
      }
   }

   static String formatWhole(BigDecimal var0) {
      if (isInfiniteBalance(var0)) {
         return "∞";
      }

      String[] var1 = suffixes;
      int var2 = 0;

      BigDecimal var3;
      for (var3 = var0; var3.abs().compareTo(BigDecimal.valueOf(1000L)) >= 0 && var2 < var1.length - 1; var2++) {
         var3 = var3.movePointLeft(3);
      }

      return var3.setScale(0, RoundingMode.DOWN).toPlainString() + var1[var2];
   }

   static String format(BigDecimal var0) {
      if (isInfiniteBalance(var0)) {
         return "∞";
      }

      String[] var1 = suffixes;
      int var2 = 0;

      BigDecimal var3;
      for (var3 = var0; var3.abs().compareTo(BigDecimal.valueOf(1000L)) >= 0 && var2 < var1.length - 1; var2++) {
         var3 = var3.movePointLeft(3);
      }

      if (var2 > 0) {
         var3 = var3.setScale(1, RoundingMode.DOWN);
      }

      return var3.stripTrailingZeros().toPlainString() + var1[var2];
   }
}
