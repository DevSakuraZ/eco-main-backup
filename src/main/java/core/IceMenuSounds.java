import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

final class IceMenuSounds {
   static void listed(Player var0) {
      play(var0, Sound.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 1.0F);
   }

   static void bought(Player var0) {
      play(var0, Sound.ENTITY_ARROW_HIT_PLAYER, 1.0F);
   }

   static void sold(Player var0) {
      play(var0, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0F);
   }

   static void click(Player var0) {
      play(var0, Sound.UI_BUTTON_CLICK, 0.45F);
   }

   static void page(Player var0) {
      play(var0, Sound.ITEM_BOOK_PAGE_TURN, 1.0F);
   }

   static void shulkerPreviewOpened(Player var0) {
      play(var0, Sound.BLOCK_SHULKER_BOX_OPEN, 1.0F);
   }

   static void shulkerPreviewClosed(Player var0) {
      play(var0, Sound.BLOCK_SHULKER_BOX_CLOSE, 1.0F);
   }

   static void orderDelivering(Player var0) {
      play(var0, Sound.ENTITY_MINECART_RIDING, 0.7F);
   }

   static void stopOrderDelivery(Player var0) {
      var0.stopSound(Sound.ENTITY_MINECART_RIDING);
   }

   static void orderDelivered(Player var0) {
      stopOrderDelivery(var0);
      play(var0, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0F);
   }

   private static void play(Player var0, Sound var1, float var2) {
      if (!(
         Bukkit.getPluginManager().getPlugin("SakuraMainEconomy") instanceof SakuraZSuite var3
            && !var3.playerSettingEnabled(var0.getUniqueId(), "notifications.server-sounds", true)
      )) {
         try {
            var0.playSound(var0.getLocation(), var1, var2, 1.0F);
         } catch (RuntimeException var5) {
            Bukkit.getLogger().log(Level.WARNING, "[SakuraZCurrencies] Could not play menu sound " + var1, var5);
         }
      }
   }
}
