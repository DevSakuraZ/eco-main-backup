import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

final class SellTooltip {
   static final String MARKER = "gpt-smp:sell-value";

   static Component line(BigDecimal var0, String var1) {
      String var2 = CurrencyMessages.colors(
         var1.replace("{amount}", CompactAmount.formatWhole(var0)).replace("{amount_raw}", var0.stripTrailingZeros().toPlainString())
      );
      return ((TextComponent)LegacyComponentSerializer.legacySection().deserialize(var2).decoration(TextDecoration.ITALIC, false))
         .insertion("gpt-smp:sell-value");
   }

   static boolean priceLine(Component var0) {
      return var0.insertion() != null && (var0.insertion().equals("gpt-smp:sell-value") || var0.insertion().startsWith("gpt-smp:sell-value|"));
   }

   static List<Component> clean(List<Component> var0) {
      return var0.stream().filter(var0x -> !priceLine(var0x)).toList();
   }

   static List<Component> lines(List<Component> var0, BigDecimal var1, String var2) {
      ArrayList var3 = new ArrayList<>(clean(var0));
      var3.add(line(var1, var2));
      return var3;
   }

   static <T> BigDecimal total(
      T var0, SellTooltip.Rates var1, Function<T, String> var2, Function<T, List<String>> var3, ToIntFunction<T> var4, Function<T, List<T>> var5
   ) {
      return total(var0, var1, var2, var3, var4, var5, 0, new int[]{0});
   }

   private static <T> BigDecimal total(
      T var0,
      SellTooltip.Rates var1,
      Function<T, String> var2,
      Function<T, List<String>> var3,
      ToIntFunction<T> var4,
      Function<T, List<T>> var5,
      int var6,
      int[] var7
   ) {
      if (var0 != null && var4.applyAsInt(var0) > 0) {
         if (var6 <= 16 && ++var7[0] <= 100000) {
            BigDecimal var8 = SellQuote.unitPrice(var1.prices(), (String)var2.apply(var0), (List<String>)var3.apply(var0));
            if (var8 != null && var8.signum() > 0) {
               BigDecimal var9 = var8;
               if (var1.containers()) {
                  for (Object var11 : (List)var5.apply(var0)) {
                     var9 = var9.add(total(var11, var1, var2, var3, var4, var5, var6 + 1, var7));
                  }
               }

               return var9.multiply(BigDecimal.valueOf(var4.applyAsInt(var0)));
            } else {
               throw new IllegalArgumentException("No sell price");
            }
         } else {
            throw new IllegalArgumentException("Container nesting is too large");
         }
      } else {
         return BigDecimal.ZERO;
      }
   }

   record Rates(Map<String, BigDecimal> prices, boolean containers, boolean enabled, String format) {
   }
}
