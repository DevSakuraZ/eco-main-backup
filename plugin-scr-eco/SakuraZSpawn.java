import io.papermc.paper.event.player.AsyncPlayerSpawnLocationEvent;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

public final class SakuraZSpawn extends SakuraZSuiteModule implements Listener, CommandExecutor {
   private static final String SPAWN_WORLD = "spawn";
   private static final int COUNTDOWN_SECONDS = 5;
   private final Map<UUID, SakuraZSpawn.Countdown> countdowns = new HashMap<>();
   private final Map<UUID, SakuraZSpawn.StoredLocation> loginReturnLocations = new HashMap<>();
   private final Set<UUID> firstJoinConnections = ConcurrentHashMap.newKeySet();
   private final Map<UUID, Integer> afkSeconds = new HashMap<>();
   private final Map<UUID, Location> corners = new HashMap<>();
   private final List<SakuraZSpawn.Zone> zones = new ArrayList<>();
   private static final LegacyComponentSerializer TEXT = LegacyComponentSerializer.builder().character('&').hexColors().build();
   private BukkitTask afkTask;
   private boolean combatCheckQueued;

   public SakuraZSpawn(SakuraZSuite var1) {
      super(var1, "SakuraZSpawn");
   }

   @Override
   public void onEnable() {
      this.saveDefaultConfig();
      this.loadZones();

      try {
         this.loadLoginReturnLocations();
      } catch (IOException var2) {
         throw new IllegalStateException("Could not load login return locations.", var2);
      }

      this.getCommand("spawn").setExecutor(this);
      this.getCommand("afk").setExecutor(this);
      this.getCommand("setafkzone").setExecutor(this);
      this.getCommand("removeafkzone").setExecutor(this);
      this.getServer().getPluginManager().registerEvents(this, this.suite);
      this.afkTask = this.getServer().getScheduler().runTaskTimer(this.suite, this::afkTick, 20L, 20L);
   }

   @Override
   public void onDisable() {
      try {
         this.saveLoginReturnLocations();
      } catch (IOException var2) {
         this.getLogger().log(Level.SEVERE, "Could not save login return locations.", var2);
      }

      this.countdowns.values().forEach(var0 -> var0.task.cancel());
      this.countdowns.clear();
      if (this.afkTask != null) {
         this.afkTask.cancel();
      }

      this.afkTask = null;
      this.afkSeconds.clear();
      this.corners.clear();
   }

   @Override
   void reloadModuleConfig() {
      this.reloadConfig();
      this.loadZones();
   }

   private Component message(String var1, String... var2) {
      String var3 = this.getConfig()
         .getString("messages." + var1, this.getConfig().getString("messages.missing", "&cMissing message: {key}"))
         .replace("{key}", var1);

      for (byte var4 = 0; var4 + 1 < var2.length; var4 += 2) {
         var3 = var3.replace("{" + var2[var4] + "}", var2[var4 + 1]);
      }

      return TEXT.deserialize(var3).decoration(TextDecoration.ITALIC, false);
   }

   private void tell(CommandSender var1, String var2, String... var3) {
      var1.sendMessage(this.message(var2, var3));
   }

   private String defaultZoneName() {
      return this.getConfig().getString("defaults.afk-zone-name", "afk-{number}").replace("{number}", String.valueOf(this.zones.size() + 1));
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onFirstSpawn(AsyncPlayerSpawnLocationEvent var1) {
      if (var1.isNewPlayer()) {
         UUID var2 = var1.getConnection().getProfile().getId();
         if (var2 != null) {
            this.firstJoinConnections.add(var2);
         }

         try {
            Location var3 = (Location)this.getServer().getScheduler().callSyncMethod(this.suite, this::getFirstJoinSpawnLocation).get(5L, TimeUnit.SECONDS);
            if (var3 == null) {
               this.getLogger().warning("First-join spawn world is not loaded; using the server's fallback spawn.");
            } else {
               var1.setSpawnLocation(var3);
            }
         } catch (InterruptedException var4) {
            Thread.currentThread().interrupt();
            this.getLogger().warning("Could not resolve first-join spawn before login; using the server's fallback spawn.");
         } catch (ExecutionException | TimeoutException var5) {
            this.getLogger().log(Level.SEVERE, "Could not resolve first-join spawn before login", var5);
         }
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void onFirstJoinFallback(PlayerJoinEvent var1) {
      Player var2 = var1.getPlayer();
      UUID var3 = var2.getUniqueId();
      if (isFirstJoinPlayer(var2.hasPlayedBefore(), this.firstJoinConnections.contains(var3))) {
         this.getServer().getScheduler().runTaskLater(this.suite, () -> {
            if (var2.isOnline() && !this.loginReturnLocations.containsKey(var3)) {
               Location var3x = this.getFirstJoinSpawnLocation();
               if (var3x == null) {
                  this.getLogger().warning("First-join spawn world is not loaded; could not move " + var2.getName() + ".");
               } else if (var2.getWorld().getUID().equals(var3x.getWorld().getUID())) {
                  this.firstJoinConnections.remove(var3);
               } else if (!var2.teleport(var3x, TeleportCause.PLUGIN)) {
                  this.getLogger().warning("Could not move first-time player " + var2.getName() + " to the configured first-join spawn.");
               } else {
                  var2.setFallDistance(0.0F);
                  this.firstJoinConnections.remove(var3);
               }
            }
         }, 1L);
      }
   }

   @EventHandler
   public void onLoginRequired(SakuraZLoginRequiredEvent var1) {
      this.holdForAuthentication(var1.getPlayer());
   }

   @EventHandler
   public void onLoginAuthenticated(SakuraZLoginAuthenticatedEvent var1) {
      this.restoreLoginReturnLocation(var1.getPlayer());
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onRespawn(PlayerRespawnEvent var1) {
      Location var2 = this.getConfiguredSpawnLocation();
      if (var2 != null) {
         var1.setRespawnLocation(var2);
      }
   }

   @Override
   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var1 instanceof Player var5) {
         switch (var2.getName().toLowerCase(Locale.ROOT)) {
            case "spawn":
               return this.spawnCommand(var5, var4);
            case "afk":
               return this.afkCommand(var5, var4);
            case "setafkzone":
               return this.setAfkZone(var5, var4);
            case "removeafkzone":
               return this.removeAfkZone(var5, var4);
            default:
               return true;
         }
      } else {
         this.tell(var1, "player-only");
         return true;
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onRootCommand(PlayerCommandPreprocessEvent var1) {
      String[] var2 = var1.getMessage().substring(1).trim().split("\\s+");
      if (var2.length != 0) {
         String var3 = var2[0].toLowerCase(Locale.ROOT);
         int var4 = var3.indexOf(58);
         if (var4 >= 0) {
            if (!var3.substring(0, var4).equalsIgnoreCase("sakurazspawn")) {
               return;
            }

            var3 = var3.substring(var4 + 1);
         }

         if (var3.equals("spawn") || var3.equals("afk")) {
            var1.setCancelled(true);
            String[] var5 = Arrays.copyOfRange(var2, 1, var2.length);
            if (var3.equals("spawn")) {
               this.spawnCommand(var1.getPlayer(), var5);
            } else {
               this.afkCommand(var1.getPlayer(), var5);
            }
         }
      }
   }

   private boolean spawnCommand(Player var1, String[] var2) {
      if (!var1.hasPermission("sakurazspawn.use")) {
         this.tell(var1, "no-permission-spawn");
         return true;
      }

      if (var2.length != 0) {
         this.tell(var1, "usage-spawn");
         return true;
      }

      SakuraZSpawn.Countdown var3 = this.countdowns.get(var1.getUniqueId());
      if (var3 != null) {
         if (var3.spawn) {
            this.cancelCountdown(var1, "countdown-cancelled");
            return true;
         } else {
            this.tell(var1, "teleport-pending");
            return true;
         }
      } else if (this.getConfiguredSpawnLocation() == null) {
         this.tell(var1, "spawn-unavailable");
         return true;
      } else {
         this.scheduleCountdown(var1, 5, true);
         return true;
      }
   }

   private boolean afkCommand(Player var1, String[] var2) {
      if (!var1.hasPermission("sakurazspawn.afk")) {
         this.tell(var1, "no-permission-afk");
         return true;
      }

      if (var2.length != 0) {
         this.tell(var1, "usage-afk");
         return true;
      }

      SakuraZSpawn.Countdown var3 = this.countdowns.get(var1.getUniqueId());
      if (var3 != null) {
         if (!var3.spawn) {
            this.cancelCountdown(var1, "countdown-cancelled");
            return true;
         } else {
            this.tell(var1, "teleport-pending");
            return true;
         }
      } else if (this.zones.isEmpty()) {
         this.tell(var1, "no-afk-zone");
         return true;
      } else {
         this.scheduleCountdown(var1, 5, false);
         return true;
      }
   }

   private void scheduleCountdown(Player var1, int var2, boolean var3) {
      var1.sendActionBar(this.message(var3 ? "countdown-spawn" : "countdown-afk", "seconds", String.valueOf(var2)));
      this.playCountdownSound(var1, var3);
      BukkitTask var4 = this.getServer().getScheduler().runTaskLater(this.suite, () -> {
         this.countdowns.remove(var1.getUniqueId());
         if (var1.isOnline()) {
            int var4x = var2 - 1;
            if (var4x > 0) {
               this.scheduleCountdown(var1, var4x, var3);
            } else {
               Location var5 = var3 ? this.getConfiguredSpawnLocation() : this.getAfkDestination();
               if (var5 == null) {
                  this.tell(var1, var3 ? "spawn-unavailable" : "no-afk-zone");
               } else {
                  if (var1.teleport(var5, TeleportCause.PLUGIN)) {
                     if (var3) {
                        this.playSound(var1, var1.getLocation(), "minecraft:entity.player.teleport");
                        this.tell(var1, "spawn-success");
                     } else {
                        this.tell(var1, "afk-success");
                        this.showAfkTitle(var1);
                     }
                  } else {
                     this.tell(var1, "teleport-failed");
                  }
               }
            }
         }
      }, 20L);
      this.countdowns.put(var1.getUniqueId(), new SakuraZSpawn.Countdown(var4, var3));
   }

   private void playCountdownSound(Player var1, boolean var2) {
      if (var2) {
         String var3 = this.getConfig().getString("sounds.countdown", "minecraft:ui.button.click");
         String var4 = this.getConfig().getString("sounds.countdown-fallback", "minecraft:ui.button.click");
         float var5 = (float)this.getConfig().getDouble("sounds.countdown-volume", 1.0);
         float var6 = (float)this.getConfig().getDouble("sounds.countdown-pitch", 1.0);
         if (!Float.isFinite(var5) || var5 < 0.0F || !Float.isFinite(var6) || var6 <= 0.0F) {
            this.getLogger().warning("Invalid spawn countdown sound volume or pitch.");
            return;
         }

         try {
            var1.playSound(var1.getLocation(), var3, var5, var6);
         } catch (IllegalArgumentException var10) {
            this.getLogger().warning("Could not play countdown sound '" + var3 + "': " + var10.getMessage());
            if (var3.equalsIgnoreCase(var4)) {
               return;
            }

            try {
               var1.playSound(var1.getLocation(), var4, var5, var6);
            } catch (IllegalArgumentException var9) {
               this.getLogger().log(Level.SEVERE, "Could not play fallback countdown sound '" + var4 + "'.", var9);
            }
         }
      } else {
         var1.playSound(var1.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1.0F, 1.0F);
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void cancelCountdownOnCombatHit(EntityDamageByEntityEvent var1) {
      if (var1.getEntity() instanceof Player && !this.countdowns.isEmpty() && !this.combatCheckQueued) {
         this.combatCheckQueued = true;
         this.getServer().getScheduler().runTask(this.suite, () -> {
            this.combatCheckQueued = false;

            for (UUID var2 : new ArrayList<>(this.countdowns.keySet())) {
               Player var3 = this.getServer().getPlayer(var2);
               if (var3 != null && this.isCombatTagged(var3)) {
                  this.cancelCountdown(var3, "combat-cancelled");
               }
            }
         });
      }
   }

   private boolean isCombatTagged(Player var1) {
      long var2 = System.currentTimeMillis();

      for (MetadataValue var5 : var1.getMetadata("icesmp-combat-until")) {
         Plugin var6 = var5.getOwningPlugin();
         if (var6 == this.suite() && this.suite().isModuleEnabled("SakuraZCurrencies") && var5.asLong() > var2) {
            return true;
         }
      }

      return false;
   }

   private void showAfkTitle(Player var1) {
      var1.showTitle(Title.title(this.message("afk-title"), this.message("afk-subtitle")));
   }

   private void playSound(Player var1, Location var2, String var3) {
      try {
         var1.playSound(var2, var3, 1.0F, 1.0F);
      } catch (RuntimeException var5) {
         this.getLogger().warning("Could not play sound " + var3 + ": " + var5.getMessage());
      }
   }

   private Location getAfkDestination() {
      for (SakuraZSpawn.Zone var2 : this.zones) {
         World var3 = this.getServer().getWorld(var2.world);
         if (var3 != null) {
            return new Location(var3, var2.destX, var2.destY, var2.destZ, var2.yaw, var2.pitch);
         }
      }

      return null;
   }

   private Location getConfiguredSpawnLocation() {
      World var1 = this.getServer().getWorld(this.getConfig().getString("spawn.world", "spawn"));
      return var1 == null
         ? null
         : new Location(
            var1,
            this.getConfig().getDouble("spawn.x", 0.5),
            this.getConfig().getDouble("spawn.y", 61.0),
            this.getConfig().getDouble("spawn.z", 0.5),
            (float)this.getConfig().getDouble("spawn.yaw", 0.0),
            (float)this.getConfig().getDouble("spawn.pitch", 0.0)
         );
   }

   private Location getFirstJoinSpawnLocation() {
      if (!this.getConfig().getBoolean("first-join-spawn.enabled", true)) {
         return this.getConfiguredSpawnLocation();
      }

      String var1 = "first-join-spawn";
      String var2 = this.getConfig().getString("spawn.world", "spawn");
      World var3 = this.getServer().getWorld(this.getConfig().getString(var1 + ".world", var2));
      return var3 == null
         ? null
         : new Location(
            var3,
            this.getConfig().getDouble(var1 + ".x", this.getConfig().getDouble("spawn.x", 0.5)),
            this.getConfig().getDouble(var1 + ".y", this.getConfig().getDouble("spawn.y", 61.0)),
            this.getConfig().getDouble(var1 + ".z", this.getConfig().getDouble("spawn.z", 0.5)),
            (float)this.getConfig().getDouble(var1 + ".yaw", this.getConfig().getDouble("spawn.yaw", 0.0)),
            (float)this.getConfig().getDouble(var1 + ".pitch", this.getConfig().getDouble("spawn.pitch", 0.0))
         );
   }

   private void holdForAuthentication(Player var1) {
      UUID var2 = var1.getUniqueId();
      Location var3 = this.getAuthenticationHoldLocation();
      if (var3 == null) {
         this.getLogger().severe("The configured authentication hold world is unavailable for " + var1.getName() + ".");
         var1.kick(this.message("authentication-world-unavailable"));
      } else {
         SakuraZSpawn.StoredLocation var4 = this.loginReturnLocations.get(var2);
         SakuraZSpawn.StoredLocation var5 = var4 == null ? SakuraZSpawn.StoredLocation.from(var1.getLocation()) : var4;
         Location var6 = isFirstJoinPlayer(var1.hasPlayedBefore(), this.firstJoinConnections.contains(var2)) ? this.getFirstJoinSpawnLocation() : null;
         SakuraZSpawn.StoredLocation var7 = var6 == null ? this.applyLogoutSpawn(var5) : SakuraZSpawn.StoredLocation.from(var6);
         boolean var8 = var1.getWorld().getUID().equals(var3.getWorld().getUID());
         if (var4 == null && var8 && !this.isLogoutRedirectWorld(var1.getWorld().getName())) {
            var7 = SakuraZSpawn.StoredLocation.from(var3);
         }

         this.loginReturnLocations.put(var2, var7);

         try {
            this.saveLoginReturnLocations();
         } catch (IOException var10) {
            this.getLogger().log(Level.SEVERE, "Could not save return location for " + var1.getName(), var10);
            var1.kick(this.message("return-location-save-failed"));
            return;
         }

         if (!this.samePosition(var1.getLocation(), var3) && !var1.teleport(var3, TeleportCause.PLUGIN)) {
            this.getLogger().severe("Could not place unauthenticated player " + var1.getName() + " in the configured hold location.");
            var1.kick(this.message("authentication-world-unavailable"));
         }
      }
   }

   private void restoreLoginReturnLocation(Player var1) {
      UUID var2 = var1.getUniqueId();
      SakuraZSpawn.StoredLocation var3 = this.loginReturnLocations.get(var2);
      if (var3 != null) {
         World var4 = this.getServer().getWorld(var3.world());
         if (var4 == null) {
            this.getLogger().warning("Cannot restore " + var1.getName() + " because world '" + var3.world() + "' is not loaded.");
         } else {
            Location var5 = new Location(var4, var3.x(), var3.y(), var3.z(), var3.yaw(), var3.pitch());
            if (!this.samePosition(var1.getLocation(), var3) && !var1.teleport(var5, TeleportCause.PLUGIN)) {
               this.getLogger().warning("Could not restore " + var1.getName() + " to their saved location.");
            } else {
               this.loginReturnLocations.remove(var2);
               this.firstJoinConnections.remove(var2);

               try {
                  this.saveLoginReturnLocations();
               } catch (IOException var7) {
                  this.loginReturnLocations.put(var2, var3);
                  this.getLogger().log(Level.SEVERE, "Could not clear restored return location for " + var1.getName(), var7);
               }
            }
         }
      }
   }

   private SakuraZSpawn.StoredLocation applyLogoutSpawn(SakuraZSpawn.StoredLocation var1) {
      if (!this.isLogoutRedirectWorld(var1.world())) {
         return var1;
      } else {
         Location var2 = this.getConfiguredSpawnLocation();
         if (var2 == null) {
            this.getLogger().warning("The configured spawn world is unavailable; cannot redirect this logout to spawn.");
            return var1;
         } else {
            return SakuraZSpawn.StoredLocation.from(var2);
         }
      }
   }

   private boolean isLogoutRedirectWorld(String var1) {
      String var2 = this.getConfig().getString("spawn.world", "spawn");
      String var3 = this.getConfig().getString("authentication.pvp-world", "pvp");
      return shouldRedirectLogoutToSpawn(
         var1,
         var2,
         var3,
         this.getConfig().getBoolean("authentication.spawn-logout-to-spawn", true),
         this.getConfig().getBoolean("authentication.pvp-logout-to-spawn", true)
      );
   }

   static boolean shouldRedirectLogoutToSpawn(String var0, String var1, String var2, boolean var3, boolean var4) {
      return var3 && var1 != null && var1.equalsIgnoreCase(var0) || var4 && var2 != null && var2.equalsIgnoreCase(var0);
   }

   static boolean isFirstJoinPlayer(boolean var0, boolean var1) {
      return !var0 || var1;
   }

   private Location getAuthenticationHoldLocation() {
      if (this.getServer().getPluginManager().getPlugin("SakuraZLogin") instanceof JavaPlugin var2 && var2.isEnabled()) {
         FileConfiguration var3 = var2.getConfig();
         String var4 = var3.getString("authentication-hold.world", "spawn");
         World var5 = this.getServer().getWorld(var4);
         return var5 == null
            ? null
            : new Location(
               var5,
               var3.getDouble("authentication-hold.x", 0.5),
               var3.getDouble("authentication-hold.y", 61.0),
               var3.getDouble("authentication-hold.z", 0.5),
               (float)var3.getDouble("authentication-hold.yaw", -90.0),
               (float)var3.getDouble("authentication-hold.pitch", 0.0)
            );
      } else {
         this.getLogger().severe("SakuraZLogin is unavailable; cannot resolve the authentication hold location.");
         return null;
      }
   }

   private boolean samePosition(Location var1, SakuraZSpawn.StoredLocation var2) {
      return var1.getWorld() != null
         && var1.getWorld().getName().equalsIgnoreCase(var2.world())
         && var1.getX() == var2.x()
         && var1.getY() == var2.y()
         && var1.getZ() == var2.z()
         && var1.getYaw() == var2.yaw()
         && var1.getPitch() == var2.pitch();
   }

   private boolean samePosition(Location var1, Location var2) {
      return var1.getWorld() != null
         && var2.getWorld() != null
         && var1.getWorld().getUID().equals(var2.getWorld().getUID())
         && var1.getX() == var2.getX()
         && var1.getY() == var2.getY()
         && var1.getZ() == var2.getZ();
   }

   private void loadLoginReturnLocations() throws IOException {
      Path var1 = this.getDataFolder().toPath().resolve("pending-return-locations.yml");
      if (Files.exists(var1)) {
         this.readLoginReturnLocations(var1);
      } else {
         Plugin var2 = this.getServer().getPluginManager().getPlugin("SakuraZLogin");
         Path var3 = var2 == null ? null : var2.getDataFolder().toPath().resolve("pending-return-locations.yml");
         if (var3 != null && Files.exists(var3)) {
            this.readLoginReturnLocations(var3);
            this.saveLoginReturnLocations();
            this.getLogger().info("Migrated " + this.loginReturnLocations.size() + " pending login return locations from SakuraZLogin.");
         } else {
            this.saveLoginReturnLocations();
         }
      }
   }

   private void readLoginReturnLocations(Path var1) throws IOException {
      YamlConfiguration var2 = new YamlConfiguration();

      try {
         var2.load(var1.toFile());
      } catch (InvalidConfigurationException var16) {
         throw new IOException("Invalid pending return locations: " + var1, var16);
      }

      for (String var4 : var2.getKeys(false)) {
         try {
            UUID var5 = UUID.fromString(var4);
            String var6 = var4 + ".";
            String var7 = var2.getString(var6 + "world");
            double var8 = var2.getDouble(var6 + "x");
            double var10 = var2.getDouble(var6 + "y");
            double var12 = var2.getDouble(var6 + "z");
            float var14 = (float)var2.getDouble(var6 + "yaw");
            float var15 = (float)var2.getDouble(var6 + "pitch");
            if (var7 == null
               || var7.isBlank()
               || !var2.contains(var6 + "x")
               || !var2.contains(var6 + "y")
               || !var2.contains(var6 + "z")
               || !Double.isFinite(var8)
               || !Double.isFinite(var10)
               || !Double.isFinite(var12)
               || !Float.isFinite(var14)
               || !Float.isFinite(var15)) {
               throw new IllegalArgumentException("Invalid stored location");
            }

            this.loginReturnLocations.put(var5, new SakuraZSpawn.StoredLocation(var7, var8, var10, var12, var14, var15));
         } catch (IllegalArgumentException var17) {
            throw new IOException("Invalid pending return location for " + var4 + " in " + var1, var17);
         }
      }
   }

   private void saveLoginReturnLocations() throws IOException {
      Path var1 = this.getDataFolder().toPath();
      Files.createDirectories(var1);
      YamlConfiguration var2 = new YamlConfiguration();
      this.loginReturnLocations.forEach((var1x, var2x) -> {
         String var3x = var1x + ".";
         var2.set(var3x + "world", var2x.world());
         var2.set(var3x + "x", var2x.x());
         var2.set(var3x + "y", var2x.y());
         var2.set(var3x + "z", var2x.z());
         var2.set(var3x + "yaw", var2x.yaw());
         var2.set(var3x + "pitch", var2x.pitch());
      });
      Path var3 = var1.resolve("pending-return-locations.yml");
      Path var4 = Files.createTempFile(var1, "pending-return-", ".tmp");

      try {
         var2.save(var4.toFile());

         try {
            Files.move(var4, var3, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
         } catch (AtomicMoveNotSupportedException var9) {
            Files.move(var4, var3, StandardCopyOption.REPLACE_EXISTING);
         }
      } finally {
         Files.deleteIfExists(var4);
      }
   }

   private boolean setAfkZone(Player var1, String[] var2) {
      if (!var1.hasPermission("sakurazspawn.admin")) {
         this.tell(var1, "no-permission-admin");
         return true;
      }

      if ((var2.length == 2 || var2.length == 3) && var2[0].equalsIgnoreCase("pos1") && var2[1].equalsIgnoreCase("pos2")) {
         String var12 = var2.length == 3 ? var2[2] : this.defaultZoneName();

         try {
            WorldEditSelection.Bounds var15 = WorldEditSelection.read(var1, this.suite);
            if (var15 == null) {
               this.tell(var1, "zone-selection-missing");
               return true;
            } else {
               Location var17 = new Location(var15.world(), var15.minX(), var15.minY(), var15.minZ());
               Location var6 = new Location(var15.world(), var15.maxX(), var15.maxY(), var15.maxZ());
               return this.addZone(var1, var12, var17, var6);
            }
         } catch (ReflectiveOperationException var9) {
            if (WorldEditSelection.isIncompleteSelection(var9)) {
               this.tell(var1, "zone-selection-missing");
               return true;
            } else {
               this.getLogger().log(Level.WARNING, "Could not access the WorldEdit selection API for an AFK Zone", WorldEditSelection.rootCause(var9));
               this.tell(var1, "zone-selection-error");
               return true;
            }
         }
      } else {
         if (var2.length == 1 && var2[0].equalsIgnoreCase("pos1")) {
            this.corners.put(var1.getUniqueId(), var1.getLocation().getBlock().getLocation());
            this.tell(var1, "corner-set");
            return true;
         }

         if (var2.length >= 1 && var2[0].equalsIgnoreCase("pos2")) {
            String var11 = var2.length >= 2 ? var2[1] : this.defaultZoneName();
            Location var14 = this.corners.remove(var1.getUniqueId());
            if (var14 == null) {
               this.tell(var1, "corner-first-required");
               return true;
            } else {
               Location var16 = var1.getLocation().getBlock().getLocation();
               return this.addZone(var1, var11, var14, var16);
            }
         } else if (var2.length == 2 || var2.length == 3) {
            try {
               Location var10 = this.parsePosition(var2[0], var1.getWorld());
               Location var13 = this.parsePosition(var2[1], var1.getWorld());
               String var5 = var2.length == 3 ? var2[2] : this.defaultZoneName();
               return this.addZone(var1, var5, var10, var13);
            } catch (IllegalArgumentException var8) {
               this.tell(var1, "usage-set-zone");
               return true;
            }
         } else if (var2.length == 6) {
            try {
               Location var3 = new Location(var1.getWorld(), Double.parseDouble(var2[0]), Double.parseDouble(var2[1]), Double.parseDouble(var2[2]));
               Location var4 = new Location(var1.getWorld(), Double.parseDouble(var2[3]), Double.parseDouble(var2[4]), Double.parseDouble(var2[5]));
               return this.addZone(var1, this.defaultZoneName(), var3, var4);
            } catch (NumberFormatException var7) {
               this.tell(var1, "usage-set-zone");
               return true;
            }
         } else {
            this.tell(var1, "usage-set-zone");
            return true;
         }
      }
   }

   private Location parsePosition(String var1, World var2) {
      String[] var3 = var1.split(",", -1);
      if (var3.length != 3) {
         throw new IllegalArgumentException("Expected x,y,z coordinates.");
      } else {
         double var4 = Double.parseDouble(var3[0]);
         double var6 = Double.parseDouble(var3[1]);
         double var8 = Double.parseDouble(var3[2]);
         if (Double.isFinite(var4) && Double.isFinite(var6) && Double.isFinite(var8)) {
            return new Location(var2, var4, var6, var8).getBlock().getLocation();
         } else {
            throw new IllegalArgumentException("Coordinates must be finite.");
         }
      }
   }

   private boolean addZone(Player var1, String var2, Location var3, Location var4) {
      if (var2.isBlank()) {
         this.tell(var1, "zone-name-empty");
         return true;
      } else if (var3.getWorld() == null || var4.getWorld() == null || !var3.getWorld().equals(var4.getWorld())) {
         this.tell(var1, "zone-world-mismatch");
         return true;
      } else if (Double.isFinite(var3.getX())
         && Double.isFinite(var3.getY())
         && Double.isFinite(var3.getZ())
         && Double.isFinite(var4.getX())
         && Double.isFinite(var4.getY())
         && Double.isFinite(var4.getZ())) {
         double var5 = Math.min(var3.getX(), var4.getX());
         double var7 = Math.max(var3.getX(), var4.getX());
         double var9 = Math.min(var3.getY(), var4.getY());
         double var11 = Math.max(var3.getY(), var4.getY());
         double var13 = Math.min(var3.getZ(), var4.getZ());
         double var15 = Math.max(var3.getZ(), var4.getZ());
         double var17 = (var5 + var7) / 2.0 + 0.5;
         double var19 = var9 + 1.0;
         double var21 = (var13 + var15) / 2.0 + 0.5;
         this.zones.removeIf(var1x -> var1x.name.equalsIgnoreCase(var2));
         this.zones.add(new SakuraZSpawn.Zone(var2, var3.getWorld().getName(), var5, var9, var13, var7, var11, var15, var17, var19, var21, 0.0F, 0.0F));
         this.saveZones();
         this.tell(var1, "zone-created", "name", var2);
         return true;
      } else {
         this.tell(var1, "zone-coordinates-invalid");
         return true;
      }
   }

   private boolean removeAfkZone(Player var1, String[] var2) {
      if (!var1.hasPermission("sakurazspawn.admin")) {
         this.tell(var1, "no-permission-admin");
         return true;
      }

      if (var2.length == 0) {
         for (SakuraZSpawn.Zone var25 : this.zones) {
            if (this.contains(var25, var1.getLocation())) {
               this.zones.remove(var25);
               this.saveZones();
               this.tell(var1, "zone-removed", "name", var25.name);
               return true;
            }
         }

         this.tell(var1, "not-in-zone");
         return true;
      } else {
         if (var2.length == 1) {
            boolean var22 = this.zones.removeIf(var1x -> var1x.name.equalsIgnoreCase(var2[0]));
            this.saveZones();
            this.tell(var1, var22 ? "zone-removed" : "zone-not-found", "name", var2[0]);
            return true;
         }

         if (var2.length != 2) {
            this.tell(var1, "usage-remove-zone");
            return true;
         }

         if (var2[0].equalsIgnoreCase("pos1") && var2[1].equalsIgnoreCase("pos2")) {
            try {
               WorldEditSelection.Bounds var21 = WorldEditSelection.read(var1, this.suite);
               if (var21 == null) {
                  this.tell(var1, "zone-selection-missing");
                  return true;
               } else {
                  String var24 = var21.world().getName();
                  boolean var26 = this.zones
                     .removeIf(
                        var2x -> var2x.world.equals(var24)
                           && var2x.x1 == var21.minX()
                           && var2x.y1 == var21.minY()
                           && var2x.z1 == var21.minZ()
                           && var2x.x2 == var21.maxX()
                           && var2x.y2 == var21.maxY()
                           && var2x.z2 == var21.maxZ()
                     );
                  this.saveZones();
                  this.tell(var1, var26 ? "zone-removed-selection" : "zone-not-found-selection");
                  return true;
               }
            } catch (ReflectiveOperationException var20) {
               if (WorldEditSelection.isIncompleteSelection(var20)) {
                  this.tell(var1, "zone-selection-missing");
                  return true;
               } else {
                  this.getLogger().log(Level.WARNING, "Could not access the WorldEdit selection API for AFK Zone removal", WorldEditSelection.rootCause(var20));
                  this.tell(var1, "zone-selection-error");
                  return true;
               }
            }
         } else {
            try {
               Location var3 = this.parsePosition(var2[0], var1.getWorld());
               Location var4 = this.parsePosition(var2[1], var1.getWorld());
               double var5 = Math.min(var3.getBlockX(), var4.getBlockX());
               double var7 = Math.max(var3.getBlockX(), var4.getBlockX());
               double var9 = Math.min(var3.getBlockY(), var4.getBlockY());
               double var11 = Math.max(var3.getBlockY(), var4.getBlockY());
               double var13 = Math.min(var3.getBlockZ(), var4.getBlockZ());
               double var15 = Math.max(var3.getBlockZ(), var4.getBlockZ());
               String var17 = var1.getWorld().getName();
               boolean var18 = this.zones
                  .removeIf(
                     var13x -> var13x.world.equals(var17)
                        && var13x.x1 == var5
                        && var13x.x2 == var7
                        && var13x.y1 == var9
                        && var13x.y2 == var11
                        && var13x.z1 == var13
                        && var13x.z2 == var15
                  );
               this.saveZones();
               this.tell(var1, var18 ? "zone-removed-selection" : "zone-not-found-selection");
               return true;
            } catch (IllegalArgumentException var19) {
               this.tell(var1, "usage-remove-zone");
               return true;
            }
         }
      }
   }

   private void loadZones() {
      this.zones.clear();
      ConfigurationSection var1 = this.loadModuleConfiguration("Zones").getConfigurationSection("afk-zones");
      if (var1 != null) {
         for (String var3 : var1.getKeys(false)) {
            String var4 = var1.getString(var3 + ".world");
            if (var4 != null) {
               this.zones
                  .add(
                     new SakuraZSpawn.Zone(
                        var3,
                        var4,
                        var1.getDouble(var3 + ".x1"),
                        var1.getDouble(var3 + ".y1"),
                        var1.getDouble(var3 + ".z1"),
                        var1.getDouble(var3 + ".x2"),
                        var1.getDouble(var3 + ".y2"),
                        var1.getDouble(var3 + ".z2"),
                        var1.getDouble(var3 + ".dest-x"),
                        var1.getDouble(var3 + ".dest-y"),
                        var1.getDouble(var3 + ".dest-z"),
                        (float)var1.getDouble(var3 + ".yaw"),
                        (float)var1.getDouble(var3 + ".pitch")
                     )
                  );
            }
         }
      }
   }

   private void saveZones() {
      YamlConfiguration var1 = this.loadModuleConfiguration("Zones");
      var1.set("afk-zones", null);

      for (SakuraZSpawn.Zone var3 : this.zones) {
         String var4 = "afk-zones." + var3.name;
         var1.set(var4 + ".world", var3.world);
         var1.set(var4 + ".x1", var3.x1);
         var1.set(var4 + ".y1", var3.y1);
         var1.set(var4 + ".z1", var3.z1);
         var1.set(var4 + ".x2", var3.x2);
         var1.set(var4 + ".y2", var3.y2);
         var1.set(var4 + ".z2", var3.z2);
         var1.set(var4 + ".dest-x", var3.destX);
         var1.set(var4 + ".dest-y", var3.destY);
         var1.set(var4 + ".dest-z", var3.destZ);
         var1.set(var4 + ".yaw", var3.yaw);
         var1.set(var4 + ".pitch", var3.pitch);
      }

      try {
         this.saveModuleConfiguration("Zones", var1);
      } catch (RuntimeException var5) {
         this.getLogger().severe("Could not save AFK Zone config: " + var5.getMessage());
      }
   }

   private boolean contains(SakuraZSpawn.Zone var1, Location var2) {
      return var2.getWorld() != null && var2.getWorld().getName().equals(var1.world)
         ? var2.getBlockX() >= var1.x1
            && var2.getBlockX() <= var1.x2
            && var2.getBlockY() >= var1.y1
            && var2.getBlockY() <= var1.y2
            && var2.getBlockZ() >= var1.z1
            && var2.getBlockZ() <= var1.z2
         : false;
   }

   private void afkTick() {
      for (Player var2 : this.getServer().getOnlinePlayers()) {
         UUID var3 = var2.getUniqueId();
         boolean var4 = this.getZoneAt(var2.getLocation()) != null;
         int var5 = this.shardAnywhereReward(var2);
         if (var5 == 0 && !var4) {
            this.afkSeconds.remove(var3);
         } else {
            Integer var6 = this.afkSeconds.get(var3);
            int var7;
            if (var6 == null) {
               this.afkSeconds.put(var3, 59);
               var7 = 60;
            } else if (var6 <= 1) {
               this.creditShardReward(var2, var5 > 0 ? var5 : 2);
               this.afkSeconds.put(var3, 60);
               var7 = 60;
            } else {
               var7 = var6 - 1;
               this.afkSeconds.put(var3, var7);
            }

            if (var4) {
               var2.sendActionBar(this.message("next-shard", "seconds", String.valueOf(var7)));
            }
         }
      }
   }

   static int shardAnywhereReward(boolean var0, boolean var1, boolean var2) {
      if (var2) {
         return 5;
      } else if (var1) {
         return 3;
      } else {
         return var0 ? 1 : 0;
      }
   }

   private int shardAnywhereReward(Player var1) {
      return shardAnywhereReward(var1.hasPermission("shard+"), var1.hasPermission("shard++"), var1.hasPermission("shard+++"));
   }

   private SakuraZSpawn.Zone getZoneAt(Location var1) {
      for (SakuraZSpawn.Zone var3 : this.zones) {
         if (this.contains(var3, var1)) {
            return var3;
         }
      }

      return null;
   }

   private void creditShardReward(Player var1, int var2) {
      SakuraZSuiteModule var3 = this.suite().module("SakuraZCurrencies");
      if (var3 != null && var3.isEnabled()) {
         try {
            var3.getClass().getMethod("creditAFKShards", UUID.class, int.class).invoke(var3, var1.getUniqueId(), var2);
         } catch (Exception var5) {
            this.getLogger().severe("Could not credit " + var2 + " Shards to " + var1.getName() + ": " + var5.getMessage());
         }
      } else {
         this.tell(var1, "shard-reward-unavailable");
      }
   }

   private void handleZoneTransition(Player var1, Location var2, Location var3) {
      SakuraZSpawn.Zone var4 = this.getZoneAt(var2);
      SakuraZSpawn.Zone var5 = this.getZoneAt(var3);
      if (var5 != null && var4 == null) {
         this.afkSeconds.putIfAbsent(var1.getUniqueId(), 60);
         this.showAfkTitle(var1);
         this.playSound(var1, var3, "minecraft:block.beacon.activate");
      } else if (var4 != null && var5 == null) {
         if (this.shardAnywhereReward(var1) == 0) {
            this.afkSeconds.remove(var1.getUniqueId());
         }

         this.playSound(var1, var3, "minecraft:block.beacon.deactivate");
      }
   }

   @EventHandler
   public void onZoneMove(PlayerMoveEvent var1) {
      Location var2 = var1.getFrom();
      Location var3 = var1.getTo();
      if (var3 != null) {
         this.handleZoneTransition(var1.getPlayer(), var2, var3);
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void cancelCountdownOnInput(PlayerInputEvent var1) {
      Input var2 = var1.getInput();
      if (var2.isForward() || var2.isBackward() || var2.isLeft() || var2.isRight() || var2.isJump()) {
         SakuraZSpawn.Countdown var3 = this.countdowns.get(var1.getPlayer().getUniqueId());
         if (var3 != null) {
            this.cancelCountdown(var1.getPlayer(), null);
            var1.getPlayer().sendActionBar(this.message("moved"));
         }
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void onTeleport(PlayerTeleportEvent var1) {
      Player var2 = var1.getPlayer();
      this.cancelCountdown(var2, null);
      Location var3 = var1.getFrom().clone();
      this.getServer().getScheduler().runTask(this.suite, () -> {
         if (var2.isOnline()) {
            this.handleZoneTransition(var2, var3, var2.getLocation());
         }
      });
   }

   @EventHandler
   public void onQuit(PlayerQuitEvent var1) {
      UUID var2 = var1.getPlayer().getUniqueId();
      this.cancelCountdown(var1.getPlayer(), null);
      this.afkSeconds.remove(var2);
      this.corners.remove(var2);
      this.firstJoinConnections.remove(var2);
   }

   private void cancelCountdown(Player var1, String var2) {
      SakuraZSpawn.Countdown var3 = this.countdowns.remove(var1.getUniqueId());
      if (var3 != null) {
         var3.task.cancel();
         if (var2 != null) {
            this.tell(var1, var2);
         }
      }
   }

   private record Countdown(BukkitTask task, boolean spawn) {
   }

   private record StoredLocation(String world, double x, double y, double z, float yaw, float pitch) {
      static SakuraZSpawn.StoredLocation from(Location var0) {
         return new SakuraZSpawn.StoredLocation(var0.getWorld().getName(), var0.getX(), var0.getY(), var0.getZ(), var0.getYaw(), var0.getPitch());
      }
   }

   private record Zone(
      String name,
      String world,
      double x1,
      double y1,
      double z1,
      double x2,
      double y2,
      double z2,
      double destX,
      double destY,
      double destZ,
      float yaw,
      float pitch
   ) {
   }
}
