final class StatsValueFormat {
   private StatsValueFormat() {
   }

   static String playtime(long var0, String var2, String var3, String var4) {
      long var5 = Math.max(0L, var0) / 1200L;
      long var7 = var5 / 1440L;
      long var9 = var5 % 1440L / 60L;
      long var11 = var5 % 60L;
      if (var7 > 0L) {
         return var2.replace("{days}", Long.toString(var7)).replace("{hours}", Long.toString(var9)).replace("{minutes}", Long.toString(var11));
      } else {
         return var5 >= 60L
            ? var3.replace("{hours}", Long.toString(var5 / 60L)).replace("{minutes}", Long.toString(var11))
            : var4.replace("{minutes}", Long.toString(var11));
      }
   }

   static String scoreboardPlaytime(long var0) {
      long totalMinutes = Math.max(0L, var0) / 1200L;
      long days = totalMinutes / 1440L;
      long hours = totalMinutes % 1440L / 60L;
      long minutes = totalMinutes % 60L;

      if (days > 0L) {
         return minutes == 0L
            ? days + "d " + hours + "h"
            : days + "d " + hours + "h " + minutes + "m";
      }

      return hours + "h " + minutes + "m";
   }
}
