import java.io.IOException;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PaymentTransfer {
   static BigDecimal parse(String var0, int var1) {
      if (var0 != null && var0.length() <= 24) {
         Matcher var2 = Pattern.compile("([0-9]+(?:\\.[0-9]{1,2})?)([kKmMbBtT]?)").matcher(var0);
         if (!var2.matches()) {
            throw new IllegalArgumentException("invalid-amount");
         }

         byte var3 = switch (var2.group(2).toUpperCase(Locale.ROOT)) {
            case "K" -> 3;
            case "M" -> 6;
            case "B" -> 9;
            case "T" -> 12;
            default -> 0;
         };
         BigDecimal var6 = new BigDecimal(var2.group(1)).scaleByPowerOfTen(var3).stripTrailingZeros();
         if (var6.signum() > 0 && (var1 != 1 || var6.scale() <= 0)) {
            return var6.scale() < 0 ? var6.setScale(0) : var6;
         } else {
            throw new IllegalArgumentException("invalid-amount");
         }
      } else {
         throw new IllegalArgumentException("invalid-amount");
      }
   }

   static void transfer(Map<UUID, BigDecimal[]> var0, UUID var1, UUID var2, int var3, BigDecimal var4, PaymentTransfer.Save var5) throws IOException {
      if (var1.equals(var2)) {
         throw new IllegalArgumentException("self-payment");
      }

      if (var4.signum() <= 0) {
         throw new IllegalArgumentException("invalid-amount");
      }

      BigDecimal[] var6 = (BigDecimal[])var0.get(var1);
      BigDecimal[] var7 = (BigDecimal[])var0.get(var2);
      BigDecimal[] var8 = var6 == null ? new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO} : (BigDecimal[])var6.clone();
      BigDecimal[] var9 = var7 == null ? new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO} : (BigDecimal[])var7.clone();
      if (var8[var3].compareTo(var4) < 0) {
         throw new IllegalArgumentException("insufficient-funds");
      }

      var8[var3] = CompactAmount.subtractPreservingInfinity(var8[var3], var4);
      var9[var3] = CompactAmount.addPreservingInfinity(var9[var3], var4);
      var0.put(var1, var8);
      var0.put(var2, var9);

      try {
         var5.run();
      } catch (IOException | RuntimeException var11) {
         if (var6 == null) {
            var0.remove(var1);
         } else {
            var0.put(var1, var6);
         }

         if (var7 == null) {
            var0.remove(var2);
         } else {
            var0.put(var2, var7);
         }

         throw var11;
      }
   }

   interface Save {
      void run() throws IOException;
   }
}
