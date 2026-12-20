final class ShardExpiryClock {
   private ShardExpiryClock() {
   }

   static ShardExpiryClock.State initial() {
      return new ShardExpiryClock.State(false, 0L, 0L);
   }

   static ShardExpiryClock.State pause(ShardExpiryClock.State var0, long var1) {
      if (var0.paused()) {
         return var0;
      } else if (var1 <= 0L) {
         throw new IllegalArgumentException("Invalid pause start time");
      } else {
         return new ShardExpiryClock.State(true, var1, var0.accumulatedPauseMillis());
      }
   }

   static ShardExpiryClock.State resume(ShardExpiryClock.State var0, long var1) {
      if (!var0.paused()) {
         return var0;
      }

      long var3 = Math.max(0L, var1 - var0.pausedAtMillis());
      return new ShardExpiryClock.State(false, 0L, Math.addExact(var0.accumulatedPauseMillis(), var3));
   }

   static long pausedMillisAt(ShardExpiryClock.State var0, long var1) {
      long var3 = var0.paused() ? Math.max(0L, var1 - var0.pausedAtMillis()) : 0L;
      return Math.addExact(var0.accumulatedPauseMillis(), var3);
   }

   static long effectiveDeadline(long var0, long var2, ShardExpiryClock.State var4, long var5) {
      if (var0 <= 0L) {
         return var0;
      }

      if (var2 < 0L) {
         throw new IllegalArgumentException("Negative item pause marker");
      }

      long var7 = Math.max(0L, pausedMillisAt(var4, var5) - var2);
      return Math.addExact(var0, var7);
   }

   static long ownerPauseElapsedMillis(ShardExpiryClock.State var0, long var1, long var3, long var5) {
      if (var1 <= 0L) {
         throw new IllegalArgumentException("Invalid owner pause start time");
      }

      if (var3 < 0L) {
         throw new IllegalArgumentException("Negative global pause marker");
      }

      long var7 = Math.max(0L, var5 - var1);
      long var9 = Math.max(0L, pausedMillisAt(var0, var5) - var3);
      return Math.max(0L, var7 - var9);
   }

   static long remainingMinutes(long var0, boolean var2, long var3) {
      long var5 = Math.max(0L, var0);
      long var7 = var2 && var5 >= var3 ? var3 : Math.min(var3 - 1L, var5);
      return var7 / 60000L;
   }

   record State(boolean paused, long pausedAtMillis, long accumulatedPauseMillis) {
      State(boolean paused, long pausedAtMillis, long accumulatedPauseMillis) {
         if (accumulatedPauseMillis < 0L) {
            throw new IllegalArgumentException("Negative accumulated pause time");
         }

         if (paused && pausedAtMillis <= 0L) {
            throw new IllegalArgumentException("A paused clock needs a start time");
         }

         if (!paused && pausedAtMillis != 0L) {
            throw new IllegalArgumentException("A running clock cannot have a pause start time");
         }

         this.paused = paused;
         this.pausedAtMillis = pausedAtMillis;
         this.accumulatedPauseMillis = accumulatedPauseMillis;
      }
   }
}
