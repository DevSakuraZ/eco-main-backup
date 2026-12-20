import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

public final class SakuraZLoginRequiredEvent extends Event {
   private static final HandlerList HANDLERS = new HandlerList();
   private final Player player;

   public SakuraZLoginRequiredEvent(Player var1) {
      this.player = var1;
   }

   public Player getPlayer() {
      return this.player;
   }

   public HandlerList getHandlers() {
      return HANDLERS;
   }

   public static HandlerList getHandlerList() {
      return HANDLERS;
   }
}
