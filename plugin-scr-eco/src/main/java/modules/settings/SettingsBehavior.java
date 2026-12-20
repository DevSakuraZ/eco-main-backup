import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityStatus;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Phantom;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.bukkit.scheduler.BukkitTask;

final class SettingsBehavior implements Listener {
   private static final int TOTEM_STATUS = 35;
   private static final double SPAWN_RADIUS_SQUARED = 16384.0;
   private final SakuraZSuite suite;
   private volatile Set<UUID> totemParticlesDisabled = Set.of();
   private PacketListenerAbstract packetListener;
   private BukkitTask refreshTask;

   SettingsBehavior(SakuraZSuite var1) {
      this.suite = var1;
   }

   void start() {
      this.suite.getServer().getPluginManager().registerEvents(this, this.suite);
      this.packetListener = new PacketListenerAbstract(PacketListenerPriority.NORMAL) {
         public void onPacketSend(PacketSendEvent var1) {
            if (var1.getPacketType() == Server.ENTITY_STATUS && var1.getUser() != null) {
               WrapperPlayServerEntityStatus var2 = new WrapperPlayServerEntityStatus(var1);
               if (var2.getStatus() == 35 && SettingsBehavior.this.totemParticlesDisabled.contains(var1.getUser().getUUID())) {
                  var1.setCancelled(true);
               }
            }
         }
      };
      PacketEvents.getAPI().getEventManager().registerListener(this.packetListener);
      this.refresh();
      this.refreshTask = this.suite.getServer().getScheduler().runTaskTimer(this.suite, this::refresh, 20L, 20L);
   }

   void refresh() {
      HashSet var1 = new HashSet();

      for (Player var3 : this.suite.getServer().getOnlinePlayers()) {
         if (!this.suite.playerSettingEnabled(var3.getUniqueId(), "pvp.totem-particles", true)) {
            var1.add(var3.getUniqueId());
         }
      }

      this.totemParticlesDisabled = Set.copyOf(var1);
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void onNaturalCreatureSpawn(CreatureSpawnEvent var1) {
      if (var1.getSpawnReason() == SpawnReason.NATURAL) {
         boolean var2 = var1.getEntity() instanceof Phantom;
         String var3 = var2 ? "spawn-preferences.phantom-worlds" : "spawn-preferences.mob-worlds";
         String var4 = var2 ? "general.disable-phantom-spawn" : "general.disable-mob-spawn";
         World var5 = var1.getLocation().getWorld();
         if (var5 != null && this.configuredWorlds(var3).contains(var5.getName())) {
            Location var6 = var1.getLocation();
            boolean var7 = false;

            for (Player var9 : var5.getPlayers()) {
               if (!(var9.getLocation().distanceSquared(var6) > 16384.0)) {
                  var7 = true;
                  if (!this.suite.playerSettingEnabled(var9.getUniqueId(), var4, false)) {
                     return;
                  }
               }
            }

            if (var7) {
               var1.setCancelled(true);
            }
         }
      }
   }

   private Set<String> configuredWorlds(String var1) {
      return !this.suite.settingsConfig().contains(var1) ? Set.of("world") : Set.copyOf(this.suite.settingsConfig().getStringList(var1));
   }

   void stop() {
      if (this.refreshTask != null) {
         this.refreshTask.cancel();
         this.refreshTask = null;
      }

      if (this.packetListener != null) {
         PacketEvents.getAPI().getEventManager().unregisterListener(this.packetListener);
         this.packetListener = null;
      }

      HandlerList.unregisterAll(this);
   }
}
