import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.flags.StateFlag.State;
import com.sk89q.worldguard.protection.flags.registry.FlagConflictException;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Level;
import org.bukkit.Chunk;
import org.bukkit.Difficulty;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkPopulateEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.persistence.PersistentDataType;

public final class SakuraZWorldRules extends SakuraZSuiteModule implements Listener {
   private static final double DEFAULT_WORLD_BORDER_SIZE = 5.999997E7F;
   private RandomRespawns randomRespawns;
   private NamespacedKey processed;
   private NamespacedKey placed;
   private Set<String> worlds;
   private final Set<String> legacyBordersToReset = new HashSet<>();
   private StateFlag lavaProtectFlag;
   private RegionQuery regionQuery;
   private YamlConfiguration worldRulesConfig;
   private final Set<String> relocated = new HashSet<>();

   SakuraZWorldRules(SakuraZSuite var1) {
      super(var1, "SakuraZWorldRules");
   }

   @Override
   public void onLoad() {
      StateFlag existing = WorldGuard.getInstance().getFlagRegistry().get("lava-protect") instanceof StateFlag flag ? flag : null;
      if (existing != null) {
         if (existing.getDefault() != State.ALLOW) {
            this.getLogger().warning("Reusing existing WorldGuard flag lava-protect with default " + existing.getDefault() + ".");
         }

         this.lavaProtectFlag = existing;
         return;
      }

      StateFlag flag = new StateFlag("lava-protect", true);
      try {
         WorldGuard.getInstance().getFlagRegistry().register(flag);
      } catch (FlagConflictException exception) {
         if (!(WorldGuard.getInstance().getFlagRegistry().get(flag.getName()) instanceof StateFlag registeredFlag
            && registeredFlag.getDefault() == State.ALLOW)) {
            throw new IllegalStateException("WorldGuard flag lava-protect is registered with incompatible semantics", exception);
         }

         flag = registeredFlag;
      } catch (IllegalStateException exception) {
         this.lavaProtectFlag = null;
         this.getLogger().log(
            Level.WARNING,
            "WorldGuard flag lava-protect cannot be registered while the server is running; region-based lava protection is unavailable until restart.",
            exception
         );
         return;
      }

      this.lavaProtectFlag = flag;
   }

   @Override
   public void onEnable() {
      this.saveDefaultConfig();
      this.onConfigReload();
      ConfigurationSection var1 = this.getConfig().getConfigurationSection("world-borders");
      if (var1 != null) {
         for (String var3 : var1.getKeys(false)) {
            ConfigurationSection var4 = var1.getConfigurationSection(var3);
            if (var4 != null && var4.getBoolean("enabled", true)) {
               this.legacyBordersToReset.add(var3);
            }
         }
      }

      this.regionQuery = WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery();
      this.processed = Objects.requireNonNull(NamespacedKey.fromString("iceworldrules:natural_spawners_removed"));
      this.placed = Objects.requireNonNull(NamespacedKey.fromString("iceworldrules:player_placed"));
      this.worlds = Set.copyOf(this.getConfig().getStringList("worlds"));
      this.relocated.addAll(this.getConfig().getStringList("relocated-players"));
      this.getServer().getPluginManager().registerEvents(this, this.suite);

      for (World var6 : this.getServer().getWorlds()) {
         this.resetLegacyBorder(var6);
      }

      this.clearLegacyBorderConfigIfComplete();
      if (this.getConfig().getBoolean("random-respawn.enabled", true)) {
         this.randomRespawns = new RandomRespawns(this.suite, this.getConfig());
         this.randomRespawns.start();
      }
   }

   @Override
   public void onDisable() {
      if (this.randomRespawns != null) {
         this.randomRespawns.stop();
      }
   }

   @Override
   protected void onConfigReload() {
      this.worldRulesConfig = this.loadModuleConfiguration("WorldRules");
      this.applyConfiguredDifficulties();
   }

   private void applyConfiguredDifficulties() {
      ConfigurationSection configuredWorlds = this.worldRulesConfig.getConfigurationSection("worlds");
      if (configuredWorlds == null) {
         return;
      }

      for (String worldName : configuredWorlds.getKeys(false)) {
         World world = this.getServer().getWorld(worldName);
         if (world == null) {
            this.getLogger().warning("Cannot set difficulty for " + worldName + ": world is not loaded; it will be applied when the world loads.");
            continue;
         }
         this.applyConfiguredDifficulty(world, configuredWorlds.getConfigurationSection(worldName));
      }
   }

   private void applyConfiguredDifficulty(World world, ConfigurationSection settings) {
      if (settings == null) {
         return;
      }

      String configuredDifficulty = settings.getString("difficulty");
      if (configuredDifficulty == null || configuredDifficulty.isBlank()) {
         return;
      }

      Difficulty difficulty;
      try {
         difficulty = Difficulty.valueOf(configuredDifficulty.trim().toUpperCase(Locale.ROOT));
      } catch (IllegalArgumentException exception) {
         this.getLogger().warning("Invalid difficulty '" + configuredDifficulty + "' for world " + world.getName() + "; use peaceful, easy, normal, or hard.");
         return;
      }

      if (world.getDifficulty() != difficulty) {
         world.setDifficulty(difficulty);
         this.getLogger().info("Set difficulty for world " + world.getName() + " to " + difficulty.name().toLowerCase(Locale.ROOT) + ".");
      }
   }

   private void resetLegacyBorder(World var1) {
      if (this.legacyBordersToReset.remove(var1.getName())) {
         WorldBorder var2 = var1.getWorldBorder();
         var2.setCenter(0.0, 0.0);
         var2.setSize(5.999997E7F);
         var2.setWarningDistance(5);
         this.getLogger().info("Reset former SakuraZWorldRules border for " + var1.getName() + " to the vanilla maximum.");
      }
   }

   private void clearLegacyBorderConfigIfComplete() {
      if (this.legacyBordersToReset.isEmpty() && this.getConfig().contains("world-borders")) {
         this.getConfig().set("world-borders", null);
         this.saveConfig();
      }
   }

   @EventHandler
   public void worldLoaded(WorldLoadEvent var1) {
      ConfigurationSection configuredWorld = this.worldRulesConfig == null
         ? null
         : this.worldRulesConfig.getConfigurationSection("worlds." + var1.getWorld().getName());
      this.applyConfiguredDifficulty(var1.getWorld(), configuredWorld);
      this.resetLegacyBorder(var1.getWorld());
      this.clearLegacyBorderConfigIfComplete();
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void protectLavaDamage(EntityDamageEvent var1) {
      if (this.lavaProtectFlag != null && var1.getEntity() instanceof Player var2 && isFireOrLavaDamage(var1.getCause())) {
         if (this.regionQuery.getApplicableRegions(BukkitAdapter.adapt(var2.getLocation())).queryState(null, new StateFlag[]{this.lavaProtectFlag})
            == State.DENY) {
            var1.setCancelled(true);
         }
      }
   }

   static boolean isFireOrLavaDamage(DamageCause var0) {
      return switch (var0) {
         case FIRE, FIRE_TICK, LAVA, HOT_FLOOR, CAMPFIRE -> true;
         default -> false;
      };
   }

   private boolean active(World var1) {
      return this.getConfig().getBoolean("remove-natural-spawners", true) && this.worlds.contains(var1.getName());
   }

   private void clean(Chunk var1) {
      if (this.active(var1.getWorld()) && var1.isLoaded() && !var1.getPersistentDataContainer().has(this.processed, PersistentDataType.BYTE)) {
         int var2 = 0;

         for (BlockState var6 : var1.getTileEntities()) {
            if ((var6.getType() == Material.SPAWNER || var6.getType() == Material.TRIAL_SPAWNER)
               && var6 instanceof TileState var7
               && !var7.getPersistentDataContainer().has(this.placed, PersistentDataType.BYTE)) {
               var6.getBlock().setType(Material.AIR, false);
               var2++;
            }
         }

         var1.getPersistentDataContainer().set(this.processed, PersistentDataType.BYTE, (byte)1);
         if (var2 > 0) {
            this.getLogger().info("Removed " + var2 + " natural spawner(s) in " + var1.getWorld().getName() + " chunk " + var1.getX() + ", " + var1.getZ());
         }
      }
   }

   private void queue(Chunk var1) {
      this.getServer().getScheduler().runTask(this.suite, () -> {
         if (var1.isLoaded()) {
            this.clean(var1);
         }
      });
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void populated(ChunkPopulateEvent var1) {
      if (this.active(var1.getWorld())) {
         this.queue(var1.getChunk());
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void loaded(ChunkLoadEvent var1) {
      if (this.active(var1.getWorld())) {
         this.queue(var1.getChunk());
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void placed(BlockPlaceEvent var1) {
      if (this.active(var1.getBlock().getWorld())
         && var1.getBlock().getState() instanceof TileState var2
         && (var2.getType() == Material.SPAWNER || var2.getType() == Material.TRIAL_SPAWNER)) {
         var2.getPersistentDataContainer().set(this.placed, PersistentDataType.BYTE, (byte)1);
         var2.update(false, false);
      }
   }

   @EventHandler
   public void join(PlayerJoinEvent var1) {
      Player var2 = var1.getPlayer();
      String var3 = var2.getUniqueId().toString();
      if (this.randomRespawns == null || var2.hasPlayedBefore() && !this.randomRespawns.pending(var2)) {
         if (this.getConfig().getBoolean("relocate-after-world-reset", true) && !this.relocated.contains(var3)) {
            this.getServer().getScheduler().runTask(this.suite, () -> {
               if (var2.isOnline()) {
                  World var3x = this.getServer().getWorld(this.getConfig().getString("spawn-world", "world"));
                  if (var3x != null) {
                     if (var2.teleport(var3x.getSpawnLocation())) {
                        var2.setFallDistance(0.0F);
                        this.relocated.add(var3);
                        this.getConfig().set("relocated-players", new ArrayList<>(this.relocated));
                        this.saveConfig();
                     }
                  }
               }
            });
         }
      } else {
         if (this.relocated.add(var3)) {
            this.getConfig().set("relocated-players", new ArrayList<>(this.relocated));
            this.saveConfig();
         }
      }
   }
}
