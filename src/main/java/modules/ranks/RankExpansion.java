import java.util.UUID;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.clip.placeholderapi.expansion.Relational;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

final class RankExpansion extends PlaceholderExpansion implements Relational {
   private final SakuraZRanks plugin;

   RankExpansion(SakuraZRanks var1) {
      this.plugin = var1;
   }

   public String getIdentifier() {
      return "sakurazranks";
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
      UUID var3 = var1 == null ? null : var1.getUniqueId();
      return this.plugin.placeholder(var3, var2);
   }

   @Override
   public String onPlaceholderRequest(Player var1, Player var2, String var3) {
      if (var1 == null || var2 == null) {
         return null;
      }

      return this.plugin.relationalPlaceholder(var1, var2, var3);
   }
}
