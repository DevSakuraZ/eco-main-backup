final class CountdownTime {
   private CountdownTime() {
   }

   static long remainingMinutes(long var0) {
      return var0 <= 1000L ? 0L : (var0 - 1000L) / 60000L;
   }
}
