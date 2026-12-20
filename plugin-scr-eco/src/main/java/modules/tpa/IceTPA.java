import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction;
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry.Builder;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.event.ClickCallback.Options;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.object.ObjectContents;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.scheduler.BukkitTask;

public final class IceTPA extends SakuraZSuiteModule implements Listener, CommandExecutor, TabCompleter {
   private static final String TELEPORT_PLAYER_INPUT_KEY = "player_name";
   private static final Map<String, String> MENU_DEFAULTS = Map.ofEntries(
      Map.entry("title", "&8TPA Confirmation"),
      Map.entry("cancel-name", "&cCancel"),
      Map.entry("cancel-lore", "&7Close without confirming"),
      Map.entry("confirm-name", "&aConfirm"),
      Map.entry("confirm-lore", "&7Confirm this teleport request"),
      Map.entry("player-name", "&b{player}"),
      Map.entry("player-lore", "&7Teleport request player"),
      Map.entry("world-name", "&eWorld"),
      Map.entry("world-lore", "&7Current world: &f{world}"),
      Map.entry("elytra-name", "&bElytra"),
      Map.entry("elytra-flying", "&aCurrently flying with an Elytra"),
      Map.entry("elytra-grounded", "&7Not currently flying with an Elytra")
   );
   private final Map<UUID, IceTPA.Warmup> warmups = new HashMap<>();
   private final TpaRequests requests = new TpaRequests();
   private final Map<UUID, UUID> dialogs = new HashMap<>();
   private final Map<UUID, Long> lastSent = new HashMap<>();
   private final Map<UUID, IceTPA.TpaPreference> preferences = new HashMap<>();
   private File preferencesFile;
   private BukkitTask autoAcceptActionbarTask;

   public IceTPA(SakuraZSuite var1) {
      super(var1, "SakuraZTPA");
   }

   @Override
   public void onEnable() {
      this.saveDefaultConfig();
      this.loadPreferences();

      for (String var2 : List.of("tpa", "tpahere", "tpaccept", "tpadeny", "tpauto", "tpatoggle", "tpaheretoggle")) {
         PluginCommand var3 = this.getCommand(var2);
         if (var3 == null) {
            throw new IllegalStateException("Missing command in plugin.yml: " + var2);
         }

         var3.setExecutor(this);
         var3.setTabCompleter(this);
      }

      this.getServer().getPluginManager().registerEvents(this, this.suite);
      this.autoAcceptActionbarTask = this.getServer().getScheduler().runTaskTimer(this.suite, this::refreshAutoAcceptActionbars, 0L, 20L);
   }

   private Component text(String var1, String... var2) {
      return this.configuredText("messages." + var1, this.getConfig().getString("messages.missing", "&cMissing message: {key}").replace("{key}", var1), var2);
   }

   private Component configuredText(String var1, String var2, String... var3) {
      String var4 = this.getConfig().getString(var1, var2);

      for (byte var5 = 0; var5 + 1 < var3.length; var5 += 2) {
         var4 = var4.replace("{" + var3[var5] + "}", var3[var5 + 1]);
      }

      return LegacyComponentSerializer.legacyAmpersand().deserialize(var4);
   }

   private void tell(Player var1, String var2, String... var3) {
      var1.sendMessage(this.text(var2, var3));
   }

   private void playConfiguredSound(Player var1, String var2, String var3) {
      String var4 = this.getConfig().getString(var2, var3);
      if (var4 != null && !var4.isBlank()) {
         try {
            var1.playSound(var1.getLocation(), var4, 1.0F, 1.0F);
         } catch (IllegalArgumentException var6) {
            this.getLogger().warning("Cannot play TPA sound '" + var4 + "' from " + var2 + ".");
         }
      }
   }

   private IceTPA.TpaPreference preference(Player var1) {
      return this.preference(var1.getUniqueId());
   }

   private IceTPA.TpaPreference preference(UUID var1) {
      return this.preferences.getOrDefault(var1, new IceTPA.TpaPreference(false, true, true));
   }

   public boolean acceptsTpa(UUID var1) {
      return this.preference(var1).acceptTpa();
   }

   public boolean autoAccept(UUID var1) {
      return this.preference(var1).autoAccept();
   }

   String settingsValue(UUID var1, String var2) {
      IceTPA.TpaPreference var3 = this.preference(var1);

      return switch (var2) {
         case "tp-auto" -> var3.autoAccept() ? "ON" : "OFF";
         case "teleport-requests" -> var3.acceptTpa() ? "ON" : "OFF";
         case "teleport-here-requests" -> var3.acceptTpahere() ? "ON" : "OFF";
         default -> null;
      };
   }

   boolean setSettingsValue(Player var1, String var2, boolean var3) {
      IceTPA.TpaPreference var4 = this.preference(var1);

      IceTPA.TpaPreference var5 = switch (var2) {
         case "tp-auto" -> new IceTPA.TpaPreference(var3, var4.acceptTpa(), var4.acceptTpahere());
         case "teleport-requests" -> new IceTPA.TpaPreference(var4.autoAccept(), var3, var4.acceptTpahere());
         case "teleport-here-requests" -> new IceTPA.TpaPreference(var4.autoAccept(), var4.acceptTpa(), var3);
         default -> throw new IllegalArgumentException("Unknown TPA Settings preference: " + var2);
      };
      return this.savePreference(var1, var5);
   }

   private void refreshAutoAcceptActionbars() {
      for (Player var2 : this.getServer().getOnlinePlayers()) {
         if (this.preference(var2).autoAccept()) {
            var2.sendActionBar(this.text("tpauto-on"));
         }
      }
   }

   private void loadPreferences() {
      this.preferencesFile = new File(this.getDataFolder(), "tpa-preferences.yml");
      if (this.preferencesFile.isFile()) {
         YamlConfiguration var1 = new YamlConfiguration();

         try {
            var1.load(this.preferencesFile);
         } catch (IOException | InvalidConfigurationException var7) {
            throw new IllegalStateException("Could not load TPA preferences.", var7);
         }

         ConfigurationSection var2 = var1.getConfigurationSection("players");
         if (var2 != null) {
            for (String var4 : var2.getKeys(false)) {
               UUID var5;
               try {
                  var5 = UUID.fromString(var4);
               } catch (IllegalArgumentException var8) {
                  this.getLogger().warning("Ignoring invalid player UUID in tpa-preferences.yml: " + var4);
                  continue;
               }

               String var6 = "players." + var4 + ".";
               this.preferences
                  .put(
                     var5,
                     new IceTPA.TpaPreference(
                        var1.getBoolean(var6 + "auto-accept", false),
                        var1.getBoolean(var6 + "accept-tpa", true),
                        var1.getBoolean(var6 + "accept-tpahere", true)
                     )
                  );
            }
         }
      }
   }

   private boolean savePreference(Player var1, IceTPA.TpaPreference var2) {
      UUID var3 = var1.getUniqueId();
      IceTPA.TpaPreference var4 = this.preferences.put(var3, var2);
      YamlConfiguration var5 = new YamlConfiguration();

      for (Entry var7 : this.preferences.entrySet()) {
         String var8 = "players." + var7.getKey() + ".";
         var5.set(var8 + "auto-accept", ((IceTPA.TpaPreference)var7.getValue()).autoAccept());
         var5.set(var8 + "accept-tpa", ((IceTPA.TpaPreference)var7.getValue()).acceptTpa());
         var5.set(var8 + "accept-tpahere", ((IceTPA.TpaPreference)var7.getValue()).acceptTpahere());
      }

      try {
         File var10 = this.preferencesFile.getParentFile();
         if (var10 != null && !var10.isDirectory() && !var10.mkdirs()) {
            throw new IOException("Could not create " + var10);
         }

         var5.save(this.preferencesFile);
         return true;
      } catch (IOException var9) {
         if (var4 == null) {
            this.preferences.remove(var3);
         } else {
            this.preferences.put(var3, var4);
         }

         this.getLogger().log(Level.SEVERE, "Could not save TPA preferences for " + var1.getName() + ".", var9);
         this.tell(var1, "preference-save-failed");
         return false;
      }
   }

   private void togglePreference(Player var1, String var2, int var3) {
      if (var3 != 0) {
         this.tell(var1, "usage-toggle");
      } else if (var2.equals("tpauto")) {
         IceTPA.TpaPreference var7 = this.preference(var1);
         IceTPA.TpaPreference var9 = new IceTPA.TpaPreference(!var7.autoAccept(), var7.acceptTpa(), var7.acceptTpahere());
         if (this.savePreference(var1, var9)) {
            var1.sendActionBar(this.text(var9.autoAccept() ? "tpauto-on" : "tpauto-off"));
         }
      } else if (var2.equals("tpatoggle")) {
         IceTPA.TpaPreference var6 = this.preference(var1);
         IceTPA.TpaPreference var8 = new IceTPA.TpaPreference(var6.autoAccept(), !var6.acceptTpa(), var6.acceptTpahere());
         if (this.savePreference(var1, var8)) {
            this.tell(var1, var8.acceptTpa() ? "tpatoggle-on" : "tpatoggle-off");
         }
      } else {
         IceTPA.TpaPreference var4 = this.preference(var1);
         IceTPA.TpaPreference var5 = new IceTPA.TpaPreference(var4.autoAccept(), var4.acceptTpa(), !var4.acceptTpahere());
         if (this.savePreference(var1, var5)) {
            this.tell(var1, var5.acceptTpahere() ? "tpaheretoggle-on" : "tpaheretoggle-off");
         }
      }
   }

   @Override
   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var1 instanceof Player var5) {
         if (!var5.hasPermission("icetpa.use")) {
            this.tell(var5, "no-permission");
            return true;
         }

         String var6 = var2.getName();
         if (var6.equals("tpauto") || var6.equals("tpatoggle") || var6.equals("tpaheretoggle")) {
            this.togglePreference(var5, var6, var4.length);
            return true;
         }

         if (!var6.equals("tpa") && !var6.equals("tpahere")) {
            if (var4.length > 1) {
               this.tell(var5, "usage-accept", "command", var6);
               return true;
            }

            Player var11 = var4.length == 1 ? this.getServer().getPlayerExact(var4[0]) : null;
            if (var4.length == 1 && var11 == null) {
               this.tell(var5, "no-request");
               return true;
            }

            TpaRequests.Request var8 = this.requests.find(var5.getUniqueId(), var11 == null ? null : var11.getUniqueId(), System.currentTimeMillis());
            if (var8 == null) {
               this.tell(var5, "no-request");
               return true;
            }

            Player var9 = this.getServer().getPlayer(var8.from());
            if (var9 == null) {
               this.tell(var5, "offline");
               return true;
            }

            if (var6.equals("tpadeny")) {
               if (!this.requests.consume(var8, System.currentTimeMillis())) {
                  this.tell(var5, "no-request");
                  return true;
               } else {
                  this.tell(var5, "denied");
                  this.tell(var9, "denied-sender", "player", var5.getName());
                  return true;
               }
            } else {
               Component var10 = this.configuredText(
                  var8.here() ? "dialog.accept-here-title" : "dialog.accept-title",
                  var8.here() ? "Are you sure you want to teleport to {player}?" : "Allow {player} to teleport to you?",
                  "player",
                  var9.getName()
               );
               if (this.suite.playerSettingEnabled(var5.getUniqueId(), "visuals.teleport-confirm-menus", true)) {
                  this.showConfirmation(var5, var9, var10, () -> this.accept(var5, var8));
               } else {
                  this.accept(var5, var8);
               }

               return true;
            }
         } else if (!var6.equals("tpa") || var4.length != 0) {
            if (var4.length != 1) {
               this.tell(var5, "usage", "command", var6);
               return true;
            } else {
               Player var7 = this.getServer().getPlayerExact(var4[0]);
               if (var7 == null) {
                  this.tell(var5, "offline");
                  return true;
               } else if (var7 == var5) {
                  this.tell(var5, "self");
                  return true;
               } else if (System.currentTimeMillis() - this.lastSent.getOrDefault(var5.getUniqueId(), 0L)
                  < this.getConfig().getLong("request-cooldown-seconds", 10L) * 1000L) {
                  this.tell(var5, "cooldown");
                  return true;
               } else {
                  this.confirmation(var5, var7, var6.equals("tpahere"));
                  return true;
               }
            }
         } else if (this.supportsDialogs(var5)) {
            this.openTeleportRequestDialog(var5, "", false);
            return true;
         } else {
            this.tell(var5, "usage", "command", var6);
            return true;
         }
      } else {
         var1.sendMessage(this.text("player-only"));
         return true;
      }
   }

   private void accept(Player var1, TpaRequests.Request var2) {
      if (var1.isOnline()) {
         if (!var1.hasPermission("icetpa.use")) {
            this.tell(var1, "no-permission");
         } else {
            Player var3 = this.getServer().getPlayer(var2.from());
            if (var3 != null && var3.isOnline()) {
               Player var4 = var2.here() ? var1 : var3;
               Player var5 = var2.here() ? var3 : var1;
               if (this.warmups.containsKey(var4.getUniqueId())) {
                  this.tell(var1, "teleport-pending");
               } else if (var2.to().equals(var1.getUniqueId()) && this.requests.consume(var2, System.currentTimeMillis())) {
                  this.tell(var1, "accepted");
                  this.tell(var3, "accepted-sender", "player", var1.getName());
                  this.beginCountdown(var4, var5);
               } else {
                  this.tell(var1, "no-request");
               }
            } else {
               this.tell(var1, "offline");
            }
         }
      }
   }

   private void beginCountdown(Player var1, Player var2) {
      IceTPA.Warmup var3 = new IceTPA.Warmup(var1, var2);
      this.warmups.put(var1.getUniqueId(), var3);
      int[] var4 = new int[]{Math.max(1, Math.min(60, this.getConfig().getInt("teleport-countdown-seconds", 5)))};
      var1.sendActionBar(this.text("countdown", "seconds", String.valueOf(var4[0])));
      this.playCountdownSound(var1);
      var3.task = this.getServer().getScheduler().runTaskTimer(this.suite, () -> {
         if (this.warmups.get(var1.getUniqueId()) == var3) {
            if (var1.isOnline() && var2.isOnline()) {
               if (--var4[0] > 0) {
                  var1.sendActionBar(this.text("countdown", "seconds", String.valueOf(var4[0])));
                  this.playCountdownSound(var1);
               } else {
                  var3.task.cancel();
                  var3.teleporting = true;
                  var3.landing = var2.getLocation().clone();
                  var1.teleportAsync(var3.landing, TeleportCause.PLUGIN).whenComplete((var3xx, var4xx) -> {
                     if (this.isEnabled()) {
                        this.getServer().getScheduler().runTask(this.suite, () -> {
                           if (this.warmups.remove(var1.getUniqueId(), var3) && var1.isOnline() && !var3.cancelled) {
                              if (var4xx == null && Boolean.TRUE.equals(var3xx)) {
                                 var1.setFallDistance(0.0F);
                                 this.tell(var1, "teleported");
                                 var1.playSound(var1.getLocation(), "entity.enderman.teleport", 1.0F, 1.0F);
                              } else {
                                 this.tell(var1, "failed");
                              }
                           }
                        });
                     }
                  });
               }
            } else {
               this.cancelWarmup(var3);
            }
         }
      }, 20L, 20L);
   }

   private void playCountdownSound(Player var1) {
      String var2 = this.getConfig().getString("sounds.countdown", "sounds:ui.inventory.scroll");
      String var3 = this.getConfig().getString("sounds.countdown-fallback", "minecraft:ui.button.click");

      try {
         var1.playSound(var1.getLocation(), var2, 1.0F, 1.0F);
      } catch (IllegalArgumentException var7) {
         this.getLogger().warning("Could not play countdown sound '" + var2 + "': " + var7.getMessage());
         if (var2.equalsIgnoreCase(var3)) {
            return;
         }

         try {
            var1.playSound(var1.getLocation(), var3, 1.0F, 1.0F);
         } catch (IllegalArgumentException var6) {
            this.getLogger().log(Level.SEVERE, "Could not play fallback countdown sound '" + var3 + "'.", var6);
         }
      }
   }

   private void cancelWarmup(IceTPA.Warmup var1) {
      this.cancelWarmup(var1, false);
   }

   private void cancelWarmup(IceTPA.Warmup var1, boolean var2) {
      if (this.warmups.get(var1.mover.getUniqueId()) == var1 && !var1.cancelled) {
         var1.cancelled = true;
         if (!var1.teleporting) {
            this.warmups.remove(var1.mover.getUniqueId(), var1);
         }

         if (var1.task != null) {
            var1.task.cancel();
         }

         if (var1.mover.isOnline()) {
            var1.mover.sendActionBar(this.text(var2 ? "moved" : "countdown-cancelled"));
         }
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public void externalTeleport(PlayerTeleportEvent var1) {
      for (IceTPA.Warmup var3 : new ArrayList<>(this.warmups.values())) {
         if (var3.mover == var1.getPlayer() || var3.target == var1.getPlayer()) {
            boolean var4 = var3.teleporting && var3.mover == var1.getPlayer() && var1.getCause() == TeleportCause.PLUGIN && var3.landing.equals(var1.getTo());
            if (var4) {
               var3.arrived = true;
            } else {
               this.cancelWarmup(var3);
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public void input(PlayerInputEvent var1) {
      Input var2 = var1.getInput();
      if (var2.isForward() || var2.isBackward() || var2.isLeft() || var2.isRight() || var2.isJump()) {
         IceTPA.Warmup var3 = this.warmups.get(var1.getPlayer().getUniqueId());
         if (var3 != null && var3.mover == var1.getPlayer() && !var3.arrived) {
            this.cancelWarmup(var3, true);
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void beforeTeleport(PlayerTeleportEvent var1) {
      IceTPA.Warmup var2 = this.warmups.get(var1.getPlayer().getUniqueId());
      if (var2 != null
         && var2.teleporting
         && var1.getCause() == TeleportCause.PLUGIN
         && var2.landing.equals(var1.getTo())
         && (var2.cancelled || !var2.target.isOnline())) {
         var1.setCancelled(true);
         this.cancelWarmup(var2);
      }
   }

   private void confirmation(Player var1, Player var2, boolean var3) {
      Component var4 = this.configuredText(
         var3 ? "dialog.here-title" : "dialog.title",
         var3 ? "Ask {player} to teleport to you?" : "Are you sure you want to teleport to {player}?",
         "player",
         var2.getName()
      );
      this.showConfirmation(var1, var2, var4, () -> this.send(var1, var2, var3));
   }

   private void showConfirmation(Player var1, Player var2, Component var3, Runnable var4) {
      if (!this.supportsDialogs(var1)) {
         this.showInventoryConfirmation(var1, var2, var3, var4);
      } else {
         this.showDialogConfirmation(var1, var2, var3, var4);
      }
   }

   private boolean supportsDialogs(Player var1) {
      return DialogClientSupport.supportsNativeDialogs(this.suite, var1);
   }

   private void openTeleportRequestDialog(Player var1, String var2, boolean var3) {
      if (var1.isOnline() && this.supportsDialogs(var1)) {
         String var4 = this.getConfig().getString("dialog.request-title", "Teleport Request");
         String var5 = var3
            ? this.getConfig().getString("dialog.direction-player-here", "Teleport player to me")
            : this.getConfig().getString("dialog.direction-to-player", "Teleport to player");
         TextDialogInput var6 = DialogInput.text("player_name", this.configuredText("dialog.request-player-label", "Player Name"))
            .labelVisible(true)
            .width(Math.max(80, Math.min(500, this.getConfig().getInt("dialog.request-input-width", 280))))
            .maxLength(Math.max(1, Math.min(32, this.getConfig().getInt("dialog.request-input-max-length", 16))))
            .initial(var2)
            .build();
         DialogBase var7 = DialogBase.builder(this.configuredText("dialog.request-title", "Teleport Request"))
            .inputs(List.of(var6))
            .pause(false)
            .canCloseWithEscape(true)
            .afterAction(DialogAfterAction.NONE)
            .build();
         int var8 = Math.max(80, Math.min(500, this.getConfig().getInt("dialog.request-button-width", 280)));
         ActionButton var9 = this.teleportFormButton(
            var1, this.configuredText("dialog.direction-button", "Direction: {direction}", "direction", var5), var8, var3, true
         );
         ActionButton var10 = this.teleportFormButton(var1, this.configuredText("dialog.request-send-label", "&aSend Request"), var8, var3, false);
         var1.showDialog(Dialog.create(var3x -> ((Builder)var3x.empty()).base(var7).type(DialogType.multiAction(List.of(var9, var10)).columns(1).build())));
      }
   }

   private ActionButton teleportFormButton(Player var1, Component var2, int var3, boolean var4, boolean var5) {
      Options var6 = (Options)Options.builder().uses(1).lifetime(Duration.ofMinutes(5L)).build();
      return ActionButton.builder(var2).width(var3).action(DialogAction.customClick((var4x, var5x) -> {
         if (var5x instanceof Player var6x && var6x.getUniqueId().equals(var1.getUniqueId())) {
            String var7 = var4x.getText("player_name");
            this.getServer().getScheduler().runTask(this.suite, () -> {
               if (this.isEnabled() && var6x.isOnline()) {
                  if (var5) {
                     this.openTeleportRequestDialog(var6x, var7 == null ? "" : var7, !var4);
                  } else {
                     this.sendTeleportRequestFromDialog(var6x, var7, var4);
                  }
               }
            });
         }
      }, var6)).build();
   }

   private void sendTeleportRequestFromDialog(Player var1, String var2, boolean var3) {
      String var4 = var2 == null ? "" : var2.strip();
      if (var4.isEmpty()) {
         var1.closeDialog();
         this.tell(var1, "request-player-required");
      } else {
         Player var5 = this.getServer().getPlayerExact(var4);
         if (var5 == null) {
            var1.closeDialog();
            this.tell(var1, "offline");
         } else if (var5.equals(var1)) {
            var1.closeDialog();
            this.tell(var1, "self");
         } else {
            var1.closeDialog();
            this.send(var1, var5, var3);
         }
      }
   }

   private void showDialogConfirmation(Player var1, Player var2, Component var3, Runnable var4) {
      DialogInventoryFallback.forPlugin(this.suite).close(var1);
      UUID var5 = UUID.randomUUID();
      this.dialogs.put(var1.getUniqueId(), var5);
      Component var6 = Component.object(ObjectContents.playerHead(var2.getUniqueId()))
         .append(this.configuredText("dialog.player-label", "&f {player}", "player", var2.getName()));
      DialogBase var7 = DialogBase.builder(var3)
         .body(List.of(DialogBody.plainMessage(var6)))
         .canCloseWithEscape(true)
         .afterAction(DialogAfterAction.CLOSE)
         .build();
      Options var8 = (Options)Options.builder().uses(1).lifetime(Duration.ofSeconds(60L)).build();
      ActionButton var9 = ActionButton.builder(this.configuredText("dialog.cancel-label", "&cCancel"))
         .width(150)
         .action(DialogAction.customClick((var3x, var4x) -> {
            if (this.isEnabled() && var4x instanceof Player var5x && var5x.getUniqueId().equals(var1.getUniqueId())) {
               this.getServer().getScheduler().runTask(this.suite, () -> {
                  if (this.dialogs.remove(var1.getUniqueId(), var5)) {
                     this.tell(var1, "cancelled");
                  }
               });
            }
         }, var8))
         .build();
      ActionButton var10 = ActionButton.builder(this.configuredText("dialog.confirm-label", "&aConfirm"))
         .width(150)
         .action(DialogAction.customClick((var4x, var5x) -> {
            if (this.isEnabled() && var5x instanceof Player var6x && var6x.getUniqueId().equals(var1.getUniqueId())) {
               this.getServer().getScheduler().runTask(this.suite, () -> {
                  if (this.dialogs.remove(var1.getUniqueId(), var5)) {
                     var4.run();
                  }
               });
            }
         }, var8))
         .build();
      var1.showDialog(Dialog.create(var3x -> ((Builder)var3x.empty()).base(var7).type(DialogType.multiAction(List.of(var9, var10)).build())));
      this.getServer().getScheduler().runTaskLater(this.suite, () -> this.dialogs.remove(var1.getUniqueId(), var5), 1200L);
   }

   private Component menuText(String var1, String... var2) {
      String var3 = this.menuValue(var1, var2);
      return DialogInventoryFallback.text(var3).decoration(TextDecoration.ITALIC, false);
   }

   private List<Component> menuLore(String var1, String... var2) {
      return DialogInventoryFallback.lore(List.of(this.menuValue(var1, var2))).stream().map(var0 -> var0.decoration(TextDecoration.ITALIC, false)).toList();
   }

   private String menuValue(String var1, String... var2) {
      String var3 = this.getConfig().getString("confirmation-menu." + var1, MENU_DEFAULTS.getOrDefault(var1, var1));

      for (byte var4 = 0; var4 + 1 < var2.length; var4 += 2) {
         var3 = var3.replace("{" + var2[var4] + "}", var2[var4 + 1]);
      }

      return var3;
   }

   private void showInventoryConfirmation(Player var1, Player var2, Component var3, Runnable var4) {
      DialogInventoryFallback.forPlugin(this.suite).close(var1);
      this.dialogs.remove(var1.getUniqueId());
      String var5 = "legacy-gui.screens.confirmation";
      int var6 = this.getConfig().getInt(var5 + ".size-gui", 27);
      int var7 = this.getConfig().getInt(var5 + ".items.cancel.slot", 11);
      int var8 = this.getConfig().getInt(var5 + ".items.player.slot", 13);
      int var9 = this.getConfig().getInt(var5 + ".items.confirm.slot", 15);
      if (var6 >= 9
         && var6 <= 54
         && var6 % 9 == 0
         && var7 >= 0
         && var7 < var6
         && var8 >= 0
         && var8 < var6
         && var9 >= 0
         && var9 < var6
         && var7 != var8
         && var7 != var9
         && var8 != var9) {
         UUID var10 = UUID.randomUUID();
         IceTPA.TpaConfirmationMenu var11 = new IceTPA.TpaConfirmationMenu(var1.getUniqueId(), var10, var7, var9, var4);
         var11.inventory = this.getServer().createInventory(var11, var6, this.menuText("title"));
         var11.inventory.setItem(var7, this.confirmationButton("cancel-material", Material.RED_STAINED_GLASS_PANE, "cancel-name", "cancel-lore"));
         ItemStack var12 = new ItemStack(Material.PLAYER_HEAD);
         SkullMeta var13 = (SkullMeta)var12.getItemMeta();
         var13.setOwningPlayer(var2);
         var13.displayName(this.menuText("player-name", "player", var2.getName()));
         var13.lore(this.menuLore("player-lore"));
         var12.setItemMeta(var13);
         var11.inventory.setItem(var8, var12);
         var11.inventory.setItem(var9, this.confirmationButton("confirm-material", Material.LIME_STAINED_GLASS_PANE, "confirm-name", "confirm-lore"));
         this.dialogs.put(var1.getUniqueId(), var10);
         var1.openInventory(var11.inventory);
         long var14 = Math.max(1, Math.min(600, this.getConfig().getInt(var5 + ".timeout-seconds", 60)));
         var11.timeout = this.getServer().getScheduler().runTaskLater(this.suite, () -> {
            if (this.dialogs.remove(var11.owner, var11.token) && var1.isOnline() && var1.getOpenInventory().getTopInventory() == var11.inventory) {
               var1.closeInventory();
            }
         }, var14 * 20L);
      } else {
         throw new IllegalStateException("Invalid TPA confirmation inventory size or item slots.");
      }
   }

   private ItemStack confirmationButton(String var1, Material var2, String var3, String var4) {
      ItemStack var5 = new ItemStack(this.menuMaterial(var1, var2));
      ItemMeta var6 = var5.getItemMeta();
      var6.displayName(this.menuText(var3));
      var6.lore(this.menuLore(var4));
      var5.setItemMeta(var6);
      return var5;
   }

   private Material menuMaterial(String var1, Material var2) {
      String var3 = this.getConfig().getString("confirmation-menu." + var1, var2.name());
      Material var4 = Material.matchMaterial(var3);
      if (var4 != null && !var4.isAir()) {
         return var4;
      }

      this.getLogger().warning("Invalid confirmation-menu material '" + var3 + "'; using " + var2 + ".");
      return var2;
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void confirmationClick(InventoryClickEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof IceTPA.TpaConfirmationMenu var2) {
         var1.setCancelled(true);
         var1.setCursor(new ItemStack(Material.AIR));
         var2.inventory.setItem(var2.cancelSlot, this.confirmationButton("cancel-material", Material.RED_STAINED_GLASS_PANE, "cancel-name", "cancel-lore"));
         var2.inventory.setItem(var2.confirmSlot, this.confirmationButton("confirm-material", Material.LIME_STAINED_GLASS_PANE, "confirm-name", "confirm-lore"));
         if (var1.getWhoClicked() instanceof Player var5 && var5.getUniqueId().equals(var2.owner) && var1.getClickedInventory() == var2.inventory) {
            int var6 = var1.getRawSlot();
            if (var6 == var2.cancelSlot || var6 == var2.confirmSlot) {
               if (this.dialogs.remove(var2.owner, var2.token)) {
                  if (var2.timeout != null) {
                     var2.timeout.cancel();
                  }

                  var5.closeInventory();
                  if (var6 == var2.cancelSlot) {
                     this.tell(var5, "cancelled");
                  } else {
                     var2.confirmAction.run();
                  }
               }
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void confirmationDrag(InventoryDragEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof IceTPA.TpaConfirmationMenu) {
         var1.setCancelled(true);
      }
   }

   @EventHandler
   public void confirmationClose(InventoryCloseEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof IceTPA.TpaConfirmationMenu var2) {
         this.dialogs.remove(var2.owner, var2.token);
         if (var2.timeout != null) {
            var2.timeout.cancel();
         }
      }
   }

   private void send(Player var1, Player var2, boolean var3) {
      if (!var1.hasPermission("icetpa.use")) {
         this.tell(var1, "no-permission");
      } else if (var1.isOnline() && var2.isOnline()) {
         IceTPA.TpaPreference var4 = this.preference(var2);
         boolean var5 = this.suite.isFriendsConnection(var2.getUniqueId(), var1.getUniqueId());
         if (var5
            && !this.suite
               .canReceiveFriendTpaRequests(var2.getUniqueId(), var1.getUniqueId(), var3 ? var4.acceptTpahere() : var4.acceptTpa() || var4.autoAccept())) {
            this.tell(var1, var3 ? "tpahere-disabled" : "tpa-disabled", "player", var2.getName());
            this.playConfiguredSound(var1, "sounds.request-disabled", "entity.villager.no");
         } else if (!var5 && var3 && !var4.acceptTpahere()) {
            this.tell(var1, "tpahere-disabled", "player", var2.getName());
            this.playConfiguredSound(var1, "sounds.request-disabled", "entity.villager.no");
         } else if (!var5 && !var3 && !var4.autoAccept() && !var4.acceptTpa()) {
            this.tell(var1, "tpa-disabled", "player", var2.getName());
            this.playConfiguredSound(var1, "sounds.request-disabled", "entity.villager.no");
         } else {
            long var6 = System.currentTimeMillis();
            if (var6 - this.lastSent.getOrDefault(var1.getUniqueId(), 0L) < this.getConfig().getLong("request-cooldown-seconds", 10L) * 1000L) {
               this.tell(var1, "cooldown");
            } else {
               long var8 = Math.max(1L, Math.min(600L, this.getConfig().getLong("request-expire-seconds", 60L)));
               TpaRequests.Request var10 = new TpaRequests.Request(var1.getUniqueId(), var2.getUniqueId(), var3, var6, var6 + var8 * 1000L);
               this.requests.put(var10);
               this.lastSent.put(var1.getUniqueId(), var6);
               this.getServer().getScheduler().runTaskLater(this.suite, () -> {
                  if (this.requests.outgoing.remove(var10.from(), var10)) {
                     Player var3x = this.getServer().getPlayer(var10.from());
                     Player var4x = this.getServer().getPlayer(var10.to());
                     if (var3x != null) {
                        this.tell(var3x, "expired");
                     }

                     if (var4x != null) {
                        this.tell(var4x, "expired-from", "player", var1.getName());
                     }
                  }
               }, var8 * 20L);
               this.tell(var1, "sent", "player", var2.getName());
               var1.sendActionBar(this.text("sent-actionbar"));
               boolean var11 = var5 ? this.suite.autoAcceptFriendTpa(var2.getUniqueId(), var1.getUniqueId(), var4.autoAccept()) : var4.autoAccept();
               boolean var12 = this.suite.playerSettingEnabled(var2.getUniqueId(), "notifications.teleport-alerts", true);
               if (!var3 && var11) {
                  if (var12) {
                     this.playConfiguredSound(var2, "sounds.request-received", "entity.experience_orb.pickup");
                  }

                  this.accept(var2, var10);
               } else {
                  if (var12) {
                     this.playConfiguredSound(var2, "sounds.request-received", "entity.experience_orb.pickup");
                     this.tell(var2, var3 ? "received-here" : "received", "player", var1.getName());
                     var2.sendMessage(
                        this.text("accept-hint", "player", var1.getName())
                           .clickEvent(ClickEvent.runCommand("/tpaccept " + var1.getName()))
                           .hoverEvent(HoverEvent.showText(this.text("accept-hint-hover", "player", var1.getName())))
                     );
                  }
               }
            }
         }
      } else {
         if (var1.isOnline()) {
            this.tell(var1, "offline");
         }
      }
   }

   @Override
   public List<String> onTabComplete(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var4.length == 1 && var1.hasPermission("icetpa.use") && Set.of("tpa", "tpahere", "tpaccept", "tpadeny").contains(var2.getName())) {
         String var5 = var4[0].toLowerCase(Locale.ROOT);
         return this.getServer()
            .getOnlinePlayers()
            .stream()
            .filter(var2x -> !var2x.equals(var1) && var2x.getName().toLowerCase(Locale.ROOT).startsWith(var5))
            .<String>map(Player::getName)
            .sorted(String.CASE_INSENSITIVE_ORDER)
            .toList();
      } else {
         return List.of();
      }
   }

   @EventHandler
   public void quit(PlayerQuitEvent var1) {
      for (IceTPA.Warmup var3 : new ArrayList<>(this.warmups.values())) {
         if (var3.mover == var1.getPlayer() || var3.target == var1.getPlayer()) {
            this.cancelWarmup(var3);
         }
      }

      this.requests.quit(var1.getPlayer().getUniqueId());
      this.dialogs.remove(var1.getPlayer().getUniqueId());
   }

   @Override
   public void onDisable() {
      if (this.autoAcceptActionbarTask != null) {
         this.autoAcceptActionbarTask.cancel();
         this.autoAcceptActionbarTask = null;
      }

      for (IceTPA.Warmup var2 : new ArrayList<>(this.warmups.values())) {
         this.cancelWarmup(var2);
      }

      this.warmups.clear();
      this.requests.outgoing.clear();
      this.dialogs.clear();
   }

   private static final class TpaConfirmationMenu implements InventoryHolder {
      final UUID owner;
      final UUID token;
      final int cancelSlot;
      final int confirmSlot;
      final Runnable confirmAction;
      Inventory inventory;
      BukkitTask timeout;

      TpaConfirmationMenu(UUID var1, UUID var2, int var3, int var4, Runnable var5) {
         this.owner = var1;
         this.token = var2;
         this.cancelSlot = var3;
         this.confirmSlot = var4;
         this.confirmAction = var5;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private record TpaPreference(boolean autoAccept, boolean acceptTpa, boolean acceptTpahere) {
   }

   private static final class Warmup {
      final Player mover;
      final Player target;
      BukkitTask task;
      boolean teleporting;
      boolean cancelled;
      boolean arrived;
      Location landing;

      Warmup(Player var1, Player var2) {
         this.mover = var1;
         this.target = var2;
      }
   }
}
