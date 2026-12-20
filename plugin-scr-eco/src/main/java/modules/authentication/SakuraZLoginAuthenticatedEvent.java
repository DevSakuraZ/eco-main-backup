import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

public final class SakuraZLoginAuthenticatedEvent extends Event {
   private static final HandlerList HANDLERS = new HandlerList();
   private final Player player;

   public SakuraZLoginAuthenticatedEvent(Player var1) {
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
