import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

final class NightVision extends SakuraZSuiteModule implements Listener {
   private final Set<UUID> enabledPlayers = new HashSet<>();
   private BukkitTask refreshTask;

   NightVision(SakuraZSuite var1) {
      super(var1, "NightVision");
   }

   @Override
   public void onEnable() {
      this.saveDefaultConfig();
      this.getCommand("nightvision").setExecutor(this);
      this.getServer().getPluginManager().registerEvents(this, this.suite);
      this.restartRefreshTask();
   }

   @Override
   void reloadModuleConfig() {
      super.reloadModuleConfig();
      if (this.isEnabled()) {
         this.restartRefreshTask();
      }
   }

   @Override
   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var1 instanceof Player var5) {
         if (var4.length != 0) {
            var5.sendMessage(this.message("usage", "&cUsage: /nightvision"));
            return true;
         }

         UUID var6 = var5.getUniqueId();
         boolean var7 = !this.suite.playerSettingEnabled(var6, "visuals.night-vision", false);

         try {
            this.suite.playerSettings().set(var6, "preferences.visuals.night-vision", var7 ? "ON" : "OFF");
         } catch (IOException var9) {
            this.getLogger().log(Level.SEVERE, "Could not save Night Vision preference for " + var5.getName(), var9);
            var5.sendMessage(this.message("save-failed", "&cCould not save your Night Vision preference."));
            return true;
         }

         this.applySettingsValue(var5, var7);
         var5.sendMessage(this.message(var7 ? "enabled" : "disabled", var7 ? "&aNight vision enabled." : "&cNight vision disabled."));
         return true;
      } else {
         var1.sendMessage(this.message("player-only", "&cOnly players can use this command."));
         return true;
      }
   }

   void applySettingsValue(Player var1, boolean var2) {
      UUID var3 = var1.getUniqueId();
      if (var2) {
         this.enabledPlayers.add(var3);
         this.refreshEffect(var1);
      } else {
         this.enabledPlayers.remove(var3);
         var1.removePotionEffect(PotionEffectType.NIGHT_VISION);
      }
   }

   @EventHandler
   public void onPlayerJoin(PlayerJoinEvent var1) {
      Player var2 = var1.getPlayer();
      if (this.suite.playerSettingEnabled(var2.getUniqueId(), "visuals.night-vision", false)) {
         this.enabledPlayers.add(var2.getUniqueId());
         this.refreshEffect(var2);
      } else {
         this.enabledPlayers.remove(var2.getUniqueId());
      }
   }

   @EventHandler
   public void onPlayerRespawn(PlayerRespawnEvent var1) {
      Player var2 = var1.getPlayer();
      if (!this.suite.playerSettingEnabled(var2.getUniqueId(), "visuals.night-vision", false)) {
         this.enabledPlayers.remove(var2.getUniqueId());
      } else {
         this.enabledPlayers.add(var2.getUniqueId());
         this.getServer().getScheduler().runTask(this.suite, () -> {
            if (var2.isOnline() && this.enabledPlayers.contains(var2.getUniqueId())) {
               this.refreshEffect(var2);
            }
         });
      }
   }

   @Override
   public void onDisable() {
      if (this.refreshTask != null) {
         this.refreshTask.cancel();
         this.refreshTask = null;
      }

      for (UUID var2 : this.enabledPlayers) {
         Player var3 = this.getServer().getPlayer(var2);
         if (var3 != null) {
            var3.removePotionEffect(PotionEffectType.NIGHT_VISION);
         }
      }

      this.enabledPlayers.clear();
   }

   private void restartRefreshTask() {
      if (this.refreshTask != null) {
         this.refreshTask.cancel();
      }

      this.refreshTask = this.getServer().getScheduler().runTaskTimer(this.suite, this::refreshOnlinePlayers, 20L, 20L);
   }

   private void refreshOnlinePlayers() {
      if (this.enabledPlayers.isEmpty()) {
         return;
      }

      for (UUID var2 : this.enabledPlayers) {
         Player var3 = this.getServer().getPlayer(var2);
         if (var3 != null) {
            this.refreshEffect(var3);
         }
      }
   }

   private void refreshEffect(Player var1) {
      PotionEffect var2 = var1.getPotionEffect(PotionEffectType.NIGHT_VISION);
      if (var2 == null || !var2.isInfinite()) {
         var1.addPotionEffect(new PotionEffect(PotionEffectType.NIGHT_VISION, -1, 0, true, false, false), true);
      }
   }

   private String message(String var1, String var2) {
      return CurrencyMessages.colors(this.getConfig().getString("messages." + var1, var2));
   }
}
