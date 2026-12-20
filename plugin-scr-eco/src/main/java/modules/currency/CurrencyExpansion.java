import java.util.Locale;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

public final class CurrencyExpansion extends PlaceholderExpansion {
   private final IceCurrencies plugin;

   public CurrencyExpansion(IceCurrencies var1) {
      this.plugin = var1;
   }

   public String getIdentifier() {
      return "icesmp";
   }

   public String getAuthor() {
      return "GPT-SMP";
   }

   public String getVersion() {
      return "1.0.0";
   }

   public boolean persist() {
      return true;
   }

   public String onRequest(OfflinePlayer var1, String var2) {
      String var3 = var2.toLowerCase(Locale.ROOT);
      if (var3.startsWith("top_")) {
         return this.plugin.leaderboardTopPlaceholder(var3);
      }

      if (var3.startsWith("player_")) {
         return var1 == null ? "" : this.plugin.leaderboardPlayerPlaceholder(var3, var1.getUniqueId());
      }

      switch (var3) {
         case "kill_stats":
         case "death_stats":
         case "mob_kill_stats":
         case "block_place_stats":
         case "block_broken_stats":
            return var1 == null ? "" : this.plugin.leaderboardPlayerStatPlaceholder(var3, var1.getUniqueId());
         default:
            if (var1 == null) {
               return "0";
            } else if ((var3.equals("money") || var3.equals("money_raw"))
               && !this.plugin.suite().playerSettingEnabled(var1.getUniqueId(), "scoreboard.show-money", true)) {
               return "";
            } else if ((var3.equals("shard") || var3.equals("shard_raw"))
               && !this.plugin.suite().playerSettingEnabled(var1.getUniqueId(), "scoreboard.show-shards", true)) {
               return "";
            } else {
               return switch (var3) {
                  case "money" -> this.plugin.value(var1.getUniqueId(), 0);
                  case "shard" -> this.plugin.value(var1.getUniqueId(), 1);
                  case "money_raw" -> this.plugin.rawValue(var1.getUniqueId(), 0);
                  case "shard_raw" -> this.plugin.rawValue(var1.getUniqueId(), 1);
                  default -> null;
               };
            }
      }
   }
}
