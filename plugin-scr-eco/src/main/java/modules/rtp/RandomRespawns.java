import io.papermc.paper.event.player.AsyncPlayerSpawnLocationEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import org.bukkit.Chunk;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.World.Environment;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerRespawnEvent.RespawnReason;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

final class RandomRespawns implements Listener {
   private final JavaPlugin plugin;
   private final FileConfiguration config;
   private final Deque<Location> ready = new ArrayDeque<>();
   private final Map<Chunk, Integer> tickets = new HashMap<>();
   private boolean loading;
   private volatile boolean stopped;
   private final String worldName;
   private final int centerX;
   private final int centerZ;
   private final int size;
   private final boolean overridePersonalSpawn;
   private final boolean randomFirstJoin;
   private long lastWarning;
   private final NamespacedKey firstPending = new NamespacedKey("iceworldrules", "first_join_random_pending");
   private final Map<UUID, Location> firstTargets = new HashMap<>();

   RandomRespawns(JavaPlugin var1, FileConfiguration var2) {
      this.plugin = var1;
      this.config = var2;
      this.worldName = var2.getString("random-respawn.world", "world");
      this.centerX = var2.getInt("random-respawn.center-x", 0);
      this.centerZ = var2.getInt("random-respawn.center-z", 0);
      this.size = var2.getInt("random-respawn.size", 1000);
      this.overridePersonalSpawn = var2.getBoolean("random-respawn.override-personal-spawn", false);
      this.randomFirstJoin = var2.getBoolean("random-respawn.first-join.enabled", false);
      if (this.size < 32 || this.size > 1000000 || Math.abs((long)this.centerX) + this.size > 29999984L || Math.abs((long)this.centerZ) + this.size > 29999984L
         )
       {
         throw new IllegalArgumentException("Invalid random respawn area");
      }
   }

   void start() {
      this.plugin.getServer().getPluginManager().registerEvents(this, this.plugin);
      this.plugin.getServer().getScheduler().runTaskTimer(this.plugin, () -> {
         this.fill();

         for (Player var2 : this.plugin.getServer().getOnlinePlayers()) {
            this.completeFirstSpawn(var2);
         }

         this.firstTargets.keySet().removeIf(var1 -> this.plugin.getServer().getPlayer(var1) == null);
      }, 1L, 20L);
   }

   boolean pending(Player var1) {
      return var1.getPersistentDataContainer().has(this.firstPending, PersistentDataType.BYTE);
   }

   static boolean firstVisit(boolean var0, boolean var1) {
      return !var0 && !var1;
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void firstSpawn(AsyncPlayerSpawnLocationEvent var1) {
      if (!this.stopped && this.randomFirstJoin && var1.isNewPlayer()) {
         UUID var2 = var1.getConnection().getProfile().getId();
         if (var2 != null) {
            try {
               Location var3 = (Location)this.plugin.getServer().getScheduler().callSyncMethod(this.plugin, () -> {
                  if (this.stopped) {
                     return null;
                  }

                  Location var2x = this.take();
                  if (var2x != null) {
                     this.firstTargets.put(var2, var2x);
                  }

                  return var2x;
               }).get(5L, TimeUnit.SECONDS);
               if (var3 != null) {
                  var1.setSpawnLocation(var3);
               }
            } catch (Exception var4) {
               if (var4 instanceof InterruptedException) {
                  Thread.currentThread().interrupt();
               }

               this.plugin.getLogger().warning("First spawn will retry after login: " + var4.getClass().getSimpleName());
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void firstJoin(PlayerJoinEvent var1) {
      Player var2 = var1.getPlayer();
      if (!this.stopped) {
         if (!this.randomFirstJoin) {
            var2.getPersistentDataContainer().remove(this.firstPending);
            this.firstTargets.remove(var2.getUniqueId());
         } else {
            if (firstVisit(var2.hasPlayedBefore(), this.pending(var2))) {
               var2.getPersistentDataContainer().set(this.firstPending, PersistentDataType.BYTE, (byte)1);
            }
         }
      }
   }

   void completeFirstSpawn(Player var1) {
      if (!this.stopped && this.randomFirstJoin && this.pending(var1) && var1.isOnline() && !var1.isDead()) {
         Location var2 = this.firstTargets.get(var1.getUniqueId());
         if (var2 == null || !this.safe(var2)) {
            var2 = this.take();
            if (var2 == null) {
               return;
            }

            this.firstTargets.put(var1.getUniqueId(), var2);
         }

         if (var1.teleport(var2)) {
            var1.setFallDistance(0.0F);
            var1.getPersistentDataContainer().remove(this.firstPending);
            this.firstTargets.remove(var1.getUniqueId());
         }
      }
   }

   private void fill() {
      if (!this.stopped && !this.loading && this.ready.size() < 8) {
         World var1 = this.plugin.getServer().getWorld(this.worldName);
         if (var1 != null && var1.getEnvironment() == Environment.NORMAL) {
            ThreadLocalRandom var2 = ThreadLocalRandom.current();
            int var3 = this.centerX - this.size / 2 + var2.nextInt(this.size);
            int var4 = this.centerZ - this.size / 2 + var2.nextInt(this.size);
            if ((var3 & 15) != 0 && (var3 & 15) != 15 && (var4 & 15) != 0 && (var4 & 15) != 15) {
               this.loading = true;
               var1.getChunkAtAsync(var3 >> 4, var4 >> 4, true).whenComplete((var4x, var5) -> {
                  if (!this.stopped && this.plugin.isEnabled()) {
                     this.plugin.getServer().getScheduler().runTask(this.plugin, () -> {
                        this.loading = false;
                        if (!this.stopped) {
                           if (var5 != null) {
                              this.warn("Random respawn chunk load failed: " + var5.getMessage());
                           } else if (var4x.isLoaded()) {
                              int var6 = var1.getHighestBlockYAt(var3, var4, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                              Location var7 = new Location(var1, var3 + 0.5, var6 + 1, var4 + 0.5);
                              if (this.safe(var7)) {
                                 var4x.addPluginChunkTicket(this.plugin);
                                 this.tickets.merge(var4x, 1, Integer::sum);
                                 this.ready.addLast(var7);
                              }
                           }
                        }
                     });
                  }
               });
            }
         }
      }
   }

   boolean safe(Location var1) {
      World var2 = var1.getWorld();
      int var3 = var1.getBlockX();
      int var4 = var1.getBlockY();
      int var5 = var1.getBlockZ();
      if (var2 == null
         || !this.inArea(var3, var5)
         || !var2.isChunkLoaded(var3 >> 4, var5 >> 4)
         || var4 <= var2.getMinHeight()
         || var4 + 1 >= var2.getMaxHeight()) {
         return false;
      }

      if ((var3 & 15) != 0 && (var3 & 15) != 15 && (var5 & 15) != 0 && (var5 & 15) != 15) {
         if (var2.getWorldBorder().isInside(var1)
            && var2.getWorldBorder().isInside(var1.clone().add(1.0, 0.0, 1.0))
            && var2.getWorldBorder().isInside(var1.clone().add(-1.0, 0.0, -1.0))) {
            Block var6 = var2.getBlockAt(var3, var4 - 1, var5);
            if (var6.getType().isOccluding()
               && !Tag.LEAVES.isTagged(var6.getType())
               && var2.getBlockAt(var3, var4, var5).getType().isAir()
               && var2.getBlockAt(var3, var4 + 1, var5).getType().isAir()) {
               for (int var7 = -1; var7 <= 1; var7++) {
                  for (int var8 = -1; var8 <= 1; var8++) {
                     for (int var9 = -1; var9 <= 1; var9++) {
                        if (hazardous(var2.getBlockAt(var3 + var7, var4 + var9, var5 + var8).getType())) {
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
      } else {
         return false;
      }
   }

   private boolean inArea(int var1, int var2) {
      long var3 = (long)this.centerX - this.size / 2;
      long var5 = (long)this.centerZ - this.size / 2;
      return var1 >= var3 && var1 < var3 + this.size && var2 >= var5 && var2 < var5 + this.size;
   }

   private static boolean hazardous(Material var0) {
      return switch (var0) {
         case WATER, LAVA, MAGMA_BLOCK, CACTUS, FIRE, SOUL_FIRE, CAMPFIRE, SOUL_CAMPFIRE, POWDER_SNOW, SWEET_BERRY_BUSH, WITHER_ROSE, POINTED_DRIPSTONE, BEDROCK -> true;
         default -> false;
      };
   }

   private void release(Location var1) {
      Chunk var2 = var1.getWorld().getChunkAt(var1.getBlockX() >> 4, var1.getBlockZ() >> 4);
      Integer var3 = this.tickets.get(var2);
      if (var3 != null) {
         if (var3 > 1) {
            this.tickets.put(var2, var3 - 1);
         } else {
            this.tickets.remove(var2);
            var2.removePluginChunkTicket(this.plugin);
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void respawn(PlayerRespawnEvent var1) {
      if (!this.stopped && var1.getRespawnReason() == RespawnReason.DEATH) {
         if (this.overridePersonalSpawn || !var1.isBedSpawn() && !var1.isAnchorSpawn()) {
            Location var2 = this.take();
            if (var2 != null) {
               var1.setRespawnLocation(var2);
            } else {
               this.warn("No safe random respawn point is ready; retaining vanilla respawn for this death.");
            }
         }
      }
   }

   Location take() {
      while (!this.ready.isEmpty()) {
         Location var1 = this.ready.removeFirst();
         if (this.safe(var1)) {
            if (this.ready.isEmpty()) {
               this.ready.addLast(var1);
            } else {
               this.plugin.getServer().getScheduler().runTaskLater(this.plugin, () -> this.release(var1), 40L);
            }

            Location var2 = var1.clone();
            var2.setYaw(ThreadLocalRandom.current().nextFloat() * 360.0F);
            return var2;
         }

         this.release(var1);
      }

      return null;
   }

   private void warn(String var1) {
      long var2 = System.currentTimeMillis();
      if (var2 - this.lastWarning >= 30000L) {
         this.lastWarning = var2;
         this.plugin.getLogger().warning(var1);
      }
   }

   void stop() {
      this.stopped = true;
      this.ready.clear();
      this.firstTargets.clear();

      for (Chunk var2 : new ArrayList<>(this.tickets.keySet())) {
         var2.removePluginChunkTicket(this.plugin);
      }

      this.tickets.clear();
   }
}
