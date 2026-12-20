import java.util.List;
import java.util.random.RandomGenerator;

final class SakuraZRtpRules {
   static boolean validCountdownSeconds(int var0) {
      return var0 >= 0 && var0 <= 60;
   }

   static boolean isEmptyZonePlaceholder(Object var0) {
      return var0 instanceof List var1 && var1.isEmpty();
   }

   static boolean hasRtpZoneSelections(boolean var0, List<?> var1) {
      return var0 && !var1.isEmpty();
   }

   static int sample(RandomGenerator var0, int var1, int var2) {
      validate(var1, var2);
      return var1 - var2 / 2 + var0.nextInt(var2);
   }

   static void validate(int var0, int var1) {
      if (var1 < 1 || var1 > 1000000 || Math.abs((long)var0) + var1 > 29999984L) {
         throw new IllegalArgumentException("Invalid RTP range");
      }
   }

   static boolean inRange(int var0, int var1, int var2) {
      long var3 = (long)var1 - var2 / 2;
      return var0 >= var3 && var0 < var3 + var2;
   }

   static boolean inCuboid(int var0, int var1, int var2, int var3, int var4, int var5, int var6, int var7, int var8) {
      return var0 >= var3 && var0 <= var6 && var1 >= var4 && var1 <= var7 && var2 >= var5 && var2 <= var8;
   }

   static String zoneTimePlaceholder(String var0, boolean var1, boolean var2, int var3) {
      return var0 != null && var0.equalsIgnoreCase("zone_time") && var1 && var2 ? String.valueOf(var3) : "";
   }

   static long remainingSeconds(long var0, long var2) {
      return var0 <= var2 ? 0L : (var0 - var2 + 999L) / 1000L;
   }

   static boolean hazardous(String var0) {
      return switch (var0) {
         case "LAVA", "WATER", "MAGMA_BLOCK", "CACTUS", "FIRE", "SOUL_FIRE", "CAMPFIRE", "SOUL_CAMPFIRE", "POWDER_SNOW", "SWEET_BERRY_BUSH", "WITHER_ROSE", "POINTED_DRIPSTONE", "BEDROCK" -> true;
         default -> false;
      };
   }
}
