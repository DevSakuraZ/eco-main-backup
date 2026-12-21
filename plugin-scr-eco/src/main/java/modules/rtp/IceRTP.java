import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import net.kyori.adventure.text.Component;
import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.World.Environment;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

public final class IceRTP extends SakuraZSuiteModule implements Listener, CommandExecutor, TabCompleter {
   private static final Pattern HEX_COLOR = Pattern.compile("(?i)&#([0-9a-f]{6})");
   private List<IceRTP.Destination> destinations = List.of();
   private final Map<UUID, IceRTP.Request> pending = new HashMap<>();
   private final Map<UUID, Long> cooldowns = new HashMap<>();
   private final Set<UUID> zoneMembers = new HashSet<>();
   private volatile List<IceRTP.Zone> rtpZones = List.of();
   private volatile boolean rtpZoneEnabled;
   private volatile List<IceRTP.Zone> pvpZones = List.of();
   private final Set<UUID> pvpZoneMembers = new HashSet<>();
   private final Set<UUID> pvpTeleportPending = new HashSet<>();
   private final Map<UUID, BukkitTask> pvpCountdowns = new HashMap<>();
   private final Set<UUID> pvpZoneRedirects = new HashSet<>();
   private final Map<UUID, Long> pvpProtectionUntil = new HashMap<>();
   private IceRTP.PvpDestination pvpDestination;
   private int pvpCountdownSeconds;
   private int pvpProtectionSeconds;
   private int pvpTitleFadeInTicks;
   private int pvpTitleStayTicks;
   private int pvpTitleFadeOutTicks;
   private IceRTP.Destination zoneDestination;
   private int zoneIntervalSeconds;
   private volatile long zoneCycleDeadlineMillis;
   private long nextZoneMembershipScanAtMillis;
   private final Map<UUID, Integer> zoneTitleTimes = new HashMap<>();
   private int lastZoneBroadcastSecond = -1;
   private boolean combatCheckQueued;
   private int countdownSeconds;
   private int cooldownSeconds;
   private int maxAttempts;
   private int timeoutSeconds;

   public IceRTP(SakuraZSuite var1) {
      super(var1, "SakuraZRTP");
   }

   @Override
   public void onEnable() {
      this.saveDefaultConfig();
      this.load();
      this.loadCooldowns();
      this.getServer().getPluginManager().registerEvents(this, this.suite);
      this.getCommand("rtp").setExecutor(this);
      this.getCommand("rtp").setTabCompleter(this);
      this.getCommand("setrtpzone").setExecutor(this);
      this.getCommand("removertpzone").setExecutor(this);
      this.getCommand("minepvp").setExecutor(this);
      this.getCommand("setpvpzone").setExecutor(this);
      this.getCommand("removezone").setExecutor(this);
      if (this.getServer().getPluginManager().isPluginEnabled("PlaceholderAPI") && !new IceRTP.ZoneExpansion(this).register()) {
         this.getLogger().warning("Could not register the RTP zone PlaceholderAPI expansion");
      }

      this.getServer().getScheduler().runTaskTimer(this.suite, this::tickZone, 1L, 1L);

      for (Player var2 : this.getServer().getOnlinePlayers()) {
         this.updateZoneMembership(var2, var2.getLocation());
         this.updatePvpZoneMembership(var2, var2.getLocation());
      }
   }

   private void load() {
      int var1 = this.getConfig().getInt("countdown-seconds", 5);
      int var2 = this.getConfig().getInt("cooldown-seconds", 60);
      int var3 = this.getConfig().getInt("search.max-attempts", 80);
      int var4 = this.getConfig().getInt("search.timeout-seconds", 30);
      if (SakuraZRtpRules.validCountdownSeconds(var1) && var2 >= 1 && var2 <= 86400 && var3 >= 1 && var3 <= 500 && var4 >= 5 && var4 <= 120) {
         ConfigurationSection var5 = this.getConfig().getConfigurationSection("destinations");
         if (var5 == null) {
            throw new IllegalArgumentException("Missing destinations");
         }

         ArrayList var6 = new ArrayList();
         HashSet var7 = new HashSet();

         for (String var9 : var5.getKeys(false)) {
            ConfigurationSection var10 = var5.getConfigurationSection(var9);
            int var11 = var10.getInt("slot");
            int var12 = var10.getInt("size-x");
            int var13 = var10.getInt("size-z");
            int var14 = var10.getInt("center-x", 0);
            int var15 = var10.getInt("center-z", 0);
            if (var11 >= 0 && var11 < 27 && var7.add(var11)) {
               SakuraZRtpRules.validate(var14, var12);
               SakuraZRtpRules.validate(var15, var13);
               int var16 = var10.getInt("nether-min-y", 32);
               int var17 = var10.getInt("nether-max-y", 110);
               if (var16 >= 1 && var17 < 126 && var16 <= var17) {
                  Material var18 = Material.valueOf(var10.getString("icon"));
                  if (!var18.isAir() && var18.isItem()) {
                     var6.add(
                        new IceRTP.Destination(
                           var9,
                           Objects.requireNonNull(var10.getString("world")),
                           var10.getString("name", var9),
                           var18,
                           var11,
                           var12,
                           var13,
                           var14,
                           var15,
                           var16,
                           var17
                        )
                     );
                     continue;
                  }

                  throw new IllegalArgumentException("Invalid RTP icon");
               }

               throw new IllegalArgumentException("Invalid Nether floor range");
            }

            throw new IllegalArgumentException("Invalid/duplicate RTP slot");
         }

         if (var6.isEmpty()) {
            throw new IllegalArgumentException("At least one RTP destination is required");
         }

         this.destinations = List.copyOf(var6);
         this.countdownSeconds = var1;
         this.cooldownSeconds = var2;
         this.maxAttempts = var3;
         this.timeoutSeconds = var4;
         String var29 = this.getConfig().getString("pvp.destination.world", "pvp");
         boolean var30 = this.getConfig().getBoolean("pvp.destination.use-world-spawn", true);
         double var31 = this.getConfig().getDouble("pvp.destination.x", 0.5);
         double var32 = this.getConfig().getDouble("pvp.destination.y", 64.0);
         double var33 = this.getConfig().getDouble("pvp.destination.z", 0.5);
         float var34 = (float)this.getConfig().getDouble("pvp.destination.yaw", 0.0);
         float var35 = (float)this.getConfig().getDouble("pvp.destination.pitch", 0.0);
         if (var29 != null
            && !var29.isBlank()
            && Double.isFinite(var31)
            && Double.isFinite(var32)
            && Double.isFinite(var33)
            && Float.isFinite(var34)
            && Float.isFinite(var35)) {
            this.pvpDestination = new IceRTP.PvpDestination(var29, var30, var31, var32, var33, var34, var35);
            this.pvpCountdownSeconds = this.getConfig().getInt("pvp.countdown.seconds", 5);
            if (this.pvpCountdownSeconds >= 0 && this.pvpCountdownSeconds <= 60) {
               this.pvpProtectionSeconds = this.getConfig().getInt("pvp.protection.seconds", 3);
               if (this.pvpProtectionSeconds >= 0 && this.pvpProtectionSeconds <= 60) {
                  this.pvpTitleFadeInTicks = this.getConfig().getInt("pvp.arrival.fade-in-ticks", 0);
                  this.pvpTitleStayTicks = this.getConfig().getInt("pvp.arrival.stay-ticks", 60);
                  this.pvpTitleFadeOutTicks = this.getConfig().getInt("pvp.arrival.fade-out-ticks", 10);
                  if (this.pvpTitleFadeInTicks >= 0
                     && this.pvpTitleFadeInTicks <= 1200
                     && this.pvpTitleStayTicks >= 0
                     && this.pvpTitleStayTicks <= 1200
                     && this.pvpTitleFadeOutTicks >= 0
                     && this.pvpTitleFadeOutTicks <= 1200) {
                     ArrayList<IceRTP.Zone> var36 = new ArrayList<>();
                     ConfigurationSection var19 = this.getConfig().getConfigurationSection("pvp-zones.zones");
                     if (var19 != null) {
                        for (String var21 : var19.getKeys(false)) {
                           Object var22 = var19.get(var21);
                           if (!SakuraZRtpRules.isEmptyZonePlaceholder(var22)) {
                              var36.add(this.readZone(var21, var19.getConfigurationSection(var21)));
                           }
                        }
                     }

                     this.pvpZones = List.copyOf(var36);
                     int var37 = this.getConfig().getInt("rtp-zone.interval-seconds", 30);
                     if (var37 >= 1 && var37 <= 3600) {
                        this.zoneIntervalSeconds = var37;
                        this.zoneCycleDeadlineMillis = 0L;
                        this.nextZoneMembershipScanAtMillis = 0L;
                        this.zoneTitleTimes.clear();
                        this.lastZoneBroadcastSecond = -1;
                        String var38 = this.getConfig().getString("rtp-zone.destination", "overworld");
                        this.zoneDestination = this.destinations
                           .stream()
                           .filter(var1x -> var1x.id().equalsIgnoreCase(var38))
                           .findFirst()
                           .orElseThrow(() -> new IllegalArgumentException("Invalid RTP zone destination"));
                        this.rtpZoneEnabled = this.getConfig().getBoolean("rtp-zone.enabled", false);
                        ArrayList<IceRTP.Zone> var39 = new ArrayList<>();
                        YamlConfiguration var23 = this.loadModuleConfiguration("Zones");
                        ConfigurationSection var24 = var23.getConfigurationSection("rtp-zone.zones");
                        if (var24 != null) {
                           for (String var26 : var24.getKeys(false)) {
                              var39.add(this.readZone(var26, var24.getConfigurationSection(var26)));
                           }
                        }

                        ConfigurationSection var40 = var23.getConfigurationSection("rtp-zone.selection");
                        if (var39.isEmpty() && var40 != null) {
                           var39.add(this.readZone("legacy", var40));
                        }

                        boolean var41 = this.rtpZoneEnabled;
                        this.rtpZoneEnabled = SakuraZRtpRules.hasRtpZoneSelections(var41, var39);
                        if (var41 && !this.rtpZoneEnabled) {
                           this.getLogger()
                              .warning("RTP zone feature is enabled but no zones are saved in Modules/Zones/config.yml; disabling only the RTP zone feature.");
                        }

                        if (this.rtpZoneEnabled) {
                           for (IceRTP.Zone var28 : var39) {
                              if (this.getServer().getWorld(var28.world()) == null) {
                                 this.getLogger().warning("RTP zone world '" + var28.world() + "' is unavailable; disabling only the RTP zone feature.");
                                 this.rtpZoneEnabled = false;
                                 break;
                              }
                           }
                        }

                        this.rtpZones = List.copyOf(var39);
                     } else {
                        throw new IllegalArgumentException("Invalid RTP zone interval");
                     }
                  } else {
                     throw new IllegalArgumentException("Invalid PvP title timing");
                  }
               } else {
                  throw new IllegalArgumentException("Invalid PvP protection seconds");
               }
            } else {
               throw new IllegalArgumentException("Invalid PvP countdown seconds");
            }
         } else {
            throw new IllegalArgumentException("Invalid PvP destination settings");
         }
      } else {
         throw new IllegalArgumentException("Invalid RTP timing/search settings");
      }
   }

   @Override
   void reloadModuleConfig() {
      try {
         YamlConfiguration var1 = new YamlConfiguration();
         var1.load(new File(this.getDataFolder(), "config.yml"));
         this.reloadConfig();
         this.load();

         for (Player var3 : this.getServer().getOnlinePlayers()) {
            this.updateZoneMembership(var3, var3.getLocation());
            this.updatePvpZoneMembership(var3, var3.getLocation());
         }
      } catch (IOException | InvalidConfigurationException | IllegalArgumentException | IllegalStateException var4) {
         throw new IllegalStateException("Could not reload SakuraZRTP config; the current settings remain active.", var4);
      }
   }

   private IceRTP.Zone readZone(String var1, ConfigurationSection var2) {
      if (var2 == null) {
         throw new IllegalArgumentException("Invalid RTP zone selection: " + var1);
      } else {
         String var3 = Objects.requireNonNull(var2.getString("world"), "RTP zone world is missing: " + var1);
         int var4 = var2.getInt("min-x");
         int var5 = var2.getInt("min-y");
         int var6 = var2.getInt("min-z");
         int var7 = var2.getInt("max-x");
         int var8 = var2.getInt("max-y");
         int var9 = var2.getInt("max-z");
         if (var4 <= var7 && var5 <= var8 && var6 <= var9) {
            return new IceRTP.Zone(var1, var3, var4, var5, var6, var7, var8, var9);
         } else {
            throw new IllegalArgumentException("Invalid RTP zone bounds: " + var1);
         }
      }
   }

   private String color(String var1) {
      Matcher var2 = HEX_COLOR.matcher(var1);
      StringBuffer var3 = new StringBuffer();

      while (var2.find()) {
         var2.appendReplacement(var3, Matcher.quoteReplacement(ChatColor.of("#" + var2.group(1)).toString()));
      }

      var2.appendTail(var3);
      return org.bukkit.ChatColor.translateAlternateColorCodes('&', var3.toString());
   }

   private void teleportSound(Player var1) {
      this.playRtpSound(var1, "teleport-success", "entity.enderman.teleport");
   }

   private void countdownSound(Player var1) {
      this.playRtpSound(var1, "countdown", "block.note_block.hat");
   }

   private void playRtpSound(Player var1, String var2, String var3) {
      String var4 = "sounds." + var2;
      if (this.getConfig().getBoolean(var4 + ".enabled", true) && var1.isOnline()) {
         String var5 = this.getConfig().getString(var4 + ".sound", var3);
         if (!var5.isBlank()) {
            float var6 = (float)this.getConfig().getDouble(var4 + ".volume", 1.0);
            float var7 = (float)this.getConfig().getDouble(var4 + ".pitch", 1.0);
            if (Float.isFinite(var6) && !(var6 < 0.0F) && Float.isFinite(var7) && !(var7 <= 0.0F)) {
               try {
                  var1.playSound(var1.getLocation(), var5, var6, var7);
               } catch (RuntimeException var9) {
                  this.getLogger().warning("Could not play RTP sound: " + var9.getMessage());
               }
            } else {
               this.getLogger().warning("Invalid RTP sound volume/pitch");
            }
         }
      }
   }

   private void playZoneSound(Player var1, String var2, String var3) {
      String var4 = "rtp-zone.sounds." + var2;
      if (this.getConfig().getBoolean(var4 + ".enabled", true) && var1.isOnline()) {
         String var5 = this.getConfig().getString(var4 + ".sound", var3);
         if (!var5.isBlank()) {
            float var6 = (float)this.getConfig().getDouble(var4 + ".volume", 1.0);
            float var7 = (float)this.getConfig().getDouble(var4 + ".pitch", 1.0);
            if (Float.isFinite(var6) && !(var6 < 0.0F) && Float.isFinite(var7) && !(var7 <= 0.0F)) {
               try {
                  var1.playSound(var1.getLocation(), var5, var6, var7);
               } catch (RuntimeException var9) {
                  this.getLogger().warning("Could not play RTP zone sound: " + var9.getMessage());
               }
            } else {
               this.getLogger().warning("Invalid RTP zone sound volume/pitch");
            }
         }
      }
   }

   private void updateZoneMembership(Player var1, Location var2) {
      boolean var3 = this.isInsideAnyZone(var2);
      boolean var4 = this.zoneMembers.contains(var1.getUniqueId());
      if (var3 && !var4) {
         boolean var5 = this.zoneMembers.isEmpty();
         this.zoneMembers.add(var1.getUniqueId());
         if (var5 || this.zoneCycleDeadlineMillis <= 0L) {
            this.zoneCycleDeadlineMillis = System.currentTimeMillis() + this.zoneIntervalSeconds * 1000L;
            this.lastZoneBroadcastSecond = -1;
         }

         this.playZoneSound(var1, "enter", "block.beacon.activate");
         this.showZoneTitle(var1);
      } else if (!var3 && var4) {
         this.zoneMembers.remove(var1.getUniqueId());
         if (this.zoneMembers.isEmpty()) {
            this.zoneCycleDeadlineMillis = 0L;
            this.lastZoneBroadcastSecond = -1;
         }

         this.zoneTitleTimes.remove(var1.getUniqueId());
         this.playZoneSound(var1, "exit", "block.beacon.deactivate");
         var1.resetTitle();
      }
   }

   private boolean isInsideAnyZone(Location var1) {
      return this.rtpZoneEnabled && this.rtpZones.stream().anyMatch(var1x -> var1x.containsRtpEntry(var1));
   }

   private int zoneSecondsRemaining() {
      return (int)SakuraZRtpRules.remainingSeconds(this.zoneCycleDeadlineMillis, System.currentTimeMillis());
   }

   private void showZoneTitle(Player var1) {
      this.showZoneTitle(var1, this.zoneSecondsRemaining());
   }

   private void showZoneTitle(Player var1, int var2) {
      Integer var3 = this.zoneTitleTimes.put(var1.getUniqueId(), var2);
      if (var3 == null || var3 != var2) {
         String var4 = this.getConfig().getString("rtp-zone.title", "&#FF0000ʀᴛᴘ ᴢᴏɴᴇ");
         String var5 = this.getConfig().getString("rtp-zone.subtitle", "Teleporting in &#FF0000%rtp_zone_time%s");
         String var6 = String.valueOf(var2);
         var5 = var5.replace("%rtp_zone_time%", var6).replace("{seconds}", var6);
         var1.sendTitle(this.color(var4), this.color(var5), 0, 25, 0);
      }
   }

   private void tickZone() {
      long var1 = System.currentTimeMillis();
      if (var1 >= this.nextZoneMembershipScanAtMillis && (!this.rtpZones.isEmpty() || !this.pvpZones.isEmpty())) {
         for (Player var4 : this.getServer().getOnlinePlayers()) {
            this.updateZoneMembership(var4, var4.getLocation());
            this.updatePvpZoneMembership(var4, var4.getLocation());
         }

         this.nextZoneMembershipScanAtMillis = var1 + 1000L;
      }

      if (!this.rtpZoneEnabled || this.rtpZones.isEmpty()) {
         return;
      }

      if (this.zoneMembers.isEmpty()) {
         this.zoneCycleDeadlineMillis = 0L;
         this.lastZoneBroadcastSecond = -1;
         return;
      }

      if (this.zoneCycleDeadlineMillis <= 0L) {
         this.zoneCycleDeadlineMillis = var1 + this.zoneIntervalSeconds * 1000L;
         this.lastZoneBroadcastSecond = -1;
      }

      int var8 = this.zoneSecondsRemaining();
      if (var1 >= this.zoneCycleDeadlineMillis) {
         this.zoneCycleDeadlineMillis = var1 + this.zoneIntervalSeconds * 1000L;
         var8 = this.zoneSecondsRemaining();
         ArrayList var9 = new ArrayList();

         for (UUID var6 : new ArrayList<>(this.zoneMembers)) {
            Player var7 = this.getServer().getPlayer(var6);
            if (var7 != null && var7.isOnline() && this.isInsideAnyZone(var7.getLocation()) && !this.pending.containsKey(var6) && !this.inCombat(var7)) {
               var9.add(var7);
            }
         }

         this.startZoneTeleportBatch(var9);
      }

      if (var8 != this.lastZoneBroadcastSecond) {
         this.lastZoneBroadcastSecond = var8;

         for (UUID var11 : new ArrayList<>(this.zoneMembers)) {
            Player var12 = this.getServer().getPlayer(var11);
            if (var12 != null && var12.isOnline()) {
               this.showZoneTitle(var12, var8);
            }
         }
      }
   }

   private void startZoneTeleportBatch(List<Player> var1) {
      if (!var1.isEmpty()) {
         World var2 = this.getServer().getWorld(this.zoneDestination.world());
         if (var2 == null) {
            this.getLogger().warning("RTP zone destination world is unavailable: " + this.zoneDestination.world());
         } else {
            long var3 = System.currentTimeMillis() + this.timeoutSeconds * 1000L;
            IceRTP.ZoneBatch var5 = new IceRTP.ZoneBatch(this.zoneDestination, var3);

            for (Player var7 : var1) {
               IceRTP.Request var8 = new IceRTP.Request(var7.getUniqueId(), this.zoneDestination, var3, true);
               var8.zoneBatch = var5;
               var5.requests.add(var8);
               this.pending.put(var8.player, var8);
            }

            this.searchZoneBatch(var5);
            this.getServer().getScheduler().runTaskLater(this.suite, () -> {
               if (!var5.cancelled && !var5.teleporting && System.currentTimeMillis() >= var5.deadline) {
                  this.failZoneBatch(var5, "not-found");
               }
            }, this.timeoutSeconds * 20L + 1L);
         }
      }
   }

   private void setZone(Player var1) {
      try {
         IceRTP.Zone var2 = this.worldEditSelection(var1);
         if (var2 == null) {
            this.message(var1, "zone-selection-missing");
            return;
         }

         if (this.rtpZones.stream().anyMatch(var2x -> this.sameZone(var2x, var2))) {
            var1.sendMessage(this.color(this.getConfig().getString("rtp-zone.messages.duplicate", "&eThat RTP zone is already set.")));
            return;
         }

         ArrayList<IceRTP.Zone> var3 = new ArrayList<>(this.rtpZones);
         var3.add(var2);
         this.saveZones(var3);
         this.saveConfig();
         this.load();
         this.refreshZoneMembers();
         var1.sendMessage(this.color(this.getConfig().getString("rtp-zone.messages.set", "&aRTP zone set.")));
      } catch (ReflectiveOperationException var4) {
         this.reportSelectionError(var1, var4);
      }
   }

   private void removeZone(Player var1, String[] var2) {
      if (var2.length == 0) {
         this.saveZones(List.of());
         this.saveConfig();
         this.load();
         this.refreshZoneMembers();
         var1.sendMessage(this.color(this.getConfig().getString("rtp-zone.messages.removed", "&aRTP zones removed.")));
      } else {
         try {
            IceRTP.Zone var3 = this.worldEditSelection(var1);
            if (var3 == null) {
               this.message(var1, "zone-selection-missing");
               return;
            }

            ArrayList<IceRTP.Zone> var4 = new ArrayList<>(this.rtpZones);
            boolean var5 = var4.removeIf(var2x -> this.sameZone(var2x, var3));
            if (!var5) {
               var1.sendMessage(this.color(this.getConfig().getString("rtp-zone.messages.not-found", "&cNo RTP zone matches this selection.")));
               return;
            }

            this.saveZones(var4);
            this.saveConfig();
            this.load();
            this.refreshZoneMembers();
            var1.sendMessage(this.color(this.getConfig().getString("rtp-zone.messages.removed", "&aRTP zone removed.")));
         } catch (ReflectiveOperationException var6) {
            this.reportSelectionError(var1, var6);
         }
      }
   }

   private boolean sameZone(IceRTP.Zone var1, IceRTP.Zone var2) {
      return var1.world().equals(var2.world())
         && var1.minX() == var2.minX()
         && var1.minY() == var2.minY()
         && var1.minZ() == var2.minZ()
         && var1.maxX() == var2.maxX()
         && var1.maxY() == var2.maxY()
         && var1.maxZ() == var2.maxZ();
   }

   private void saveZones(List<IceRTP.Zone> var1) {
      YamlConfiguration var2 = this.loadModuleConfiguration("Zones");
      var2.set("rtp-zone.zones", null);
      var2.set("rtp-zone.selection", null);

      for (int var3 = 0; var3 < var1.size(); var3++) {
         IceRTP.Zone var4 = (IceRTP.Zone)var1.get(var3);
         String var5 = "rtp-zone.zones.zone-" + (var3 + 1) + ".";
         var2.set(var5 + "world", var4.world());
         var2.set(var5 + "min-x", var4.minX());
         var2.set(var5 + "min-y", var4.minY());
         var2.set(var5 + "min-z", var4.minZ());
         var2.set(var5 + "max-x", var4.maxX());
         var2.set(var5 + "max-y", var4.maxY());
         var2.set(var5 + "max-z", var4.maxZ());
      }

      this.saveModuleConfiguration("Zones", var2);
      this.getConfig().set("rtp-zone.enabled", !var1.isEmpty());
   }

   private void setPvpZone(Player var1) {
      try {
         IceRTP.Zone var2 = this.worldEditSelection(var1);
         if (var2 == null) {
            this.message(var1, "zone-selection-missing");
            return;
         }

         if (var2.world().equalsIgnoreCase(this.pvpDestination.world())) {
            this.message(var1, "pvp-zone-in-destination-world");
            return;
         }

         if (this.pvpZones.stream().anyMatch(var2x -> this.sameZone(var2x, var2))) {
            this.message(var1, "pvp-zone-duplicate");
            return;
         }

         ArrayList<IceRTP.Zone> var3 = new ArrayList<>(this.pvpZones);
         var3.add(var2);
         this.savePvpZones(var3);
         this.saveConfig();
         this.pvpZones = List.copyOf(var3);
         this.refreshPvpZoneMembers();
         this.message(var1, "pvp-zone-set");
      } catch (ReflectiveOperationException var4) {
         this.reportSelectionError(var1, var4);
      }
   }

   private void removePvpZone(Player var1) {
      try {
         IceRTP.Zone var2 = this.worldEditSelection(var1);
         if (var2 == null) {
            this.message(var1, "zone-selection-missing");
            return;
         }

         ArrayList<IceRTP.Zone> var3 = new ArrayList<>(this.pvpZones);
         if (!var3.removeIf(var2x -> this.sameZone(var2x, var2))) {
            this.message(var1, "pvp-zone-not-found");
            return;
         }

         this.savePvpZones(var3);
         this.saveConfig();
         this.pvpZones = List.copyOf(var3);
         this.refreshPvpZoneMembers();
         this.message(var1, "pvp-zone-removed");
      } catch (ReflectiveOperationException var4) {
         this.reportSelectionError(var1, var4);
      }
   }

   private void savePvpZones(List<IceRTP.Zone> var1) {
      this.getConfig().set("pvp-zones.zones", null);

      for (int var2 = 0; var2 < var1.size(); var2++) {
         IceRTP.Zone var3 = (IceRTP.Zone)var1.get(var2);
         String var4 = "pvp-zones.zones.zone-" + (var2 + 1) + ".";
         this.getConfig().set(var4 + "world", var3.world());
         this.getConfig().set(var4 + "min-x", var3.minX());
         this.getConfig().set(var4 + "min-y", var3.minY());
         this.getConfig().set(var4 + "min-z", var3.minZ());
         this.getConfig().set(var4 + "max-x", var3.maxX());
         this.getConfig().set(var4 + "max-y", var3.maxY());
         this.getConfig().set(var4 + "max-z", var3.maxZ());
      }
   }

   private boolean isPvpZone(Location var1) {
      return var1 != null
         && var1.getWorld() != null
         && !var1.getWorld().getName().equalsIgnoreCase(this.pvpDestination.world())
         && this.pvpZones.stream().anyMatch(var1x -> var1x.contains(var1));
   }

   private void updatePvpZoneMembership(Player var1, Location var2) {
      UUID var3 = var1.getUniqueId();
      if (this.isPvpZone(var2)) {
         if (this.pvpZoneMembers.add(var3)) {
            this.queuePvpZoneTeleport(var1);
         }
      } else if (this.pvpZoneMembers.remove(var3)) {
         this.pvpTeleportPending.remove(var3);
      }
   }

   private void refreshPvpZoneMembers() {
      for (Player var2 : this.getServer().getOnlinePlayers()) {
         this.updatePvpZoneMembership(var2, var2.getLocation());
      }
   }

   private Location pvpLocation() {
      World var1 = this.getServer().getWorld(this.pvpDestination.world());
      if (var1 == null) {
         return null;
      } else {
         return this.pvpDestination.useWorldSpawn()
            ? var1.getSpawnLocation()
            : new Location(
               var1, this.pvpDestination.x(), this.pvpDestination.y(), this.pvpDestination.z(), this.pvpDestination.yaw(), this.pvpDestination.pitch()
            );
      }
   }

   private void teleportToPvp(Player var1, String var2, boolean var3) {
      Location var4 = this.pvpLocation();
      if (var4 == null) {
         this.message(var1, "pvp-world-unavailable", "world", this.pvpDestination.world());
      } else {
         this.cancelPvpCountdown(var1.getUniqueId(), false);
         if (var1.teleport(var4, TeleportCause.PLUGIN)) {
            this.resetPvpArrivalFall(var1);
            this.showPvpArrival(var1);
            if (var3) {
               this.chatMessage(var1, var2, "world", this.pvpDestination.world());
            } else {
               this.message(var1, var2, "world", this.pvpDestination.world());
            }
         } else {
            this.message(var1, "pvp-teleport-failed");
         }
      }
   }

   private void resetPvpArrivalFall(Player var1) {
      var1.setFallDistance(0.0F);
      Vector var2 = var1.getVelocity();
      if (var2.getY() != 0.0) {
         var1.setVelocity(var2.setY(0));
      }
   }

   private void showPvpArrival(Player var1) {
      this.playPvpSound(var1, "pvp.arrival.sound", "minecraft:entity.wither.shoot");
      String var2 = this.getConfig().getString("pvp.arrival.title", "&#FF0000PVP ZONE");
      String var3 = this.getConfig().getString("pvp.arrival.subtitle", "");
      var1.sendTitle(this.color(var2), this.color(var3), this.pvpTitleFadeInTicks, this.pvpTitleStayTicks, this.pvpTitleFadeOutTicks);
   }

   private void startPvpCountdown(Player var1) {
      UUID var2 = var1.getUniqueId();
      if (this.pvpCountdowns.containsKey(var2)) {
         this.cancelPvpCountdown(var2, true);
      } else if (this.pvpLocation() == null) {
         this.message(var1, "pvp-world-unavailable", "world", this.pvpDestination.world());
      } else if (this.pvpCountdownSeconds == 0) {
         this.teleportToPvp(var1, "pvp-teleported", true);
      } else {
         int[] var3 = new int[]{this.pvpCountdownSeconds};
         this.message(var1, "pvp-countdown", "seconds", String.valueOf(var3[0]), "world", this.pvpDestination.world());
         this.playPvpSound(var1, "pvp.countdown.sound", "item.flintandsteel.use");
         BukkitTask var4 = this.getServer().getScheduler().runTaskTimer(this.suite, () -> {
            if (!var1.isOnline()) {
               this.cancelPvpCountdown(var2, false);
            } else {
               if (--var3[0] > 0) {
                  this.message(var1, "pvp-countdown", "seconds", String.valueOf(var3[0]), "world", this.pvpDestination.world());
                  this.playPvpSound(var1, "pvp.countdown.sound", "item.flintandsteel.use");
               } else {
                  this.cancelPvpCountdown(var2, false);
                  this.teleportToPvp(var1, "pvp-teleported", true);
               }
            }
         }, 20L, 20L);
         this.pvpCountdowns.put(var2, var4);
      }
   }

   private void cancelPvpCountdown(UUID var1, boolean var2) {
      BukkitTask var3 = this.pvpCountdowns.remove(var1);
      if (var3 != null) {
         var3.cancel();
         if (var2) {
            Player var4 = this.getServer().getPlayer(var1);
            if (var4 != null) {
               this.message(var4, "pvp-countdown-cancelled");
            }
         }
      }
   }

   private void playPvpSound(Player var1, String var2, String var3) {
      if (this.getConfig().getBoolean(var2 + ".enabled", true) && var1.isOnline()) {
         if (this.suite.playerSettingEnabled(var1.getUniqueId(), "notifications.server-sounds", true)) {
            String var4 = this.getConfig().getString(var2 + ".sound", var3);
            if (var4 != null && !var4.isBlank()) {
               float var5 = (float)this.getConfig().getDouble(var2 + ".volume", 1.0);
               float var6 = (float)this.getConfig().getDouble(var2 + ".pitch", 1.0);
               if (Float.isFinite(var5) && !(var5 < 0.0F) && Float.isFinite(var6) && !(var6 <= 0.0F)) {
                  try {
                     var1.playSound(var1.getLocation(), var4, var5, var6);
                  } catch (RuntimeException var8) {
                     this.getLogger().warning("Could not play PvP sound: " + var8.getMessage());
                  }
               } else {
                  this.getLogger().warning("Invalid PvP sound volume/pitch at " + var2);
               }
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void pvpDeathSound(PlayerDeathEvent var1) {
      World var2 = var1.getEntity().getWorld();
      if (var2.getName().equalsIgnoreCase(this.pvpDestination.world())) {
         for (Player var4 : var2.getPlayers()) {
            this.playPvpSound(var4, "pvp.death.sound", "minecraft:entity.wither.spawn");
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void customDeathMessage(PlayerDeathEvent var1) {
      if (this.getConfig().getBoolean("death-message.enabled", true)) {
         String var2 = var1.getDeathMessage() == null ? "" : var1.getDeathMessage();
         String var3 = this.getConfig().getString("death-message.format", "{message}");
         String var4 = var3.replace("{player}", var1.getEntity().getName()).replace("{message}", var2);
         var1.setDeathMessage(var4.isBlank() ? null : this.color(var4));
      }

      if (var1.getShowDeathMessages()) {
         Component var5 = var1.deathMessage();
         if (var5 != null) {
            var1.deathMessage(null);
            this.suite.broadcastPlayerMessage(var1.getEntity(), var5, "death-messages");
         }
      }
   }

   private boolean hasPvpProtection(Player var1) {
      Long var2 = this.pvpProtectionUntil.get(var1.getUniqueId());
      if (var2 == null) {
         return false;
      } else if (var2 <= System.currentTimeMillis()) {
         this.pvpProtectionUntil.remove(var1.getUniqueId());
         return false;
      } else {
         return true;
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void grantPvpArrivalProtection(PlayerChangedWorldEvent var1) {
      Player var2 = var1.getPlayer();
      if (var2.getWorld().getName().equalsIgnoreCase(this.pvpDestination.world())) {
         if (this.pvpProtectionSeconds > 0) {
            this.pvpProtectionUntil.put(var2.getUniqueId(), System.currentTimeMillis() + this.pvpProtectionSeconds * 1000L);
         }

         List<String> var3 = this.getConfig().getStringList("messages.pvp-arrival-broadcast");
         if (var3.isEmpty()) {
            String var4 = this.getConfig().getString("messages.pvp-arrival-broadcast", "");
            if (!var4.isBlank()) {
               if (var4.equals("&c⚔ &ePlayer {player} has entered PvP! Hurry and take them down! Use &c/pvp")
                  || var4.equals("&c⚔ &e{player} entered PvP! Hurry and take them down! Use &c/pvp")
                  || var4.equals("&c⚔ &e{player} เข้าสู่โลก PvP แล้ว! รีบไปจัดการเขาเร็ว! ใช้ &c/pvp")) {
                  var3 = List.of("line1", "line2", "line3", "line4", "line5");
               } else {
                  var3 = List.of(var4);
               }
            }
         }

         for (String var5 : var3) {
            String var6 = var5.replace("{player}", var2.getName());
            if (!var6.isBlank()) {
               Bukkit.broadcastMessage(this.color(var6));
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void protectPvpArrival(EntityDamageByEntityEvent var1) {
      if (var1.getEntity() instanceof Player var2) {
         Player var7 = var1.getDamager() instanceof Player var4 ? var4 : null;
         if (var1.getDamager() instanceof Projectile var8 && var8.getShooter() instanceof Player var9) {
            var7 = var9;
         }

         if (var7 != null && (this.hasPvpProtection(var2) || this.hasPvpProtection(var7))) {
            var1.setCancelled(true);
         }
      }
   }

   private void queuePvpZoneTeleport(Player var1) {
      UUID var2 = var1.getUniqueId();
      if (this.pvpTeleportPending.add(var2)) {
         this.getServer().getScheduler().runTask(this.suite, () -> {
            this.pvpTeleportPending.remove(var2);
            if (var1.isOnline() && this.isPvpZone(var1.getLocation())) {
               this.teleportToPvp(var1, "pvp-teleported", true);
            }
         });
      }
   }

   private void refreshZoneMembers() {
      for (Player var2 : this.getServer().getOnlinePlayers()) {
         this.updateZoneMembership(var2, var2.getLocation());
      }
   }

   private void reportSelectionError(Player var1, ReflectiveOperationException var2) {
      if (WorldEditSelection.isIncompleteSelection(var2)) {
         this.message(var1, "zone-selection-missing");
      } else {
         this.getLogger().log(Level.WARNING, "Could not access the WorldEdit selection API", WorldEditSelection.rootCause(var2));
         this.message(var1, "zone-selection-error");
      }
   }

   private IceRTP.Zone worldEditSelection(Player var1) throws ReflectiveOperationException {
      WorldEditSelection.Bounds var2 = WorldEditSelection.read(var1, this.suite);
      return var2 == null
         ? null
         : new IceRTP.Zone("selection", var2.world().getName(), var2.minX(), var2.minY(), var2.minZ(), var2.maxX(), var2.maxY(), var2.maxZ());
   }

   private void message(Player var1, String var2, String... var3) {
      String var4 = this.getConfig()
         .getString("messages." + var2, this.getConfig().getString("messages.missing", "&cMissing message: {key}"))
         .replace("{key}", var2);

      for (byte var5 = 0; var5 + 1 < var3.length; var5 += 2) {
         var4 = var4.replace("{" + var3[var5] + "}", var3[var5 + 1]);
      }

      if (!var4.isBlank() && var1.isOnline()) {
         var1.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(this.color(var4)));
      }
   }

   private void chatMessage(Player var1, String var2, String... var3) {
      String var4 = this.getConfig()
         .getString("messages." + var2, this.getConfig().getString("messages.missing", "&cMissing message: {key}"))
         .replace("{key}", var2);

      for (byte var5 = 0; var5 + 1 < var3.length; var5 += 2) {
         var4 = var4.replace("{" + var3[var5] + "}", var3[var5 + 1]);
      }

      if (!var4.isBlank() && var1.isOnline()) {
         var1.sendMessage(this.color(var4));
      }
   }

   @Override
   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (!(var1 instanceof Player var5)) {
         var1.sendMessage(this.color(this.getConfig().getString("messages.player-only", "&cSakuraZRTP commands require an in-game player.")));
         return true;
      } else if (var2.getName().equalsIgnoreCase("setrtpzone")) {
         if (!var5.hasPermission("icertp.admin")) {
            this.message(var5, "no-permission");
            return true;
         } else if (var4.length == 2 && var4[0].equalsIgnoreCase("pos1") && var4[1].equalsIgnoreCase("pos2")) {
            this.setZone(var5);
            return true;
         } else {
            this.message(var5, "zone-set-usage");
            return true;
         }
      } else if (var2.getName().equalsIgnoreCase("removertpzone")) {
         if (!var5.hasPermission("icertp.admin")) {
            this.message(var5, "no-permission");
            return true;
         } else if (var4.length == 0 || var4.length == 2 && var4[0].equalsIgnoreCase("pos1") && var4[1].equalsIgnoreCase("pos2")) {
            this.removeZone(var5, var4);
            return true;
         } else {
            this.message(var5, "zone-remove-usage");
            return true;
         }
      } else if (var2.getName().equalsIgnoreCase("setpvpzone")) {
         if (!var5.hasPermission("icertp.admin")) {
            this.message(var5, "no-permission");
            return true;
         } else if (var4.length == 2 && var4[0].equalsIgnoreCase("pos1") && var4[1].equalsIgnoreCase("pos2")) {
            this.setPvpZone(var5);
            return true;
         } else {
            this.message(var5, "pvp-zone-set-usage");
            return true;
         }
      } else if (var2.getName().equalsIgnoreCase("removezone")) {
         if (!var5.hasPermission("icertp.admin")) {
            this.message(var5, "no-permission");
            return true;
         } else if (var4.length == 2 && var4[0].equalsIgnoreCase("pos1") && var4[1].equalsIgnoreCase("pos2")) {
            this.removePvpZone(var5);
            return true;
         } else {
            this.message(var5, "pvp-zone-remove-usage");
            return true;
         }
      } else if (var2.getName().equalsIgnoreCase("minepvp")) {
         if (var4.length != 0) {
            this.message(var5, "pvp-usage");
            return true;
         } else if (!var5.hasPermission("icertp.use")) {
            this.message(var5, "no-permission");
            return true;
         } else {
            this.startPvpCountdown(var5);
            return true;
         }
      } else {
         if (this.combatBlocked(var5)) {
            return true;
         }

         if (var4.length != 0) {
            this.message(var5, "usage");
            return true;
         }

         if (!var5.hasPermission("icertp.use")) {
            this.message(var5, "no-permission");
            return true;
         }

         if (!this.available(var5)) {
            return true;
         }

         IceRTP.Menu var6 = new IceRTP.Menu(var5.getUniqueId(), this.destinations);
         var6.inventory = Bukkit.createInventory(var6, 27, this.color(this.getConfig().getString("menu.title", "Random Teleport")));

         for (IceRTP.Destination var8 : var6.options) {
            ItemStack var9 = new ItemStack(var8.icon);
            ItemMeta var10 = var9.getItemMeta();
            var10.setDisplayName(this.color(var8.name));
            var10.setLore(
               SuiteText.formatLore(
                  this.getConfig().getStringList("menu.item-lore"),
                  var2x -> this.color(var2x.replace("{size_x}", String.valueOf(var8.sizeX)).replace("{size_z}", String.valueOf(var8.sizeZ)))
               )
            );
            var9.setItemMeta(var10);
            var6.inventory.setItem(var8.slot, var9);
         }

         var5.openInventory(var6.inventory);
         return true;
      }
   }

   @Override
   public List<String> onTabComplete(CommandSender var1, Command var2, String var3, String[] var4) {
      return List.of();
   }

   private boolean inCombat(Player var1) {
      long var2 = System.currentTimeMillis();

      for (MetadataValue var5 : var1.getMetadata("icesmp-combat-until")) {
         if (var5.getOwningPlugin() != null
            && var5.getOwningPlugin().getName().equals("SakuraZCurrencies")
            && var5.getOwningPlugin().isEnabled()
            && var5.asLong() > var2) {
            return true;
         }
      }

      return false;
   }

   private boolean combatBlocked(Player var1) {
      if (!this.inCombat(var1)) {
         return false;
      }

      this.chatMessage(var1, "combat-blocked");
      return true;
   }

   private boolean available(Player var1) {
      if (this.combatBlocked(var1)) {
         return false;
      } else if (this.pending.containsKey(var1.getUniqueId())) {
         this.message(var1, "already-pending");
         return false;
      } else {
         long var2 = SakuraZRtpRules.remainingSeconds(this.cooldowns.getOrDefault(var1.getUniqueId(), 0L), System.currentTimeMillis());
         if (var2 > 0L) {
            this.message(var1, "cooldown", "seconds", String.valueOf(var2));
            return false;
         } else {
            return true;
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
   public void click(InventoryClickEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof IceRTP.Menu var2) {
         boolean var7 = var1.isCancelled();
         var1.setCancelled(true);
         if (!var7
            && var1.getWhoClicked() instanceof Player var4
            && var2.owner.equals(var4.getUniqueId())
            && (var1.getClick() == ClickType.LEFT || var1.getClick() == ClickType.RIGHT)) {
            for (IceRTP.Destination var6 : var2.options) {
               if (var1.getRawSlot() == var6.slot) {
                  this.getServer().getScheduler().runTask(this.suite, () -> {
                     if (var4.isOnline() && var4.getOpenInventory().getTopInventory() == var2.inventory) {
                        var4.closeInventory();
                        if (var4.hasPermission("icertp.use")) {
                           this.start(var4, var6);
                        } else {
                           this.message(var4, "no-permission");
                        }
                     }
                  });
                  break;
               }
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
   public void drag(InventoryDragEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof IceRTP.Menu) {
         var1.setCancelled(true);
      }
   }

   private void start(Player var1, IceRTP.Destination var2) {
      if (this.available(var1)) {
         World var3 = this.getServer().getWorld(var2.world);
         if (var3 == null) {
            this.message(var1, "world-unavailable");
         } else {
            IceRTP.Request var4 = new IceRTP.Request(
               var1.getUniqueId(), var2, System.currentTimeMillis() + (this.countdownSeconds + this.timeoutSeconds) * 1000L
            );
            this.pending.put(var4.player, var4);
            if (this.countdownSeconds == 0) {
               this.message(var1, "searching");
               this.search(var4);
            } else {
               this.message(
                  var1, "countdown", "seconds", String.valueOf(this.countdownSeconds), "world", org.bukkit.ChatColor.stripColor(this.color(var2.name))
               );
               this.countdownSound(var1);
               int[] var5 = new int[]{this.countdownSeconds};
               var4.countdown = this.getServer().getScheduler().runTaskTimer(this.suite, () -> {
                  if (!this.current(var4)) {
                     this.cancel(var4);
                  } else {
                     if (--var5[0] > 0) {
                        this.message(var1, "countdown", "seconds", String.valueOf(var5[0]), "world", org.bukkit.ChatColor.stripColor(this.color(var2.name)));
                        this.countdownSound(var1);
                     } else {
                        var4.countdown.cancel();
                        this.message(var1, "searching");
                        this.search(var4);
                     }
                  }
               }, 20L, 20L);
            }

            this.getServer().getScheduler().runTaskLater(this.suite, () -> {
               if (this.current(var4) && System.currentTimeMillis() >= var4.deadline && !var4.teleporting) {
                  this.fail(var4, "not-found");
               }
            }, (this.countdownSeconds + this.timeoutSeconds) * 20L + 1L);
         }
      }
   }

   private boolean current(IceRTP.Request var1) {
      Player var2 = this.getServer().getPlayer(var1.player);
      if (var1.cancelled || !this.isEnabled() || this.pending.get(var1.player) != var1 || var2 == null || !var2.isOnline()) {
         return false;
      } else if (this.inCombat(var2)) {
         this.cancel(var1);
         return false;
      } else {
         return true;
      }
   }

   private void cancel(IceRTP.Request var1) {
      var1.cancelled = true;
      if (!var1.teleporting) {
         this.pending.remove(var1.player, var1);
      }

      if (var1.countdown != null) {
         var1.countdown.cancel();
      }
   }

   private void fail(IceRTP.Request var1, String var2) {
      if (this.current(var1)) {
         Player var3 = this.getServer().getPlayer(var1.player);
         this.cancel(var1);
         this.message(var3, var2);
      }
   }

   private List<IceRTP.Request> activeZoneRequests(IceRTP.ZoneBatch var1) {
      ArrayList<IceRTP.Request> var2 = new ArrayList<>();

      for (IceRTP.Request var4 : var1.requests) {
         if (this.current(var4)) {
            var2.add(var4);
         }
      }

      return var2;
   }

   private void failZoneBatch(IceRTP.ZoneBatch var1, String var2) {
      if (!var1.cancelled) {
         var1.cancelled = true;

         for (IceRTP.Request var4 : var1.requests) {
            if (!var4.cancelled && this.pending.get(var4.player) == var4) {
               Player var5 = this.getServer().getPlayer(var4.player);
               this.cancel(var4);
               this.message(var5, var2);
            }
         }
      }
   }

   private void searchZoneBatch(IceRTP.ZoneBatch var1) {
      if (!var1.cancelled && !var1.teleporting) {
         List<IceRTP.Request> var2 = this.activeZoneRequests(var1);
         if (var2.isEmpty()) {
            var1.cancelled = true;
         } else if (++var1.attempts <= this.maxAttempts && System.currentTimeMillis() <= var1.deadline) {
            World var3 = this.getServer().getWorld(var1.destination.world());
            if (var3 == null) {
               this.failZoneBatch(var1, "world-unavailable");
            } else {
               int var4 = SakuraZRtpRules.sample(ThreadLocalRandom.current(), var1.destination.centerX(), var1.destination.sizeX());
               int var5 = SakuraZRtpRules.sample(ThreadLocalRandom.current(), var1.destination.centerZ(), var1.destination.sizeZ());
               var3.getChunkAtAsync(var4 >> 4, var5 >> 4, true).whenComplete((var5x, var6) -> {
                  if (this.isEnabled()) {
                     this.getServer().getScheduler().runTask(this.suite, () -> {
                        if (!var1.cancelled) {
                           if (var6 != null) {
                              this.getLogger().log(Level.WARNING, "RTP zone chunk loading failed", var6);
                              this.failZoneBatch(var1, "not-found");
                           } else if (this.activeZoneRequests(var1).isEmpty()) {
                              var1.cancelled = true;
                           } else {
                              Location var6x = this.find(var3, var4, var5, var1.destination);
                              if (var6x == null) {
                                 this.searchZoneBatch(var1);
                              } else {
                                 List<IceRTP.Request> var7 = this.activeZoneRequests(var1);
                                 if (var7.isEmpty()) {
                                    var1.cancelled = true;
                                 } else {
                                    Player var8 = this.getServer().getPlayer(((IceRTP.Request)var7.get(0)).player);
                                    if (var8 != null) {
                                       var6x.setYaw(var8.getLocation().getYaw());
                                    }

                                    var1.setLanding(var6x);

                                    for (IceRTP.Request var10 : var7) {
                                       this.teleportZoneMember(var10, var1.landing);
                                    }
                                 }
                              }
                           }
                        }
                     });
                  }
               });
            }
         } else {
            this.failZoneBatch(var1, "not-found");
         }
      }
   }

   private void teleportZoneMember(IceRTP.Request var1, Location var2) {
      Player var3 = this.getServer().getPlayer(var1.player);
      if (var3 != null && this.current(var1)) {
         var1.teleporting = true;
         var3.teleportAsync(var2.clone(), TeleportCause.PLUGIN).whenComplete((var3x, var4) -> {
            if (this.isEnabled()) {
               this.getServer().getScheduler().runTask(this.suite, () -> {
                  var1.teleporting = false;
                  if (!this.current(var1)) {
                     this.cancel(var1);
                  } else if (var4 == null && Boolean.TRUE.equals(var3x)) {
                     this.cancel(var1);
                     var3.setFallDistance(0.0F);
                     this.playZoneSound(var3, "teleport", "entity.generic.explode");
                  } else {
                     this.fail(var1, "teleport-failed");
                  }
               });
            }
         });
      } else {
         this.cancel(var1);
      }
   }

   private void search(IceRTP.Request var1) {
      if (this.current(var1)) {
         if (++var1.attempts <= this.maxAttempts && System.currentTimeMillis() <= var1.deadline) {
            World var2 = this.getServer().getWorld(var1.destination.world);
            if (var2 == null) {
               this.fail(var1, "world-unavailable");
            } else {
               int var3 = SakuraZRtpRules.sample(ThreadLocalRandom.current(), var1.destination.centerX, var1.destination.sizeX);
               int var4 = SakuraZRtpRules.sample(ThreadLocalRandom.current(), var1.destination.centerZ, var1.destination.sizeZ);
               var2.getChunkAtAsync(var3 >> 4, var4 >> 4, true)
                  .whenComplete(
                     (var5, var6) -> {
                        if (this.isEnabled()) {
                           this.getServer()
                              .getScheduler()
                              .runTask(
                                 this.suite,
                                 () -> {
                                    if (this.current(var1)) {
                                       if (var6 != null) {
                                          this.fail(var1, "not-found");
                                          this.getLogger().log(Level.WARNING, "RTP chunk loading failed", var6);
                                       } else {
                                          Location var6x = this.find(var2, var3, var4, var1.destination);
                                          if (var6x == null) {
                                             this.search(var1);
                                          } else {
                                             Player var7 = this.getServer().getPlayer(var1.player);
                                             var6x.setYaw(var7.getLocation().getYaw());
                                             var1.teleporting = true;
                                             var1.landing = var6x.clone();
                                             var7.teleportAsync(var6x, TeleportCause.PLUGIN)
                                                .whenComplete(
                                                   (var4xxx, var5xx) -> {
                                                      if (this.isEnabled()) {
                                                         this.getServer()
                                                            .getScheduler()
                                                            .runTask(
                                                               this.suite,
                                                               () -> {
                                                                  var1.teleporting = false;
                                                                  if (!this.current(var1)) {
                                                                     this.cancel(var1);
                                                                  } else if (var5xx == null && Boolean.TRUE.equals(var4xxx)) {
                                                                     if (!var1.zoneTeleport) {
                                                                        this.cooldowns
                                                                           .put(var1.player, System.currentTimeMillis() + this.cooldownSeconds * 1000L);
                                                                        this.saveCooldowns();
                                                                     }

                                                                     this.cancel(var1);
                                                                     var7.setFallDistance(0.0F);
                                                                     if (var1.zoneTeleport) {
                                                                        this.playZoneSound(var7, "teleport", "entity.generic.explode");
                                                                     } else {
                                                                        this.teleportSound(var7);
                                                                        this.message(
                                                                           var7,
                                                                           "success",
                                                                           "world",
                                                                           org.bukkit.ChatColor.stripColor(this.color(var1.destination.name)),
                                                                           "x",
                                                                           String.valueOf(var6x.getBlockX()),
                                                                           "y",
                                                                           String.valueOf(var6x.getBlockY()),
                                                                           "z",
                                                                           String.valueOf(var6x.getBlockZ())
                                                                        );
                                                                     }
                                                                  } else {
                                                                     this.fail(var1, "teleport-failed");
                                                                  }
                                                               }
                                                            );
                                                      }
                                                   }
                                                );
                                          }
                                       }
                                    }
                                 }
                              );
                        }
                     }
                  );
            }
         } else {
            this.fail(var1, "not-found");
         }
      }
   }

   private Location find(World var1, int var2, int var3, IceRTP.Destination var4) {
      if (var1.getEnvironment() == Environment.NETHER) {
         for (int var6 = Math.min(var4.maxY, var1.getMaxHeight() - 3); var6 >= Math.max(var4.minY, var1.getMinHeight() + 1); var6--) {
            if (this.safe(var1, var2, var6, var3)) {
               return this.insideBorder(new Location(var1, var2 + 0.5, var6 + 1, var3 + 0.5));
            }
         }

         return null;
      } else {
         int var5 = var1.getHighestBlockYAt(var2, var3, HeightMap.MOTION_BLOCKING_NO_LEAVES);
         return var5 > var1.getMinHeight() && var5 + 2 < var1.getMaxHeight() && this.safe(var1, var2, var5, var3)
            ? this.insideBorder(new Location(var1, var2 + 0.5, var5 + 1, var3 + 0.5))
            : null;
      }
   }

   private Location insideBorder(Location var1) {
      WorldBorder var2 = var1.getWorld().getWorldBorder();
      return var2.isInside(var1) && var2.isInside(var1.clone().add(1.0, 0.0, 1.0)) && var2.isInside(var1.clone().add(-1.0, 0.0, -1.0)) ? var1 : null;
   }

   private boolean safe(World var1, int var2, int var3, int var4) {
      Block var5 = var1.getBlockAt(var2, var3, var4);
      Material var6 = var5.getType();
      if (var6.isOccluding()
         && !SakuraZRtpRules.hazardous(var6.name())
         && !Tag.LEAVES.isTagged(var6)
         && var1.getBlockAt(var2, var3 + 1, var4).getType().isAir()
         && var1.getBlockAt(var2, var3 + 2, var4).getType().isAir()) {
         if ((var2 & 15) != 0 && (var2 & 15) != 15 && (var4 & 15) != 0 && (var4 & 15) != 15) {
            for (int var7 = -1; var7 <= 1; var7++) {
               for (int var8 = -1; var8 <= 1; var8++) {
                  for (int var9 = 0; var9 <= 2; var9++) {
                     if (SakuraZRtpRules.hazardous(var1.getBlockAt(var2 + var7, var3 + var9, var4 + var8).getType().name())) {
                        return false;
                     }
                  }
               }
            }

            return true;
         } else {
            return false;
         }
      } else {
         return false;
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void combatDamage(EntityDamageByEntityEvent var1) {
      if (var1.getEntity() instanceof Player && (!this.pending.isEmpty() || !this.pvpCountdowns.isEmpty()) && !this.combatCheckQueued) {
         this.combatCheckQueued = true;
         this.getServer().getScheduler().runTask(this.suite, () -> {
            this.combatCheckQueued = false;

            for (IceRTP.Request var2 : new ArrayList<>(this.pending.values())) {
               Player var3 = this.getServer().getPlayer(var2.player);
               if (var3 != null && this.inCombat(var3)) {
                  this.cancel(var2);
               }
            }

            for (UUID var5 : new ArrayList<>(this.pvpCountdowns.keySet())) {
               Player var6 = this.getServer().getPlayer(var5);
               if (var6 != null && this.inCombat(var6)) {
                  this.cancelPvpCountdown(var5, true);
               }
            }
         });
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void move(PlayerMoveEvent var1) {
      if (!(var1 instanceof PlayerTeleportEvent) && var1.getTo() != null) {
         Location var2 = var1.getFrom();
         Location var3 = var1.getTo();
         if (!var1.isCancelled()) {
            boolean var4 = var2.getWorld() != var3.getWorld()
               || var2.getX() != var3.getX()
               || var2.getY() != var3.getY()
               || var2.getZ() != var3.getZ();
            if (var4) {
               IceRTP.Request var5 = this.pending.get(var1.getPlayer().getUniqueId());
               if (var5 != null && !var5.zoneTeleport && !var5.teleporting) {
                  this.cancel(var5);
                  this.message(var1.getPlayer(), "moved");
               }
            }

            if (var2.getWorld() != var3.getWorld()
               || var2.getBlockX() != var3.getBlockX()
               || var2.getBlockY() != var3.getBlockY()
               || var2.getBlockZ() != var3.getBlockZ()) {
               this.updateZoneMembership(var1.getPlayer(), var3);
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void input(PlayerInputEvent var1) {
      Input var2 = var1.getInput();
      if (var2.isForward() || var2.isBackward() || var2.isLeft() || var2.isRight() || var2.isJump()) {
         this.cancelPvpCountdown(var1.getPlayer().getUniqueId(), true);
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void enterPvpZone(PlayerMoveEvent var1) {
      if (!(var1 instanceof PlayerTeleportEvent) && var1.getTo() != null) {
         Location from = var1.getFrom();
         Location to = var1.getTo();
         if (from.getWorld() != to.getWorld()
            || from.getBlockX() != to.getBlockX()
            || from.getBlockY() != to.getBlockY()
            || from.getBlockZ() != to.getBlockZ()) {
            this.updatePvpZoneMembership(var1.getPlayer(), to);
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void redirectPvpZoneTeleport(PlayerTeleportEvent var1) {
      Location var2 = var1.getFrom();
      Location var3 = var1.getTo();
      if (!this.isPvpZone(var2) && this.isPvpZone(var3)) {
         Location var4 = this.pvpLocation();
         if (var4 == null) {
            var1.setCancelled(true);
            this.message(var1.getPlayer(), "pvp-world-unavailable", "world", this.pvpDestination.world());
         } else {
            this.cancelPvpCountdown(var1.getPlayer().getUniqueId(), false);
            var1.setTo(var4);
            this.resetPvpArrivalFall(var1.getPlayer());
            this.pvpZoneMembers.remove(var1.getPlayer().getUniqueId());
            this.pvpTeleportPending.remove(var1.getPlayer().getUniqueId());
            this.pvpZoneRedirects.add(var1.getPlayer().getUniqueId());
         }
      } else {
         this.updatePvpZoneMembership(var1.getPlayer(), var3);
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
   public void finishPvpZoneRedirect(PlayerTeleportEvent var1) {
      UUID var2 = var1.getPlayer().getUniqueId();
      if (this.pvpZoneRedirects.remove(var2)
         && !var1.isCancelled()
         && var1.getTo() != null
         && var1.getTo().getWorld() != null
         && var1.getTo().getWorld().getName().equalsIgnoreCase(this.pvpDestination.world())) {
         Player var3 = var1.getPlayer();
         this.getServer().getScheduler().runTask(this.suite, () -> {
            if (var3.isOnline() && var3.getWorld().getName().equalsIgnoreCase(this.pvpDestination.world())) {
               this.resetPvpArrivalFall(var3);
               this.showPvpArrival(var3);
               this.chatMessage(var3, "pvp-teleported", "world", this.pvpDestination.world());
            }
         });
      }
   }

   @EventHandler
   public void quit(PlayerQuitEvent var1) {
      UUID var2 = var1.getPlayer().getUniqueId();
      this.zoneMembers.remove(var2);
      this.zoneTitleTimes.remove(var2);
      if (this.zoneMembers.isEmpty()) {
         this.zoneCycleDeadlineMillis = 0L;
         this.lastZoneBroadcastSecond = -1;
      }

      this.pvpZoneMembers.remove(var2);
      this.pvpTeleportPending.remove(var2);
      this.pvpZoneRedirects.remove(var2);
      this.pvpProtectionUntil.remove(var2);
      this.cancelPvpCountdown(var2, false);
      this.zoneTitleTimes.remove(var2);
      IceRTP.Request var3 = this.pending.get(var2);
      if (var3 != null) {
         this.cancel(var3);
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void respawn(PlayerRespawnEvent var1) {
      this.updateZoneMembership(var1.getPlayer(), var1.getRespawnLocation());
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void teleport(PlayerTeleportEvent var1) {
      if (var1.getTo() != null) {
         this.updateZoneMembership(var1.getPlayer(), var1.getTo());
      }

      this.cancelPvpCountdown(var1.getPlayer().getUniqueId(), true);
      IceRTP.Request var2 = this.pending.get(var1.getPlayer().getUniqueId());
      if (var2 != null && !var2.cancelled) {
         boolean var3 = var2.teleporting && var1.getCause() == TeleportCause.PLUGIN && var2.landing.equals(var1.getTo());
         if (var3) {
            var2.arrived = true;
         } else {
            this.cancel(var2);
            this.message(var1.getPlayer(), "cancelled");
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void combatTeleport(PlayerTeleportEvent var1) {
      IceRTP.Request var2 = this.pending.get(var1.getPlayer().getUniqueId());
      if (var2 != null && var2.teleporting && var2.cancelled && var1.getCause() == TeleportCause.PLUGIN && var2.landing.equals(var1.getTo())) {
         var1.setCancelled(true);
      } else {
         if (var2 != null && var2.teleporting && this.inCombat(var1.getPlayer())) {
            var1.setCancelled(true);
            this.cancel(var2);
            this.combatBlocked(var1.getPlayer());
         }
      }
   }

   private void loadCooldowns() {
      File var1 = new File(this.getDataFolder(), "cooldowns.yml");
      if (var1.exists()) {
         try {
            YamlConfiguration var2 = new YamlConfiguration();
            var2.load(var1);
            long var3 = System.currentTimeMillis();

            for (String var6 : var2.getKeys(false)) {
               long var7 = var2.getLong(var6);
               if (var7 > var3) {
                  this.cooldowns.put(UUID.fromString(var6), var7);
               }
            }
         } catch (Exception var9) {
            throw new IllegalStateException("Invalid RTP cooldown data", var9);
         }
      }
   }

   private void saveCooldowns() {
      try {
         Files.createDirectories(this.getDataFolder().toPath());
         YamlConfiguration var1 = new YamlConfiguration();
         long var2 = System.currentTimeMillis();
         this.cooldowns.forEach((var3, var4x) -> {
            if (var4x > var2) {
               var1.set(var3.toString(), var4x);
            }
         });
         Path var4 = Files.createTempFile(this.getDataFolder().toPath(), "cooldowns-", ".tmp");
         Path var5 = this.getDataFolder().toPath().resolve("cooldowns.yml");

         try {
            var1.save(var4.toFile());

            try {
               Files.move(var4, var5, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException var11) {
               Files.move(var4, var5, StandardCopyOption.REPLACE_EXISTING);
            }
         } finally {
            Files.deleteIfExists(var4);
         }
      } catch (IOException var13) {
         this.getLogger().log(Level.SEVERE, "Cannot save RTP cooldowns", var13);
      }
   }

   @Override
   public void onDisable() {
      for (UUID var2 : new ArrayList<>(this.zoneMembers)) {
         Player var3 = this.getServer().getPlayer(var2);
         if (var3 != null) {
            var3.resetTitle();
         }
      }

      this.zoneMembers.clear();
      this.zoneCycleDeadlineMillis = 0L;
      this.lastZoneBroadcastSecond = -1;
      this.pvpZoneMembers.clear();
      this.pvpTeleportPending.clear();
      this.pvpZoneRedirects.clear();
      this.pvpProtectionUntil.clear();

      for (UUID var6 : new ArrayList<>(this.pvpCountdowns.keySet())) {
         this.cancelPvpCountdown(var6, false);
      }

      for (IceRTP.Request var7 : new ArrayList<>(this.pending.values())) {
         Player var8 = this.getServer().getPlayer(var7.player);
         if (var8 != null && !var7.zoneTeleport) {
            this.message(var8, "cancelled");
         }

         this.cancel(var7);
      }

      this.pending.clear();
      this.saveCooldowns();
   }

   record Destination(String id, String world, String name, Material icon, int slot, int sizeX, int sizeZ, int centerX, int centerZ, int minY, int maxY) {
   }

   static final class Menu implements InventoryHolder {
      final UUID owner;
      final List<IceRTP.Destination> options;
      Inventory inventory;

      Menu(UUID var1, List<IceRTP.Destination> var2) {
         this.owner = var1;
         this.options = var2;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   record PvpDestination(String world, boolean useWorldSpawn, double x, double y, double z, float yaw, float pitch) {
   }

   static final class Request {
      final UUID player;
      final IceRTP.Destination destination;
      final long deadline;
      final boolean zoneTeleport;
      IceRTP.ZoneBatch zoneBatch;
      BukkitTask countdown;
      boolean teleporting;
      boolean cancelled;
      boolean arrived;
      Location landing;
      int attempts;

      Request(UUID var1, IceRTP.Destination var2, long var3) {
         this(var1, var2, var3, false);
      }

      Request(UUID var1, IceRTP.Destination var2, long var3, boolean var5) {
         this.player = var1;
         this.destination = var2;
         this.deadline = var3;
         this.zoneTeleport = var5;
      }
   }

   record Zone(String id, String world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
      boolean contains(Location var1) {
         return var1.getWorld() != null
            && var1.getWorld().getName().equals(this.world)
            && SakuraZRtpRules.inCuboid(var1.getBlockX(), var1.getBlockY(), var1.getBlockZ(), this.minX, this.minY, this.minZ, this.maxX, this.maxY, this.maxZ);
      }

      boolean containsRtpEntry(Location var1) {
         return var1.getWorld() != null
            && var1.getWorld().getName().equals(this.world)
            && SakuraZRtpRules.inCuboid(
               var1.getBlockX(),
               var1.getBlockY(),
               var1.getBlockZ(),
               this.minX,
               this.minY,
               this.minZ,
               this.maxX,
               this.maxY + 1,
               this.maxZ
            );
      }
   }

   static final class ZoneBatch {
      final List<IceRTP.Request> requests = new ArrayList<>();
      final IceRTP.Destination destination;
      final long deadline;
      Location landing;
      int attempts;
      boolean cancelled;
      boolean teleporting;

      ZoneBatch(IceRTP.Destination var1, long var2) {
         this.destination = var1;
         this.deadline = var2;
      }

      void setLanding(Location var1) {
         this.landing = var1.clone();

         for (IceRTP.Request var3 : this.requests) {
            var3.landing = this.landing.clone();
         }
      }
   }

   private static final class ZoneExpansion extends PlaceholderExpansion {
      private final IceRTP plugin;

      ZoneExpansion(IceRTP var1) {
         this.plugin = var1;
      }

      public String getIdentifier() {
         return "rtp";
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
         return SakuraZRtpRules.zoneTimePlaceholder(var2, this.plugin.rtpZoneEnabled, !this.plugin.rtpZones.isEmpty(), this.plugin.zoneSecondsRemaining());
      }
   }
}
