import java.util.Locale;
import java.util.Objects;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

final class JoinMessage extends SakuraZSuiteModule implements Listener {
   private static final String ROLE_JOIN_SUFFIX = "-join";

   JoinMessage(SakuraZSuite suite) {
      super(suite, "JoinMessage");
   }

   @Override
   public void onEnable() {
      this.saveDefaultConfig();
      this.getServer().getPluginManager().registerEvents(this, this.suite);
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onPlayerJoin(PlayerJoinEvent event) {
      Player player = event.getPlayer();
      if (this.suite.isPlayerVanished(player)) {
         event.setJoinMessage(null);
         return;
      }
      boolean firstJoin = !player.hasPlayedBefore() && this.getConfig().getBoolean("first-join.enabled", true);
      if (this.getConfig().getBoolean("join-leave.enabled", true) && !firstJoin) {
         event.setJoinMessage(null);
         String joinMessage = this.formatMessage(this.getConfig().getString("messages.join", "+ %player%"), player);
         this.getServer().getScheduler().runTask(this.suite, () -> this.broadcast(joinMessage));
      }

      if (firstJoin) {
         String message = Objects.requireNonNull(
            this.getConfig().getString("first-join.message"),
            "Missing JoinMessage message: first-join.message"
         );
         int playerNumber = this.getPlayerNumber(player);
         message = message.replace("{player}", player.getName())
            .replace("%player%", player.getName())
            .replace("{count}", Integer.toString(playerNumber))
            .replace("{ordinal}", ordinalSuffix(playerNumber));
         message = ChatColor.translateAlternateColorCodes('&', HexColorFormat.translate(message));
         event.setJoinMessage(null);
         this.broadcast(message);
      }

      if (this.getConfig().getBoolean("enabled", true)) {
         this.sendPermissionJoinMessages(player);
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onPlayerQuit(PlayerQuitEvent event) {
      if (this.suite.isPlayerVanished(event.getPlayer())) {
         event.setQuitMessage(null);
         return;
      }
      if (this.getConfig().getBoolean("join-leave.enabled", true)) {
         event.setQuitMessage(null);
         String quitMessage = this.formatMessage(this.getConfig().getString("messages.leave", "- %player%"), event.getPlayer());
         this.getServer().getScheduler().runTask(this.suite, () -> this.broadcast(quitMessage));
      }
   }

   private void broadcast(String message) {
      for (Player onlinePlayer : this.getServer().getOnlinePlayers()) {
         onlinePlayer.sendMessage(message);
      }
   }

   private void sendPermissionJoinMessages(Player joiningPlayer) {
      ConfigurationSection messages = this.getConfig().getConfigurationSection("messages");
      if (messages == null) {
         return;
      }

      for (String messageKey : messages.getKeys(false)) {
         if (!messageKey.endsWith(ROLE_JOIN_SUFFIX)) {
            continue;
         }

         String role = messageKey.substring(0, messageKey.length() - ROLE_JOIN_SUFFIX.length());
         String permission = (role + "join").toLowerCase(Locale.ROOT);
         if (!joiningPlayer.hasPermission(permission)) {
            continue;
         }

         String message = messages.getString(messageKey);
         if (message == null) {
            continue;
         }

         message = this.formatMessage(message, joiningPlayer);
         String sound = this.getConfig().getString("sounds." + messageKey);
         if (sound == null && messageKey.equalsIgnoreCase("owner-join")) {
            sound = this.getConfig().getString("sound", "block.beacon.activate");
         }

         this.broadcast(message);
         for (Player onlinePlayer : this.getServer().getOnlinePlayers()) {
            if (sound != null && !sound.isBlank()) {
               try {
                  onlinePlayer.playSound(onlinePlayer.getLocation(), sound, 1.0F, 1.0F);
               } catch (IllegalArgumentException exception) {
                  this.getLogger().warning("Could not play JoinMessage sound '" + sound + "': " + exception.getMessage());
                  sound = null;
               }
            }
         }

         return;
      }
   }

   private String formatMessage(String message, Player player) {
      String formatted = message.replace("%player%", player.getName()).replace("{player}", player.getName());
      return ChatColor.translateAlternateColorCodes('&', HexColorFormat.translate(formatted));
   }

   private int getPlayerNumber(Player player) {
      int playerNumber = 1;
      for (OfflinePlayer offlinePlayer : this.getServer().getOfflinePlayers()) {
         if (!offlinePlayer.getUniqueId().equals(player.getUniqueId())) {
            playerNumber++;
         }
      }

      return playerNumber;
   }

   static String ordinalSuffix(int number) {
      int lastTwoDigits = number % 100;
      if (lastTwoDigits >= 11 && lastTwoDigits <= 13) {
         return "th";
      }

      return switch (number % 10) {
         case 1 -> "st";
         case 2 -> "nd";
         case 3 -> "rd";
         default -> "th";
      };
   }
}
