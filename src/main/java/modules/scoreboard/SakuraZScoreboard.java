import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.score.ScoreFormat;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDisplayScoreboard;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerScoreboardObjective;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUpdateScore;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerScoreboardObjective.ObjectiveMode;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerScoreboardObjective.RenderType;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams.CollisionRule;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams.NameTagVisibility;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams.OptionData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams.ScoreBoardTeamInfo;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams.TeamMode;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUpdateScore.Action;
import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

public final class SakuraZScoreboard extends SakuraZSuiteModule implements Listener {
   private static final String OBJECTIVE_NAME = "sakura_sidebar";
   private static final int SIDEBAR_POSITION = 1;
   private static final Pattern LEGACY_FORMAT = Pattern.compile("&(#([0-9a-fA-F]{6})|[0-9a-fA-Fk-oK-OrR])");
   private static final Pattern TAB_CONDITION = Pattern.compile("%condition:([A-Za-z0-9_-]+)%");
   private static final Pattern CONDITION_EXPRESSION = Pattern.compile("^(.+?)\\s*(>=|<=|==|!=|=|>|<)\\s*(.+)$");
   private static final Map<String, String> LINE_SETTINGS = Map.ofEntries(
      Map.entry("%icesmp_money%", "scoreboard.show-money"),
      Map.entry("%icesmp_shard%", "scoreboard.show-shards"),
      Map.entry("%statistic_player_kills%", "scoreboard.show-kills"),
      Map.entry("%statistic_deaths%", "scoreboard.show-deaths"),
      Map.entry("%condition:playtime_format%", "scoreboard.show-playtime"),
      Map.entry("%statistic_time_played:hours%", "scoreboard.show-playtime"),
      Map.entry("%statistic_time_played:minutes%", "scoreboard.show-playtime"),
      Map.entry("%statistic_minutes_played%", "scoreboard.show-playtime"),
      Map.entry("%statistic_days_played%", "scoreboard.show-playtime"),
      Map.entry("%keyall_time%", "scoreboard.show-keyall"),
      Map.entry("%team_name%", "scoreboard.show-team"),
      Map.entry("%candy%", "scoreboard.show-candy"),
      Map.entry("%candy_balance%", "scoreboard.show-candy")
   );
   private static final Map<Character, String> LEGACY_TAGS = Map.ofEntries(
      Map.entry('0', "black"),
      Map.entry('1', "dark_blue"),
      Map.entry('2', "dark_green"),
      Map.entry('3', "dark_aqua"),
      Map.entry('4', "dark_red"),
      Map.entry('5', "dark_purple"),
      Map.entry('6', "gold"),
      Map.entry('7', "gray"),
      Map.entry('8', "dark_gray"),
      Map.entry('9', "blue"),
      Map.entry('a', "green"),
      Map.entry('b', "aqua"),
      Map.entry('c', "red"),
      Map.entry('d', "light_purple"),
      Map.entry('e', "yellow"),
      Map.entry('f', "white"),
      Map.entry('k', "obfuscated"),
      Map.entry('l', "bold"),
      Map.entry('m', "strikethrough"),
      Map.entry('n', "underlined"),
      Map.entry('o', "italic"),
      Map.entry('r', "reset")
   );
   private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
   private final Map<UUID, SakuraZScoreboard.BoardState> boards = new HashMap<>();
   private final Set<String> warnedConditions = new HashSet<>();
   private BukkitTask refreshTask;
   private Method placeholderExpansion;
   private YamlConfiguration tabConditions;
   private boolean scoreboardEnabled;

   public SakuraZScoreboard(SakuraZSuite var1) {
      super(var1, "Scoreboard");
   }

   @Override
   public void onEnable() {
      this.loadSettings();
      this.resolvePlaceholderApi();
      this.getServer().getPluginManager().registerEvents(this, this.suite);

      for (Player var2 : this.getServer().getOnlinePlayers()) {
         this.updatePlayer(var2);
      }

      this.startRefreshTask();
   }

   @Override
   void reloadModuleConfig() {
      super.reloadModuleConfig();
      this.loadSettings();
      this.resolvePlaceholderApi();
      this.rebuildPlayers();
      this.startRefreshTask();
   }

   @Override
   public void onDisable() {
      if (this.refreshTask != null) {
         this.refreshTask.cancel();
         this.refreshTask = null;
      }

      for (Player var2 : this.getServer().getOnlinePlayers()) {
         this.hideBoard(var2);
      }

      this.boards.clear();
   }

   private void loadSettings() {
      this.saveDefaultConfig();
      this.scoreboardEnabled = this.getConfig().getBoolean("scoreboard.enabled", true);

      for (String var2 : List.of("modern", "legacy")) {
         String var3 = "scoreboard." + var2;
         List var4 = this.getConfig().getStringList(var3 + ".title");
         List var5 = this.getConfig().getStringList(var3 + ".lines");
         if (var4.isEmpty() || var5.isEmpty() || var5.size() > 15) {
            throw new IllegalArgumentException(var3 + " must have at least one title and 1-15 lines.");
         }
      }
   }

   private void resolvePlaceholderApi() {
      Plugin var1 = this.getServer().getPluginManager().getPlugin("PlaceholderAPI");
      if (var1 != null && var1.isEnabled()) {
         try {
            Class var2 = Class.forName("me.clip.placeholderapi.PlaceholderAPI", true, var1.getClass().getClassLoader());
            this.placeholderExpansion = var2.getMethod("setPlaceholders", OfflinePlayer.class, String.class);
         } catch (ClassNotFoundException | NoSuchMethodException var3) {
            throw new IllegalStateException("Could not resolve PlaceholderAPI's setPlaceholders API.", var3);
         }

         this.resolveTabConditions();
      } else {
         this.placeholderExpansion = null;
         this.getLogger().warning("PlaceholderAPI is not enabled; scoreboard placeholders will remain unexpanded.");
      }
   }

   private void resolveTabConditions() {
      Plugin var1 = this.getServer().getPluginManager().getPlugin("TAB");
      if (var1 != null && var1.isEnabled()) {
         File var2 = new File(var1.getDataFolder(), "config.yml");
         if (!var2.isFile()) {
            this.tabConditions = null;
            this.getLogger().warning("TAB config.yml is missing; TAB condition placeholders will remain unexpanded.");
         } else {
            this.tabConditions = SuiteModuleConfig.loadFile(var2);
         }
      } else {
         this.tabConditions = null;
      }
   }

   private void startRefreshTask() {
      if (this.refreshTask != null) {
         this.refreshTask.cancel();
      }

      this.refreshTask = this.getServer().getScheduler().runTaskTimer(this.suite, this::refreshPlayers, 20L, 20L);
   }

   void refreshPlayers() {
      for (Player var2 : this.getServer().getOnlinePlayers()) {
         this.updatePlayer(var2);
      }
   }

   private void rebuildPlayers() {
      for (Player var2 : this.getServer().getOnlinePlayers()) {
         this.rebuildPlayer(var2);
      }
   }

   @EventHandler
   public void onPlayerJoin(PlayerJoinEvent var1) {
      this.getServer().getScheduler().runTask(this.suite, () -> {
         if (var1.getPlayer().isOnline()) {
            this.updatePlayer(var1.getPlayer());
         }
      });
   }

   @EventHandler
   public void onPlayerQuit(PlayerQuitEvent var1) {
      this.boards.remove(var1.getPlayer().getUniqueId());
   }

   void applyMode(Player var1) {
      this.rebuildPlayer(var1);
   }

   private void rebuildPlayer(Player var1) {
      this.hideBoard(var1);
      this.updatePlayer(var1);
   }

   private void updatePlayer(Player var1) {
      String var2 = this.playerMode(var1);
      if (this.scoreboardEnabled && !var2.equals("OFF")) {
         List var3 = this.visibleLines(var1, var2);
         SakuraZScoreboard.BoardState var4 = this.boards.get(var1.getUniqueId());
         if (var4 == null || !var4.mode.equals(var2) || !var4.configuredLines.equals(var3)) {
            this.hideBoard(var1);
            var4 = this.createBoard(var2, var3);
            this.boards.put(var1.getUniqueId(), var4);
            List var5 = this.getConfig().getStringList(this.modePath(var2) + ".title");
            Component var6 = this.component(var1, (String)var5.get(0));
            this.sendObjective(var1, ObjectiveMode.CREATE, var6);
            var4.renderedTitle = var6;
            PacketEvents.getAPI().getPlayerManager().sendPacket(var1, new WrapperPlayServerDisplayScoreboard(1, "sakura_sidebar"));
            this.createLineTeams(var1, var4);
         }

         this.render(var1, var4);
      } else {
         this.hideBoard(var1);
      }
   }

   private List<String> visibleLines(Player var1, String var2) {
      ArrayList var3 = new ArrayList();

      for (String var5 : this.getConfig().getStringList(this.modePath(var2) + ".lines")) {
         String var6 = var5.toLowerCase(Locale.ROOT);
         boolean var7 = true;

         for (Entry var9 : LINE_SETTINGS.entrySet()) {
            if (var6.contains((CharSequence)var9.getKey()) && !this.suite.playerSettingEnabled(var1.getUniqueId(), (String)var9.getValue(), true)) {
               var7 = false;
               break;
            }
         }

         if (var7) {
            var3.add(var5);
         }
      }

      return var3;
   }

   private String playerMode(Player var1) {
      String var2 = this.suite.settingsConfig().getString("settings-dialog.pages.scoreboard.settings.scoreboard.default", "MODERN");
      String var3 = this.suite.playerSetting(var1.getUniqueId(), "scoreboard.scoreboard", var2).toUpperCase(Locale.ROOT);

      return switch (var3) {
         case "MODERN", "LEGACY" -> var3;
         case "ON", "TRUE" -> "MODERN";
         default -> "OFF";
      };
   }

   private SakuraZScoreboard.BoardState createBoard(String var1, List<String> var2) {
      ArrayList var3 = new ArrayList(var2.size());
      ArrayList var4 = new ArrayList(var2.size());
      ChatColor[] var5 = ChatColor.values();

      for (int var6 = 0; var6 < var2.size(); var6++) {
         var3.add(var5[var6].toString());
         var4.add("sakura_sb_" + var6);
      }

      return new SakuraZScoreboard.BoardState(var1, var2, var3, var4);
   }

   private void createLineTeams(Player var1, SakuraZScoreboard.BoardState var2) {
      List var3 = var2.configuredLines;

      for (int var4 = 0; var4 < var3.size(); var4++) {
         Component var5 = this.component(var1, (String)var3.get(var4));
         var2.renderedLines.set(var4, var5);
         ScoreBoardTeamInfo var6 = this.teamInfo(var5);
         PacketEvents.getAPI()
            .getPlayerManager()
            .sendPacket(var1, new WrapperPlayServerTeams(var2.teams.get(var4), TeamMode.CREATE, var6, new String[]{var2.entries.get(var4)}));
         PacketEvents.getAPI()
            .getPlayerManager()
            .sendPacket(
               var1,
               new WrapperPlayServerUpdateScore(
                  var2.entries.get(var4), Action.CREATE_OR_UPDATE_ITEM, "sakura_sidebar", var3.size() - var4, Component.empty(), ScoreFormat.blankScore()
               )
            );
      }
   }

   private void render(Player var1, SakuraZScoreboard.BoardState var2) {
      String var3 = this.modePath(var2.mode);
      List var4 = this.getConfig().getStringList(var3 + ".title");
      Component var5 = this.component(var1, (String)var4.get(var2.titleFrame % var4.size()));
      if (!var5.equals(var2.renderedTitle)) {
         this.sendObjective(var1, ObjectiveMode.UPDATE, var5);
         var2.renderedTitle = var5;
      }

      var2.titleFrame = (var2.titleFrame + 1) % var4.size();

      for (int var6 = 0; var6 < var2.configuredLines.size(); var6++) {
         Component var7 = this.component(var1, var2.configuredLines.get(var6));
         if (!var7.equals(var2.renderedLines.get(var6))) {
            ScoreBoardTeamInfo var8 = this.teamInfo(var7);
            PacketEvents.getAPI()
               .getPlayerManager()
               .sendPacket(var1, new WrapperPlayServerTeams(var2.teams.get(var6), TeamMode.UPDATE, Optional.of(var8), List.of()));
            var2.renderedLines.set(var6, var7);
         }
      }
   }

   private ScoreBoardTeamInfo teamInfo(Component var1) {
      return new ScoreBoardTeamInfo(
         Component.empty(), var1, Component.empty(), NameTagVisibility.ALWAYS, CollisionRule.NEVER, NamedTextColor.WHITE, OptionData.NONE
      );
   }

   private void sendObjective(Player var1, ObjectiveMode var2, Component var3) {
      PacketEvents.getAPI().getPlayerManager().sendPacket(var1, new WrapperPlayServerScoreboardObjective("sakura_sidebar", var2, var3, RenderType.INTEGER));
   }

   private void hideBoard(Player var1) {
      SakuraZScoreboard.BoardState var2 = this.boards.remove(var1.getUniqueId());
      if (var2 != null && var1.isOnline()) {
         PacketEvents.getAPI().getPlayerManager().sendPacket(var1, new WrapperPlayServerDisplayScoreboard(1, ""));

         for (String var4 : var2.entries) {
            PacketEvents.getAPI()
               .getPlayerManager()
               .sendPacket(var1, new WrapperPlayServerUpdateScore(var4, Action.REMOVE_ITEM, "sakura_sidebar", Optional.empty()));
         }

         this.sendObjective(var1, ObjectiveMode.REMOVE, Component.empty());

         for (String var6 : var2.teams) {
            PacketEvents.getAPI().getPlayerManager().sendPacket(var1, new WrapperPlayServerTeams(var6, TeamMode.REMOVE, Optional.empty(), List.of()));
         }
      }
   }

   private Component component(Player var1, String var2) {
      return MINI_MESSAGE.deserialize(this.toMiniMessage(this.expandPlaceholders(var1, var2)));
   }

   private String expandPlaceholders(Player var1, String var2) {
      String var3 = var2.replace("%condition:playtime_format%", this.playtimeFormat(var1));
      var3 = this.expandTabConditions(var1, var3).replace("%ping%", Integer.toString(var1.getPing()));
      return this.expandPapiPlaceholders(var1, var3);
   }

   private String playtimeFormat(Player var1) {
      return StatsValueFormat.scoreboardPlaytime(var1.getStatistic(Statistic.PLAY_ONE_MINUTE));
   }

   private String expandTabConditions(Player var1, String var2) {
      if (this.tabConditions == null) {
         return var2;
      }

      Matcher var3 = TAB_CONDITION.matcher(var2);
      StringBuffer var4 = new StringBuffer();

      while (var3.find()) {
         String var5 = var3.group(1);
         ConfigurationSection var6 = this.tabConditions.getConfigurationSection("conditions." + var5);
         String var7 = var6 == null ? var3.group() : this.resolveTabCondition(var1, var5, var6);
         var3.appendReplacement(var4, Matcher.quoteReplacement(var7));
      }

      var3.appendTail(var4);
      return var4.toString();
   }

   private String resolveTabCondition(Player var1, String var2, ConfigurationSection var3) {
      for (String var5 : var3.getStringList("conditions")) {
         if (!this.evaluateCondition(var1, var2, var5)) {
            return var3.getString("false", "");
         }
      }

      return var3.getString("true", "");
   }

   private boolean evaluateCondition(Player var1, String var2, String var3) {
      String var4 = this.expandPapiPlaceholders(var1, var3).trim();
      Matcher var5 = CONDITION_EXPRESSION.matcher(var4);
      if (!var5.matches()) {
         this.warnCondition(var2, "Unsupported TAB condition expression: " + var3);
         return false;
      }

      String var6 = var5.group(1).trim();
      String var7 = var5.group(2);
      String var8 = var5.group(3).trim();
      if (var7.equals("=") || var7.equals("==")) {
         return var6.equalsIgnoreCase(var8);
      }

      if (var7.equals("!=")) {
         return !var6.equalsIgnoreCase(var8);
      }

      try {
         double var9 = Double.parseDouble(var6);
         double var11 = Double.parseDouble(var8);
         switch (var7) {
            case ">=":
               return var9 >= var11;
            case "<=":
               return var9 <= var11;
            case ">":
               return var9 > var11;
            case "<":
               return var9 < var11;
            default:
               return false;
         }
      } catch (NumberFormatException var15) {
         this.warnCondition(var2, "TAB condition must compare numeric values: " + var3);
         return false;
      }
   }

   private void warnCondition(String var1, String var2) {
      if (this.warnedConditions.add(var1)) {
         this.getLogger().warning(var2);
      }
   }

   private String expandPapiPlaceholders(Player var1, String var2) {
      if (this.placeholderExpansion == null) {
         return var2;
      }

      try {
         if (this.placeholderExpansion.invoke(null, var1, var2.replace("%candy%", "%candy_balance%")) instanceof String var4) {
            return var4;
         } else {
            throw new IllegalStateException("PlaceholderAPI returned a non-string scoreboard value.");
         }
      } catch (IllegalAccessException | InvocationTargetException var5) {
         throw new IllegalStateException("Could not expand scoreboard placeholders for " + var1.getName(), var5);
      }
   }

   private String toMiniMessage(String var1) {
      Matcher var2 = LEGACY_FORMAT.matcher(var1);
      StringBuffer var3 = new StringBuffer();

      while (var2.find()) {
         String var4 = var2.group(1);
         String var5 = var4.charAt(0) == '#' ? "#" + var4.substring(1) : LEGACY_TAGS.get(Character.toLowerCase(var4.charAt(0)));
         String var6 = var5 == null ? var2.group() : "<" + var5 + ">";
         var2.appendReplacement(var3, Matcher.quoteReplacement(var6));
      }

      var2.appendTail(var3);
      return var3.toString();
   }

   private String modePath(String var1) {
      return "scoreboard." + var1.toLowerCase(Locale.ROOT);
   }

   private static final class BoardState {
      private final String mode;
      private final List<String> configuredLines;
      private final List<String> entries;
      private final List<String> teams;
      private final List<Component> renderedLines;
      private Component renderedTitle;
      private int titleFrame;

      private BoardState(String var1, List<String> var2, List<String> var3, List<String> var4) {
         this.mode = var1;
         this.configuredLines = new ArrayList<>(var2);
         this.entries = var3;
         this.teams = var4;
         this.renderedLines = new ArrayList<>(var3.size());

         for (int var5 = 0; var5 < var3.size(); var5++) {
            this.renderedLines.add(null);
         }
      }
   }
}
