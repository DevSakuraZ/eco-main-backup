import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class HexColorFormat {
   private static final Pattern HEX_COLOR = Pattern.compile("&#([0-9a-fA-F]{6})");

   private HexColorFormat() {
   }

   static String translate(String var0) {
      Matcher var1 = HEX_COLOR.matcher(var0);
      StringBuffer var2 = new StringBuffer();

      while (var1.find()) {
         String var3 = var1.group(1);
         StringBuilder var4 = new StringBuilder("§x");

         for (int var5 = 0; var5 < var3.length(); var5++) {
            var4.append('§').append(Character.toLowerCase(var3.charAt(var5)));
         }

         var1.appendReplacement(var2, Matcher.quoteReplacement(var4.toString()));
      }

      var1.appendTail(var2);
      return var2.toString();
   }
}
