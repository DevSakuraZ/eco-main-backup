import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

final class CandyExpansion extends PlaceholderExpansion {
   private final SakuraZChristmas plugin;

   CandyExpansion(SakuraZChristmas var1) {
      this.plugin = var1;
   }

   public String getIdentifier() {
      return "candy";
   }

   public String getAuthor() {
      return "SakuraZ";
   }

   public String getVersion() {
      return this.plugin.getDescription().getVersion();
   }

   public boolean persist() {
      return true;
   }

   public String onRequest(OfflinePlayer var1, String var2) {
      if (!var2.isEmpty() && !var2.equalsIgnoreCase("balance")) {
         return null;
      } else if (var1 == null) {
         return "0";
      } else {
         return !this.plugin.suite().playerSettingEnabled(var1.getUniqueId(), "scoreboard.show-candy", true)
            ? ""
            : CandyAmountFormat.format(this.plugin.getCandyBalance(var1.getUniqueId()));
      }
   }
}
