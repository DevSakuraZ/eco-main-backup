import java.math.BigDecimal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.ChatColor;

final class CurrencyMessages {
   private static final Pattern HEX_COLOR = Pattern.compile("&#([a-fA-F0-9]{6})");

   static String admin(String var0, String var1, String var2, BigDecimal var3, String var4, String var5) {
      var0 = var0.replace("{user}", var1)
         .replace("{currencry}", var2)
         .replace("{amount}", CompactAmount.format(var3))
         .replace("{amount_raw}", var3.stripTrailingZeros().toPlainString());
      return format(var0, var1, var2, var4, var5);
   }

   static String format(String var0, String var1, String var2, String var3, String var4) {
      var0 = var0.replace("{player}", var1).replace("{currency}", var2).replace("{balance}", var3).replace("{command}", var4);
      return colors(var0);
   }

   static String colors(String var0) {
      Matcher var1 = HEX_COLOR.matcher(var0);
      StringBuffer var2 = new StringBuffer();

      while (var1.find()) {
         StringBuilder var3 = new StringBuilder("§x");

         for (char var7 : var1.group(1).toCharArray()) {
            var3.append('§').append(var7);
         }

         var1.appendReplacement(var2, Matcher.quoteReplacement(var3.toString()));
      }

      var1.appendTail(var2);
      return ChatColor.translateAlternateColorCodes('&', var2.toString());
   }
}
