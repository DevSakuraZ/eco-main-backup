import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

final class Keyall implements Listener {
   private final IceCurrencies plugin;
   private final Map<UUID, BukkitTask> countdowns = new HashMap<>();
   private final Set<String> warnedSounds = new HashSet<>();
   private Keyall.Settings settings;
   private Object crateKey;
   private Object keyBalanceApi;
   private Method addKeyMethod;
   private Method successMethod;
   private BukkitTask rewardTask;
   private long nextRewardAt;

   Keyall(IceCurrencies var1) {
      this.plugin = var1;
   }

   void start() {
      this.plugin.getServer().getPluginManager().registerEvents(this, this.plugin.suite());
      this.reload();
   }

   boolean reload() {
      Keyall.Settings var1;
      try {
         var1 = this.readSettings();
      } catch (IllegalArgumentException var3) {
         this.plugin.getLogger().log(Level.SEVERE, "Invalid keyall configuration; Keyall settings were not changed.", var3);
         return false;
      }

      Keyall.Settings var2 = this.settings;
      this.settings = var1;
      if (var2 == null || var2.intervalSeconds() != var1.intervalSeconds() || var2.enabled() != var1.enabled()) {
         this.nextRewardAt = System.currentTimeMillis() + var1.intervalSeconds() * 1000L;
      }

      this.bindKeyApi();
      this.updateRewardTask();
      return true;
   }

   private Keyall.Settings readSettings() {
      String var1 = "keyall.";
      long var2 = this.plugin.getConfig().getLong(var1 + "interval-seconds", 3600L);
      int var4 = this.plugin.getConfig().getInt(var1 + "amount", 1);
      int var5 = this.plugin.getConfig().getInt(var1 + "countdown-seconds", 5);
      String var6 = this.configString(var1 + "key-id", "common");
      String var7 = this.configString(var1 + "key-name", "Common");
      String var8 = this.configString(var1 + "crates-zone.world", "spawn");
      double var9 = this.plugin.getConfig().getDouble(var1 + "crates-zone.x", 0.5);
      double var11 = this.plugin.getConfig().getDouble(var1 + "crates-zone.y", 61.0);
      double var13 = this.plugin.getConfig().getDouble(var1 + "crates-zone.z", 0.5);
      float var15 = (float)this.plugin.getConfig().getDouble(var1 + "crates-zone.yaw", 0.0);
      float var16 = (float)this.plugin.getConfig().getDouble(var1 + "crates-zone.pitch", 0.0);
      if (var2 < 1L || var2 > 31536000L) {
         throw new IllegalArgumentException("keyall.interval-seconds must be between 1 and 31536000.");
      } else if (var4 < 1 || var4 > 100000) {
         throw new IllegalArgumentException("keyall.amount must be between 1 and 100000.");
      } else if (var5 < 1 || var5 > 60) {
         throw new IllegalArgumentException("keyall.countdown-seconds must be between 1 and 60.");
      } else if (var6 == null || var6.isBlank()) {
         throw new IllegalArgumentException("keyall.key-id must not be empty.");
      } else if (var7 == null || var7.isBlank()) {
         throw new IllegalArgumentException("keyall.key-name must not be empty.");
      } else if (var8 == null || var8.isBlank()) {
         throw new IllegalArgumentException("keyall.crates-zone.world must not be empty.");
      } else if (Double.isFinite(var9) && Double.isFinite(var11) && Double.isFinite(var13) && Float.isFinite(var15) && Float.isFinite(var16)) {
         return new Keyall.Settings(
            this.plugin.getConfig().getBoolean(var1 + "enabled", true),
            var2,
            var6.strip(),
            var7.strip(),
            var4,
            var5,
            var8.strip(),
            var9,
            var11,
            var13,
            var15,
            var16,
            this.configString(var1 + "sounds.countdown", "sounds:ui.inventory.scroll"),
            this.configString(var1 + "sounds.teleport", "minecraft:entity.player.teleport"),
            this.configString(var1 + "messages.key-received", "&aYou received {amount} {key} key(s)!"),
            this.configString(var1 + "messages.click-teleport", "&#54DAF4[CLICK TO TELEPORT] &7or type /crates to open it!"),
            this.configString(var1 + "messages.teleport-countdown", "&7Teleporting in &#54DAF4{seconds}s"),
            this.configString(var1 + "messages.teleported", "&aTeleported to the crates zone."),
            this.configString(var1 + "messages.teleport-cancelled", "&cTeleport cancelled because you entered combat."),
            this.configString(var1 + "messages.countdown-active", "&eYour teleport is already counting down."),
            this.configString(var1 + "messages.unavailable", "&cThe crates teleport is unavailable. Check the server config."),
            this.configString(var1 + "messages.teleport-failed", "&cTeleport failed. Please try again."),
            this.configString(var1 + "messages.reward-failed", "&cYour {key} Key could not be granted. Please contact an administrator."),
            this.configString(var1 + "messages.moved", "&cTeleport cancelled because you moved.")
         );
      } else {
         throw new IllegalArgumentException("keyall.crates-zone coordinates, yaw, and pitch must be finite.");
      }
   }

   private String configString(String var1, String var2) {
      String var3 = this.plugin.getConfig().getString(var1);
      return var3 == null ? var2 : var3;
   }

   private void bindKeyApi() {
      this.crateKey = null;
      this.keyBalanceApi = null;
      this.addKeyMethod = null;
      this.successMethod = null;
      if (this.settings != null && this.settings.enabled()) {
         Plugin var1 = this.plugin.getServer().getPluginManager().getPlugin("SakuraZCrates");
         if (var1 == null) {
            var1 = this.plugin.getServer().getPluginManager().getPlugin("ExcellentCrates");
         }

         if (var1 != null && var1.isEnabled()) {
            try {
               ClassLoader var2 = var1.getClass().getClassLoader();
               Class var3 = Class.forName("su.nightexpress.excellentcrates.api.ExcellentCratesAPI", true, var2);
               Object var4 = this.plugin.getServer().getServicesManager().load(var3);
               if (var4 == null) {
                  throw new IllegalStateException("ExcellentCrates API service is not registered.");
               }

               if (!(invoke(var3.getMethod("getKeysAPI"), var4) instanceof Optional var6 && !var6.isEmpty())) {
                  throw new IllegalStateException("ExcellentCrates key module is unavailable.");
               }

               Object var7 = var6.get();
               Class var8 = Class.forName("su.nightexpress.excellentcrates.api.key.KeysAPI", true, var2);
               Object var9 = invoke(var8.getMethod("getRegistry"), var7);
               Class var10 = Class.forName("su.nightexpress.engine.id.Identifier", true, var2);

               Object var11;
               try {
                  var11 = var10.getConstructor(String.class).newInstance(this.settings.keyId());
               } catch (InvocationTargetException var18) {
                  throw new IllegalArgumentException("Invalid keyall.key-id: " + this.settings.keyId(), var18.getCause());
               }

               Class var12 = Class.forName("su.nightexpress.excellentcrates.api.key.registry.KeyResolver", true, var2);
               Object var13 = invoke(var12.getMethod("resolveKey", var10), var9, var11);
               if (var13 == null) {
                  throw new IllegalStateException("ExcellentCrates has no key with id '" + this.settings.keyId() + "'.");
               }

               Class var14 = Class.forName("su.nightexpress.excellentcrates.api.key.CrateKey", true, var2);
               Object var15 = invoke(var8.getMethod("getBalanceAPI"), var7);
               Class var16 = Class.forName("su.nightexpress.excellentcrates.api.key.balance.KeyBalanceAPI", true, var2);
               Class var17 = Class.forName("su.nightexpress.engine.action.ActionResult", true, var2);
               this.crateKey = var13;
               this.keyBalanceApi = var15;
               this.addKeyMethod = var16.getMethod("addKey", Player.class, var14, int.class);
               this.successMethod = var17.getMethod("success");
            } catch (ReflectiveOperationException | IllegalArgumentException | IllegalStateException var19) {
               this.plugin
                  .getLogger()
                  .log(Level.SEVERE, "Keyall rewards are disabled. Check ExcellentCrates and keyall.key-id ('" + this.settings.keyId() + "').", var19);
            }
         } else {
            this.plugin.getLogger().warning("Keyall rewards are disabled: ExcellentCrates is unavailable.");
         }
      }
   }

   private void updateRewardTask() {
      boolean var1 = this.settings != null && this.settings.enabled() && this.crateKey != null && this.keyBalanceApi != null;
      if (!var1) {
         if (this.rewardTask != null) {
            this.rewardTask.cancel();
         }

         this.rewardTask = null;
      } else {
         if (this.rewardTask == null) {
            this.rewardTask = this.plugin.getServer().getScheduler().runTaskTimer(this.plugin.suite(), this::rewardTick, 20L, 20L);
         }
      }
   }

   String timeRemaining() {
      if (this.settings != null && this.settings.enabled() && this.crateKey != null) {
         long var1 = Math.max(0L, (this.nextRewardAt - System.currentTimeMillis() + 999L) / 1000L);
         return this.formatRemainingTime(var1);
      } else {
         return this.plugin.getConfig().getString("keyall.time-format.unavailable", "--");
      }
   }

   private String formatRemainingTime(long var1) {
      if (var1 < 0L) {
         throw new IllegalArgumentException("seconds must not be negative.");
      } else if (var1 >= 3600L) {
         long var3 = var1 / 3600L;
         long var5 = var1 % 3600L / 60L;
         long var7 = var1 % 60L;
         return var5 == 0L && var7 == 0L
            ? this.plugin.getConfig().getString("keyall.time-format.hours-only", "{hours}h").replace("{hours}", String.valueOf(var3))
            : this.plugin
               .getConfig()
               .getString("keyall.time-format.hours-minutes-seconds", "{hours}h {minutes}m {seconds}s")
               .replace("{hours}", String.valueOf(var3))
               .replace("{minutes}", String.valueOf(var5))
               .replace("{seconds}", String.valueOf(var7));
      } else {
         return var1 >= 60L
            ? this.plugin
               .getConfig()
               .getString("keyall.time-format.minutes-seconds", "{minutes}m {seconds}s")
               .replace("{minutes}", String.valueOf(var1 / 60L))
               .replace("{seconds}", String.valueOf(var1 % 60L))
            : this.plugin.getConfig().getString("keyall.time-format.seconds", "{seconds}s").replace("{seconds}", String.valueOf(var1));
      }
   }

   private void rewardTick() {
      if (this.settings != null && this.crateKey != null) {
         long var1 = System.currentTimeMillis();
         if (var1 >= this.nextRewardAt) {
            long var3 = this.settings.intervalSeconds() * 1000L;

            do {
               this.nextRewardAt += var3;
            } while (this.nextRewardAt <= var1);

            for (Player var6 : new ArrayList(this.plugin.getServer().getOnlinePlayers())) {
               this.grant(var6);
            }
         }
      }
   }

   private void grant(Player var1) {
      try {
         Object var2 = invoke(this.addKeyMethod, this.keyBalanceApi, var1, this.crateKey, this.settings.amount());
         if (!Boolean.TRUE.equals(invoke(this.successMethod, var2))) {
            var1.sendMessage(colored(this.settings.rewardFailedMessage().replace("{key}", this.settings.keyName())));
            this.plugin.getLogger().warning("ExcellentCrates rejected the Keyall reward for " + var1.getName() + ".");
            return;
         }

         String var3 = this.settings.receivedMessage().replace("{amount}", Integer.toString(this.settings.amount())).replace("{key}", this.settings.keyName());
         String var4 = this.settings.clickMessage().replace("{amount}", Integer.toString(this.settings.amount())).replace("{key}", this.settings.keyName());
         var1.sendMessage(colored(var3));
         var1.sendMessage(colored(var4).clickEvent(ClickEvent.runCommand("/crates")));
      } catch (IllegalStateException var5) {
         var1.sendMessage(colored(this.settings.rewardFailedMessage().replace("{key}", this.settings.keyName())));
         this.plugin.getLogger().log(Level.SEVERE, "Could not grant the configured Keyall reward to " + var1.getName(), var5);
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void command(PlayerCommandPreprocessEvent var1) {
      String message = var1.getMessage();
      int start = 1;
      int length = message.length();
      while (start < length && message.charAt(start) <= ' ') {
         start++;
      }

      int commandEnd = start;
      while (commandEnd < length && message.charAt(commandEnd) > ' ') {
         commandEnd++;
      }

      if (commandEnd == start) {
         return;
      }

      String command = message.substring(start, commandEnd).toLowerCase(Locale.ROOT);
      int namespaceSeparator = command.indexOf(':');
      if (namespaceSeparator >= 0) {
         if (!command.substring(0, namespaceSeparator).equals("sakurazcurrencies")) {
            return;
         }

         command = command.substring(namespaceSeparator + 1);
      }

      if (!command.equals("crates")) {
         return;
      }

      var1.setCancelled(true);
      Player player = var1.getPlayer();
      int argumentsStart = commandEnd;
      while (argumentsStart < length && message.charAt(argumentsStart) <= ' ') {
         argumentsStart++;
      }

      if (argumentsStart < length) {
         player.sendMessage(colored(this.plugin.getConfig().getString("keyall.messages.usage", "&cUsage: /crates")));
      } else {
         this.beginTeleport(player);
      }
   }

   private void beginTeleport(Player var1) {
      if (this.settings == null) {
         var1.sendMessage(
            colored(
               this.plugin.getConfig().getString("keyall.messages.invalid-config", "&cThe crates teleport is unavailable because keyall config is invalid.")
            )
         );
      } else if (!this.plugin.combatBlocked(var1, "crates")) {
         BukkitTask var2 = this.countdowns.get(var1.getUniqueId());
         if (var2 != null) {
            var1.sendMessage(colored(this.settings.activeMessage()));
         } else if (this.destination() == null) {
            var1.sendMessage(colored(this.settings.unavailableMessage()));
         } else {
            this.scheduleTeleport(var1, this.settings.countdownSeconds());
         }
      }
   }

   private void scheduleTeleport(Player var1, int var2) {
      String var3 = this.settings.countdownMessage().replace("{seconds}", Integer.toString(var2));
      var1.sendActionBar(colored(var3));
      this.play(var1, this.settings.countdownSound());
      UUID var4 = var1.getUniqueId();
      BukkitTask var5 = this.plugin.getServer().getScheduler().runTaskLater(this.plugin.suite(), () -> {
         this.countdowns.remove(var4);
         if (var1.isOnline()) {
            if (this.plugin.inCombat(var1)) {
               var1.sendMessage(colored(this.settings.cancelledMessage()));
            } else if (var2 > 1) {
               this.scheduleTeleport(var1, var2 - 1);
            } else {
               Location var4x = this.destination();
               if (var4x == null) {
                  var1.sendMessage(colored(this.settings.unavailableMessage()));
               } else {
                  if (var1.teleport(var4x, TeleportCause.PLUGIN)) {
                     this.play(var1, this.settings.teleportSound());
                     var1.sendMessage(colored(this.settings.teleportedMessage()));
                  } else {
                     var1.sendMessage(colored(this.settings.teleportFailedMessage()));
                  }
               }
            }
         }
      }, 20L);
      this.countdowns.put(var4, var5);
   }

   private Location destination() {
      if (this.settings == null) {
         return null;
      }

      World var1 = this.plugin.getServer().getWorld(this.settings.world());
      return var1 == null ? null : new Location(var1, this.settings.x(), this.settings.y(), this.settings.z(), this.settings.yaw(), this.settings.pitch());
   }

   void combatStarted(Player var1) {
      this.cancelCountdown(var1, this.settings.cancelledMessage());
   }

   private void cancelCountdown(Player var1, String var2) {
      BukkitTask var3 = this.countdowns.remove(var1.getUniqueId());
      if (var3 != null) {
         var3.cancel();
         if (var2 != null && var1.isOnline()) {
            var1.sendMessage(colored(var2));
         }
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void input(PlayerInputEvent var1) {
      Input var2 = var1.getInput();
      if (var2.isForward() || var2.isBackward() || var2.isLeft() || var2.isRight() || var2.isJump()) {
         this.cancelCountdown(var1.getPlayer(), this.settings.movedMessage());
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void teleport(PlayerTeleportEvent var1) {
      this.cancelCountdown(var1.getPlayer(), null);
   }

   @EventHandler
   public void quit(PlayerQuitEvent var1) {
      this.cancelCountdown(var1.getPlayer(), null);
   }

   private void play(Player var1, String var2) {
      if (var2 != null && !var2.isBlank()) {
         try {
            var1.playSound(var1.getLocation(), var2, 1.0F, 1.0F);
         } catch (RuntimeException var4) {
            if (this.warnedSounds.add(var2)) {
               this.plugin.getLogger().log(Level.WARNING, "Could not play Keyall sound '" + var2 + "'.", var4);
            }
         }
      }
   }

   private static Component colored(String var0) {
      return LegacyComponentSerializer.legacySection().deserialize(CurrencyMessages.colors(var0));
   }

   private static Object invoke(Method var0, Object var1, Object... var2) {
      try {
         return var0.invoke(var1, var2);
      } catch (InvocationTargetException var4) {
         throw new IllegalStateException("ExcellentCrates key API call failed.", var4.getCause());
      } catch (ReflectiveOperationException var5) {
         throw new IllegalStateException("ExcellentCrates key API call failed.", var5);
      }
   }

   void stop() {
      if (this.rewardTask != null) {
         this.rewardTask.cancel();
      }

      this.rewardTask = null;

      for (BukkitTask var2 : this.countdowns.values()) {
         var2.cancel();
      }

      this.countdowns.clear();
   }

   private record Settings(
      boolean enabled,
      long intervalSeconds,
      String keyId,
      String keyName,
      int amount,
      int countdownSeconds,
      String world,
      double x,
      double y,
      double z,
      float yaw,
      float pitch,
      String countdownSound,
      String teleportSound,
      String receivedMessage,
      String clickMessage,
      String countdownMessage,
      String teleportedMessage,
      String cancelledMessage,
      String activeMessage,
      String unavailableMessage,
      String teleportFailedMessage,
      String rewardFailedMessage,
      String movedMessage
   ) {
   }
}
