import io.papermc.paper.event.player.AsyncChatEvent;
import java.io.File;
import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Map.Entry;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent.Result;
import org.bukkit.scheduler.BukkitTask;

public final class SakuraZBan extends SakuraZSuiteModule implements Listener, CommandExecutor {
   private static final String DEFAULT_REASON = "No reason specified";
   private static final String ID_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
   private static final Set<String> PLAYER_TARGET_COMMANDS = Set.of(
      "sban", "sipban", "skick", "stempmute", "stempipmute", "sunban", "sunmute", "sunmuteip",
      "sbaninfo", "stp", "swarn", "swarncheck"
   );
   private static final Set<String> DURATION_COMMANDS = Set.of("sban", "sipban", "stempmute", "stempipmute", "swarn");
   private final SecureRandom random = new SecureRandom();
   private final LegacyComponentSerializer serializer = LegacyComponentSerializer.builder().character('&').hexColors().build();
   private final CopyOnWriteArrayList<SakuraZBan.BanEntry> bans = new CopyOnWriteArrayList<>();
   private final CopyOnWriteArrayList<SakuraZBan.MuteEntry> mutes = new CopyOnWriteArrayList<>();
   private final CopyOnWriteArrayList<SakuraZBan.WarningEntry> warnings = new CopyOnWriteArrayList<>();
   private File banFile;
   private File muteFile;
   private File warnFile;
   private long defaultBanSeconds;
   private long defaultMuteSeconds;
   private BukkitTask expiryTask;
   private BanWebhook webhook;

   public SakuraZBan(SakuraZSuite var1) {
      super(var1, "SakuraZBan");
   }

   @Override
   public void onEnable() {
      this.saveDefaultConfig();
      this.loadSettings();
      this.banFile = new File(this.getDataFolder(), "ban-list.yml");
      this.muteFile = new File(this.getDataFolder(), "mute-list.yml");
      this.warnFile = new File(this.getDataFolder(), "warn-list.yml");
      this.ensureResource("ban-list.yml", this.banFile);
      this.ensureResource("mute-list.yml", this.muteFile);
      this.ensureResource("warn-list.yml", this.warnFile);
      File var1 = new File(this.getDataFolder(), "webhook.yml");
      this.ensureResource("webhook.yml", var1);
      this.webhook = new BanWebhook(var1, this.getLogger());
      this.webhook.reload();
      this.loadBanList();
      this.loadMuteList();
      this.loadWarnList();
      this.registerCommands();
      this.getServer().getPluginManager().registerEvents(this, this.suite);
      this.cleanupExpired();
      this.expiryTask = this.getServer().getScheduler().runTaskTimer(this.suite, this::cleanupExpired, 20L, 20L);
   }

   @Override
   public void onDisable() {
      if (this.expiryTask != null) {
         this.expiryTask.cancel();
      }

      this.expiryTask = null;
      if (this.webhook != null) {
         this.webhook.shutdown();
         this.webhook = null;
      }
   }

   private void loadSettings() {
      try {
         this.defaultBanSeconds = BanDuration.parseSeconds(this.getConfig().getString("defaults.ban-duration", "7d"));
         this.defaultMuteSeconds = BanDuration.parseSeconds(this.getConfig().getString("defaults.mute-duration", "1h"));
      } catch (IllegalArgumentException var2) {
         throw new IllegalArgumentException("Invalid SakuraZBan default duration in config.yml", var2);
      }
   }

   @Override
   void reloadModuleConfig() {
      long var1;
      long var3;
      try {
         YamlConfiguration var5 = new YamlConfiguration();
         var5.load(new File(this.getDataFolder(), "config.yml"));
         var1 = BanDuration.parseSeconds(var5.getString("defaults.ban-duration", "7d"));
         var3 = BanDuration.parseSeconds(var5.getString("defaults.mute-duration", "1h"));
      } catch (IOException | InvalidConfigurationException | IllegalArgumentException var6) {
         throw new IllegalStateException("Could not reload SakuraZBan config.yml; the current settings remain active.", var6);
      }

      this.reloadConfig();
      this.webhook.reload();
      this.defaultBanSeconds = var1;
      this.defaultMuteSeconds = var3;
   }

   private void registerCommands() {
      for (String var2 : List.of(
         "sban", "sipban", "sunban", "skick", "stempmute", "stempipmute", "sunmute", "sunmuteip",
         "swarn", "swarncheck", "sbaninfo", "sbanlist", "smutelist", "sakuraban", "stp"
      )) {
         PluginCommand var3 = this.getCommand(var2);
         if (var3 == null) {
            throw new IllegalStateException("Missing command in plugin.yml: " + var2);
         }

         var3.setExecutor(this);
         if (PLAYER_TARGET_COMMANDS.contains(var2)) {
            var3.setTabCompleter(this);
         }
      }
   }

   private void ensureResource(String var1, File var2) {
      if (!var2.exists()) {
         this.saveResource(var1, false);
      }
   }

   private YamlConfiguration loadYaml(File var1, String var2) {
      try {
         YamlConfiguration var3 = new YamlConfiguration();
         var3.load(var1);
         return var3;
      } catch (IOException | InvalidConfigurationException var4) {
         throw new IllegalArgumentException("Could not load " + var1.getName() + " (" + var2 + ")", var4);
      }
   }

   private void loadBanList() {
      this.bans.clear();
      List var1 = this.loadYaml(this.banFile, "bans").getMapList("bans");

      for (int var2 = 0; var2 < var1.size(); var2++) {
         Map var3 = (Map)var1.get(var2);
         String var4 = this.string(var3.get("username"), "");
         String var5 = this.string(var3.get("type"), "player").toLowerCase(Locale.ROOT);
         String var6 = this.string(var3.get("ip"), "");
         if (var4.isBlank() || !var5.equals("player") && !var5.equals("ip")) {
            throw new IllegalArgumentException("Invalid ban-list.yml entry at index " + var2);
         }

         if (var5.equals("ip")) {
            var6 = this.normalizeIpLiteral(var6);
            if (var6 == null) {
               throw new IllegalArgumentException("Invalid IP in ban-list.yml entry " + var2);
            }
         }

         String var7 = this.string(var3.get("expires"), "permanent");
         long var8 = this.longValue(var3.get("expires-at"), this.parseExpiry(var7));
         this.bans
            .add(
               new SakuraZBan.BanEntry(
                  var4,
                  this.string(var3.get("uuid"), ""),
                  this.string(var3.get("ban-id"), this.newBanId()),
                  var5,
                  var6,
                  this.string(var3.get("reason"), this.getConfig().getString("defaults.reason", "No reason specified")),
                  this.string(var3.get("duration"), "permanent"),
                  var8,
                  this.string(var3.get("author"), this.getConfig().getString("labels.console-author", "Console"))
               )
            );
      }
   }

   private void loadMuteList() {
      this.mutes.clear();
      List var1 = this.loadYaml(this.muteFile, "mutes").getMapList("mutes");

      for (int var2 = 0; var2 < var1.size(); var2++) {
         Map var3 = (Map)var1.get(var2);
         String var4 = this.string(var3.get("username"), "");
         if (var4.isBlank()) {
            throw new IllegalArgumentException("Invalid mute-list.yml entry at index " + var2);
         }

         String var5 = this.string(var3.get("expires"), "permanent");
         String type = this.string(var3.get("type"), "player").toLowerCase(Locale.ROOT);
         String ip = this.string(var3.get("ip"), "");
         if (!type.equals("player") && !type.equals("ip")) {
            throw new IllegalArgumentException("Invalid mute type in mute-list.yml entry " + var2);
         }
         if (type.equals("ip")) {
            ip = this.normalizeIpLiteral(ip);
            if (ip == null) {
               throw new IllegalArgumentException("Invalid IP in mute-list.yml entry " + var2);
            }
         }
         this.mutes
            .add(
               new SakuraZBan.MuteEntry(
                  var4,
                  this.string(var3.get("uuid"), ""),
                  type,
                  ip,
                  this.string(var3.get("reason"), this.getConfig().getString("defaults.reason", "No reason specified")),
                  this.string(var3.get("duration"), "permanent"),
                  this.longValue(var3.get("expires-at"), this.parseExpiry(var5)),
                  this.string(var3.get("author"), this.getConfig().getString("labels.console-author", "Console"))
               )
            );
      }
   }

   private void loadWarnList() {
      this.warnings.clear();
      List var1 = this.loadYaml(this.warnFile, "warnings").getMapList("warnings");

      for (int var2 = 0; var2 < var1.size(); var2++) {
         Map var3 = (Map)var1.get(var2);
         String username = this.string(var3.get("username"), "");
         String expires = this.string(var3.get("expires"), "permanent");
         if (username.isBlank()) {
            throw new IllegalArgumentException("Invalid warn-list.yml entry at index " + var2);
         }
         this.warnings.add(new SakuraZBan.WarningEntry(
            username,
            this.string(var3.get("uuid"), ""),
            this.string(var3.get("reason"), this.getConfig().getString("defaults.reason", "No reason specified")),
            this.string(var3.get("duration"), "permanent"),
            this.longValue(var3.get("expires-at"), this.parseExpiry(expires)),
            this.string(var3.get("author"), this.getConfig().getString("labels.console-author", "Console"))
         ));
      }
   }

   private String string(Object var1, String var2) {
      return var1 == null ? var2 : String.valueOf(var1);
   }

   private long longValue(Object var1, long var2) {
      if (var1 instanceof Number var4) {
         return var4.longValue();
      } else {
         if (var1 == null) {
            return var2;
         }

         try {
            return Long.parseLong(String.valueOf(var1));
         } catch (NumberFormatException var5) {
            throw new IllegalArgumentException("Invalid expiry timestamp: " + var1, var5);
         }
      }
   }

   private long parseExpiry(String var1) {
      if (!var1.equalsIgnoreCase("permanent") && !var1.equalsIgnoreCase("never")) {
         try {
            return Instant.parse(var1).toEpochMilli();
         } catch (RuntimeException var3) {
            throw new IllegalArgumentException("Invalid expiry date: " + var1, var3);
         }
      } else {
         return 0L;
      }
   }

   private boolean saveBanList() {
      YamlConfiguration var1 = new YamlConfiguration();
      ArrayList var2 = new ArrayList();

      for (SakuraZBan.BanEntry var4 : this.bans) {
         LinkedHashMap var5 = new LinkedHashMap();
         var5.put("username", var4.username());
         var5.put("ban-id", var4.banId());
         var5.put("type", var4.type());
         if (!var4.uuid().isBlank()) {
            var5.put("uuid", var4.uuid());
         }

         if (var4.type().equals("ip")) {
            var5.put("ip", var4.ip());
         }

         var5.put("reason", var4.reason());
         var5.put("duration", var4.duration());
         var5.put("expires", this.expiryDate(var4.expiresAt()));
         var5.put("expires-at", var4.expiresAt());
         var5.put("author", var4.author());
         var2.add(var5);
      }

      var1.set("bans", var2);

      try {
         var1.save(this.banFile);
         return true;
      } catch (IOException var6) {
         this.getLogger().log(Level.SEVERE, "Could not save ban-list.yml", var6);
         return false;
      }
   }

   private boolean saveMuteList() {
      YamlConfiguration var1 = new YamlConfiguration();
      ArrayList var2 = new ArrayList();

      for (SakuraZBan.MuteEntry var4 : this.mutes) {
         LinkedHashMap var5 = new LinkedHashMap();
         var5.put("username", var4.username());
         var5.put("type", var4.type());
         if (!var4.uuid().isBlank()) {
            var5.put("uuid", var4.uuid());
         }
         if (var4.type().equals("ip")) {
            var5.put("ip", var4.ip());
         }

         var5.put("reason", var4.reason());
         var5.put("duration", var4.duration());
         var5.put("expires", this.expiryDate(var4.expiresAt()));
         var5.put("expires-at", var4.expiresAt());
         var5.put("author", var4.author());
         var2.add(var5);
      }

      var1.set("mutes", var2);

      try {
         var1.save(this.muteFile);
         return true;
      } catch (IOException var6) {
         this.getLogger().log(Level.SEVERE, "Could not save mute-list.yml", var6);
         return false;
      }
   }

   private boolean saveWarnList() {
      YamlConfiguration config = new YamlConfiguration();
      ArrayList<Map<String, Object>> entries = new ArrayList<>();

      for (SakuraZBan.WarningEntry warning : this.warnings) {
         LinkedHashMap<String, Object> entry = new LinkedHashMap<>();
         entry.put("username", warning.username());
         if (!warning.uuid().isBlank()) {
            entry.put("uuid", warning.uuid());
         }
         entry.put("reason", warning.reason());
         entry.put("duration", warning.duration());
         entry.put("expires", this.expiryDate(warning.expiresAt()));
         entry.put("expires-at", warning.expiresAt());
         entry.put("author", warning.author());
         entries.add(entry);
      }

      config.set("warnings", entries);
      try {
         config.save(this.warnFile);
         return true;
      } catch (IOException exception) {
         this.getLogger().log(Level.SEVERE, "Could not save warn-list.yml", exception);
         return false;
      }
   }

   private String expiryDate(long var1) {
      return var1 == 0L ? "permanent" : Instant.ofEpochMilli(var1).toString();
   }

   private void cleanupExpired() {
      long var1 = System.currentTimeMillis();
      List var3 = this.bans.stream().filter(var3x -> this.expired(var3x.expiresAt(), var1)).toList();
      if (!var3.isEmpty()) {
         this.bans.removeAll(var3);
         if (!this.saveBanList()) {
            this.bans.addAll(var3);
            this.getLogger().severe("Expired bans remain in memory because saving failed.");
         }
      }

      List var4 = this.mutes.stream().filter(var3x -> this.expired(var3x.expiresAt(), var1)).toList();
      if (!var4.isEmpty()) {
         this.mutes.removeAll(var4);
         if (!this.saveMuteList()) {
            this.mutes.addAll(var4);
            this.getLogger().severe("Expired mutes remain in memory because saving failed.");
         }
      }

      List<SakuraZBan.WarningEntry> expiredWarnings =
         this.warnings.stream().filter(warning -> this.expired(warning.expiresAt(), var1)).toList();
      if (!expiredWarnings.isEmpty()) {
         this.warnings.removeAll(expiredWarnings);
         if (!this.saveWarnList()) {
            this.warnings.addAll(expiredWarnings);
            this.getLogger().severe("Expired warnings remain in memory because saving failed.");
         }
      }
   }

   private boolean expired(long var1, long var3) {
      return var1 != 0L && var1 <= var3;
   }

   static String commandPermission(String var0) {
      return switch (var0.toLowerCase(Locale.ROOT)) {
         case "sban", "sipban", "sunban" -> "staff.ban";
         case "skick" -> "staff.kick";
         case "stempmute", "stempipmute", "sunmute", "sunmuteip" -> "staff.mute";
         case "swarn", "swarncheck" -> "staff.warn";
         case "stp" -> "staff.stp";
         default -> "sakurazban.admin";
      };
   }

   @Override
   public List<String> onTabComplete(CommandSender var1, Command var2, String var3, String[] var4) {
      String var5 = var2.getName().toLowerCase(Locale.ROOT);
      if (PLAYER_TARGET_COMMANDS.contains(var5) && (var1.hasPermission("sakurazban.admin") || var1.hasPermission(commandPermission(var5)))) {
         String var6 = var4[var4.length - 1].toLowerCase(Locale.ROOT);
         if (var4.length == 1) {
            return this.getServer()
               .getOnlinePlayers()
               .stream()
               .<String>map(Player::getName)
               .filter(var1x -> var1x.toLowerCase(Locale.ROOT).startsWith(var6))
               .sorted(String.CASE_INSENSITIVE_ORDER)
               .toList();
         } else if (var4.length == 2 && var5.equals("stp")) {
            return "you".startsWith(var6) ? List.of("you") : List.of();
         } else if (var4.length == 2 && DURATION_COMMANDS.contains(var5)) {
            List<String> durations = var5.equals("swarn") ? List.of("1m", "1h", "1d") : List.of("1h", "1d", "permanent");
            return durations.stream().filter(value -> value.startsWith(var6)).toList();
         } else {
            return List.of();
         }
      } else {
         return List.of();
      }
   }

   @Override
   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      String var5 = commandPermission(var2.getName());
      if (!var1.hasPermission("sakurazban.admin") && !var1.hasPermission(var5)) {
         this.send(var1, "no-permission");
         return true;
      }

      return switch (var2.getName().toLowerCase(Locale.ROOT)) {
         case "sakuraban" -> this.adminCommand(var1, var4);
         case "sban" -> this.ban(var1, var4, false);
         case "sipban" -> this.ban(var1, var4, true);
         case "sunban" -> this.unban(var1, var4);
         case "skick" -> this.kick(var1, var4);
         case "stempmute" -> this.mute(var1, var4);
         case "stempipmute" -> this.ipMute(var1, var4);
         case "sunmute" -> this.unmute(var1, var4);
         case "sunmuteip" -> this.unmuteIp(var1, var4);
         case "swarn" -> this.warn(var1, var4);
         case "swarncheck" -> this.warnCheck(var1, var4);
         case "stp" -> this.staffTeleport(var1, var4);
         case "sbaninfo" -> this.banInfo(var1, var4);
         case "sbanlist" -> this.banList(var1, var4);
         case "smutelist" -> this.muteList(var1, var4);
         default -> true;
      };
   }

   private boolean adminCommand(CommandSender var1, String[] var2) {
      if (var2.length <= 0 || !var2[0].equalsIgnoreCase("detector-punish")) {
         this.send(var1, "usage-root");
         return true;
      } else if (!(var1 instanceof ConsoleCommandSender)) {
         this.send(var1, "no-permission");
         return true;
      } else {
         return this.detectorPunish(var1, var2);
      }
   }

   private boolean detectorPunish(CommandSender var1, String[] var2) {
      if (var2.length < 3) {
         this.getLogger().warning("Rejected incomplete CheatDetector punishment command.");
         return true;
      }

      int var3;
      try {
         var3 = Integer.parseInt(var2[2]);
      } catch (NumberFormatException var6) {
         this.getLogger().warning("Rejected CheatDetector punishment with an invalid strike count.");
         return true;
      }

      if (var3 < 1) {
         this.getLogger().warning("Rejected CheatDetector punishment with a non-positive strike count.");
         return true;
      } else {
         String var4 = this.getConfig().getString("defaults.detector-reason", "Cheating");
         String var5 = this.getConfig().getString("labels.console-author", "Console");
         return var3 == 1 ? this.kick(var1, new String[]{var2[1], var4}, var5) : this.ban(var1, new String[]{var2[1], "permanent", var4}, false, var5);
      }
   }

   private boolean ban(CommandSender var1, String[] var2, boolean var3) {
      return this.ban(var1, var2, var3, var1.getName());
   }

   private boolean ban(CommandSender var1, String[] var2, boolean var3, String var4) {
      if (var2.length < 1) {
         this.send(var1, var3 ? "usage-ipban" : "usage-ban");
         return true;
      }

      if (var2.length < 3) {
         this.send(var1, var3 ? "usage-ipban" : "usage-ban");
         return true;
      }

      String var5 = var2[0];

      SakuraZBan.ParsedPunishment var6;
      try {
         SakuraZBan.TimedPunishmentArguments var7 = parseTimedPunishmentArguments(var2);
         var6 = this.createPunishment(var7.reason(), var7.durationSeconds());
      } catch (IllegalArgumentException | ArithmeticException var14) {
         this.send(var1, "invalid-duration");
         return true;
      }

      Player var15 = this.findOnline(var5);
      String var10 = "";
      String var8;
      String var9;
      if (var3) {
         if (var15 == null) {
            this.send(var1, "ip-target-online", "player", var5);
            return true;
         }

         InetSocketAddress var11 = var15.getAddress();
         if (var11 == null || var11.getAddress() == null) {
            this.send(var1, "ip-unavailable", "player", var5);
            return true;
         }

         var10 = var11.getAddress().getHostAddress().toLowerCase(Locale.ROOT);
         var8 = var15.getName();
         var9 = var15.getUniqueId().toString();
      } else {
         OfflinePlayer var16 = var15 == null ? Bukkit.getOfflinePlayerIfCached(var5) : var15;
         if (var15 == null && var16 == null) {
            var8 = var5;
            var9 = "";
         } else {
            var8 = var15 != null ? var15.getName() : Objects.requireNonNullElse(var16.getName(), var5);
            var9 = (var15 != null ? var15.getUniqueId() : var16.getUniqueId()).toString();
         }
      }

      String var17 = var3 ? "ip" : "player";
      SakuraZBan.BanEntry var12 = new SakuraZBan.BanEntry(var8, var9, this.newBanId(), var17, var10, var6.reason(), var6.duration(), var6.expiresAt(), var4);
      ArrayList var13 = new ArrayList<>(this.bans);
      this.bans.removeIf(var2x -> this.sameBanTarget(var2x, var12));
      this.bans.add(0, var12);
      if (!this.saveBanList()) {
         this.bans.clear();
         this.bans.addAll(var13);
         this.send(var1, "save-failed");
         return true;
      }

      if (var15 != null) {
         var15.kick(this.banScreen(var12));
      }

      this.broadcastBan(var15, var12);
      this.webhook.send(
         var3 ? "ip-banned" : "banned",
         this.values(
            "player",
            var12.username(),
            "uuid",
            var12.uuid(),
            "ip",
            var12.ip(),
            "reason",
            var12.reason(),
            "duration",
            var12.duration(),
            "expires",
            this.expiryDate(var12.expiresAt()),
            "actor",
            var12.author(),
            "ban_id",
            var12.banId(),
            "type",
            var12.type()
         )
      );
      if (!(var1 instanceof Player) || var1.equals(var15)) {
         this.send(var1, var3 ? "ip-ban-success" : "ban-success", this.banTokens(var12));
      }

      return true;
   }

   private void broadcastBan(Player var1, SakuraZBan.BanEntry var2) {
      String var3 = var2.type().equals("ip") ? "ip-ban-broadcast" : "ban-broadcast";
      this.broadcastToOthers(var1, var3, this.banTokens(var2));
   }

   private void broadcastMute(Player var1, SakuraZBan.MuteEntry var2) {
      this.broadcastToOthers(var1, "mute-broadcast", this.muteTokens(var2));
   }

   private void broadcastToOthers(Player var1, String var2, Map<String, String> var3) {
      Component var4 = this.renderMessage(this.messageTemplate(var2), var3);

      for (Player var6 : this.getServer().getOnlinePlayers()) {
         if (!var6.equals(var1)) {
            var6.sendMessage(var4);
         }
      }
   }

   private boolean sameBanTarget(SakuraZBan.BanEntry var1, SakuraZBan.BanEntry var2) {
      if (var1.type().equals("ip") != var2.type().equals("ip")) {
         return false;
      } else {
         return var2.type().equals("ip") ? var1.ip().equals(var2.ip()) : this.matchesIdentity(var1.username(), var1.uuid(), var2.username(), var2.uuid());
      }
   }

   private boolean unban(CommandSender var1, String[] var2) {
      if (var2.length < 1) {
         this.send(var1, "usage-unban");
         return true;
      }

      String var3 = var2[0];
      String var4 = var2.length > 1
         ? String.join(" ", Arrays.copyOfRange(var2, 1, var2.length))
         : this.getConfig().getString("defaults.empty-action-reason", "No extra reason provided");
      String var5 = this.normalizeIpLiteral(var3);
      boolean var6 = this.looksLikeIp(var3);
      if (var6 && var5 == null) {
         this.send(var1, "invalid-ip", "target", var3);
         return true;
      }

      String var7 = var5 == null ? this.knownUuid(var3) : "";
      ArrayList<SakuraZBan.BanEntry> var8 = new ArrayList<>();

      for (SakuraZBan.BanEntry var10 : this.bans) {
         boolean var11 = var5 != null ? var10.type().equals("ip") && var10.ip().equals(var5) : this.matchesIdentity(var10.username(), var10.uuid(), var3, var7);
         if (var11) {
            var8.add(var10);
         }
      }

      if (var8.isEmpty()) {
         this.send(var1, "unban-not-found", "target", var3);
         return true;
      } else {
         this.bans.removeAll(var8);
         if (!this.saveBanList()) {
            this.bans.addAll(var8);
            this.send(var1, "save-failed");
            return true;
         } else {
            this.send(var1, "unban-success", "target", var3, "reason", var4);
            for (SakuraZBan.BanEntry var10 : var8) {
               this.webhook.send(
                  "unban",
                  this.values(
                     "target",
                     var3,
                     "player",
                     var10.username(),
                     "ip",
                     var10.ip(),
                     "type",
                     var10.type(),
                     "actor",
                     var1.getName(),
                     "reason",
                     var4,
                     "duration",
                     var10.duration(),
                     "ban_id",
                     var10.banId()
                  )
               );
            }

            return true;
         }
      }
   }

   private boolean kick(CommandSender var1, String[] var2) {
      return this.kick(var1, var2, var1.getName());
   }

   private boolean kick(CommandSender var1, String[] var2, String var3) {
      if (var2.length < 1) {
         this.send(var1, "usage-kick");
         return true;
      } else {
         Player var4 = this.findOnline(var2[0]);
         if (var4 == null) {
            this.send(var1, "player-not-found", "player", var2[0]);
            return true;
         } else {
            String var5 = var2.length > 1 ? String.join(" ", Arrays.copyOfRange(var2, 1, var2.length)) : this.defaultReason();
            Map var6 = this.values("player", var4.getName(), "username", var4.getName(), "reason", var5, "banned_by", var3, "user", var3);
            var4.kick(this.renderLines("kick-screen", var6));
            this.webhook.send("kick", this.values("player", var4.getName(), "reason", var5, "actor", var3));
            this.send(var1, "kick-success", "player", var4.getName(), "reason", var5);
            return true;
         }
      }
   }

   private boolean staffTeleport(CommandSender var1, String[] var2) {
      if (var2.length < 1 || var2.length > 2 || var2.length == 2 && !var2[1].equalsIgnoreCase("you")) {
         this.send(var1, "usage-stp");
         return true;
      } else if (!(var1 instanceof Player var3)) {
         this.send(var1, "stp-player-only");
         return true;
      } else {
         Player var4 = this.findOnline(var2[0]);
         if (var4 == null) {
            this.send(var1, "player-not-found", "player", var2[0]);
            return true;
         } else {
            boolean var5 = var2.length == 2;
            Player var6 = var5 ? var4 : var3;
            Player var7 = var5 ? var3 : var4;
            String var8 = var5 ? var4.getName() : var7.getName();
            var6.teleportAsync(
               var7.getLocation(), org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.PLUGIN
            ).whenComplete((var9, varError) -> {
               if (!this.isEnabled()) {
                  return;
               }

               this.getServer().getScheduler().runTask(this.suite, () -> {
                  if (varError != null) {
                     this.getLogger().log(Level.WARNING, "Could not complete staff teleport for " + var3.getName() + ".", varError);
                  }

                  if (varError != null || !Boolean.TRUE.equals(var9)) {
                     this.send(var1, var5 ? "stp-bring-failed" : "stp-failed", "player", var8);
                     return;
                  }

                  this.webhook.send(var5 ? "stp-bring" : "stp", this.values("actor", var3.getName(), "target", var8));
                  String var10 = var5 ? "stp-broadcast-bring" : "stp-broadcast-to";
                  Map<String, String> var11 = this.values("staff", var3.getName(), "player", var8);
                  this.getServer().getOnlinePlayers().stream()
                     .filter(var12 -> var12.hasPermission("staff.stp"))
                     .forEach(var12 -> this.send(var12, var10, var11));
               });
            });
            return true;
         }
      }
   }

   private boolean mute(CommandSender var1, String[] var2) {
      if (var2.length < 1) {
         this.send(var1, "usage-mute");
         return true;
      }

      String var3 = var2[0];

      SakuraZBan.ParsedPunishment var4;
      try {
         if (var2.length > 1 && BanDuration.looksLikeDuration(var2[1])) {
            if (var2.length < 3) {
               this.send(var1, "usage-mute");
               return true;
            }

            SakuraZBan.TimedPunishmentArguments var5 = parseTimedPunishmentArguments(var2);
            var4 = this.createPunishment(var5.reason(), var5.durationSeconds());
         } else {
            var4 = this.parsePunishment(var2, 1, this.defaultMuteSeconds);
         }
      } catch (IllegalArgumentException | ArithmeticException var11) {
         this.send(var1, "invalid-duration");
         return true;
      }

      Player var12 = this.findOnline(var3);
      OfflinePlayer var6 = var12 == null ? Bukkit.getOfflinePlayerIfCached(var3) : var12;
      String var7 = var12 != null ? var12.getName() : (var6 != null ? Objects.requireNonNullElse(var6.getName(), var3) : var3);
      String var8 = var12 != null ? var12.getUniqueId().toString() : (var6 != null ? var6.getUniqueId().toString() : "");
      SakuraZBan.MuteEntry var9 = new SakuraZBan.MuteEntry(var7, var8, "player", "", var4.reason(), var4.duration(), var4.expiresAt(), var1.getName());
      ArrayList var10 = new ArrayList<>(this.mutes);
      this.mutes.removeIf(var3x -> var3x.type().equals("player") && this.matchesIdentity(var3x.username(), var3x.uuid(), var7, var8));
      this.mutes.add(0, var9);
      if (!this.saveMuteList()) {
         this.mutes.clear();
         this.mutes.addAll(var10);
         this.send(var1, "save-failed");
         return true;
      }

      if (var12 != null) {
         var12.sendMessage(this.renderMessage(this.messageTemplate("muted-notice"), this.muteTokens(var9)));
      }

      this.broadcastMute(var12, var9);
      this.webhook.send(
         "mute",
         this.values(
            "player",
            var9.username(),
            "uuid",
            var9.uuid(),
            "reason",
            var9.reason(),
            "duration",
            var9.duration(),
            "expires",
            this.expiryDate(var9.expiresAt()),
            "actor",
            var9.author()
         )
      );
      if (!(var1 instanceof Player) || var1.equals(var12)) {
         this.send(var1, "mute-success", this.muteTokens(var9));
      }

      return true;
   }

   private boolean ipMute(CommandSender sender, String[] args) {
      if (args.length < 3) {
         this.send(sender, "usage-ipmute");
         return true;
      }

      Player target = this.findOnline(args[0]);
      if (target == null) {
         this.send(sender, "ip-target-online", "player", args[0]);
         return true;
      }
      InetSocketAddress address = target.getAddress();
      if (address == null || address.getAddress() == null) {
         this.send(sender, "ip-unavailable", "player", target.getName());
         return true;
      }

      SakuraZBan.ParsedPunishment punishment;
      try {
         SakuraZBan.TimedPunishmentArguments parsed = parseTimedPunishmentArguments(args);
         punishment = this.createPunishment(parsed.reason(), parsed.durationSeconds());
      } catch (IllegalArgumentException | ArithmeticException exception) {
         this.send(sender, "invalid-duration");
         return true;
      }

      String ip = address.getAddress().getHostAddress().toLowerCase(Locale.ROOT);
      SakuraZBan.MuteEntry mute = new SakuraZBan.MuteEntry(
         target.getName(), target.getUniqueId().toString(), "ip", ip, punishment.reason(),
         punishment.duration(), punishment.expiresAt(), sender.getName()
      );
      ArrayList<SakuraZBan.MuteEntry> previous = new ArrayList<>(this.mutes);
      this.mutes.removeIf(entry -> entry.type().equals("ip") && entry.ip().equals(ip));
      this.mutes.add(0, mute);
      if (!this.saveMuteList()) {
         this.mutes.clear();
         this.mutes.addAll(previous);
         this.send(sender, "save-failed");
         return true;
      }

      this.broadcastMute(target, mute);
      this.webhook.send("mute", this.values(
         "player", mute.username(), "uuid", mute.uuid(), "ip", mute.ip(), "type", "ip",
         "reason", mute.reason(), "duration", mute.duration(), "expires", this.expiryDate(mute.expiresAt()),
         "actor", mute.author()
      ));
      this.send(sender, "ip-mute-success", this.muteTokens(mute));
      return true;
   }

   private boolean unmute(CommandSender var1, String[] var2) {
      if (var2.length < 1) {
         this.send(var1, "usage-unmute");
         return true;
      }

      String var3 = var2[0];
      String var4 = var2.length > 1
         ? String.join(" ", Arrays.copyOfRange(var2, 1, var2.length))
         : this.getConfig().getString("defaults.empty-action-reason", "No extra reason provided");
      String var5 = this.knownUuid(var3);
      List<SakuraZBan.MuteEntry> var6 = this.mutes.stream()
         .filter(var3x -> var3x.type().equals("player") && this.matchesIdentity(var3x.username(), var3x.uuid(), var3, var5))
         .toList();
      if (var6.isEmpty()) {
         this.send(var1, "unmute-not-found", "target", var3);
         return true;
      }

      this.mutes.removeAll(var6);
      if (!this.saveMuteList()) {
         this.mutes.addAll(var6);
         this.send(var1, "save-failed");
         return true;
      }

      Player var7 = this.findOnline(var3);
      if (var7 != null) {
         var7.sendMessage(this.renderMessage(this.messageTemplate("unmuted-notice"), Map.of("player", var7.getName())));
      }

      for (SakuraZBan.MuteEntry var9 : var6) {
         this.webhook.send(
            "unmute",
            this.values(
               "target",
               var3,
               "player",
               var9.username(),
               "actor",
               var1.getName(),
               "reason",
               var4,
               "duration",
               var9.duration(),
               "expires",
               this.expiryDate(var9.expiresAt())
            )
         );
      }

      this.send(var1, "unmute-success", "target", var3, "reason", var4);
      return true;
   }

   private boolean unmuteIp(CommandSender sender, String[] args) {
      if (args.length < 1) {
         this.send(sender, "usage-unmuteip");
         return true;
      }

      String target = args[0];
      String reason = args.length > 1
         ? String.join(" ", Arrays.copyOfRange(args, 1, args.length))
         : this.getConfig().getString("defaults.empty-action-reason", "No extra reason provided");
      String normalizedIp = this.normalizeIpLiteral(target);
      if (this.looksLikeIp(target) && normalizedIp == null) {
         this.send(sender, "invalid-ip", "target", target);
         return true;
      }
      String uuid = normalizedIp == null ? this.knownUuid(target) : "";
      List<SakuraZBan.MuteEntry> matches = this.mutes.stream()
         .filter(entry -> entry.type().equals("ip") && (normalizedIp != null
            ? entry.ip().equals(normalizedIp)
            : this.matchesIdentity(entry.username(), entry.uuid(), target, uuid)))
         .toList();
      if (matches.isEmpty()) {
         this.send(sender, "unmuteip-not-found", "target", target);
         return true;
      }

      this.mutes.removeAll(matches);
      if (!this.saveMuteList()) {
         this.mutes.addAll(matches);
         this.send(sender, "save-failed");
         return true;
      }
      this.send(sender, "unmuteip-success", "target", target, "reason", reason);
      for (SakuraZBan.MuteEntry mute : matches) {
         this.webhook.send("unmute", this.values(
            "target", target, "player", mute.username(), "ip", mute.ip(), "type", "ip",
            "actor", sender.getName(), "reason", reason, "duration", mute.duration(),
            "expires", this.expiryDate(mute.expiresAt())
         ));
      }
      return true;
   }

   private boolean warn(CommandSender sender, String[] args) {
      if (args.length < 3) {
         this.send(sender, "usage-warn");
         return true;
      }

      long durationSeconds;
      String reason = String.join(" ", Arrays.copyOfRange(args, 2, args.length)).strip();
      try {
         durationSeconds = BanDuration.parseSeconds(args[1]);
         if (durationSeconds <= 0L) {
            throw new IllegalArgumentException("Warnings must expire after a finite duration.");
         }
      } catch (IllegalArgumentException | ArithmeticException exception) {
         this.send(sender, "invalid-duration");
         return true;
      }
      if (reason.isBlank()) {
         this.send(sender, "usage-warn");
         return true;
      }

      Player online = this.findOnline(args[0]);
      OfflinePlayer cached = online == null ? Bukkit.getOfflinePlayerIfCached(args[0]) : online;
      String username = online != null ? online.getName()
         : cached != null ? Objects.requireNonNullElse(cached.getName(), args[0]) : args[0];
      String uuid = online != null ? online.getUniqueId().toString()
         : cached != null ? cached.getUniqueId().toString() : "";
      SakuraZBan.ParsedPunishment punishment;
      try {
         punishment = this.createPunishment(reason, durationSeconds);
      } catch (ArithmeticException exception) {
         this.send(sender, "invalid-duration");
         return true;
      }

      SakuraZBan.WarningEntry warning = new SakuraZBan.WarningEntry(
         username, uuid, reason, punishment.duration(), punishment.expiresAt(), sender.getName()
      );
      this.warnings.add(0, warning);
      if (!this.saveWarnList()) {
         this.warnings.remove(warning);
         this.send(sender, "save-failed");
         return true;
      }
      this.send(sender, "warn-success", "player", username, "duration", warning.duration(), "reason", reason);
      return true;
   }

   private boolean warnCheck(CommandSender sender, String[] args) {
      if (args.length != 1) {
         this.send(sender, "usage-warncheck");
         return true;
      }
      this.cleanupExpired();

      String target = args[0];
      Player online = this.findOnline(target);
      OfflinePlayer cached = online == null ? Bukkit.getOfflinePlayerIfCached(target) : online;
      String uuid = online != null ? online.getUniqueId().toString()
         : cached != null ? cached.getUniqueId().toString() : "";
      String displayName = online != null ? online.getName()
         : cached != null ? Objects.requireNonNullElse(cached.getName(), target) : target;
      List<SakuraZBan.WarningEntry> matches = this.warnings.stream()
         .filter(warning -> this.matchesIdentity(warning.username(), warning.uuid(), target, uuid))
         .toList();
      if (!matches.isEmpty()) {
         displayName = matches.get(0).username();
      }

      this.send(sender, "warn-check-blank");
      this.send(sender, "warn-check-separator");
      this.send(sender, "warn-check-header", "player", displayName);
      this.send(sender, "warn-check-separator");
      if (matches.isEmpty()) {
         this.send(sender, "warn-check-empty");
      } else {
         for (int index = 0; index < matches.size(); index++) {
            this.send(sender, "warn-check-entry",
               "number", Integer.toString(index + 1), "reason", matches.get(index).reason());
         }
      }
      this.send(sender, "warn-check-separator");
      this.send(sender, "warn-check-blank");
      return true;
   }

   private boolean banList(CommandSender var1, String[] var2) {
      if (var2.length != 0) {
         this.send(var1, "usage-banlist");
         return true;
      } else {
         this.cleanupExpired();
         List<SakuraZBan.BanEntry> var3 = this.bans.stream().filter(var1x -> !this.expired(var1x.expiresAt(), System.currentTimeMillis())).toList();
         if (var3.isEmpty()) {
            this.send(var1, "ban-list-empty");
            return true;
         } else {
            this.send(var1, "ban-list-header", "count", Integer.toString(var3.size()));
            var3.stream()
               .sorted(Comparator.comparingLong(var0 -> var0.expiresAt() == 0L ? Long.MAX_VALUE : var0.expiresAt()))
               .forEach(var2x -> var1.sendMessage(this.renderMessage(this.messageTemplate("ban-list-entry"), this.banTokens(var2x))));
            return true;
         }
      }
   }

   private boolean banInfo(CommandSender var1, String[] var2) {
      if (var2.length != 1) {
         this.send(var1, "usage-baninfo");
         return true;
      }

      String var3 = var2[0];
      Player var4 = this.findOnline(var3);
      OfflinePlayer var5 = var4 == null ? Bukkit.getOfflinePlayerIfCached(var3) : var4;
      String var6 = var4 != null ? var4.getUniqueId().toString() : (var5 == null ? "" : var5.getUniqueId().toString());
      long var7 = System.currentTimeMillis();
      SakuraZBan.BanEntry var9 = this.bans
         .stream()
         .filter(var5x -> !this.expired(var5x.expiresAt(), var7) && this.matchesIdentity(var5x.username(), var5x.uuid(), var3, var6))
         .sorted(Comparator.comparingInt(var0 -> var0.type().equals("player") ? 0 : 1))
         .findFirst()
         .orElse(null);
      if (var5 == null && var9 == null) {
         this.send(var1, "target-not-found", "player", var3);
         return true;
      }

      this.sendInfoLine(
         var1,
         "player-info-status",
         this.values("status", this.getConfig().getString(var4 == null ? "labels.offline" : "labels.online", var4 == null ? "Offline" : "Online"))
      );
      String var10 = var4 != null
         ? this.getConfig().getString("labels.online-now", "Online now")
         : (var5 == null ? this.getConfig().getString("labels.never", "Never") : this.formatLastSeen(var5.getLastPlayed()));
      this.sendInfoLine(var1, "player-info-last-seen", this.values("last_seen", var10));
      this.sendInfoLine(
         var1, "player-info-banned", this.values("banned", this.getConfig().getString(var9 == null ? "labels.no" : "labels.yes", var9 == null ? "No" : "Yes"))
      );
      if (var9 != null) {
         this.sendInfoLine(var1, "player-info-reason", this.values("reason", var9.reason()));
         this.sendInfoLine(var1, "player-info-expires", this.values("expires", this.timeLeft(var9.expiresAt())));
      }

      return true;
   }

   private String formatLastSeen(long var1) {
      if (var1 <= 0L) {
         return this.getConfig().getString("labels.never", "Never");
      }

      long var3 = Math.max(0L, (System.currentTimeMillis() - var1) / 1000L);
      return var3 == 0L
         ? this.getConfig().getString("labels.just-now", "Just now")
         : this.formatDuration(var3) + " " + this.getConfig().getString("labels.ago", "ago");
   }

   private void sendInfoLine(CommandSender var1, String var2, Map<String, String> var3) {
      var1.sendMessage(this.renderMessage(this.messageTemplate(var2), var3));
   }

   private boolean muteList(CommandSender var1, String[] var2) {
      if (var2.length != 0) {
         this.send(var1, "usage-mutelist");
         return true;
      } else {
         this.cleanupExpired();
         List<SakuraZBan.MuteEntry> var3 = this.mutes.stream().filter(var1x -> !this.expired(var1x.expiresAt(), System.currentTimeMillis())).toList();
         if (var3.isEmpty()) {
            this.send(var1, "mute-list-empty");
            return true;
         } else {
            this.send(var1, "mute-list-header", "count", Integer.toString(var3.size()));
            var3.stream()
               .sorted(Comparator.comparingLong(var0 -> var0.expiresAt() == 0L ? Long.MAX_VALUE : var0.expiresAt()))
               .forEach(var2x -> var1.sendMessage(this.renderMessage(this.messageTemplate("mute-list-entry"), this.muteTokens(var2x))));
            return true;
         }
      }
   }

   private SakuraZBan.ParsedPunishment parsePunishment(String[] var1, int var2, long var3) {
      int var5 = var1.length;
      long var6 = var3;
      if (var5 > var2 && BanDuration.looksLikeDuration(var1[var5 - 1])) {
         var6 = BanDuration.parseSeconds(var1[var5 - 1]);
         var5--;
      }

      String var8 = var5 > var2 ? String.join(" ", Arrays.copyOfRange(var1, var2, var5)) : this.defaultReason();
      if (var8.isBlank()) {
         var8 = this.defaultReason();
      }

      return this.createPunishment(var8, var6);
   }

   static SakuraZBan.TimedPunishmentArguments parseTimedPunishmentArguments(String[] var0) {
      if (var0.length < 3) {
         throw new IllegalArgumentException("Expected player, duration, and reason.");
      } else {
         long var1 = BanDuration.parseSeconds(var0[1]);
         String var3 = String.join(" ", Arrays.copyOfRange(var0, 2, var0.length)).strip();
         if (var3.isBlank()) {
            throw new IllegalArgumentException("Ban reason cannot be empty.");
         } else {
            return new SakuraZBan.TimedPunishmentArguments(var1, var3);
         }
      }
   }

   private SakuraZBan.ParsedPunishment createPunishment(String var1, long var2) {
      long var4 = var2 == 0L ? 0L : Math.addExact(System.currentTimeMillis(), Math.multiplyExact(var2, 1000L));
      String var6 = var2 == 0L ? this.getConfig().getString("time.permanent", "Permanent") : this.formatDuration(var2);
      return new SakuraZBan.ParsedPunishment(var1, var6, var4);
   }

   private String defaultReason() {
      return this.getConfig().getString("defaults.reason", "No reason specified");
   }

   private Component banScreen(SakuraZBan.BanEntry var1) {
      String var2 = var1.expiresAt() == 0L ? "ban-screen.permanent" : "ban-screen.temporary";
      return this.renderLines(var2, this.banTokens(var1));
   }

   private Map<String, String> banTokens(SakuraZBan.BanEntry var1) {
      return this.values(
         "player",
         var1.username(),
         "username",
         var1.username(),
         "player_reason",
         var1.reason(),
         "reason",
         var1.reason(),
         "banned_by",
         var1.author(),
         "user",
         var1.author(),
         "ban_id",
         var1.banId(),
         "player_ban_id",
         var1.banId(),
         "duration",
         var1.duration(),
         "time_left",
         this.timeLeft(var1.expiresAt()),
         "expires_in",
         this.timeLeft(var1.expiresAt()),
         "expires",
         this.expiryDate(var1.expiresAt()),
         "appeal_url",
         this.getConfig().getString("defaults.appeal-url", ""),
         "ban_type",
         this.getConfig().getString(var1.type().equals("ip") ? "labels.ban-type-ip" : "labels.ban-type-player", var1.type().equals("ip") ? "IP" : "Player")
      );
   }

   private Map<String, String> muteTokens(SakuraZBan.MuteEntry var1) {
      return this.values(
         "player",
         var1.username(),
         "username",
         var1.username(),
         "reason",
         var1.reason(),
         "banned_by",
         var1.author(),
         "user",
         var1.author(),
         "duration",
         var1.duration(),
         "time_left",
         this.timeLeft(var1.expiresAt()),
         "expires_in",
         this.timeLeft(var1.expiresAt()),
         "expires",
         this.expiryDate(var1.expiresAt()),
         "mute_type",
         this.getConfig().getString(var1.type().equals("ip") ? "labels.ban-type-ip" : "labels.ban-type-player",
            var1.type().equals("ip") ? "IP" : "Player")
      );
   }

   private String timeLeft(long var1) {
      if (var1 == 0L) {
         return this.getConfig().getString("time.permanent", "Permanent");
      }

      long var3 = Math.max(0L, var1 - System.currentTimeMillis());
      long var5 = var3 / 1000L + (var3 % 1000L == 0L ? 0 : 1);
      return this.formatDuration(var5);
   }

   private String formatDuration(long var1) {
      if (var1 <= 0L) {
         return this.getConfig().getString("time.less-than-a-second", "less than a second");
      }

      long var3 = var1 / 86400L;
      var1 %= 86400L;
      long var5 = var1 / 3600L;
      var1 %= 3600L;
      long var7 = var1 / 60L;
      var1 %= 60L;
      ArrayList var9 = new ArrayList();
      this.addTimePart(var9, var3, "day");
      this.addTimePart(var9, var5, "hour");
      this.addTimePart(var9, var7, "minute");
      this.addTimePart(var9, var1, "second");
      return String.join(" ", var9);
   }

   private void addTimePart(List<String> var1, long var2, String var4) {
      if (var2 != 0L) {
         String var5 = var2 == 1L ? var4 : var4 + "s";
         var1.add(var2 + " " + this.getConfig().getString("time." + var5, var5));
      }
   }

   private Component renderLines(String var1, Map<String, String> var2) {
      List var3 = this.getConfig().getStringList(var1);
      return (Component)(var3.isEmpty() ? Component.empty() : this.renderMessage(String.join("\n", var3), var2));
   }

   private Component renderMessage(String var1, Map<String, String> var2) {
      String var3 = var1 == null ? "" : var1;
      LinkedHashMap<String, String> var4 = new LinkedHashMap<>();
      var4.put("prefix", this.getConfig().getString("messages.prefix", ""));
      var4.putAll(var2);

      for (Entry<String, String> var6 : var4.entrySet()) {
         var3 = var3.replace("%" + var6.getKey() + "%", var6.getValue() == null ? "" : var6.getValue());
      }

      return this.serializer.deserialize(var3);
   }

   private String messageTemplate(String var1) {
      return this.getConfig().getString("messages." + var1, this.getConfig().getString("messages.missing", "&cMissing message: {key}").replace("{key}", var1));
   }

   private void send(CommandSender var1, String var2, String... var3) {
      var1.sendMessage(this.renderMessage(this.messageTemplate(var2), this.values(var3)));
   }

   private void send(CommandSender var1, String var2, Map<String, String> var3) {
      var1.sendMessage(this.renderMessage(this.messageTemplate(var2), var3));
   }

   private Map<String, String> values(String... var1) {
      if (var1.length % 2 != 0) {
         throw new IllegalArgumentException("Template values must be key/value pairs.");
      }

      LinkedHashMap var2 = new LinkedHashMap();

      for (byte var3 = 0; var3 < var1.length; var3 += 2) {
         var2.put(var1[var3], var1[var3 + 1]);
      }

      return var2;
   }

   private String newBanId() {
      String var1;
      boolean var6;
      do {
         StringBuilder var2 = new StringBuilder("#");

         for (int var3 = 0; var3 < 8; var3++) {
            var2.append(
               "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
                  .charAt(this.random.nextInt("ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789".length()))
            );
         }

         var1 = var2.toString();
         var6 = false;

         for (SakuraZBan.BanEntry var5 : this.bans) {
            if (var5.banId().equals(var1)) {
               var6 = true;
               break;
            }
         }
      } while (var6);

      return var1;
   }

   private Player findOnline(String var1) {
      Player var2 = Bukkit.getPlayerExact(var1);
      if (var2 != null) {
         return var2;
      }

      for (Player var4 : Bukkit.getOnlinePlayers()) {
         if (var4.getName().equalsIgnoreCase(var1)) {
            return var4;
         }
      }

      return null;
   }

   private String knownUuid(String var1) {
      Player var2 = this.findOnline(var1);
      if (var2 != null) {
         return var2.getUniqueId().toString();
      }

      OfflinePlayer var3 = Bukkit.getOfflinePlayerIfCached(var1);
      return var3 == null ? "" : var3.getUniqueId().toString();
   }

   private boolean matchesIdentity(String var1, String var2, String var3, String var4) {
      return var1.equalsIgnoreCase(var3) || !var2.isBlank() && !var4.isBlank() && var2.equalsIgnoreCase(var4);
   }

   private boolean looksLikeIp(String var1) {
      return var1.contains(":") || var1.contains(".") && var1.matches("[0-9.]+");
   }

   private String normalizeIpLiteral(String var1) {
      if (var1 == null || var1.isBlank()) {
         return null;
      }

      if (!var1.contains(":")) {
         String[] var12 = var1.split("\\.", -1);
         if (var12.length != 4) {
            return null;
         }

         StringBuilder var3 = new StringBuilder();

         for (String var7 : var12) {
            if (var7.isEmpty() || !var7.matches("\\d{1,3}")) {
               return null;
            }

            int var8;
            try {
               var8 = Integer.parseInt(var7);
            } catch (NumberFormatException var11) {
               return null;
            }

            if (var8 > 255) {
               return null;
            }

            if (var3.length() > 0) {
               var3.append('.');
            }

            var3.append(var8);
         }

         return var3.toString();
      } else {
         if (!var1.matches("[0-9a-fA-F:.]+")) {
            return null;
         }

         try {
            InetAddress var2 = InetAddress.getByName(var1);
            return var2 instanceof Inet6Address ? var2.getHostAddress().toLowerCase(Locale.ROOT) : null;
         } catch (Exception var10) {
            return null;
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onPreLogin(AsyncPlayerPreLoginEvent var1) {
      if (var1.getLoginResult() == Result.ALLOWED) {
         String var2 = var1.getAddress() == null ? "" : var1.getAddress().getHostAddress().toLowerCase(Locale.ROOT);
         String var3 = var1.getUniqueId().toString();
         String var4 = var1.getName();
         SakuraZBan.BanEntry var5 = this.bans
            .stream()
            .filter(
               var3x -> var3x.type().equals("player")
                  && this.matchesIdentity(var3x.username(), var3x.uuid(), var4, var3)
                  && !this.expired(var3x.expiresAt(), System.currentTimeMillis())
            )
            .findFirst()
            .orElse(null);
         if (var5 == null && !var2.isBlank()) {
            var5 = this.bans
               .stream()
               .filter(var2x -> var2x.type().equals("ip") && var2x.ip().equals(var2) && !this.expired(var2x.expiresAt(), System.currentTimeMillis()))
               .findFirst()
               .orElse(null);
         }

         if (var5 != null) {
            var1.disallow(Result.KICK_BANNED, this.banScreen(var5));
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void onGlobalChat(AsyncChatEvent var1) {
      Player var2 = var1.getPlayer();
      if (!this.suite.playerSettingEnabled(var2.getUniqueId(), "chat.public-chat", true)) {
         var1.setCancelled(true);
         var2.sendMessage(CurrencyMessages.colors("&cPublic chat is disabled in your Settings."));
      } else {
         long var3 = System.currentTimeMillis();
         InetSocketAddress address = var2.getAddress();
         String playerIp = address == null || address.getAddress() == null
            ? ""
            : address.getAddress().getHostAddress().toLowerCase(Locale.ROOT);
         SakuraZBan.MuteEntry var5 = this.mutes
            .stream()
            .filter(
               var4 -> (var4.type().equals("player")
                     ? this.matchesIdentity(var4.username(), var4.uuid(), var2.getName(), var2.getUniqueId().toString())
                     : !playerIp.isBlank() && var4.ip().equals(playerIp))
                  && !this.expired(var4.expiresAt(), var3)
            )
            .findFirst()
            .orElse(null);
         if (var5 != null) {
            var1.setCancelled(true);
            var2.sendMessage(this.renderMessage(this.messageTemplate("chat-blocked"), this.muteTokens(var5)));
         }
      }
   }

   private record BanEntry(String username, String uuid, String banId, String type, String ip, String reason, String duration, long expiresAt, String author) {
   }

   private record MuteEntry(String username, String uuid, String type, String ip, String reason, String duration, long expiresAt, String author) {
   }

   private record WarningEntry(String username, String uuid, String reason, String duration, long expiresAt, String author) {
   }

   private record ParsedPunishment(String reason, String duration, long expiresAt) {
   }

   record TimedPunishmentArguments(long durationSeconds, String reason) {
   }
}
