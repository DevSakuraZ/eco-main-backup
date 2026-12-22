import java.util.Set;

final class RankLeasePolicy {
   private RankLeasePolicy() {
   }

   static Set<String> restore(RankLeasePolicy.Lease var0, Set<String> var1, String var2) {
      if (!var1.contains(var0.rankId())) {
         return Set.copyOf(var1);
      } else if (!var0.previousRankIds().isEmpty()) {
         return var0.previousRankIds();
      } else {
         return var2 == null ? Set.of() : Set.of(var2);
      }
   }

   record Lease(String rankId, long expiresAtMillis, Set<String> previousRankIds) {
      Lease(String rankId, long expiresAtMillis, Set<String> previousRankIds) {
         if (rankId == null || rankId.isBlank()) {
            throw new IllegalArgumentException("rankId cannot be blank.");
         }

         if (expiresAtMillis <= 0L) {
            throw new IllegalArgumentException("expiresAtMillis must be positive.");
         }

         previousRankIds = Set.copyOf(previousRankIds);
         this.rankId = rankId;
         this.expiresAtMillis = expiresAtMillis;
         this.previousRankIds = previousRankIds;
      }

      boolean expired(long var1) {
         return var1 >= this.expiresAtMillis;
      }
   }
}
