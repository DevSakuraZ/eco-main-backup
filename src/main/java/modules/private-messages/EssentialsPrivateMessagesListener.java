import net.ess3.api.events.PrivateMessagePreSendEvent;
import net.ess3.api.events.PrivateMessageSentEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

final class EssentialsPrivateMessagesListener implements Listener {
   private final PrivateMessages module;

   EssentialsPrivateMessagesListener(PrivateMessages var1) {
      this.module = var1;
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void onPrivateMessagePreSend(PrivateMessagePreSendEvent var1) {
      if (this.module.isModuleActive()) {
         var1.setMessage(this.module.formatBody(var1.getMessage(), var1.getSender().getName(), var1.getRecipient().getName()));
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void onPrivateMessageSent(PrivateMessageSentEvent var1) {
      if (this.module.isModuleActive() && var1.getResponse().isSuccess()) {
         Player var2 = this.module.getServer().getPlayer(var1.getRecipient().getUUID());
         if (var2 != null) {
            this.module.playReceivedSound(var2);
         }
      }
   }
}
