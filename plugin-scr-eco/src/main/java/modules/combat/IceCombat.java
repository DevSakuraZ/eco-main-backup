import java.io.IOException;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Tameable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

final class IceCombat implements Listener {
   static final String META = "icesmp-combat-until";
   private final IceCurrencies plugin;
   final CombatState state = new CombatState();
   private final Map<IceCombat.PlayerPair, Long> shardKillRewardCooldowns = new HashMap<>();
   private IceBounty bounty;
   private final Map<UUID, List<ItemStack>> logoutDrops = new HashMap<>();
   private final Map<UUID, Location> trackedPearls = new HashMap<>();
   private final Map<UUID, Location> lastPvpAllowedPositions = new HashMap<>();
   private final Map<UUID, Long> lastPvpDenyKnockback = new HashMap<>();
   private YamlConfiguration config;
   private long duration;
   private int shardKillRewardAmount;
   private long shardKillRewardCooldownMillis;
   private Set<String> blocked;
   private double pvpDenyKnockbackHorizontal;
   private double pvpDenyKnockbackVertical;
   private BukkitTask ticker;
   private BukkitTask pearlTicker;
   private boolean stopping;
   private Object regionQuery;
   private Object pvpFlags;
   private Method adaptLocation;
   private Method queryRegions;
   private Method queryState;

   IceCombat(IceCurrencies var1) {
      this.plugin = var1;
      this.reload();
      this.bounty = new IceBounty(var1);
   }

   void reload() {
      try {
         YamlConfiguration var1 = CurrencyConfig.load(this.plugin, "Combat");
         long var2 = var1.getLong("duration-seconds", 20L);
         int shardRewardAmount = var1.getInt("pvp-kill-reward.shards", 10);
         long shardRewardCooldownSeconds = var1.getLong("pvp-kill-reward.cooldown-seconds", 300L);
         double var4 = var1.getDouble("pvp-deny-knockback.horizontal", 1.2);
         double var6 = var1.getDouble("pvp-deny-knockback.vertical", 0.25);
         if (var2 < 1L || var2 > 300L) {
            throw new IllegalArgumentException("duration-seconds must be 1-300");
         }

         if (shardRewardAmount < 1 || shardRewardAmount > 1000000) {
            throw new IllegalArgumentException("pvp-kill-reward.shards must be 1-1000000");
         }

         if (shardRewardCooldownSeconds < 1L || shardRewardCooldownSeconds > 86400L) {
            throw new IllegalArgumentException("pvp-kill-reward.cooldown-seconds must be 1-86400");
         }

         if (Double.isFinite(var4) && !(var4 < 0.0) && !(var4 > 10.0)) {
            if (Double.isFinite(var6) && !(var6 < 0.0) && !(var6 > 5.0)) {
               HashSet var8 = new HashSet();

               for (String var10 : var1.getStringList("blocked-commands")) {
                  String var11 = CombatState.root(var10);
                  if (!var11.isEmpty()) {
                     var8.add(var11);
                  }
               }

               this.duration = var2 * 1000L;
               this.shardKillRewardAmount = shardRewardAmount;
               this.shardKillRewardCooldownMillis = shardRewardCooldownSeconds * 1000L;
               this.pvpDenyKnockbackHorizontal = var4;
               this.pvpDenyKnockbackVertical = var6;
               this.blocked = Set.copyOf(var8);
               this.config = var1;
            } else {
               throw new IllegalArgumentException("pvp-deny-knockback.vertical must be between 0 and 5");
            }
         } else {
            throw new IllegalArgumentException("pvp-deny-knockback.horizontal must be between 0 and 10");
         }
      } catch (Exception var12) {
         throw new IllegalArgumentException("Invalid combat configuration", var12);
      }

      if (this.bounty != null) {
         this.bounty.reload();
      }
   }

   void start() {
      this.ticker = Bukkit.getScheduler().runTaskTimer(this.plugin.suite(), this::tick, 5L, 5L);
      this.pearlTicker = Bukkit.getScheduler().runTaskTimer(this.plugin.suite(), this::tickPearls, 3L, 3L);
   }

   private Component text(String var1, String... var2) {
      String var3 = this.config.getString("messages." + var1, "");

      for (byte var4 = 0; var4 + 1 < var2.length; var4 += 2) {
         var3 = var3.replace("{" + var2[var4] + "}", var2[var4 + 1]);
      }

      return LegacyComponentSerializer.legacyAmpersand().deserialize(var3);
   }

   boolean tagged(Player var1) {
      return this.state.remaining(var1.getUniqueId(), System.currentTimeMillis()) > 0L;
   }

   boolean blocked(Player var1, String var2) {
      if (this.blocked.contains(CombatState.root(var2)) && this.tagged(var1)) {
         var1.sendMessage(
            this.text(
               "blocked", "command", CombatState.root(var2), "seconds", Long.toString(this.state.remaining(var1.getUniqueId(), System.currentTimeMillis()))
            )
         );
         this.show(var1);
         return true;
      } else {
         return false;
      }
   }

   private void show(Player var1) {
      long var2 = this.state.remaining(var1.getUniqueId(), System.currentTimeMillis());
      if (var2 > 0L) {
         var1.sendActionBar(this.text("countdown", "seconds", Long.toString(var2)));
      }
   }

   private void clear(Player var1, boolean var2) {
      this.state.clear(var1.getUniqueId());
      var1.removeMetadata("icesmp-combat-until", this.plugin.suite());
      if (var2 && var1.isOnline() && !var1.isDead()) {
         var1.sendActionBar(Component.empty());
      }
   }

   private void tick() {
      long var1 = System.currentTimeMillis();
      Iterator<UUID> iterator = this.state.tags.keySet().iterator();
      while (iterator.hasNext()) {
         UUID uuid = iterator.next();
         Player var5 = Bukkit.getPlayer(uuid);
         if (var5 == null) {
            iterator.remove();
         } else if (!var5.isDead() && this.state.remaining(uuid, var1) != 0L) {
            this.show(var5);
         } else {
            iterator.remove();
            this.clear(var5, !var5.isDead());
         }
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void damage(EntityDamageByEntityEvent var1) {
      if (!this.stopping && !var1.isCancelled() && var1.getEntity() instanceof Player var2 && !var2.isDead()) {
         Player var4 = this.attacker(var1);
         if (var4 != null && var4 != var2 && var4.isOnline() && !var4.isDead()) {
            this.state.hit(var4.getUniqueId(), var2.getUniqueId(), System.currentTimeMillis(), this.duration);
            this.tag(var4);
            this.tag(var2);
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void preventPvpDenyEntry(PlayerMoveEvent var1) {
      Player var2 = var1.getPlayer();
      Location var3 = var1.getFrom();
      Location var4 = var1.getTo();
      if (!this.stopping && var4 != null && var3.getWorld() == var4.getWorld()) {
         UUID var5 = var2.getUniqueId();
         if (this.tagged(var2)) {
            Location var6 = this.lastPvpAllowedPositions.get(var5);
            if (this.pvpDenied(var3)) {
               if (!this.pvpDenied(var4)) {
                  this.lastPvpAllowedPositions.put(var5, var4.clone());
               } else if (var6 != null && !this.pvpDenied(var6)) {
                  var1.setCancelled(true);
                  this.pushOut(var2, var6.toVector().subtract(var3.toVector()));
               }
            } else {
               if (this.crossesPvpDeny(var3, var4)) {
                  this.lastPvpAllowedPositions.put(var5, var3.clone());
                  var1.setCancelled(true);
                  this.pushOut(var2, var3.toVector().subtract(var4.toVector()));
               } else if (!this.pvpDenied(var4)) {
                  this.lastPvpAllowedPositions.put(var5, var4.clone());
               }
            }
         } else {
            if ((var3.getBlockX() != var4.getBlockX() || var3.getBlockY() != var4.getBlockY() || var3.getBlockZ() != var4.getBlockZ()) && !this.pvpDenied(var4)
               )
             {
               this.lastPvpAllowedPositions.put(var5, var4.clone());
            }
         }
      }
   }

   private void pushOut(Player var1, Vector var2) {
      long var3 = System.nanoTime();
      Long var5 = this.lastPvpDenyKnockback.get(var1.getUniqueId());
      if (var5 == null || var3 - var5 >= 250000000L) {
         this.lastPvpDenyKnockback.put(var1.getUniqueId(), var3);
         Vector var6 = explosionKnockbackImpulse(var2, var1.getLocation().getDirection(), this.pvpDenyKnockbackHorizontal, this.pvpDenyKnockbackVertical);
         UUID var7 = var1.getWorld().getUID();
         Bukkit.getScheduler().runTask(this.plugin.suite(), () -> {
            if (var1.isOnline() && !var1.isDead() && var7.equals(var1.getWorld().getUID())) {
               var1.setVelocity(explosionKnockbackVelocity(var1.getVelocity(), var6));
            }
         });
      }
   }

   static Vector explosionKnockbackImpulse(Vector var0, Vector var1, double var2, double var4) {
      Vector var6 = horizontalKnockbackDirection(var0, var1);
      return new Vector(var6.getX() * var2, var4, var6.getZ() * var2);
   }

   static Vector explosionKnockbackVelocity(Vector var0, Vector var1, Vector var2, double var3, double var5) {
      return explosionKnockbackVelocity(var0, explosionKnockbackImpulse(var1, var2, var3, var5));
   }

   static Vector explosionKnockbackVelocity(Vector var0, Vector var1) {
      return var0.clone().add(var1);
   }

   static Vector horizontalKnockbackDirection(Vector var0, Vector var1) {
      Vector var2 = var0.clone().setY(0);
      if (var2.lengthSquared() < 1.0E-8) {
         var2 = var1.clone().setY(0).multiply(-1);
      }

      return var2.lengthSquared() < 1.0E-8 ? new Vector(0, 0, 1) : var2.normalize();
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void rememberAllowedJoin(PlayerJoinEvent var1) {
      Location var2 = var1.getPlayer().getLocation();
      if (!this.pvpDenied(var2)) {
         this.lastPvpAllowedPositions.put(var1.getPlayer().getUniqueId(), var2.clone());
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void rememberAllowedTeleport(PlayerTeleportEvent var1) {
      Location var2 = var1.getTo();
      if (!this.stopping && var2 != null && !this.pvpDenied(var2)) {
         this.lastPvpAllowedPositions.put(var1.getPlayer().getUniqueId(), var2.clone());
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void rememberRespawn(PlayerRespawnEvent var1) {
      Location var2 = var1.getRespawnLocation();
      if (!this.pvpDenied(var2)) {
         this.lastPvpAllowedPositions.put(var1.getPlayer().getUniqueId(), var2.clone());
      } else {
         this.lastPvpAllowedPositions.remove(var1.getPlayer().getUniqueId());
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void forgetAllowedPositionOnQuit(PlayerQuitEvent var1) {
      this.lastPvpAllowedPositions.remove(var1.getPlayer().getUniqueId());
      this.lastPvpDenyKnockback.remove(var1.getPlayer().getUniqueId());
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void trackPearl(ProjectileLaunchEvent var1) {
      if (var1.getEntity() instanceof EnderPearl var2 && var2.getShooter() instanceof Player var3 && !this.stopping && this.tagged(var3)) {
         this.trackedPearls.put(var2.getUniqueId(), var2.getLocation().clone());
      }
   }

   private void tickPearls() {
      Iterator<Entry<UUID, Location>> iterator = this.trackedPearls.entrySet().iterator();
      while (iterator.hasNext()) {
         Entry<UUID, Location> entry = iterator.next();
         if (Bukkit.getEntity(entry.getKey()) instanceof EnderPearl var4 && var4.getShooter() instanceof Player var5 && this.tagged(var5)) {
            Location var14 = entry.getValue();
            Location var7 = var4.getLocation();
            if (var14.getWorld() == var7.getWorld() && !this.pvpDenied(var14)) {
               Vector var8 = var7.toVector().subtract(var14.toVector());
               int var9 = Math.max(1, (int)Math.ceil(var8.length() / 0.25));
               boolean var10 = false;

               for (int var11 = 1; var11 <= var9; var11++) {
                  Location var12 = var14.clone().add(var8.clone().multiply((double)var11 / var9));
                  if (this.pvpDenied(var12)) {
                     Location var13 = var14.clone().add(var8.clone().multiply((double)(var11 - 1) / var9));
                     if (var4.teleport(var13)) {
                        var4.setVelocity(var4.getVelocity().multiply(-1));
                        entry.setValue(var13);
                     } else {
                        iterator.remove();
                     }

                     var10 = true;
                     break;
                  }
               }

               if (!var10) {
                  entry.setValue(var7.clone());
               }
            } else {
               entry.setValue(var7.clone());
            }
         } else {
            iterator.remove();
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void preventTeleportIntoPvpDeny(PlayerTeleportEvent var1) {
      Location var2 = var1.getFrom();
      Location var3 = var1.getTo();
      if (!this.stopping
         && this.tagged(var1.getPlayer())
         && var3 != null
         && var2.getWorld() == var3.getWorld()
         && !this.pvpDenied(var2)
         && this.crossesPvpDeny(var2, var3)) {
         var1.setCancelled(true);
         this.pushOut(var1.getPlayer(), var2.toVector().subtract(var3.toVector()));
      }
   }

   private boolean pvpDenied(Location var1) {
      if (var1 != null && var1.getWorld() != null) {
         try {
            if (this.regionQuery == null) {
               this.initializeRegionQuery();
            }

            Object var2 = this.adaptLocation.invoke(null, var1);
            Object var3 = this.queryRegions.invoke(this.regionQuery, var2);
            Object var4 = this.queryState.invoke(var3, null, this.pvpFlags);
            return "DENY".equals(String.valueOf(var4));
         } catch (ReflectiveOperationException var5) {
            throw new IllegalStateException("Could not query WorldGuard pvp region state.", var5);
         }
      } else {
         return false;
      }
   }

   private boolean crossesPvpDeny(Location var1, Location var2) {
      Vector var3 = var2.toVector().subtract(var1.toVector());
      int var4 = Math.max(1, (int)Math.ceil(var3.length() / 0.25));

      for (int var5 = 1; var5 <= var4; var5++) {
         if (this.pvpDenied(var1.clone().add(var3.clone().multiply((double)var5 / var4)))) {
            return true;
         }
      }

      return false;
   }

   private void initializeRegionQuery() throws ReflectiveOperationException {
      ClassLoader var1 = this.plugin.getClass().getClassLoader();
      Class var2 = Class.forName("com.sk89q.worldguard.WorldGuard", true, var1);
      Class var3 = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter", true, var1);
      Class var4 = Class.forName("com.sk89q.worldedit.util.Location", true, var1);
      Class var5 = Class.forName("com.sk89q.worldguard.protection.flags.StateFlag", true, var1);
      Class var6 = Class.forName("com.sk89q.worldguard.protection.association.RegionAssociable", true, var1);
      Class var7 = Class.forName("com.sk89q.worldguard.protection.regions.RegionQuery", true, var1);
      Class var8 = Class.forName("com.sk89q.worldguard.internal.platform.WorldGuardPlatform", true, var1);
      Class var9 = Class.forName("com.sk89q.worldguard.protection.regions.RegionContainer", true, var1);
      Class var10 = Class.forName("com.sk89q.worldguard.protection.ApplicableRegionSet", true, var1);
      Object var11 = var2.getMethod("getInstance").invoke(null);
      Object var12 = var2.getMethod("getPlatform").invoke(var11);
      Object var13 = var8.getMethod("getRegionContainer").invoke(var12);
      this.regionQuery = var9.getMethod("createQuery").invoke(var13);
      this.adaptLocation = var3.getMethod("adapt", Location.class);
      this.queryRegions = var7.getMethod("getApplicableRegions", var4);
      this.queryState = var10.getMethod("queryState", var6, Array.newInstance(var5, 0).getClass());
      Object var14 = Class.forName("com.sk89q.worldguard.protection.flags.Flags", true, var1).getField("PVP").get(null);
      this.pvpFlags = Array.newInstance(var5, 1);
      Array.set(this.pvpFlags, 0, var14);
   }

   private Player attacker(EntityDamageByEntityEvent var1) {
      if (var1.getDamageSource().getCausingEntity() instanceof Player var6) {
         return var6;
      } else {
         Entity var2 = var1.getDamager();
         if (var2 instanceof Player var11) {
            return var11;
         } else if (var2 instanceof Projectile var7 && var7.getShooter() instanceof Player var14) {
            return var14;
         } else if (var2 instanceof TNTPrimed var8 && var8.getSource() instanceof Player var13) {
            return var13;
         } else if (var2 instanceof Tameable var9 && var9.getOwner() instanceof Player var12) {
            return var12;
         } else {
            return var2 instanceof AreaEffectCloud var10 && var10.getSource() instanceof Player var4 ? var4 : null;
         }
      }
   }

   private void tag(Player var1) {
      Location var2 = var1.getLocation();
      if (!this.pvpDenied(var2)) {
         this.lastPvpAllowedPositions.put(var1.getUniqueId(), var2);
      }

      var1.setMetadata("icesmp-combat-until", new FixedMetadataValue(this.plugin.suite(), this.state.tags.get(var1.getUniqueId()).until()));
      this.show(var1);
      this.plugin.combatStarted(var1);
   }

   @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
   public void command(PlayerCommandPreprocessEvent var1) {
      if (this.tagged(var1.getPlayer())) {
         String var2 = CombatState.root(var1.getMessage());
         Command var3 = this.plugin.getServer().getCommandMap().getCommand(var1.getMessage().substring(1).split("\\s+", 2)[0].toLowerCase(Locale.ROOT));
         if (this.blocked.contains(var2) || var3 != null && this.blocked.contains(CombatState.root(var3.getName()))) {
            var1.setCancelled(true);
            this.blocked(var1.getPlayer(), this.blocked.contains(var2) ? var2 : CombatState.root(var3.getName()));
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void opening(InventoryOpenEvent var1) {
      if (var1.getPlayer() instanceof Player var2 && this.tagged(var2)) {
         InventoryHolder var6 = var1.getInventory().getHolder();
         if (var6 != null) {
            String var4 = var6.getClass().getName();
            String var5 = var4.equals("IceShop$Menu") ? "shop" : (var4.equals("IceOrders$Menu") ? "order" : (var4.equals("IceRTP$Menu") ? "rtp" : null));
            if (var5 != null && this.blocked.contains(var5)) {
               var1.setCancelled(true);
               this.blocked(var2, var5);
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.LOWEST)
   public void quit(PlayerQuitEvent var1) {
      Player var2 = var1.getPlayer();
      CombatState.Tag var3 = this.state.logout(var2.getUniqueId(), System.currentTimeMillis());
      var2.removeMetadata("icesmp-combat-until", this.plugin.suite());
      if (var3 != null && !this.stopping && !this.plugin.getServer().isStopping() && !var2.isDead()) {
         try {
            this.plugin.prepareCombatLogout(var2);
            var2.closeInventory();
            ArrayList var4 = new ArrayList();

            for (ItemStack var8 : var2.getInventory().getContents()) {
               if (var8 != null && !var8.getType().isAir()) {
                  var4.add(var8.clone());
               }
            }

            this.logoutDrops.put(var2.getUniqueId(), var4);
            Player var14 = Bukkit.getPlayer(var3.opponent());
            if (var14 != null) {
               var2.setKiller(var14);
            }

            var2.setHealth(0.0);
            var2.saveData();
            this.plugin.getLogger().info(var2.getName() + " disconnected during combat and was killed.");
         } catch (Exception var12) {
            this.plugin.getLogger().log(Level.SEVERE, "Combat logout penalty failed for " + var2.getUniqueId(), var12);
         } finally {
            this.logoutDrops.remove(var2.getUniqueId());
         }
      }
   }

   @EventHandler(priority = EventPriority.LOWEST)
   public void logoutDeathDrops(PlayerDeathEvent var1) {
      List<ItemStack> var2 = this.logoutDrops.get(var1.getEntity().getUniqueId());
      if (var2 != null) {
         var1.getDrops().clear();

         for (ItemStack var4 : var2) {
            var1.getDrops().add(var4.clone());
         }

         this.forceLogoutDeath(var1);
      }
   }

   private void forceLogoutDeath(PlayerDeathEvent var1) {
      var1.setCancelled(false);
      var1.setKeepInventory(false);
      var1.getItemsToKeep().clear();
      var1.setKeepLevel(false);
      var1.setNewExp(0);
      var1.setNewLevel(0);
      var1.setNewTotalExp(0);
      var1.setDroppedExp((int)Math.min(100L, Math.max(0L, var1.getEntity().getLevel() * 7L)));
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void enforceLogoutDeath(PlayerDeathEvent var1) {
      if (this.logoutDrops.containsKey(var1.getEntity().getUniqueId())) {
         this.forceLogoutDeath(var1);
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void death(PlayerDeathEvent var1) {
      if (this.plugin.suite.playerSettingEnabled(var1.getEntity().getUniqueId(), "general.destroy-pearl-on-death", false)) {
         this.removeThrownPearls(var1.getEntity());
      }

      this.clear(var1.getEntity(), false);
      this.lastPvpAllowedPositions.remove(var1.getEntity().getUniqueId());
      Player var2 = var1.getEntity().getKiller();
      if (var2 != null) {
         this.clear(var2, true);
         this.rewardPlayerKill(var2, var1.getEntity());
      }
   }

   private void rewardPlayerKill(Player var1, Player var2) {
      UUID var3 = var1.getUniqueId();
      UUID var4 = var2.getUniqueId();
      if (!var3.equals(var4) && var1.isOnline()) {
         long var5 = System.currentTimeMillis();
         this.shardKillRewardCooldowns.entrySet().removeIf(var1x -> var1x.getValue() <= var5);
         IceCombat.PlayerPair var7 = IceCombat.PlayerPair.of(var3, var4);
         if (this.shardKillRewardCooldowns.getOrDefault(var7, 0L) <= var5) {
            try {
               this.plugin.creditAFKShards(var3, this.shardKillRewardAmount);
            } catch (IOException var9) {
               this.plugin.getLogger().log(Level.SEVERE, "Could not save PvP kill Shard reward for " + var1.getName() + ".", var9);
               return;
            }

            this.shardKillRewardCooldowns.put(var7, Math.addExact(var5, this.shardKillRewardCooldownMillis));
            var1.sendActionBar(this.text("pvp-kill-reward", "amount", Integer.toString(this.shardKillRewardAmount)));
         }
      }
   }

   private record PlayerPair(UUID first, UUID second) {
      private static IceCombat.PlayerPair of(UUID var0, UUID var1) {
         return var0.compareTo(var1) <= 0 ? new IceCombat.PlayerPair(var0, var1) : new IceCombat.PlayerPair(var1, var0);
      }
   }

   private void removeThrownPearls(Player var1) {
      UUID var2 = var1.getUniqueId();

      for (World var4 : Bukkit.getWorlds()) {
         for (EnderPearl var6 : var4.getEntitiesByClass(EnderPearl.class)) {
            if (var6.getShooter() instanceof Player var7 && var7.getUniqueId().equals(var2)) {
               this.trackedPearls.remove(var6.getUniqueId());
               var6.remove();
            }
         }
      }
   }

   void shutdown() {
      this.stopping = true;
      if (this.bounty != null) {
         this.bounty.shutdown();
      }

      if (this.ticker != null) {
         this.ticker.cancel();
      }

      if (this.pearlTicker != null) {
         this.pearlTicker.cancel();
      }

      for (Player var2 : Bukkit.getOnlinePlayers()) {
         if (this.state.tags.containsKey(var2.getUniqueId())) {
            var2.removeMetadata("icesmp-combat-until", this.plugin.suite());
            var2.sendActionBar(Component.empty());
         }
      }

      this.state.tags.clear();
      this.logoutDrops.clear();
      this.trackedPearls.clear();
      this.lastPvpAllowedPositions.clear();
   }
}
