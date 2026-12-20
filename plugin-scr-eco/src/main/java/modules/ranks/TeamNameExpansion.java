import java.util.UUID;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

final class TeamNameExpansion extends PlaceholderExpansion {
   private final SakuraZTeam plugin;

   TeamNameExpansion(SakuraZTeam var1) {
      this.plugin = var1;
   }

   public String getIdentifier() {
      return "team";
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
      if (!"name".equalsIgnoreCase(var2)) {
         return null;
      }

      UUID var3 = var1 == null ? null : var1.getUniqueId();
      return var3 != null && !this.plugin.suite().playerSettingEnabled(var3, "scoreboard.show-team", true) ? "" : this.plugin.placeholderTeamName(var3);
   }
}
