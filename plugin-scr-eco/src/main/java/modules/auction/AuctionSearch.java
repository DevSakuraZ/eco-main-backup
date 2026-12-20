import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;

final class AuctionSearch {
   static String normalize(String var0) {
      return var0.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
   }

   static boolean matches(String var0, boolean var1, String var2) {
      String var3 = normalize(var2);
      if (var3.isBlank()) {
         return true;
      }

      HashSet var4 = new HashSet<>(Arrays.asList(normalize(var0).split(" +")));

      for (String var8 : var3.split(" +")) {
         if (!var8.equals("stack") && !var8.equals("stacks") && !var8.equals("stakc")) {
            if (var8.equals("lagging") || var8.equals("legging") || var8.equals("leggings")) {
               var8 = "leggings";
            }

            boolean var9 = false;

            for (String var11 : var4) {
               if (var11.equals(var8)
                  || var8.length() >= 3 && var11.startsWith(var8)
                  || var8.length() >= 4 && distance(var8, var11) <= (var8.length() >= 7 ? 2 : 1)) {
                  var9 = true;
                  break;
               }
            }

            if (!var9) {
               return false;
            }
         } else if (!var1) {
            return false;
         }
      }

      return true;
   }

   static int distance(String var0, String var1) {
      if (Math.abs(var0.length() - var1.length()) > 2) {
         return 3;
      }

      int[] var2 = new int[var1.length() + 1];
      int var3 = 0;

      while (var3 < var2.length) {
         var2[var3] = var3++;
      }

      for (int var6 = 1; var6 <= var0.length(); var6++) {
         int[] var4 = new int[var1.length() + 1];
         var4[0] = var6;

         for (int var5 = 1; var5 <= var1.length(); var5++) {
            var4[var5] = Math.min(Math.min(var4[var5 - 1] + 1, var2[var5] + 1), var2[var5 - 1] + (var0.charAt(var6 - 1) == var1.charAt(var5 - 1) ? 0 : 1));
         }

         var2 = var4;
      }

      return var2[var1.length()];
   }
}
