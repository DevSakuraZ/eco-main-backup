import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class BanDuration {
   private static final Pattern PART = Pattern.compile("\\s*(\\d+)\\s*(weeks?|w|days?|d|hours?|h|minutes?|mins?|m|seconds?|secs?|s)\\s*", 2);

   private BanDuration() {
   }

   static boolean looksLikeDuration(String var0) {
      return var0 != null && (var0.matches("(?i)perm(?:anent)?") || !var0.isEmpty() && Character.isDigit(var0.charAt(0)));
   }

   static long parseSeconds(String var0) {
      if (var0 != null && !var0.isBlank()) {
         String var1 = var0.strip().toLowerCase(Locale.ROOT);
         if (!var1.equals("perm") && !var1.equals("permanent")) {
            long var2 = 0L;
            int var4 = 0;

            while (var4 < var1.length()) {
               while (var4 < var1.length() && Character.isWhitespace(var1.charAt(var4))) {
                  var4++;
               }

               if (var4 == var1.length()) {
                  break;
               }

               Matcher var5 = PART.matcher(var1);
               var5.region(var4, var1.length());
               if (!var5.lookingAt()) {
                  throw new IllegalArgumentException("Invalid duration: " + var0);
               }

               long var6;
               try {
                  var6 = Long.parseLong(var5.group(1));
               } catch (NumberFormatException var13) {
                  throw new IllegalArgumentException("Duration is too large.", var13);
               }

               if (var6 <= 0L) {
                  throw new IllegalArgumentException("Duration units must be greater than zero.");
               }

               String var8 = var5.group(2);

               long var9 = switch (var8.charAt(0)) {
                  case 'd' -> 86400L;
                  case 'h' -> 3600L;
                  case 'm' -> 60L;
                  case 's' -> 1L;
                  case 'w' -> 604800L;
                  default -> throw new IllegalArgumentException("Unknown duration unit: " + var8);
               };

               try {
                  var2 = Math.addExact(var2, Math.multiplyExact(var6, var9));
               } catch (ArithmeticException var12) {
                  throw new IllegalArgumentException("Duration is too large.", var12);
               }

               var4 = var5.end();
            }

            if (var2 <= 0L) {
               throw new IllegalArgumentException("Duration must be greater than zero.");
            } else {
               return var2;
            }
         } else {
            return 0L;
         }
      } else {
         throw new IllegalArgumentException("Duration cannot be empty.");
      }
   }
}
