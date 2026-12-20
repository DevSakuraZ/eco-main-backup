import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction;
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry.Builder;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback.Options;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.SoundCategory;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.World.Environment;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

public final class SakuraZRTPQueue extends SakuraZSuiteModule implements Listener, CommandExecutor {
   private static final List<String> WAITING_MUSIC_TRACKS = List.of(
      "minecraft:music_disc.mellohi",
      "minecraft:music_disc.stal",
      "minecraft:music_disc.strad",
      "minecraft:music_disc.chirp",
      "minecraft:music_disc.wait",
      "minecraft:music_disc.otherside",
      "minecraft:music_disc.pigstep",
      "minecraft:music_disc.bounce",
      "minecraft:music_disc.lava_chicken"
   );
   private final Map<UUID, SakuraZRTPQueue.Prompt> prompts = new HashMap<>();
   private final LinkedHashMap<UUID, SakuraZRTPQueue.Waiter> waiting = new LinkedHashMap<>();
   private final Map<UUID, SakuraZRTPQueue.Match> matches = new HashMap<>();
   private final Map<UUID, String> waitingMusic = new HashMap<>();
   private BukkitTask actionbarTask;
   private World world;
   private int centerX;
   private int centerZ;
   private int size;
   private int maxAttempts;
   private int timeoutSeconds;
   private boolean stopping;

   public SakuraZRTPQueue(SakuraZSuite var1) {
      super(var1, "SakuraZRTPQueue");
   }

   @Override
   public void onEnable() {
      this.migrateLegacyConfig();
      this.saveDefaultConfig();

      try {
         this.loadSettings();
      } catch (Exception var2) {
         throw new IllegalStateException("Invalid config.yml: " + var2.getMessage(), var2);
      }

      Objects.requireNonNull(this.getCommand("rtpq")).setExecutor(this);
      this.getServer().getPluginManager().registerEvents(this, this.suite);
      this.actionbarTask = this.getServer().getScheduler().runTaskTimer(this.suite, this::refreshWaitingAndMatch, 20L, 20L);
   }

   private void migrateLegacyConfig() {
      File var1 = new File(this.getDataFolder(), "config.yml");
      if (!var1.exists()) {
         File var2 = new File(this.suite.getDataFolder().getParentFile(), "RTPQueue/config.yml");
         if (var2.isFile()) {
            try {
               Files.createDirectories(var1.getParentFile().toPath());
               Files.copy(var2.toPath(), var1.toPath());
               this.getLogger().info("Migrated config.yml from plugins/RTPQueue.");
            } catch (IOException var4) {
               throw new IllegalStateException("Could not migrate config.yml from plugins/RTPQueue.", var4);
            }
         }
      }
   }

   private void loadSettings() {
      String var1 = this.getConfig().getString("world", "world");
      World var2 = this.getServer().getWorld(Objects.requireNonNull(var1, "world"));
      int var3 = this.getConfig().getInt("center-x", 0);
      int var4 = this.getConfig().getInt("center-z", 0);
      int var5 = this.getConfig().getInt("size", 1250);
      int var6 = this.getConfig().getInt("max-attempts", 80);
      int var7 = this.getConfig().getInt("timeout-seconds", 30);
      if (var2 == null) {
         throw new IllegalArgumentException("Configured world is not loaded: " + var1);
      }

      if (var2.getEnvironment() != Environment.NORMAL) {
         throw new IllegalArgumentException("RTP Queue requires a normal Overworld world");
      }

      if (var5 < 1 || var5 > 1000000 || Math.abs((long)var3) + var5 > 29999984L || Math.abs((long)var4) + var5 > 29999984L) {
         throw new IllegalArgumentException("Invalid search area");
      }

      if (var6 >= 1 && var6 <= 500 && var7 >= 5 && var7 <= 120) {
         this.world = var2;
         this.centerX = var3;
         this.centerZ = var4;
         this.size = var5;
         this.maxAttempts = var6;
         this.timeoutSeconds = var7;
      } else {
         throw new IllegalArgumentException("Invalid search limits");
      }
   }

   @Override
   void reloadModuleConfig() {
      this.reloadConfig();
      this.loadSettings();
   }

   private Component message(String var1, String... var2) {
      String var3 = this.getConfig()
         .getString("messages." + var1, this.getConfig().getString("messages.missing", "&cMissing message: {key}"))
         .replace("{key}", var1);

      for (byte var4 = 0; var4 + 1 < var2.length; var4 += 2) {
         var3 = var3.replace("{" + var2[var4] + "}", var2[var4 + 1]);
      }

      return LegacyComponentSerializer.legacyAmpersand().deserialize(var3);
   }

   private Component configuredText(String var1, String var2) {
      return DialogInventoryFallback.text(this.getConfig().getString(var1, var2));
   }

   private void tell(Player var1, String var2, String... var3) {
      var1.sendMessage(this.message(var2, var3));
   }

   private void bar(Player var1, String var2, String... var3) {
      if (var1.isOnline()) {
         var1.sendActionBar(this.message(var2, var3));
      }
   }

   @Override
   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var1 instanceof Player var5) {
         if (var4.length != 0) {
            this.tell(var5, "usage");
            return true;
         }

         if (!var5.hasPermission("rtpqueue.use")) {
            this.tell(var5, "no-permission");
            return true;
         }

         UUID var6 = var5.getUniqueId();
         SakuraZRTPQueue.Prompt var7 = this.prompts.get(var6);
         if (var7 != null) {
            if (var7.expires() > System.currentTimeMillis()) {
               this.showPrompt(var5, var7);
               return true;
            }

            this.prompts.remove(var6, var7);
         }

         if (this.waiting.containsKey(var6)) {
            this.waiting.remove(var6);
            this.stopWaitingMusic(var6);
            this.bar(var5, "cancelled");
            return true;
         }

         SakuraZRTPQueue.Match var8 = this.matches.get(var6);
         if (var8 != null) {
            if (var8.teleporting) {
               this.bar(var5, "already-matched");
               return true;
            } else {
               this.cancelMatch(var8, var6);
               this.bar(var5, "cancelled");
               return true;
            }
         } else {
            this.confirm(var5);
            return true;
         }
      } else {
         var1.sendMessage(this.message("player-only"));
         return true;
      }
   }

   private void confirm(Player var1) {
      long var2 = Math.max(1L, Math.min(600L, this.getConfig().getLong("legacy-gui.screens.confirmation.timeout-seconds", 60L)));
      SakuraZRTPQueue.Prompt var4 = new SakuraZRTPQueue.Prompt(UUID.randomUUID(), System.currentTimeMillis() + var2 * 1000L);
      this.prompts.put(var1.getUniqueId(), var4);
      this.showPrompt(var1, var4);
      this.getServer().getScheduler().runTaskLater(this.suite, () -> this.expirePrompt(var1, var4), var2 * 20L);
   }

   private void showPrompt(Player var1, SakuraZRTPQueue.Prompt var2) {
      if (!this.supportsDialogs(var1)) {
         this.confirmWithInventory(var1, var2);
      } else {
         ActionButton var3 = ActionButton.builder(this.configuredText("dialog.no-label", "&cNo"))
            .width(150)
            .action(DialogAction.customClick((var3x, var4x) -> this.respond(var1, var2, false, var4x), this.callbackOptions()))
            .build();
         ActionButton var4 = ActionButton.builder(this.configuredText("dialog.yes-label", "&aYes"))
            .width(150)
            .action(DialogAction.customClick((var3x, var4x) -> this.respond(var1, var2, true, var4x), this.callbackOptions()))
            .build();
         DialogBase var5 = DialogBase.builder(this.configuredText("dialog.title", "RTP Queue"))
            .body(
               List.of(
                  DialogBody.item(new ItemStack(Material.YELLOW_BANNER))
                     .description(
                        DialogBody.plainMessage(this.configuredText("dialog.question", "Are you sure you want to randomly teleport with another player?"))
                     )
                     .showTooltip(false)
                     .showDecorations(false)
                     .width(16)
                     .height(16)
                     .build()
               )
            )
            .canCloseWithEscape(true)
            .afterAction(DialogAfterAction.CLOSE)
            .build();
         var1.showDialog(Dialog.create(var3x -> ((Builder)var3x.empty()).base(var5).type(DialogType.multiAction(List.of(var3, var4)).columns(2).build())));
      }
   }

   private boolean supportsDialogs(Player var1) {
      return DialogClientSupport.supportsNativeDialogs(this.suite, var1);
   }

   private void confirmWithInventory(Player var1, SakuraZRTPQueue.Prompt var2) {
      List var3 = List.of(
         DialogInventoryFallback.Button.action(
            this.menuMaterial("no-material", Material.RED_STAINED_GLASS_PANE),
            this.configuredText("fallback-menu.no", "&cNo"),
            this.menuLore("no-lore"),
            (var3x, var4) -> this.respond(var1, var2, false, var3x)
         ),
         DialogInventoryFallback.Button.action(
            this.menuMaterial("yes-material", Material.LIME_STAINED_GLASS_PANE),
            this.configuredText("fallback-menu.yes", "&aYes"),
            this.menuLore("yes-lore"),
            (var3x, var4) -> this.respond(var1, var2, true, var3x)
         )
      );
      DialogInventoryFallback.forPlugin(this.suite)
         .open(
            var1,
            this.configuredText("dialog.title", "RTP Queue"),
            this.configuredText("fallback-menu.icon", "&eRTP Queue"),
            DialogInventoryFallback.lore(
               List.of(this.getConfig().getString("fallback-menu.question", "Are you sure you want to randomly teleport with another player?"))
            ),
            var3,
            this.getConfig(),
            "confirmation"
         );
   }

   private Material menuMaterial(String var1, Material var2) {
      String var3 = this.getConfig().getString("fallback-menu." + var1, var2.name());
      Material var4 = Material.matchMaterial(var3);
      if (var4 != null && !var4.isAir()) {
         return var4;
      }

      this.getLogger().warning("Invalid fallback-menu material '" + var3 + "'; using " + var2 + ".");
      return var2;
   }

   private List<Component> menuLore(String var1) {
      List var2 = this.getConfig().getStringList("fallback-menu." + var1);
      return DialogInventoryFallback.lore(var2);
   }

   private void expirePrompt(Player var1, SakuraZRTPQueue.Prompt var2) {
      if (this.prompts.remove(var1.getUniqueId(), var2)) {
         ;
      }
   }

   private Options callbackOptions() {
      return (Options)Options.builder().uses(1).lifetime(Duration.ofSeconds(60L)).build();
   }

   private void respond(Player var1, SakuraZRTPQueue.Prompt var2, boolean var3, Audience var4) {
      if (this.isEnabled() && var4 instanceof Player var5 && var5.getUniqueId().equals(var1.getUniqueId())) {
         this.getServer()
            .getScheduler()
            .runTask(
               this.suite,
               () -> {
                  if (var1.isOnline()
                     && var1.hasPermission("rtpqueue.use")
                     && var2.expires() > System.currentTimeMillis()
                     && this.prompts.remove(var1.getUniqueId(), var2)) {
                     if (var3) {
                        this.enqueue(var1);
                     } else {
                        this.tell(var1, "declined");
                     }
                  }
               }
            );
      }
   }

   private void enqueue(Player var1) {
      if (var1.isOnline() && !var1.isDead()) {
         this.waiting.put(var1.getUniqueId(), new SakuraZRTPQueue.Waiter(var1.getUniqueId(), System.currentTimeMillis()));
         this.bar(var1, "searching");
         this.attemptMatch();
         this.startWaitingMusic(var1);
      }
   }

   private void startWaitingMusic(Player var1) {
      UUID var2 = var1.getUniqueId();
      if (this.waiting.containsKey(var2) && !this.waitingMusic.containsKey(var2) && var1.isOnline()) {
         String var3 = WAITING_MUSIC_TRACKS.get(ThreadLocalRandom.current().nextInt(WAITING_MUSIC_TRACKS.size()));
         try {
            var1.playSound(var1, var3, SoundCategory.RECORDS, 0.5F, 1.0F);
            this.waitingMusic.put(var2, var3);
         } catch (IllegalArgumentException var5) {
            this.getLogger().warning("Could not play RTPQ waiting track '" + var3 + "': " + var5.getMessage());
         }
      }
   }

   private void stopWaitingMusic(UUID var1) {
      String var2 = this.waitingMusic.remove(var1);
      Player var3 = this.getServer().getPlayer(var1);
      if (var2 != null && var3 != null && var3.isOnline()) {
         var3.stopSound(var2, SoundCategory.RECORDS);
      }
   }

   private void attemptMatch() {
      if (!this.stopping) {
         while (this.waiting.size() >= 2) {
            Iterator var1 = this.waiting.values().iterator();
            SakuraZRTPQueue.Waiter var2 = (SakuraZRTPQueue.Waiter)var1.next();
            SakuraZRTPQueue.Waiter var3 = (SakuraZRTPQueue.Waiter)var1.next();
            this.waiting.remove(var2.player());
            this.waiting.remove(var3.player());
            Player var4 = this.getServer().getPlayer(var2.player());
            Player var5 = this.getServer().getPlayer(var3.player());
            if (var4 != null && var5 != null && var4.isOnline() && var5.isOnline()) {
               this.stopWaitingMusic(var2.player());
               this.stopWaitingMusic(var3.player());
               SakuraZRTPQueue.Match var6 = new SakuraZRTPQueue.Match(var4, var5, System.currentTimeMillis() + this.timeoutSeconds * 1000L);
               this.matches.put(var6.first, var6);
               this.matches.put(var6.second, var6);
               this.bar(var4, "matched-searching", "player", var5.getName());
               this.bar(var5, "matched-searching", "player", var4.getName());
               this.findLocation(var6);
               return;
            }

            if (var4 != null && var4.isOnline()) {
               this.waiting.put(var4.getUniqueId(), var2);
            }

            if (var5 != null && var5.isOnline()) {
               this.waiting.put(var5.getUniqueId(), var3);
            }
         }
      }
   }

   private void refreshWaitingAndMatch() {
      long var1 = System.currentTimeMillis();
      this.prompts.values().removeIf(var2 -> var2.expires() < var1);

      for (SakuraZRTPQueue.Waiter var4 : this.waiting.values()) {
         Player var5 = this.getServer().getPlayer(var4.player());
         if (var5 != null) {
            this.bar(var5, "searching");
         }
      }

      Set<SakuraZRTPQueue.Match> var8 = Collections.newSetFromMap(new IdentityHashMap<>());
      var8.addAll(this.matches.values());

      for (SakuraZRTPQueue.Match var10 : var8) {
         if (!var10.cancelled && !var10.teleporting) {
            Player var6 = this.getServer().getPlayer(var10.first);
            Player var7 = this.getServer().getPlayer(var10.second);
            if (var6 != null && var7 != null) {
               this.bar(var6, "matched-searching", "player", var7.getName());
               this.bar(var7, "matched-searching", "player", var6.getName());
               if (var1 > var10.deadline) {
                  this.failMatch(var10, "not-found");
               }
            } else {
               this.cancelMatch(var10, null);
            }
         }
      }
   }

   private void findLocation(SakuraZRTPQueue.Match var1) {
      if (this.current(var1)) {
         if (++var1.attempts <= this.maxAttempts && System.currentTimeMillis() <= var1.deadline) {
            int var2 = this.centerX - this.size / 2 + ThreadLocalRandom.current().nextInt(this.size);
            int var3 = this.centerZ - this.size / 2 + ThreadLocalRandom.current().nextInt(this.size);
            this.world.getChunkAtAsync(var2 >> 4, var3 >> 4, true).whenComplete((var4, var5) -> {
               if (this.isEnabled()) {
                  this.getServer().getScheduler().runTask(this.suite, () -> {
                     if (this.current(var1)) {
                        if (var5 != null) {
                           this.getLogger().warning("RTP Queue chunk loading failed: " + var5.getMessage());
                           this.findLocation(var1);
                        } else {
                           Location[] var5x = this.findPairLanding(var2, var3);
                           if (var5x == null) {
                              this.findLocation(var1);
                           } else {
                              this.teleportPair(var1, var5x[0], var5x[1]);
                           }
                        }
                     }
                  });
               }
            });
         } else {
            this.failMatch(var1, "not-found");
         }
      }
   }

   private Location[] findPairLanding(int var1, int var2) {
      if ((var1 & 15) >= 2 && (var1 & 15) <= 12 && (var2 & 15) >= 1 && (var2 & 15) <= 14) {
         int var3 = this.world.getHighestBlockYAt(var1, var2, HeightMap.MOTION_BLOCKING_NO_LEAVES);
         if (var3 <= this.world.getMinHeight() || var3 + 2 >= this.world.getMaxHeight()) {
            return null;
         } else if (this.safeColumn(var1, var3, var2) && this.safeColumn(var1 + 1, var3, var2)) {
            Location var4 = new Location(this.world, var1 + 0.15, var3 + 1, var2 + 0.5);
            Location var5 = new Location(this.world, var1 + 1.15, var3 + 1, var2 + 0.5);
            WorldBorder var6 = this.world.getWorldBorder();
            return var6.isInside(var4) && var6.isInside(var5) ? new Location[]{var4, var5} : null;
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   private boolean safeColumn(int var1, int var2, int var3) {
      Material var4 = this.world.getBlockAt(var1, var2, var3).getType();
      if (var4.isOccluding() && !this.hazard(var4) && !Tag.LEAVES.isTagged(var4)) {
         if (this.world.getBlockAt(var1, var2 + 1, var3).getType().isAir() && this.world.getBlockAt(var1, var2 + 2, var3).getType().isAir()) {
            for (int var5 = -1; var5 <= 1; var5++) {
               for (int var6 = -1; var6 <= 1; var6++) {
                  for (int var7 = 0; var7 <= 2; var7++) {
                     if (this.hazard(this.world.getBlockAt(var1 + var5, var2 + var7, var3 + var6).getType())) {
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

   private boolean hazard(Material var1) {
      return switch (var1) {
         case LAVA, WATER, MAGMA_BLOCK, CACTUS, FIRE, SOUL_FIRE, CAMPFIRE, SOUL_CAMPFIRE, POWDER_SNOW, SWEET_BERRY_BUSH, WITHER_ROSE, POINTED_DRIPSTONE -> true;
         default -> false;
      };
   }

   private boolean current(SakuraZRTPQueue.Match var1) {
      if (!this.stopping && !var1.cancelled && this.matches.get(var1.first) == var1 && this.matches.get(var1.second) == var1) {
         Player var2 = this.getServer().getPlayer(var1.first);
         Player var3 = this.getServer().getPlayer(var1.second);
         return var2 != null && var3 != null && var2.isOnline() && var3.isOnline() && !var2.isDead() && !var3.isDead();
      } else {
         return false;
      }
   }

   private void teleportPair(SakuraZRTPQueue.Match var1, Location var2, Location var3) {
      if (this.current(var1)) {
         Player var4 = this.getServer().getPlayer(var1.first);
         Player var5 = this.getServer().getPlayer(var1.second);
         var1.teleporting = true;
         CompletableFuture var6 = var4.teleportAsync(var2, TeleportCause.PLUGIN);
         CompletableFuture var7 = var5.teleportAsync(var3, TeleportCause.PLUGIN);
         CompletableFuture.allOf(var6, var7)
            .whenComplete(
               (var6x, var7x) -> {
                  if (this.isEnabled()) {
                     this.getServer()
                        .getScheduler()
                        .runTask(
                           this.suite,
                           () -> {
                              boolean var7xx = var7x == null && Boolean.TRUE.equals(var6.getNow(false)) && Boolean.TRUE.equals(var7.getNow(false));
                              if (var7xx) {
                                 this.matches.remove(var1.first, var1);
                                 this.matches.remove(var1.second, var1);
                                 var1.cancelled = true;
                                 Player var8 = this.getServer().getPlayer(var1.first);
                                 Player var9 = this.getServer().getPlayer(var1.second);
                                 if (var8 != null) {
                                    var8.setFallDistance(0.0F);
                                    var8.playSound(var8.getLocation(), "entity.enderman.teleport", 1.0F, 1.0F);
                                    this.tell(
                                       var8,
                                       "teleported",
                                       "player",
                                       var9 == null ? this.getConfig().getString("messages.unknown-player", "player") : var9.getName()
                                    );
                                 }

                                 if (var9 != null) {
                                    var9.setFallDistance(0.0F);
                                    var9.playSound(var9.getLocation(), "entity.enderman.teleport", 1.0F, 1.0F);
                                    this.tell(
                                       var9,
                                       "teleported",
                                       "player",
                                       var8 == null ? this.getConfig().getString("messages.unknown-player", "player") : var8.getName()
                                    );
                                 }
                              } else {
                                 this.rollback(var4, var1.firstOrigin, var6);
                                 this.rollback(var5, var1.secondOrigin, var7);
                                 this.failMatch(var1, "teleport-failed");
                              }
                           }
                        );
                  }
               }
            );
      }
   }

   private void rollback(Player var1, Location var2, CompletableFuture<Boolean> var3) {
      if (var1 != null && var1.isOnline() && var3.isDone() && !var3.isCompletedExceptionally() && Boolean.TRUE.equals(var3.getNow(false))) {
         var1.teleportAsync(var2, TeleportCause.PLUGIN);
      }
   }

   private void failMatch(SakuraZRTPQueue.Match var1, String var2) {
      if (!var1.cancelled) {
         Player var3 = this.getServer().getPlayer(var1.first);
         Player var4 = this.getServer().getPlayer(var1.second);
         this.matches.remove(var1.first, var1);
         this.matches.remove(var1.second, var1);
         var1.cancelled = true;
         if (var3 != null && var3.isOnline()) {
            this.bar(var3, var2);
         }

         if (var4 != null && var4.isOnline()) {
            this.bar(var4, var2);
         }
      }
   }

   private void cancelMatch(SakuraZRTPQueue.Match var1, UUID var2) {
      if (!var1.cancelled && !var1.teleporting) {
         Player var3 = this.getServer().getPlayer(var1.first);
         Player var4 = this.getServer().getPlayer(var1.second);
         this.matches.remove(var1.first, var1);
         this.matches.remove(var1.second, var1);
         var1.cancelled = true;
         Player var5 = var1.first.equals(var2) ? var4 : var3;
         if (var2 != null) {
            Player var6 = this.getServer().getPlayer(var2);
            if (var6 != null && var6.isOnline()) {
               this.bar(var6, "cancelled");
            }
         }

         if (!this.stopping && var5 != null && var5.isOnline() && (var2 == null || !var5.getUniqueId().equals(var2))) {
            this.bar(var5, "opponent-left");
            this.waiting.put(var5.getUniqueId(), new SakuraZRTPQueue.Waiter(var5.getUniqueId(), System.currentTimeMillis()));
            this.attemptMatch();
            this.startWaitingMusic(var5);
         }
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void death(PlayerDeathEvent var1) {
      this.removeFromQueue(var1.getEntity());
   }

   private void removeFromQueue(Player var1) {
      UUID var2 = var1.getUniqueId();
      if (this.waiting.remove(var2) != null) {
         this.stopWaitingMusic(var2);
         this.bar(var1, "cancelled");
      }

      SakuraZRTPQueue.Match var3 = this.matches.get(var2);
      if (var3 != null && !var3.teleporting) {
         this.cancelMatch(var3, var2);
      }
   }

   @EventHandler
   public void quit(PlayerQuitEvent var1) {
      UUID var2 = var1.getPlayer().getUniqueId();
      this.prompts.remove(var2);
      this.waiting.remove(var2);
      this.stopWaitingMusic(var2);
      SakuraZRTPQueue.Match var3 = this.matches.get(var2);
      if (var3 != null) {
         this.cancelMatch(var3, var2);
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void teleport(PlayerTeleportEvent var1) {
      SakuraZRTPQueue.Match var2 = this.matches.get(var1.getPlayer().getUniqueId());
      if (var2 != null && !var2.cancelled && !var2.teleporting) {
         this.cancelMatch(var2, var1.getPlayer().getUniqueId());
      }
   }

   @Override
   public void onDisable() {
      this.stopping = true;
      if (this.actionbarTask != null) {
         this.actionbarTask.cancel();
      }

      for (SakuraZRTPQueue.Match var2 : new HashSet<>(this.matches.values())) {
         this.cancelMatch(var2, null);
      }

      for (UUID var5 : this.waiting.keySet()) {
         this.stopWaitingMusic(var5);
         Player var3 = this.getServer().getPlayer(var5);
         if (var3 != null) {
            this.bar(var3, "cancelled");
         }
      }

      this.waiting.clear();
      this.matches.clear();
      this.prompts.clear();
   }

   private static final class Match {
      final UUID first;
      final UUID second;
      final Location firstOrigin;
      final Location secondOrigin;
      long deadline;
      int attempts;
      boolean teleporting;
      boolean cancelled;

      Match(Player var1, Player var2, long var3) {
         this.first = var1.getUniqueId();
         this.second = var2.getUniqueId();
         this.firstOrigin = var1.getLocation().clone();
         this.secondOrigin = var2.getLocation().clone();
         this.deadline = var3;
      }
   }

   private record Prompt(UUID token, long expires) {
   }

   private record Waiter(UUID player, long joined) {
   }
}
