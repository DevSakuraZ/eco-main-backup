import java.io.IOException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;
import java.util.HashMap;
import java.util.logging.Level;
import java.io.File;
import java.nio.file.Files;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

final class SakuraZVanish extends SakuraZSuiteModule implements Listener, CommandExecutor {
   private static final String SETTING_KEY = "staff.vanish";
   private static final String SETTING_STORAGE_KEY = "preferences." + SETTING_KEY;
   private final Set<UUID> vanished = ConcurrentHashMap.newKeySet();
   private final Map<UUID, BukkitTask> actionbarTasks = new ConcurrentHashMap<>();
   private VanishWebhook vanishWebhook;

   SakuraZVanish(SakuraZSuite suite) {
      super(suite, "SakuraZVanish");
   }

   @Override
   public void onEnable() {
      this.migrateLegacyMessages();
      this.saveDefaultConfig();
      PluginCommand vanishCommand = this.getCommand("vanish");
      PluginCommand vCommand = this.getCommand("v");
      if (vanishCommand != null) {
         vanishCommand.setExecutor(this);
         vanishCommand.setPermission("staff.vanish");
         vanishCommand.setAliases(java.util.List.of());
      }
      if (vCommand != null) {
         vCommand.setExecutor(this);
         vCommand.setPermission("staff.vanish");
         vCommand.setAliases(java.util.List.of());
      }
      File webhookFile = new File(this.getDataFolder(), "vanish-webhook.yml");
      this.migrateWebhook(webhookFile);
      this.ensureResource("vanish-webhook.yml", webhookFile);
      this.vanishWebhook = new VanishWebhook(webhookFile, this.getLogger());
      this.vanishWebhook.reload();
      this.getCommand("vanish").setExecutor(this);
      this.getCommand("vanish").setPermission("staff.vanish");
      this.getCommand("vanish").setPermissionMessage(this.message("vanish-no-permission", "&cYou do not have permission."));
      this.getCommand("v").setExecutor(this);
      this.getCommand("v").setPermission("staff.vanish");
      this.getCommand("v").setPermissionMessage(this.message("vanish-no-permission", "&cYou do not have permission."));
      this.getServer().getPluginManager().registerEvents(this, this.suite);

      for (Player player : this.getServer().getOnlinePlayers()) {
         this.restorePlayer(player);
      }
   }

   @Override
   public void onDisable() {
      for (BukkitTask task : this.actionbarTasks.values()) {
         task.cancel();
      }
      this.actionbarTasks.clear();
      for (UUID playerId : Set.copyOf(this.vanished)) {
         Player player = this.getServer().getPlayer(playerId);
         if (player != null) {
            for (Player other : this.getServer().getOnlinePlayers()) {
               other.showPlayer(this.suite, player);
            }
            player.setCanPickupItems(true);
         }
      }
      this.vanished.clear();
   }

   @Override
   public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
      if (!(sender instanceof Player player)) {
         sender.sendMessage(this.message("vanish-player-only", "&cOnly players can use vanish."));
         return true;
      }
      if (!player.hasPermission("staff.vanish")) {
         sender.sendMessage(this.message("vanish-no-permission", "&cYou do not have permission."));
         return true;
      }
      if (args.length != 0) {
         sender.sendMessage(this.message("vanish-usage", "&cUsage: /vanish"));
         return true;
      }

      boolean enable = !this.vanished.contains(player.getUniqueId());
      if (!this.setVanished(player, enable)) {
         return true;
      }
      return true;
   }

   private boolean setVanished(Player player, boolean enabled) {
      return this.applyVanishState(player, enabled, true, true);
   }

   private boolean applyVanishState(Player player, boolean enabled, boolean persist, boolean notifyWebhook) {
      UUID playerId = player.getUniqueId();
      if (persist) {
         try {
            this.suite.playerSettings().set(playerId, SETTING_STORAGE_KEY, enabled ? "ON" : "OFF");
         } catch (IOException exception) {
            this.getLogger().log(Level.SEVERE, "Could not save vanish state for " + player.getName(), exception);
            player.sendMessage(this.message("vanish-save-failed", "&cCould not save vanish state."));
            return false;
         }
      }

      if (enabled) {
         this.vanished.add(playerId);
         for (Player other : this.getServer().getOnlinePlayers()) {
            if (!other.getUniqueId().equals(playerId) && !other.hasPermission("staff.vanish")) {
               other.hidePlayer(this.suite, player);
            }
         }
         player.setCanPickupItems(false);
         this.showEnabledActionbar(player);
      } else {
         this.vanished.remove(playerId);
         for (Player other : this.getServer().getOnlinePlayers()) {
            other.showPlayer(this.suite, player);
         }
         player.setCanPickupItems(true);
         this.showDisabledActionbar(player);
      }
      if (notifyWebhook && this.vanishWebhook != null) {
         this.vanishWebhook.send(enabled ? "vanish-enabled" : "vanish-disabled", player.getName());
      }
      return true;
   }

   private void showEnabledActionbar(Player player) {
      BukkitTask old = this.actionbarTasks.remove(player.getUniqueId());
      if (old != null) {
         old.cancel();
      }
      Component enabled = LegacyComponentSerializer.legacyAmpersand().deserialize(
         this.message("vanish-actionbar-enabled", "&aVanish Mode: Enabled")
      );
      player.sendActionBar(enabled);
      BukkitTask task = this.getServer().getScheduler().runTaskTimer(this.suite, () -> {
         if (player.isOnline() && this.vanished.contains(player.getUniqueId())) {
            player.sendActionBar(enabled);
         }
      }, 20L, 20L);
      this.actionbarTasks.put(player.getUniqueId(), task);
   }

   private void showDisabledActionbar(Player player) {
      BukkitTask old = this.actionbarTasks.remove(player.getUniqueId());
      if (old != null) {
         old.cancel();
      }
      Component disabled = LegacyComponentSerializer.legacyAmpersand().deserialize(
         this.message("vanish-actionbar-disabled", "&cVanish Mode: Disabled")
      );
      this.getServer().getScheduler().runTask(this.suite, () -> {
         if (player.isOnline()) {
            player.sendActionBar(disabled);
         }
      });
      BukkitTask task = this.getServer().getScheduler().runTaskLater(this.suite, () -> {
         if (player.isOnline()) {
            player.sendActionBar(Component.empty());
         }
         this.actionbarTasks.remove(player.getUniqueId());
      }, 80L);
      this.actionbarTasks.put(player.getUniqueId(), task);
   }

   private void restorePlayer(Player player) {
      if (this.suite.playerSettingEnabled(player.getUniqueId(), SETTING_KEY, false)) {
         this.applyVanishState(player, true, false, false);
      }
   }

   boolean isVanished(Player player) {
      return this.vanished.contains(player.getUniqueId())
         || this.suite.playerSettingEnabled(player.getUniqueId(), SETTING_KEY, false);
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onPlayerJoin(PlayerJoinEvent event) {
      Player joining = event.getPlayer();
      if (this.suite.playerSettingEnabled(joining.getUniqueId(), SETTING_KEY, false)) {
         event.setJoinMessage(null);
      }
      this.restorePlayer(joining);
      for (UUID playerId : this.vanished) {
         Player vanished = this.getServer().getPlayer(playerId);
         if (vanished != null && vanished.isOnline()
            && !vanished.getUniqueId().equals(joining.getUniqueId())
            && !joining.hasPermission("staff.vanish")) {
            joining.hidePlayer(this.suite, vanished);
         }
      }
   }

   @EventHandler
   public void onPlayerQuit(PlayerQuitEvent event) {
      UUID playerId = event.getPlayer().getUniqueId();
      this.vanished.remove(playerId);
      BukkitTask task = this.actionbarTasks.remove(playerId);
      if (task != null) {
         task.cancel();
      }
   }

   private String message(String key, String fallback) {
      return this.getConfig().getString("messages." + key, fallback);
   }

   private void ensureResource(String resourceName, File target) {
      if (target.isFile()) {
         return;
      }
      this.saveResource(resourceName, false);
   }

   private void migrateWebhook(File target) {
      if (target.exists()) {
         return;
      }
      File legacyFile = new File(new File(this.getDataFolder().getParentFile(), "Vanish"), "webhook.yml");
      if (!legacyFile.isFile()) {
         return;
      }
      try {
         Files.copy(legacyFile.toPath(), target.toPath());
      } catch (IOException exception) {
         throw new IllegalStateException("Could not migrate Modules/Vanish/webhook.yml to Modules/Staff/vanish-webhook.yml.", exception);
      }
   }

   private void migrateLegacyMessages() {
      File legacyFolder = new File(this.getDataFolder().getParentFile(), "Vanish");
      File legacyConfig = new File(legacyFolder, "config.yml");
      File legacyMessages = new File(legacyFolder, "message.yml");
      if (!legacyConfig.isFile() && !legacyMessages.isFile()) {
         return;
      }

      YamlConfiguration legacy = new YamlConfiguration();
      try {
         if (legacyConfig.isFile()) {
            legacy.load(legacyConfig);
         }
         if (legacyMessages.isFile()) {
            YamlConfiguration separateMessages = new YamlConfiguration();
            separateMessages.load(legacyMessages);
            for (String key : separateMessages.getKeys(true)) {
               if (!separateMessages.isConfigurationSection(key)) {
                  legacy.set(key, separateMessages.get(key));
               }
            }
         }
      } catch (IOException | InvalidConfigurationException exception) {
         throw new IllegalStateException("Could not migrate Modules/Vanish messages to Modules/Staff/message.yml.", exception);
      }

      File target = new File(this.getDataFolder(), "message.yml");
      YamlConfiguration staffMessages = new YamlConfiguration();
      if (target.isFile()) {
         try {
            staffMessages.load(target);
         } catch (IOException | InvalidConfigurationException exception) {
            throw new IllegalStateException("Could not load Modules/Staff/message.yml for Vanish message migration.", exception);
         }
      }
      Map<String, String> paths = Map.of(
         "messages.no-permission", "messages.vanish-no-permission",
         "messages.usage", "messages.vanish-usage",
         "messages.player-only", "messages.vanish-player-only",
         "messages.save-failed", "messages.vanish-save-failed",
         "actionbar-enabled", "messages.vanish-actionbar-enabled",
         "actionbar-disabled", "messages.vanish-actionbar-disabled"
      );
      boolean changed = false;
      for (Map.Entry<String, String> entry : paths.entrySet()) {
         String value = legacy.getString(entry.getKey());
         if (value != null && !staffMessages.contains(entry.getValue())) {
            staffMessages.set(entry.getValue(), value);
            changed = true;
         }
      }
      if (changed) {
         try {
            staffMessages.save(target);
         } catch (IOException exception) {
            throw new IllegalStateException("Could not save migrated Vanish messages to Modules/Staff/message.yml.", exception);
         }
      }
   }
}

final class VanishWebhook {
   private final File configFile;
   private final java.util.logging.Logger logger;
   private final ExecutorService executor;
   private final HttpClient client;
   private volatile VanishSettings settings = VanishSettings.disabled();

   VanishWebhook(File configFile, java.util.logging.Logger logger) {
      this.configFile = configFile;
      this.logger = logger;
      this.executor = Executors.newSingleThreadExecutor(runnable -> {
         Thread thread = new Thread(runnable, "SakuraZVanish-webhook");
         thread.setDaemon(true);
         return thread;
      });
      this.client = HttpClient.newBuilder()
         .connectTimeout(Duration.ofSeconds(5))
         .followRedirects(HttpClient.Redirect.NEVER)
         .build();
   }

   void reload() {
      YamlConfiguration config = new YamlConfiguration();
      try {
         config.load(this.configFile);
      } catch (IOException | InvalidConfigurationException exception) {
         throw new IllegalStateException("Could not load Vanish webhook.yml.", exception);
      }

      boolean enabled = config.getBoolean("enabled", false);
      String api = config.getString("api", "").trim();
      URI uri = api.isEmpty() ? null : httpsUri(api);
      if (enabled && uri == null) {
         throw new IllegalStateException("Vanish webhook is enabled but webhook.yml has no API URL.");
      }
      int timeout = config.getInt("timeout-seconds", 5);
      if (timeout < 1 || timeout > 30) {
         throw new IllegalStateException("Vanish webhook timeout-seconds must be between 1 and 30.");
      }
      Map<String, VanishEvent> events = new HashMap<>();
      for (String eventName : new String[]{"vanish-enabled", "vanish-disabled"}) {
         events.put(eventName, new VanishEvent(
            config.getBoolean("events." + eventName + ".enabled", true),
            config.getString("events." + eventName + ".title", eventName),
            config.getString("events." + eventName + ".description", "%player% changed vanish mode."),
            config.getInt("events." + eventName + ".color", 16766720)
         ));
      }
      this.settings = new VanishSettings(enabled, uri, config.getString("username", "SakuraZVanish"), timeout, events);
   }

   void send(String eventName, String playerName) {
      VanishSettings settings = this.settings;
      VanishEvent event = settings.events().get(eventName);
      if (!settings.enabled() || event == null || !event.enabled()) {
         return;
      }
      try {
         String title = event.title().replace("%player%", playerName);
         String description = event.description().replace("%player%", playerName);
         String username = settings.username() == null || settings.username().isBlank()
            ? "SakuraZVanish"
            : settings.username();
         String payload = "{\"username\":\"" + jsonEscape(username)
            + "\",\"embeds\":[{\"title\":\"" + jsonEscape(title)
            + "\",\"description\":\"" + jsonEscape(description)
            + "\",\"color\":" + event.color() + "}]}";
         HttpRequest request = HttpRequest.newBuilder(settings.api())
            .timeout(Duration.ofSeconds(settings.timeout()))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
            .build();
         this.executor.execute(() -> {
            try {
               HttpResponse<String> response = this.client.send(request, HttpResponse.BodyHandlers.ofString());
               if (response.statusCode() < 200 || response.statusCode() >= 300) {
                  this.logger.warning("Vanish webhook returned HTTP " + response.statusCode() + ".");
               }
            } catch (IOException | InterruptedException exception) {
               if (exception instanceof InterruptedException) {
                  Thread.currentThread().interrupt();
               }
               this.logger.warning("Could not send Vanish webhook: " + exception.getMessage());
            }
         });
      } catch (RejectedExecutionException | IllegalArgumentException exception) {
         this.logger.warning("Could not queue Vanish webhook: " + exception.getMessage());
      }
   }

   private URI httpsUri(String value) {
      try {
         URI uri = URI.create(value.trim());
         if (!uri.isAbsolute() || uri.getHost() == null || !"https".equalsIgnoreCase(uri.getScheme())) {
            return null;
         }
         return uri;
      } catch (IllegalArgumentException exception) {
         return null;
      }
   }

   private static String jsonEscape(String value) {
      return value.replace("\\", "\\\\").replace("\"", "\\\"")
         .replace("\b", "\\b").replace("\f", "\\f").replace("\n", "\\n")
         .replace("\r", "\\r").replace("\t", "\\t");
   }

   private record VanishEvent(boolean enabled, String title, String description, int color) {}
   private record VanishSettings(boolean enabled, URI api, String username, int timeout, Map<String, VanishEvent> events) {
      static VanishSettings disabled() {
         return new VanishSettings(false, null, "SakuraZVanish", 5, Map.of());
      }
   }
}
