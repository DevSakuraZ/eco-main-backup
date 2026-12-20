import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

public final class KeyallExpansion extends PlaceholderExpansion {
   private final Keyall keyall;

   public KeyallExpansion(Keyall var1) {
      this.keyall = var1;
   }

   public String getIdentifier() {
      return "keyall";
   }

   public String getAuthor() {
      return "SakuraZ";
   }

   public String getVersion() {
      return "1.0.0";
   }

   public boolean persist() {
      return true;
   }

   public String onRequest(OfflinePlayer var1, String var2) {
      return var2.equalsIgnoreCase("time") ? this.keyall.timeRemaining() : null;
   }
}
