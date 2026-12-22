import java.io.IOException;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

final class AdminBalanceTransaction {
   private AdminBalanceTransaction() {
   }

   static BigDecimal adjust(Map<UUID, BigDecimal[]> var0, UUID var1, int var2, String var3, BigDecimal var4, PaymentTransfer.Save var5) throws IOException {
      if (var1 == null) {
         throw new IllegalArgumentException("Player UUID is required.");
      }

      if (var2 < 0 || var2 > 1) {
         throw new IllegalArgumentException("Unknown currency.");
      }

      if (var4 != null && var4.signum() >= 0) {
         String var6 = var3 == null ? "" : var3.toUpperCase(Locale.ROOT);
         if (!var6.equals("ADD") && !var6.equals("REMOVE") && !var6.equals("SET")) {
            throw new IllegalArgumentException("Unknown balance operation.");
         }

         if (!var6.equals("SET") && var4.signum() == 0) {
            throw new IllegalArgumentException("Add and Remove amounts must be greater than zero.");
         }

         BigDecimal var7 = var4.stripTrailingZeros();
         if (var2 == 0 && var7.scale() > 2) {
            throw new IllegalArgumentException("Money supports at most two decimal places.");
         }

         if (var2 == 1 && var7.scale() > 0) {
            throw new IllegalArgumentException("Shards must be whole numbers.");
         }

         BigDecimal[] var8 = (BigDecimal[])var0.get(var1);
         BigDecimal[] var9 = var8 == null ? new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO} : (BigDecimal[])var8.clone();
         BigDecimal var10 = var9[var2];

         BigDecimal var11 = switch (var6) {
            case "ADD" -> CompactAmount.addPreservingInfinity(var10, var7);
            case "REMOVE" -> CompactAmount.subtractPreservingInfinity(var10, var7);
            default -> var7;
         };
         if (var11.signum() < 0) {
            throw new IllegalArgumentException("Balance cannot be negative.");
         }

         var11 = var11.stripTrailingZeros();
         if (var2 == 0 && var11.scale() > 2) {
            throw new IllegalArgumentException("Money supports at most two decimal places.");
         }

         if (var2 == 1 && var11.scale() > 0) {
            throw new IllegalArgumentException("Shards must be whole numbers.");
         }

         var9[var2] = var11;
         var0.put(var1, var9);

         try {
            var5.run();
            return var11;
         } catch (IOException | RuntimeException var14) {
            if (var8 == null) {
               var0.remove(var1);
            } else {
               var0.put(var1, var8);
            }

            throw var14;
         }
      } else {
         throw new IllegalArgumentException("Amount must not be negative.");
      }
   }
}
