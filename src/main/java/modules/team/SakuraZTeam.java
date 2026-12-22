import io.papermc.paper.datacomponent.DataComponentType;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction;
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry.Builder;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import me.clip.placeholderapi.PlaceholderAPI;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.ClickCallback.Options;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

public final class SakuraZTeam extends SakuraZSuiteModule implements Listener, CommandExecutor, TabCompleter {
   private static final Pattern HEX_COLOR = Pattern.compile("&#([A-Fa-f0-9]{6})");
   private static final int HARD_TEAM_LIMIT = 45;
   private volatile TeamStore store;
   private volatile FileConfiguration settingsConfig;
   private TeamNameExpansion teamNameExpansion;
   private volatile String noTeamPlaceholder = "";
   private volatile String chatFormat;
   private final Map<UUID, Map<UUID, SakuraZTeam.Invitation>> invitations = new HashMap<>();
   private final Map<UUID, SakuraZTeam.TeamView> teamViews = new HashMap<>();
   private final Set<UUID> teamChat = ConcurrentHashMap.newKeySet();
   private int maxMembers;
   private int maxTeamNameLength;
   private int inviteTimeoutSeconds;
   private boolean moneySortWarningLogged;
   private SakuraZTeam.GuiSettings gui;

   public SakuraZTeam(SakuraZSuite var1) {
      super(var1, "SakuraZTeam");
   }

   @Override
   public void onEnable() {
      try {
         this.reloadSettings();
         this.store = new TeamStore(this.getDataFolder().toPath().resolve("teams.yml"));
         PluginCommand var1 = this.getCommand("team");
         if (var1 == null) {
            throw new IllegalStateException("The team command is missing from plugin.yml");
         }

         var1.setExecutor(this);
         var1.setTabCompleter(this);
         this.getServer().getPluginManager().registerEvents(this, this.suite);
         this.registerTeamPlaceholder();
         this.getLogger().info("Loaded " + this.store.all().size() + " teams.");
      } catch (IllegalArgumentException | IllegalStateException | IOException | InvalidConfigurationException var2) {
         this.getLogger().log(Level.SEVERE, "SakuraZTeam could not start; team data was not modified.", var2);
         this.disableSuite("Team module initialization failed");
      }
   }

   private void reloadSettings() throws IOException, InvalidConfigurationException {
      this.reloadConfig();
      Path var1 = this.getDataFolder().toPath().resolve("config.yml");
      YamlConfiguration var2 = new YamlConfiguration();
      if (Files.exists(var1)) {
         var2.load(var1.toFile());
      }

      SuiteText.expandNewlines(var2);
      migrateTeamMemberLimit(var2);
      migrateLegacyTeamGui(var2);
      migratePvpStatusConfig(var2);
      migrateMemberActionConfig(var2);
      YamlConfiguration var3 = new YamlConfiguration();

      try (InputStream var4 = this.getResource("config.yml")) {
         if (var4 == null) {
            throw new IllegalStateException("Bundled config.yml is missing");
         }

         var3.load(new InputStreamReader(var4, StandardCharsets.UTF_8));
      }

      SuiteText.expandNewlines(var3);
      var2.setDefaults(var3);
      var2.options().copyDefaults(true);
      SuiteModuleConfig.copyMessages(var2, (YamlConfiguration)this.getConfig());
      SakuraZTeam.PluginSettings var9 = this.readSettings(var2);
      this.saveSettings(var2);
      this.settingsConfig = var2;
      this.maxMembers = var9.maxMembers();
      this.maxTeamNameLength = var9.maxTeamNameLength();
      this.inviteTimeoutSeconds = var9.inviteTimeoutSeconds();
      this.chatFormat = var9.chatFormat();
      this.noTeamPlaceholder = var9.noTeamPlaceholder();
      this.gui = var9.gui();
   }

   @Override
   void reloadModuleConfig() {
      try {
         this.reloadSettings();
      } catch (IOException | InvalidConfigurationException var2) {
         throw new IllegalStateException("Could not reload SakuraZTeam config; the current settings remain active.", var2);
      }
   }

   static void migrateLegacyTeamGui(YamlConfiguration var0) {
      if ("TEAM (Page {page}/{pages})".equals(var0.getString("gui.team.title"))) {
         var0.set("gui.team.title", "TEAM");
      }

      var0.set("gui.team.controls.previous", null);
      var0.set("gui.team.controls.next", null);
      var0.set("gui.team.controls.edit-home", null);
      var0.set("gui.team.controls.invite", null);

      for (String var2 : List.of("set-home", "set-home-disabled", "delete-home", "delete-home-disabled", "invite-locked")) {
         var0.set("gui.items." + var2, null);
      }

      int var4 = var0.getInt("gui.team.size", 54);
      if (var4 < 54) {
         var0.set("gui.team.size", 54);
         List var5 = IntStream.range(0, 18).boxed().toList();
         if (var0.getIntegerList("gui.team.member-slots").equals(var5)) {
            var0.set("gui.team.member-slots", IntStream.range(0, 45).boxed().toList());
         }

         Map var3 = Map.of("search", 46, "sort", 47, "chat", 48, "home", 50, "pvp", 52);
         var3.forEach((var1, var2x) -> var0.set("gui.team.controls." + var1, var2x));
      }
   }

   static void migrateTeamMemberLimit(YamlConfiguration var0) {
      if (var0.getInt("team.max-members", 45) > 45) {
         var0.set("team.max-members", 45);
      }
   }

   static void migratePvpStatusConfig(YamlConfiguration var0) {
      Map var1 = Map.of(
         "gui.items.pvp-on.name",
         "&#55FFFFPVP &aON",
         "gui.items.pvp-off.name",
         "&#55FFFFPVP &cOFF",
         "gui.items.permission-manage-pvp-on.lore",
         "&7Turn team PvP on and off\n&7Currently: &aON",
         "gui.items.permission-manage-pvp-off.lore",
         "&7Turn team PvP on and off\n&7Currently: &cOFF"
      );
      Map var2 = Map.of(
         "gui.items.pvp-on.name",
         "&#55FFFFPVP {status}",
         "gui.items.pvp-off.name",
         "&#55FFFFPVP {status}",
         "gui.items.permission-manage-pvp-on.lore",
         "&7Turn team PvP on and off\n&7Currently: {status}",
         "gui.items.permission-manage-pvp-off.lore",
         "&7Turn team PvP on and off\n&7Currently: {status}"
      );
      var1.forEach((var2x, var3) -> {
         if (var3.equals(var0.getString(var2x))) {
            var0.set(var2x, var2.get(var2x));
         }
      });
   }

   static void migrateMemberActionConfig(YamlConfiguration var0) {
      if ("&7Click to manage".equals(var0.getString("gui.items.member.lore"))) {
         var0.set("gui.items.member.lore", "{action}");
      }

      String var1 = var0.getString("gui.items.leader.lore");
      if ("{action}\n&7Leader of {team}".equals(var1) || "&7Click to manage permissions\n&7Leader of {team}".equals(var1)) {
         var0.set("gui.items.leader.lore", "&7Leader of {team}");
      }
   }

   private SakuraZTeam.PluginSettings readSettings(FileConfiguration var1) {
      int var2 = var1.getInt("team.max-members", 45);
      int var3 = var1.getInt("team.max-name-length", 12);
      int var4 = var1.getInt("team.invite-timeout-seconds", 60);
      if (var2 < 1 || var2 > 45) {
         throw new IllegalArgumentException("team.max-members must be between 1 and 45");
      }

      if (var3 < 1 || var3 > 64) {
         throw new IllegalArgumentException("team.max-name-length must be between 1 and 64");
      }

      if (var4 >= 1 && var4 <= 86400) {
         String var5 = var1.getString("team.chat-format");
         if (var5 != null && var5.contains("%player_name%") && var5.contains("{message}")) {
            return new SakuraZTeam.PluginSettings(var2, var3, var4, var5, var1.getString("placeholders.no-team", ""), this.readGuiSettings(var1));
         } else {
            throw new IllegalArgumentException("team.chat-format must contain both %player_name% and {message}");
         }
      } else {
         throw new IllegalArgumentException("team.invite-timeout-seconds must be between 1 and 86400");
      }
   }

   private void saveSettings(YamlConfiguration var1) {
      SuiteModuleConfig.save(this.suite, "Team", var1);
   }

   private SakuraZTeam.GuiSettings readGuiSettings(FileConfiguration var1) {
      int var2 = this.inventorySize(var1, "gui.team.size");
      List var3 = this.slotList(var1, "gui.team.member-slots", var2);
      Map var4 = this.controlSlots(var1, "gui.team.controls", List.of("search", "sort", "chat", "home", "pvp"), var2, var3);
      int var5 = this.inventorySize(var1, "gui.players.size");
      List var6 = this.slotList(var1, "gui.players.slots", var5);
      Map var7 = this.controlSlots(var1, "gui.players.controls", List.of("previous", "back", "next"), var5, var6);
      int var8 = this.inventorySize(var1, "gui.permissions.size");
      Map var9 = this.controlSlots(
         var1, "gui.permissions.controls", List.of("manage-members", "edit-home", "visit-home", "manage-pvp", "team-chat", "kick", "back"), var8, List.of()
      );
      int var10 = this.configuredInt(var1, "gui.permissions.target-slot", 0, var8 - 1);
      if (var9.containsValue(var10)) {
         throw new IllegalArgumentException("gui.permissions.target-slot must not overlap a control slot");
      }

      int var11 = this.configuredInt(var1, "gui.players.empty-invite-slot", 0, var5 - 1);
      int var12 = this.configuredInt(var1, "gui.players.empty-kick-slot", 0, var5 - 1);
      if (var6.contains(var11) && var6.contains(var12)) {
         HashMap var13 = new HashMap();
         ArrayList var14 = new ArrayList<>(
            List.of(
               "member",
               "leader",
               "previous",
               "previous-disabled",
               "next",
               "next-disabled",
               "chat-enabled",
               "chat-disabled",
               "chat-locked",
               "home",
               "home-unset",
               "home-locked",
               "invite",
               "kick",
               "kick-disabled",
               "kick-target",
               "leave",
               "back",
               "invite-player",
               "kick-player",
               "no-invite-players",
               "no-kick-members",
               "search",
               "sort",
               "pvp-on",
               "pvp-off",
               "pvp-locked",
               "permission-kick",
               "permission-kick-disabled",
               "permission-back"
            )
         );

         for (String var16 : List.of("manage-members", "edit-home", "visit-home", "manage-pvp", "team-chat")) {
            var14.add("permission-" + var16 + "-on");
            var14.add("permission-" + var16 + "-off");
         }

         for (String var20 : var14) {
            String var17 = "gui.items." + var20;
            String var18 = this.requiredConfigString(var1, var17 + ".name");
            if ((var20.equals("member") || var20.equals("leader")) && !var18.contains("{status}")) {
               var18 = "{status}" + var18;
            }

            var13.put(
               var20, new SakuraZTeam.GuiButton(this.configuredMaterial(var1, var17 + ".material"), var18, this.requiredConfigString(var1, var17 + ".lore"))
            );
         }

         return new SakuraZTeam.GuiSettings(
            var2,
            var3,
            var4,
            var5,
            var6,
            var7,
            var8,
            var9,
            var11,
            var12,
            this.configuredMaterial(var1, "gui.fill.material"),
            this.requiredConfigString(var1, "gui.fill.name"),
            this.requiredConfigString(var1, "gui.fill.lore"),
            this.requiredConfigString(var1, "gui.team.title"),
            this.requiredConfigString(var1, "gui.permissions.title"),
            this.requiredConfigString(var1, "gui.permissions.kick-title"),
            var10,
            this.requiredConfigString(var1, "gui.players.invite-title"),
            this.requiredConfigString(var1, "gui.players.kick-title"),
            this.requiredConfigString(var1, "gui.member-status.online"),
            this.requiredConfigString(var1, "gui.member-status.offline"),
            this.requiredConfigString(var1, "gui.pvp-status.on"),
            this.requiredConfigString(var1, "gui.pvp-status.off"),
            this.requiredConfigString(var1, "gui.member-actions.leader"),
            this.requiredConfigString(var1, "gui.member-actions.manager"),
            this.requiredConfigString(var1, "gui.member-actions.protected"),
            var13
         );
      } else {
         throw new IllegalArgumentException("Empty-list GUI slots must be included in gui.players.slots");
      }
   }

   private int inventorySize(FileConfiguration var1, String var2) {
      int var3 = this.configuredInt(var1, var2, 9, 54);
      if (var3 % 9 != 0) {
         throw new IllegalArgumentException(var2 + " must be a multiple of 9");
      } else {
         return var3;
      }
   }

   private List<Integer> slotList(FileConfiguration var1, String var2, int var3) {
      List var4 = var1.getIntegerList(var2);
      if (!var4.isEmpty() && new HashSet(var4).size() == var4.size() && !var4.stream().anyMatch(var1x -> var1x < 0 || var1x >= var3)) {
         return List.copyOf(var4);
      } else {
         throw new IllegalArgumentException(var2 + " must contain unique slots inside its inventory");
      }
   }

   private Map<String, Integer> controlSlots(FileConfiguration var1, String var2, List<String> var3, int var4, List<Integer> var5) {
      HashSet var6 = new HashSet(var5);
      HashMap var7 = new HashMap();

      for (String var9 : var3) {
         int var10 = this.configuredInt(var1, var2 + "." + var9, 0, var4 - 1);
         if (!var6.add(var10)) {
            throw new IllegalArgumentException(var2 + " contains duplicate or occupied slots");
         }

         var7.put(var9, var10);
      }

      return Map.copyOf(var7);
   }

   private int configuredInt(FileConfiguration var1, String var2, int var3, int var4) {
      int var5 = var1.getInt(var2, Integer.MIN_VALUE);
      if (var5 >= var3 && var5 <= var4) {
         return var5;
      } else {
         throw new IllegalArgumentException(var2 + " must be between " + var3 + " and " + var4);
      }
   }

   private String requiredConfigString(FileConfiguration var1, String var2) {
      String var3 = var1.getString(var2);
      if (var3 == null) {
         throw new IllegalArgumentException("Missing config value " + var2);
      } else {
         return var3;
      }
   }

   private Material configuredMaterial(FileConfiguration var1, String var2) {
      String var3 = this.requiredConfigString(var1, var2);
      Material var4 = Material.matchMaterial(var3);
      if (var4 != null && var4.isItem() && !var4.isAir()) {
         return var4;
      } else {
         throw new IllegalArgumentException(var2 + " must name a valid item material: " + var3);
      }
   }

   @Override
   public void onDisable() {
      if (this.teamNameExpansion != null) {
         this.teamNameExpansion.unregister();
         this.teamNameExpansion = null;
      }
   }

   private void registerTeamPlaceholder() {
      if (!this.getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
         this.getLogger().info("PlaceholderAPI is not installed; %team_name% is unavailable.");
      } else {
         TeamNameExpansion var1 = new TeamNameExpansion(this);
         if (!var1.register()) {
            this.getLogger().warning("Could not register %team_name%; the PlaceholderAPI identifier 'team' may already be in use.");
         } else {
            this.teamNameExpansion = var1;
            this.getLogger().info("Registered PlaceholderAPI placeholder %team_name%.");
         }
      }
   }

   String placeholderTeamName(UUID var1) {
      TeamStore var2 = this.store;
      if (var1 != null && var2 != null) {
         TeamStore.Team var3 = var2.forMember(var1);
         return var3 == null ? this.noTeamPlaceholder : var3.name();
      } else {
         return this.noTeamPlaceholder;
      }
   }

   @Override
   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var1 instanceof Player var5) {
         if (var4.length == 0) {
            TeamStore.Team var9 = this.store.forMember(var5.getUniqueId());
            if (var9 == null) {
               this.showAvailableCommands(var5);
            } else {
               this.openTeamMenu(var5, var9);
            }

            return true;
         } else {
            String var6 = var4[0].toLowerCase(Locale.ROOT);
            switch (var6) {
               case "create":
                  this.createTeam(var5, joinArgs(var4, 1));
                  break;
               case "invite":
                  this.inviteCommand(var5, var4);
                  break;
               case "accept":
                  this.acceptInvitation(var5, joinArgs(var4, 1));
                  break;
               case "deny":
                  this.denyInvitations(var5, var4.length);
                  break;
               case "home":
                  this.teamHome(var5, var4.length);
                  break;
               case "sethome":
                  this.setHome(var5, var4.length);
                  break;
               case "delhome":
                  this.deleteHome(var5, var4.length);
                  break;
               case "kick":
                  this.kickCommand(var5, var4);
                  break;
               case "leave":
                  this.leaveTeam(var5, var4.length);
                  break;
               case "chat":
                  this.toggleTeamChat(var5, var4.length);
                  break;
               default:
                  this.showAvailableCommands(var5);
            }

            return true;
         }
      } else {
         var1.sendMessage(this.message("player-only"));
         return true;
      }
   }

   @Override
   public List<String> onTabComplete(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var1 instanceof Player var5) {
         TeamStore.Team var6 = this.store.forMember(var5.getUniqueId());
         if (var4.length == 1) {
            ArrayList var9 = new ArrayList<>(List.of("create", "accept", "deny"));
            if (var6 != null) {
               var9.addAll(List.of("invite", "home", "sethome", "delhome", "kick", "leave", "chat"));
            }

            return matching(var9, var4[0]);
         } else if (var4.length == 2 && var4[0].equalsIgnoreCase("invite") && var6 != null) {
            return matching(
               Bukkit.getOnlinePlayers()
                  .stream()
                  .filter(var1x -> !var1x.getUniqueId().equals(var5.getUniqueId()))
                  .filter(var1x -> this.store.forMember(var1x.getUniqueId()) == null)
                  .<String>map(Player::getName)
                  .toList(),
               var4[1]
            );
         } else if (var4.length == 2
            && var4[0].equalsIgnoreCase("kick")
            && var6 != null
            && this.hasPermission(var5, var6, TeamStore.MemberPermission.MANAGE_MEMBERS)) {
            List var8 = var6.members()
               .stream()
               .filter(var2x -> canKickTarget(var6, var5.getUniqueId(), var2x))
               .map(this::playerName)
               .filter(var0 -> var0 != null)
               .toList();
            return matching(var8, var4[1]);
         } else if (var4[0].equalsIgnoreCase("accept") && var4.length >= 2) {
            List var7 = this.activeInvitations(var5.getUniqueId())
               .stream()
               .map(var1x -> this.store.get(var1x.teamId()))
               .filter(var0 -> var0 != null)
               .map(TeamStore.Team::name)
               .toList();
            return matching(var7, String.join(" ", var4).substring("accept ".length()));
         } else {
            return List.of();
         }
      } else {
         return List.of();
      }
   }

   private void createTeam(Player var1, String var2) {
      if (!var2.isEmpty() && TeamStore.validName(var2, this.maxTeamNameLength)) {
         if (this.store.forMember(var1.getUniqueId()) != null) {
            this.tell(var1, "already-in-team");
         } else if (this.store.findByName(var2) != null) {
            this.tell(var1, "team-name-taken", "team", var2);
         } else {
            TeamStore.Team var3 = new TeamStore.Team(UUID.randomUUID(), var2, var1.getUniqueId(), List.of(var1.getUniqueId()), null);

            try {
               this.store.create(var3);
               this.teamViews.remove(var1.getUniqueId());
               this.tell(var1, "team-created", "team", var3.name());
            } catch (IOException var5) {
               this.saveFailed(var1, "create team", var5);
            } catch (IllegalArgumentException var6) {
               this.tell(var1, "team-name-taken", "team", var2);
            }
         }
      } else {
         this.tell(var1, "invalid-name", "limit", Integer.toString(this.maxTeamNameLength));
      }
   }

   private void inviteCommand(Player var1, String[] var2) {
      TeamStore.Team var3 = this.requireMember(var1);
      if (var3 != null) {
         if (!this.hasPermission(var1, var3, TeamStore.MemberPermission.MANAGE_MEMBERS)) {
            this.tell(var1, "permission-required");
         } else if (var2.length == 1) {
            this.openInviteMenu(var1, var3, 0);
         } else if (var2.length != 2) {
            this.tell(var1, "usage-invite");
         } else {
            Player var4 = Bukkit.getPlayerExact(var2[1]);
            if (var4 == null) {
               this.tell(var1, "player-not-online", "player", var2[1]);
            } else {
               this.sendInvitation(var1, var4, var3);
            }
         }
      }
   }

   private void sendInvitation(Player var1, Player var2, TeamStore.Team var3) {
      if (!var3.members().contains(var1.getUniqueId()) || this.store.get(var3.id()) == null) {
         this.tell(var1, "not-in-team");
      } else if (!this.hasPermission(var1, var3, TeamStore.MemberPermission.MANAGE_MEMBERS)) {
         this.tell(var1, "permission-required");
      } else if (var1.getUniqueId().equals(var2.getUniqueId())) {
         this.tell(var1, "cannot-invite-self");
      } else if (this.store.forMember(var2.getUniqueId()) != null) {
         this.tell(var1, "player-in-team", "player", var2.getName());
      } else if (var3.members().size() >= this.maxMembers) {
         this.tell(var1, "team-full");
      } else {
         long var4 = System.currentTimeMillis() + this.inviteTimeoutSeconds * 1000L;
         this.invitations.computeIfAbsent(var2.getUniqueId(), var0 -> new LinkedHashMap<>()).put(var3.id(), new SakuraZTeam.Invitation(var3.id(), var4));
         this.tell(var1, "invite-sent", "player", var2.getName());
         var2.sendMessage(this.message("invite-received", "team", var3.name()));
         String var6 = "/team accept " + var3.name();
         String var7 = this.configured("messages.invite-accept-command", "&#FFFFFF/team accept {team}").replace("{team}", var3.name());
         var2.sendMessage(
            color(this.configured("messages.invite-accept-prefix", "&7or type "))
               .append(color(var7).clickEvent(ClickEvent.runCommand(var6)))
               .append(color(this.configured("messages.invite-accept-suffix", " &7to join.")))
         );
      }
   }

   private void acceptInvitation(Player var1, String var2) {
      if (this.store.forMember(var1.getUniqueId()) != null) {
         this.tell(var1, "already-in-team");
      } else {
         List var3 = this.activeInvitations(var1.getUniqueId());
         SakuraZTeam.Invitation var4 = null;
         if (var2.isEmpty()) {
            if (var3.size() == 1) {
               var4 = (SakuraZTeam.Invitation)var3.get(0);
            } else if (var3.size() > 1) {
               this.tell(var1, "multiple-invitations");

               for (SakuraZTeam.Invitation var6 : var3) {
                  TeamStore.Team var7 = this.store.get(var6.teamId());
                  if (var7 != null) {
                     this.tell(var1, "invitation-option", "team", var7.name());
                  }
               }

               return;
            }
         } else {
            TeamStore.Team var10 = this.store.findByName(var2);
            if (var10 != null) {
               var4 = var3.stream().filter(var1x -> var1x.teamId().equals(var10.id())).findFirst().orElse(null);
            }
         }

         if (var4 == null) {
            this.tell(var1, var3.isEmpty() ? "no-invitations" : "invitation-not-found");
         } else {
            TeamStore.Team var11 = this.store.get(var4.teamId());
            if (var11 == null) {
               this.removeInvitation(var1.getUniqueId(), var4.teamId());
               this.tell(var1, "invitation-not-found");
            } else if (var11.members().size() >= this.maxMembers) {
               this.removeInvitation(var1.getUniqueId(), var11.id());
               this.tell(var1, "team-full");
            } else {
               ArrayList var12 = new ArrayList<>(var11.members());
               var12.add(var1.getUniqueId());

               try {
                  if (!this.store.replace(var11, var11.withMembers(var12, var11.leader()))) {
                     this.tell(var1, "team-changed");
                     return;
                  }

                  this.invitations.remove(var1.getUniqueId());
                  this.teamViews.remove(var1.getUniqueId());
                  this.tell(var1, "team-joined", "team", var11.name());
                  this.notifyMembers(var11.id(), var1.getUniqueId(), "member-joined", "player", var1.getName(), "team", var11.name());
               } catch (IOException var8) {
                  this.saveFailed(var1, "accept team invitation", var8);
               } catch (IllegalArgumentException var9) {
                  this.tell(var1, "team-changed");
               }
            }
         }
      }
   }

   private List<SakuraZTeam.Invitation> activeInvitations(UUID var1) {
      Map var2 = this.invitations.get(var1);
      if (var2 == null) {
         return List.of();
      } else {
         long var3 = System.currentTimeMillis();
         var2.values().removeIf(var3x -> var3x.expiresAt() <= var3 || this.store.get(var3x.teamId()) == null);
         if (var2.isEmpty()) {
            this.invitations.remove(var1);
            return List.of();
         } else {
            return var2.values().stream().sorted(Comparator.comparing(var1x -> {
               TeamStore.Team var2x = this.store.get(var1x.teamId());
               return var2x == null ? "" : var2x.name().toLowerCase(Locale.ROOT);
            })).toList();
         }
      }
   }

   private void removeInvitation(UUID var1, UUID var2) {
      Map var3 = this.invitations.get(var1);
      if (var3 != null) {
         var3.remove(var2);
         if (var3.isEmpty()) {
            this.invitations.remove(var1);
         }
      }
   }

   private void denyInvitations(Player var1, int var2) {
      if (var2 != 1) {
         this.tell(var1, "usage-deny");
      } else {
         Map var3 = this.invitations.remove(var1.getUniqueId());
         if (var3 != null && !var3.isEmpty()) {
            this.tell(var1, "invitations-denied");
         } else {
            this.tell(var1, "no-invitations");
         }
      }
   }

   private void setHome(Player var1, int var2) {
      TeamStore.Team var3 = this.requirePermission(var1, var2, "usage-sethome", TeamStore.MemberPermission.EDIT_HOME);
      if (var3 != null) {
         Location var4 = var1.getLocation();
         TeamStore.Home var5 = new TeamStore.Home(var4.getWorld().getName(), var4.getX(), var4.getY(), var4.getZ(), var4.getYaw(), var4.getPitch());
         this.saveTeam(var1, var3, var3.withHome(var5), "home-set");
      }
   }

   private void teamHome(Player var1, int var2) {
      if (var2 != 1) {
         this.tell(var1, "usage-home");
      } else {
         TeamStore.Team var3 = this.requireMember(var1);
         if (var3 != null) {
            this.teleportHome(var1, var3);
         }
      }
   }

   private void deleteHome(Player var1, int var2) {
      TeamStore.Team var3 = this.requirePermission(var1, var2, "usage-delhome", TeamStore.MemberPermission.EDIT_HOME);
      if (var3 != null) {
         if (var3.home() == null) {
            this.tell(var1, "home-missing");
         } else {
            this.saveTeam(var1, var3, var3.withHome(null), "home-deleted");
         }
      }
   }

   private TeamStore.Team requirePermission(Player var1, int var2, String var3, TeamStore.MemberPermission var4) {
      if (var2 != 1) {
         this.tell(var1, var3);
         return null;
      } else {
         TeamStore.Team var5 = this.requireMember(var1);
         if (var5 == null) {
            return null;
         } else if (!this.hasPermission(var1, var5, var4)) {
            this.tell(var1, "permission-required");
            return null;
         } else {
            return var5;
         }
      }
   }

   private void teleportHome(Player var1, TeamStore.Team var2) {
      if (!this.hasPermission(var1, var2, TeamStore.MemberPermission.VISIT_HOME)) {
         this.tell(var1, "permission-required");
      } else if (var2.home() == null) {
         this.tell(var1, "home-missing");
      } else {
         World var3 = Bukkit.getWorld(var2.home().world());
         if (var3 == null) {
            this.tell(var1, "home-world-missing", "world", var2.home().world());
         } else {
            TeamStore.Home var4 = var2.home();
            Location var5 = new Location(var3, var4.x(), var4.y(), var4.z(), var4.yaw(), var4.pitch());
            if (var1.teleport(var5, TeleportCause.PLUGIN)) {
               this.tell(var1, "home-teleported", "team", var2.name());
            } else {
               this.tell(var1, "teleport-failed");
            }
         }
      }
   }

   private void kickCommand(Player var1, String[] var2) {
      TeamStore.Team var3 = this.requireMember(var1);
      if (var3 != null) {
         if (!this.hasPermission(var1, var3, TeamStore.MemberPermission.MANAGE_MEMBERS)) {
            this.tell(var1, "permission-required");
         } else if (var2.length != 2) {
            this.tell(var1, "usage-kick");
         } else {
            UUID var4 = this.findMember(var3, var2[1]);
            if (var4 == null) {
               this.tell(var1, "not-team-member", "player", var2[1]);
            } else {
               this.kickMember(var1, var3, var4);
            }
         }
      }
   }

   private UUID findMember(TeamStore.Team var1, String var2) {
      for (UUID var4 : var1.members()) {
         if (this.playerName(var4).equalsIgnoreCase(var2)) {
            return var4;
         }
      }

      return null;
   }

   private void kickMember(Player var1, TeamStore.Team var2, UUID var3) {
      if (!this.hasPermission(var1, var2, TeamStore.MemberPermission.MANAGE_MEMBERS)) {
         this.tell(var1, "permission-required");
      } else if (!var2.members().contains(var3)) {
         this.tell(var1, "not-team-member", "player", this.playerName(var3));
      } else if (var3.equals(var2.leader())) {
         this.tell(var1, var1.getUniqueId().equals(var2.leader()) ? "leader-cannot-be-kicked" : "cannot-kick-protected");
      } else if (!canKickTarget(var2, var1.getUniqueId(), var3)) {
         this.tell(var1, "cannot-kick-protected");
      } else {
         ArrayList var4 = new ArrayList<>(var2.members());
         var4.remove(var3);

         try {
            if (!this.store.replace(var2, var2.withMembers(var4, var2.leader()))) {
               this.tell(var1, "team-changed");
               return;
            }

            String var5 = this.playerName(var3);
            this.tell(var1, "player-kicked", "player", var5);
            Player var6 = Bukkit.getPlayer(var3);
            if (var6 != null) {
               this.tell(var6, "you-were-kicked", "team", var2.name());
            }

            this.teamChat.remove(var3);
            this.teamViews.remove(var3);
            this.notifyMembers(var2.id(), var3, "member-kicked", "player", var5, "team", var2.name());
         } catch (IOException var7) {
            this.saveFailed(var1, "kick team member", var7);
         } catch (IllegalArgumentException var8) {
            this.tell(var1, "team-changed");
         }
      }
   }

   private void leaveTeam(Player var1, int var2) {
      if (var2 != 1) {
         this.tell(var1, "usage-leave");
      } else {
         TeamStore.Team var3 = this.requireMember(var1);
         if (var3 != null) {
            if (var1.getUniqueId().equals(var3.leader())) {
               try {
                  if (!this.store.delete(var3)) {
                     this.tell(var1, "team-changed");
                     return;
                  }

                  this.clearInvitations(var3.id());

                  for (UUID var5 : var3.members()) {
                     this.teamChat.remove(var5);
                     this.teamViews.remove(var5);
                     Player var6 = Bukkit.getPlayer(var5);
                     if (var6 != null && !var5.equals(var1.getUniqueId())) {
                        var6.sendMessage(this.message("team-disbanded-notice", "team", var3.name()));
                     }
                  }

                  this.tell(var1, "team-disbanded", "team", var3.name());
               } catch (IOException var9) {
                  this.saveFailed(var1, "disband team", var9);
                  return;
               }
            } else {
               ArrayList var10 = new ArrayList<>(var3.members());
               var10.remove(var1.getUniqueId());

               try {
                  if (!this.store.replace(var3, var3.withMembers(var10, var3.leader()))) {
                     this.tell(var1, "team-changed");
                     return;
                  }

                  this.notifyMembers(var3.id(), var1.getUniqueId(), "member-left", "player", var1.getName(), "team", var3.name());
                  this.tell(var1, "team-left", "team", var3.name());
               } catch (IOException var7) {
                  this.saveFailed(var1, "leave team", var7);
                  return;
               } catch (IllegalArgumentException var8) {
                  this.tell(var1, "team-changed");
                  return;
               }
            }

            this.teamChat.remove(var1.getUniqueId());
            this.teamViews.remove(var1.getUniqueId());
         }
      }
   }

   private void saveTeam(Player var1, TeamStore.Team var2, TeamStore.Team var3, String var4) {
      try {
         if (!this.store.replace(var2, var3)) {
            this.tell(var1, "team-changed");
            return;
         }

         this.tell(var1, var4, "team", var2.name());
      } catch (IOException var6) {
         this.saveFailed(var1, "save team", var6);
      } catch (IllegalArgumentException var7) {
         this.tell(var1, "team-changed");
      }
   }

   private void toggleTeamChat(Player var1, int var2) {
      if (var2 != 1) {
         this.tell(var1, "usage-chat");
      } else {
         TeamStore.Team var3 = this.requireMember(var1);
         if (var3 != null) {
            if (!this.hasPermission(var1, var3, TeamStore.MemberPermission.TEAM_CHAT)) {
               this.tell(var1, "permission-required");
            } else {
               UUID var4 = var1.getUniqueId();
               if (this.teamChat.add(var4)) {
                  this.tell(var1, "chat-enabled");
               } else {
                  this.teamChat.remove(var4);
                  this.tell(var1, "chat-disabled");
               }
            }
         }
      }
   }

   private void openSearchDialog(Player var1) {
      if (!DialogClientSupport.supportsNativeDialogs(this.suite, var1)) {
         this.openSearchSign(var1);
      } else {
         TextDialogInput var2 = DialogInput.text("query", this.guiText(this.configured("gui.search-dialog.input", "&7Player name")))
            .width(200)
            .initial(this.teamView(var1).query())
            .maxLength(32)
            .build();
         ActionButton var3 = ActionButton.builder(this.guiText(this.configured("gui.search-dialog.search", "&aSearch")))
            .action(DialogAction.customClick((var2x, var3x) -> {
               if (var3x instanceof Player var4x && var4x.getUniqueId().equals(var1.getUniqueId())) {
                  String var5x = var2x.getText("query");
                  this.getServer().getScheduler().runTask(this.suite, () -> {
                     if (var4x.isOnline()) {
                        this.applySearchQuery(var4x, var5x == null ? "" : var5x);
                     }
                  });
               }
            }, (Options)Options.builder().uses(1).build()))
            .build();
         ActionButton var4 = ActionButton.builder(this.guiText(this.configured("gui.search-dialog.cancel", "&cCancel")))
            .action(DialogAction.customClick((var2x, var3x) -> {
               if (var3x instanceof Player var4x && var4x.getUniqueId().equals(var1.getUniqueId())) {
                  this.getServer().getScheduler().runTask(this.suite, () -> {
                     if (var4x.isOnline()) {
                        this.openTeamMenuFor(var4x);
                     }
                  });
               }
            }, (Options)Options.builder().uses(1).build()))
            .build();
         Dialog var5 = Dialog.create(
            var4x -> ((Builder)var4x.empty())
               .base(
                  DialogBase.builder(this.guiText(this.configured("gui.search-dialog.title", "&8Search teammates")))
                     .canCloseWithEscape(true)
                     .afterAction(DialogAfterAction.CLOSE)
                     .inputs(List.of(var2))
                     .build()
               )
               .type(DialogType.confirmation(var3, var4))
         );
         var1.showDialog(var5);
      }
   }

   private void openSearchSign(Player var1) {
      String var2 = this.configured("gui.search-dialog.too-long", "&cSearch query must be 32 characters or fewer.");
      Component var3 = this.guiText(var2);
      this.suite.searchSignGui().open(var1, this.teamView(var1).query(), this.settingsConfig.getStringList("gui.search-sign.lines"), var2, var3x -> {
         String var4 = var3x == null ? "" : var3x.strip();
         if (var4.length() > 32) {
            var1.sendMessage(var3);
            this.openSearchSign(var1);
         } else {
            this.applySearchQuery(var1, var4);
         }
      }, () -> this.openTeamMenuFor(var1));
   }

   private void applySearchQuery(Player var1, String var2) {
      TeamStore.Team var3 = this.requireMember(var1);
      if (var3 != null) {
         String var4 = var2.strip();
         String var5 = normalizeSearchQuery(var4);
         SakuraZTeam.TeamView var6 = this.teamView(var1);
         this.teamViews.put(var1.getUniqueId(), new SakuraZTeam.TeamView(var5, var6.sort()));
         this.tell(var1, "search-updated", "query", var5.isEmpty() ? this.configured("messages.search-all-members", "all members") : var4);
         this.openTeamMenu(var1, var3);
      }
   }

   static String normalizeSearchQuery(String var0) {
      String var1 = var0.strip();
      return !var1.equalsIgnoreCase("clear") && !var1.equals("*") ? var1.toLowerCase(Locale.ROOT) : "";
   }

   private void openTeamMenuFor(Player var1) {
      TeamStore.Team var2 = this.store.forMember(var1.getUniqueId());
      if (var2 == null) {
         this.tell(var1, "not-in-team");
      } else {
         this.openTeamMenu(var1, var2);
      }
   }

   private SakuraZTeam.TeamView teamView(Player var1) {
      return this.teamViews.computeIfAbsent(var1.getUniqueId(), var0 -> new SakuraZTeam.TeamView("", SakuraZTeam.MemberSort.JOIN_DATE));
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void onTeamChat(AsyncChatEvent var1) {
      UUID var2 = var1.getPlayer().getUniqueId();
      if (this.teamChat.contains(var2)) {
         String var3 = PlainTextComponentSerializer.plainText().serialize(var1.message());
         String var4 = var1.getPlayer().getName();
         var1.setCancelled(true);
         this.getServer().getScheduler().runTask(this.suite, () -> this.sendTeamChat(var2, var4, var3));
      }
   }

   private void sendTeamChat(UUID var1, String var2, String var3) {
      TeamStore.Team var4 = this.store.forMember(var1);
      if (var4 != null && this.teamChat.contains(var1)) {
         Player var5 = Bukkit.getPlayer(var1);
         if (var5 != null && this.hasPermission(var5, var4, TeamStore.MemberPermission.TEAM_CHAT)) {
            String var6 = this.chatFormat;
            String[] var7 = var6.split(Pattern.quote("{message}"), -1);
            Object var8 = Component.empty();

            for (int var9 = 0; var9 < var7.length; var9++) {
               var8 = var8.append(color(var7[var9].replace("%player_name%", var2)));
               if (var9 < var7.length - 1) {
                  var8 = var8.append(Component.text(var3));
               }
            }

            for (UUID var10 : var4.members()) {
               Player var11 = Bukkit.getPlayer(var10);
               if (var11 != null) {
                  var11.sendMessage((Component)var8);
               }
            }
         } else {
            this.teamChat.remove(var1);
            if (var5 != null) {
               this.tell(var5, "permission-required");
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void onTeamDamage(EntityDamageByEntityEvent var1) {
      if (var1.getEntity() instanceof Player var2) {
         Player var8 = var1.getDamager() instanceof Player var6
            ? var6
            : (var1.getDamager() instanceof Projectile var5 && var5.getShooter() instanceof Player var4 ? var4 : null);
         if (var8 != null) {
            if (!var8.getUniqueId().equals(var2.getUniqueId())) {
               TeamStore.Team var9 = this.store.forMember(var2.getUniqueId());
               TeamStore.Team var10 = this.store.forMember(var8.getUniqueId());
               if (var9 != null && var10 != null && var9.id().equals(var10.id()) && !var9.pvpEnabled()) {
                  var1.setCancelled(true);
               }
            }
         }
      }
   }

   private void openTeamMenu(Player var1, TeamStore.Team var2) {
      if (this.store.forMember(var1.getUniqueId()) != null && this.store.forMember(var1.getUniqueId()).id().equals(var2.id())) {
         SakuraZTeam.TeamView var3 = this.teamView(var1);
         List var4 = var2.members()
            .stream()
            .filter(var2x -> this.playerName(var2x).toLowerCase(Locale.ROOT).contains(var3.query()))
            .sorted(this.memberComparator(var2, var3.sort()))
            .toList();
         SakuraZTeam.TeamMenu var5 = new SakuraZTeam.TeamMenu(
            SakuraZTeam.MenuType.TEAM,
            var1.getUniqueId(),
            var2.id(),
            0,
            this.gui.teamSize(),
            List.of(),
            this.guiText(this.gui.teamTitle(), "team", var2.name())
         );
         this.fill(var5.inventory);

         for (int var6 = 0; var6 < this.gui.memberSlots().size() && var6 < var4.size(); var6++) {
            UUID var7 = (UUID)var4.get(var6);
            String var8 = Bukkit.getPlayer(var7) == null ? this.gui.offlineMemberStatus() : this.gui.onlineMemberStatus();
            this.setGuiButton(
               var5.inventory,
               this.gui.memberSlots().get(var6),
               var7.equals(var2.leader()) ? "leader" : "member",
               var7,
               "player",
               this.playerName(var7),
               "team",
               var2.name(),
               "status",
               var8,
               "action",
               this.memberAction(var1, var2, var7)
            );
         }

         int var11 = Math.max(0, this.maxMembers - var2.members().size());
         if (this.hasPermission(var1, var2, TeamStore.MemberPermission.MANAGE_MEMBERS)) {
            int var12 = Math.min(var11, this.gui.memberSlots().size() - var4.size());

            for (int var14 = 0; var14 < var12; var14++) {
               this.setGuiButton(var5.inventory, this.gui.memberSlots().get(var4.size() + var14), "invite");
            }
         }

         this.setGuiButton(
            var5.inventory,
            this.teamControl("search"),
            "search",
            "query",
            var3.query().isEmpty() ? this.configured("gui.search.all-query", "All") : var3.query()
         );
         this.setGuiButton(
            var5.inventory,
            this.teamControl("sort"),
            "sort",
            "join-date",
            this.sortLine(var3.sort(), SakuraZTeam.MemberSort.JOIN_DATE, this.configured("gui.sort-labels.join-date", "Join Date")),
            "permissions",
            this.sortLine(var3.sort(), SakuraZTeam.MemberSort.PERMISSIONS, this.configured("gui.sort-labels.permissions", "Permissions")),
            "money",
            this.moneySortAvailable()
               ? this.sortLine(var3.sort(), SakuraZTeam.MemberSort.MONEY, this.configured("gui.sort-labels.money", "Money"))
               : replaceTokens(this.configured("gui.sort-labels.money-unavailable", "&8• {label}"), "label", this.configured("gui.sort-labels.money", "Money")),
            "alphabetically",
            this.sortLine(var3.sort(), SakuraZTeam.MemberSort.ALPHABETICAL, this.configured("gui.sort-labels.alphabetically", "Alphabetically")),
            "online-members",
            this.sortLine(var3.sort(), SakuraZTeam.MemberSort.ONLINE, this.configured("gui.sort-labels.online-members", "Online Members"))
         );
         boolean var13 = this.hasPermission(var1, var2, TeamStore.MemberPermission.TEAM_CHAT);
         this.setGuiButton(
            var5.inventory, this.teamControl("chat"), !var13 ? "chat-locked" : (this.teamChat.contains(var1.getUniqueId()) ? "chat-enabled" : "chat-disabled")
         );
         boolean var15 = this.hasPermission(var1, var2, TeamStore.MemberPermission.VISIT_HOME);
         this.setGuiButton(var5.inventory, this.teamControl("home"), !var15 ? "home-locked" : (var2.home() == null ? "home-unset" : "home"));
         boolean var9 = this.hasPermission(var1, var2, TeamStore.MemberPermission.MANAGE_PVP);
         String var10 = !var9 ? "pvp-locked" : (var2.pvpEnabled() ? "pvp-on" : "pvp-off");
         this.setGuiButton(var5.inventory, this.teamControl("pvp"), var10, "status", var2.pvpEnabled() ? this.gui.pvpStatusOn() : this.gui.pvpStatusOff());
         var1.openInventory(var5.inventory);
      } else {
         this.tell(var1, "not-in-team");
      }
   }

   private String memberAction(Player var1, TeamStore.Team var2, UUID var3) {
      if (var1.getUniqueId().equals(var2.leader())) {
         return this.gui.leaderMemberAction();
      } else if (!this.hasPermission(var1, var2, TeamStore.MemberPermission.MANAGE_MEMBERS)) {
         return "";
      } else {
         return canKickTarget(var2, var1.getUniqueId(), var3) ? this.gui.managerMemberAction() : this.gui.protectedMemberAction();
      }
   }

   static boolean canKickTarget(TeamStore.Team var0, UUID var1, UUID var2) {
      if (var2 == null || !var0.members().contains(var2) || var2.equals(var0.leader())) {
         return false;
      } else {
         return var1.equals(var0.leader())
            ? true
            : !var0.memberPermissions().getOrDefault(var2, TeamStore.MemberPermissions.none()).has(TeamStore.MemberPermission.MANAGE_MEMBERS);
      }
   }

   private Comparator<UUID> memberComparator(TeamStore.Team var1, SakuraZTeam.MemberSort var2) {
      return switch (var2) {
         case JOIN_DATE -> Comparator.comparingInt(var1.members()::indexOf);
         case PERMISSIONS -> Comparator.<UUID>comparingInt(
               var1x -> var1.memberPermissions().getOrDefault(var1x, TeamStore.MemberPermissions.none()).enabled().size()
                  + (var1x.equals(var1.leader()) ? TeamStore.MemberPermission.values().length : 0)
            )
            .reversed()
            .thenComparingInt(var1.members()::indexOf);
         case MONEY -> Comparator.comparing(this::moneyBalance).reversed().thenComparingInt(var1.members()::indexOf);
         case ALPHABETICAL -> Comparator.comparing(this::playerName, String.CASE_INSENSITIVE_ORDER);
         case ONLINE -> Comparator.<UUID, Boolean>comparing(var0 -> Bukkit.getPlayer(var0) == null).thenComparingInt(var1.members()::indexOf);
      };
   }

   private BigDecimal moneyBalance(UUID var1) {
      if (this.getServer().getPluginManager().isPluginEnabled("PlaceholderAPI") && this.suite().isModuleEnabled("SakuraZCurrencies")) {
         String var2 = PlaceholderAPI.setPlaceholders(Bukkit.getOfflinePlayer(var1), "%icesmp_money_raw%");

         try {
            return new BigDecimal(var2);
         } catch (NumberFormatException var4) {
            if (!this.moneySortWarningLogged) {
               this.getLogger().warning("Could not read %icesmp_money_raw%; money sort is using zero for unreadable balances.");
               this.moneySortWarningLogged = true;
            }

            return BigDecimal.ZERO;
         }
      } else {
         return BigDecimal.ZERO;
      }
   }

   private String sortLine(SakuraZTeam.MemberSort var1, SakuraZTeam.MemberSort var2, String var3) {
      boolean var4 = var1 == var2;
      return replaceTokens(
         this.configured(var4 ? "gui.sort-labels.selected" : "gui.sort-labels.unselected", var4 ? "&a• {label}" : "&f• {label}"), "label", var3
      );
   }

   private void openInviteMenu(Player var1, TeamStore.Team var2, int var3) {
      if (var2.members().contains(var1.getUniqueId()) && this.hasPermission(var1, var2, TeamStore.MemberPermission.MANAGE_MEMBERS)) {
         if (var2.members().size() >= this.maxMembers) {
            this.tell(var1, "team-full");
         } else {
            List var4 = Bukkit.getOnlinePlayers()
               .stream()
               .filter(var1x -> !var1x.getUniqueId().equals(var1.getUniqueId()))
               .filter(var1x -> this.store.forMember(var1x.getUniqueId()) == null)
               .sorted(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER))
               .toList();
            int var5 = this.gui.playerSlots().size();
            int var6 = Math.max(1, (var4.size() + var5 - 1) / var5);
            int var7 = Math.max(0, Math.min(var3, var6 - 1));
            List var8 = var4.stream().map(OfflinePlayer::getUniqueId).toList();
            Component var9 = this.guiText(this.gui.inviteTitle(), "team", var2.name(), "page", Integer.toString(var7 + 1), "pages", Integer.toString(var6));
            SakuraZTeam.TeamMenu var10 = this.playerPageMenu(var1, SakuraZTeam.MenuType.INVITE, var2, var7, var8, var9);
            this.fill(var10.inventory);
            int var11 = var7 * var5;

            for (int var12 = 0; var12 < var5 && var11 + var12 < var4.size(); var12++) {
               Player var13 = (Player)var4.get(var11 + var12);
               this.setGuiButton(
                  var10.inventory, this.gui.playerSlots().get(var12), "invite-player", var13.getUniqueId(), "player", var13.getName(), "team", var2.name()
               );
            }

            this.setGuiButton(var10.inventory, this.playerControl("previous"), var7 > 0 ? "previous" : "previous-disabled");
            this.setGuiButton(var10.inventory, this.playerControl("back"), "back");
            this.setGuiButton(var10.inventory, this.playerControl("next"), var7 + 1 < var6 ? "next" : "next-disabled");
            if (var4.isEmpty()) {
               this.setGuiButton(var10.inventory, this.gui.emptyInviteSlot(), "no-invite-players");
            }

            this.showTeamPage(var1, var10, var9);
         }
      } else {
         this.tell(var1, "permission-required");
      }
   }

   private void openKickMenu(Player var1, TeamStore.Team var2, int var3) {
      if (!this.hasPermission(var1, var2, TeamStore.MemberPermission.MANAGE_MEMBERS)) {
         this.tell(var1, "permission-required");
      } else {
         List var4 = var2.members()
            .stream()
            .filter(var2x -> canKickTarget(var2, var1.getUniqueId(), var2x))
            .sorted(Comparator.comparing(this::playerName, String.CASE_INSENSITIVE_ORDER))
            .toList();
         int var5 = this.gui.playerSlots().size();
         int var6 = Math.max(1, (var4.size() + var5 - 1) / var5);
         int var7 = Math.max(0, Math.min(var3, var6 - 1));
         Component var8 = this.guiText(this.gui.kickTitle(), "team", var2.name(), "page", Integer.toString(var7 + 1), "pages", Integer.toString(var6));
         SakuraZTeam.TeamMenu var9 = this.playerPageMenu(var1, SakuraZTeam.MenuType.KICK, var2, var7, var4, var8);
         this.fill(var9.inventory);
         int var10 = var7 * var5;

         for (int var11 = 0; var11 < var5 && var10 + var11 < var4.size(); var11++) {
            UUID var12 = (UUID)var4.get(var10 + var11);
            this.setGuiButton(var9.inventory, this.gui.playerSlots().get(var11), "kick-player", var12, "player", this.playerName(var12), "team", var2.name());
         }

         this.setGuiButton(var9.inventory, this.playerControl("previous"), var7 > 0 ? "previous" : "previous-disabled");
         this.setGuiButton(var9.inventory, this.playerControl("back"), "back");
         this.setGuiButton(var9.inventory, this.playerControl("next"), var7 + 1 < var6 ? "next" : "next-disabled");
         if (var4.isEmpty()) {
            this.setGuiButton(var9.inventory, this.gui.emptyKickSlot(), "no-kick-members");
         }

         this.showTeamPage(var1, var9, var8);
      }
   }

   private SakuraZTeam.TeamMenu playerPageMenu(Player var1, SakuraZTeam.MenuType var2, TeamStore.Team var3, int var4, List<UUID> var5, Component var6) {
      Inventory var7 = var1.getOpenInventory().getTopInventory();
      if (var7.getHolder() instanceof SakuraZTeam.TeamMenu var8
         && var8.type == var2
         && var8.viewer.equals(var1.getUniqueId())
         && var8.teamId.equals(var3.id())
         && var8.inventory.getSize() == this.gui.playerSize()) {
         var8.page = var4;
         var8.targets = List.copyOf(var5);
         return var8;
      } else {
         return new SakuraZTeam.TeamMenu(var2, var1.getUniqueId(), var3.id(), var4, this.gui.playerSize(), var5, var6);
      }
   }

   private void showTeamPage(Player var1, SakuraZTeam.TeamMenu var2, Component var3) {
      if (var1.getOpenInventory().getTopInventory() == var2.inventory) {
         var1.getOpenInventory().setTitle(LegacyComponentSerializer.legacySection().serialize(var3));
      } else {
         var1.openInventory(var2.inventory);
      }
   }

   private void openPermissionsMenu(Player var1, TeamStore.Team var2, UUID var3, int var4) {
      if (!var1.getUniqueId().equals(var2.leader())) {
         this.tell(var1, "permission-required");
      } else if (!var2.members().contains(var3)) {
         this.tell(var1, "not-team-member", "player", this.playerName(var3));
      } else {
         SakuraZTeam.TeamMenu var5 = new SakuraZTeam.TeamMenu(
            SakuraZTeam.MenuType.PERMISSIONS,
            var1.getUniqueId(),
            var2.id(),
            var4,
            this.gui.permissionSize(),
            List.of(),
            var3,
            this.guiText(this.gui.permissionTitle(), "player", this.playerName(var3), "team", var2.name())
         );
         this.fill(var5.inventory);

         for (TeamStore.MemberPermission var9 : TeamStore.MemberPermission.values()) {
            boolean var10 = this.hasPermission(var3, var2, var9);
            String var11 = "permission-" + var9.configKey() + (var10 ? "-on" : "-off");
            if (var9 == TeamStore.MemberPermission.MANAGE_PVP) {
               this.setGuiButton(
                  var5.inventory,
                  this.gui.permissionControls().get(var9.configKey()),
                  var11,
                  "player",
                  this.playerName(var3),
                  "status",
                  var10 ? this.gui.pvpStatusOn() : this.gui.pvpStatusOff()
               );
            } else {
               this.setGuiButton(var5.inventory, this.gui.permissionControls().get(var9.configKey()), var11, "player", this.playerName(var3));
            }
         }

         boolean var12 = !var3.equals(var2.leader()) && this.hasPermission(var1, var2, TeamStore.MemberPermission.MANAGE_MEMBERS);
         this.setGuiButton(
            var5.inventory, this.gui.permissionControls().get("kick"), var12 ? "permission-kick" : "permission-kick-disabled", "player", this.playerName(var3)
         );
         this.setGuiButton(var5.inventory, this.gui.permissionControls().get("back"), "permission-back");
         var1.openInventory(var5.inventory);
      }
   }

   private void openMemberKickMenu(Player var1, TeamStore.Team var2, UUID var3) {
      if (!this.hasPermission(var1, var2, TeamStore.MemberPermission.MANAGE_MEMBERS)) {
         this.tell(var1, "permission-required");
      } else if (!canKickTarget(var2, var1.getUniqueId(), var3)) {
         this.tell(var1, "cannot-kick-protected");
      } else {
         SakuraZTeam.TeamMenu var4 = new SakuraZTeam.TeamMenu(
            SakuraZTeam.MenuType.MEMBER_KICK,
            var1.getUniqueId(),
            var2.id(),
            0,
            this.gui.permissionSize(),
            List.of(),
            var3,
            this.guiText(this.gui.memberKickTitle(), "player", this.playerName(var3), "team", var2.name())
         );
         this.fill(var4.inventory);
         this.setGuiButton(var4.inventory, this.gui.memberKickTargetSlot(), "kick-target", var3, "player", this.playerName(var3), "team", var2.name());
         this.setGuiButton(var4.inventory, this.gui.permissionControls().get("kick"), "permission-kick", "player", this.playerName(var3));
         this.setGuiButton(var4.inventory, this.gui.permissionControls().get("back"), "permission-back");
         var1.openInventory(var4.inventory);
      }
   }

   private void handleMenuClick(Player var1, SakuraZTeam.TeamMenu var2, int var3) {
      if (var1.getUniqueId().equals(var2.viewer)) {
         TeamStore.Team var4 = this.store.get(var2.teamId);
         if (var4 == null || !var4.members().contains(var1.getUniqueId())) {
            var1.closeInventory();
            this.tell(var1, "not-in-team");
         } else if (var2.type == SakuraZTeam.MenuType.TEAM) {
            if (var3 == this.teamControl("search")) {
               this.openSearchDialog(var1);
            } else if (var3 == this.teamControl("sort")) {
               this.cycleSort(var1, var4);
            } else if (var3 == this.teamControl("chat")) {
               this.toggleTeamChat(var1, 1);
               this.openTeamMenu(var1, var4);
            } else if (var3 == this.teamControl("home")) {
               this.teleportHome(var1, var4);
            } else if (var3 == this.teamControl("pvp")) {
               if (!this.hasPermission(var1, var4, TeamStore.MemberPermission.MANAGE_PVP)) {
                  this.tell(var1, "permission-required");
               } else {
                  this.saveTeam(var1, var4, var4.withPvpEnabled(!var4.pvpEnabled()), "pvp-updated");
               }

               this.openTeamMenu(var1, this.store.get(var4.id()));
            } else {
               int var10 = this.gui.memberSlots().indexOf(var3);
               if (var10 >= 0) {
                  List var11 = this.visibleMembers(var4, var1);
                  int var13 = this.hasPermission(var1, var4, TeamStore.MemberPermission.MANAGE_MEMBERS)
                     ? Math.min(Math.max(0, this.maxMembers - var4.members().size()), Math.max(0, this.gui.memberSlots().size() - var11.size()))
                     : 0;
                  if (var10 < var11.size()) {
                     UUID var14 = (UUID)var11.get(var10);
                     if (var1.getUniqueId().equals(var4.leader())) {
                        this.openPermissionsMenu(var1, var4, var14, var2.page);
                     } else if (this.hasPermission(var1, var4, TeamStore.MemberPermission.MANAGE_MEMBERS)) {
                        this.openMemberKickMenu(var1, var4, var14);
                     } else {
                        this.tell(var1, "permission-required");
                     }
                  } else if (var10 - var11.size() < var13) {
                     this.openInviteMenu(var1, var4, 0);
                  }
               }
            }
         } else if (var2.type == SakuraZTeam.MenuType.PERMISSIONS) {
            this.handlePermissionMenuClick(var1, var2, var4, var3);
         } else if (var2.type == SakuraZTeam.MenuType.MEMBER_KICK) {
            this.handleMemberKickMenuClick(var1, var2, var4, var3);
         } else if (var3 == this.playerControl("back")) {
            this.openTeamMenu(var1, var4);
         } else if (var3 == this.playerControl("previous") && var2.page > 0) {
            IceMenuSounds.page(var1);
            if (var2.type == SakuraZTeam.MenuType.INVITE) {
               this.openInviteMenu(var1, var4, var2.page - 1);
            } else {
               this.openKickMenu(var1, var4, var2.page - 1);
            }
         } else if (var3 == this.playerControl("next")) {
            int var9 = Math.max(1, (var2.targets.size() + this.gui.playerSlots().size() - 1) / this.gui.playerSlots().size());
            if (var2.page + 1 < var9) {
               IceMenuSounds.page(var1);
               if (var2.type == SakuraZTeam.MenuType.INVITE) {
                  this.openInviteMenu(var1, var4, var2.page + 1);
               } else {
                  this.openKickMenu(var1, var4, var2.page + 1);
               }
            }
         } else {
            int var5 = this.gui.playerSlots().indexOf(var3);
            if (var5 >= 0) {
               int var6 = var2.page * this.gui.playerSlots().size() + var5;
               if (var2.type == SakuraZTeam.MenuType.INVITE) {
                  if (var6 >= var2.targets.size()) {
                     return;
                  }

                  UUID var7 = var2.targets.get(var6);
                  Player var8 = Bukkit.getPlayer(var7);
                  if (var8 == null) {
                     this.tell(var1, "player-not-online", "player", this.playerName(var7));
                     this.openInviteMenu(var1, var4, var2.page);
                     return;
                  }

                  this.sendInvitation(var1, var8, var4);
                  this.openTeamMenu(var1, this.store.get(var4.id()));
               } else {
                  if (var6 >= var2.targets.size()) {
                     return;
                  }

                  this.kickMember(var1, var4, var2.targets.get(var6));
                  TeamStore.Team var12 = this.store.get(var4.id());
                  if (var12 != null) {
                     this.openTeamMenu(var1, var12);
                  }
               }
            }
         }
      }
   }

   private List<UUID> visibleMembers(TeamStore.Team var1, Player var2) {
      SakuraZTeam.TeamView var3 = this.teamView(var2);
      return var1.members()
         .stream()
         .filter(var2x -> this.playerName(var2x).toLowerCase(Locale.ROOT).contains(var3.query()))
         .sorted(this.memberComparator(var1, var3.sort()))
         .toList();
   }

   private void cycleSort(Player var1, TeamStore.Team var2) {
      SakuraZTeam.TeamView var3 = this.teamView(var1);
      SakuraZTeam.MemberSort[] var4 = SakuraZTeam.MemberSort.values();
      int var5 = var3.sort().ordinal();
      SakuraZTeam.MemberSort var6 = var4[(var5 + 1) % var4.length];
      if (var6 == SakuraZTeam.MemberSort.MONEY && !this.moneySortAvailable()) {
         this.tell(var1, "money-sort-unavailable");
         var6 = SakuraZTeam.MemberSort.ALPHABETICAL;
      }

      this.teamViews.put(var1.getUniqueId(), new SakuraZTeam.TeamView(var3.query(), var6));
      this.openTeamMenu(var1, var2);
   }

   private boolean moneySortAvailable() {
      return this.getServer().getPluginManager().isPluginEnabled("PlaceholderAPI") && this.suite().isModuleEnabled("SakuraZCurrencies");
   }

   private void handlePermissionMenuClick(Player var1, SakuraZTeam.TeamMenu var2, TeamStore.Team var3, int var4) {
      if (!var1.getUniqueId().equals(var3.leader())) {
         this.tell(var1, "permission-required");
         this.openTeamMenu(var1, var3);
      } else {
         UUID var5 = var2.permissionTarget;
         if (var5 == null || !var3.members().contains(var5)) {
            var1.closeInventory();
         } else if (var4 == this.gui.permissionControls().get("back")) {
            this.openTeamMenu(var1, var3);
         } else if (var4 == this.gui.permissionControls().get("kick")) {
            if (var5.equals(var3.leader())) {
               this.tell(var1, "leader-cannot-be-kicked");
            } else {
               this.kickMember(var1, var3, var5);
               TeamStore.Team var12 = this.store.get(var3.id());
               if (var12 != null) {
                  this.openTeamMenu(var1, var12);
               }
            }
         } else if (!var3.leader().equals(var1.getUniqueId())) {
            this.tell(var1, "permission-required");
         } else {
            TeamStore.MemberPermission var6 = null;

            for (TeamStore.MemberPermission var10 : TeamStore.MemberPermission.values()) {
               if (var4 == this.gui.permissionControls().get(var10.configKey())) {
                  var6 = var10;
                  break;
               }
            }

            if (var6 != null && !var5.equals(var3.leader())) {
               TeamStore.MemberPermissions var13 = var3.memberPermissions().getOrDefault(var5, TeamStore.MemberPermissions.none());
               boolean var14 = !var13.has(var6);

               try {
                  this.saveTeam(var1, var3, var3.withPermission(var5, var6, var14), "permission-updated");
               } catch (IllegalArgumentException var11) {
                  this.tell(var1, "team-changed");
                  return;
               }

               if (var6 == TeamStore.MemberPermission.TEAM_CHAT && !var14) {
                  this.teamChat.remove(var5);
               }

               TeamStore.Team var15 = this.store.get(var3.id());
               if (var15 != null) {
                  this.openPermissionsMenu(var1, var15, var5, var2.page);
               }
            }
         }
      }
   }

   private void handleMemberKickMenuClick(Player var1, SakuraZTeam.TeamMenu var2, TeamStore.Team var3, int var4) {
      if (var4 == this.gui.permissionControls().get("back")) {
         this.openTeamMenu(var1, var3);
      } else if (var4 == this.gui.permissionControls().get("kick")) {
         UUID var5 = var2.permissionTarget;
         if (var5 == null) {
            var1.closeInventory();
         } else {
            this.kickMember(var1, var3, var5);
            TeamStore.Team var6 = this.store.get(var3.id());
            if (var6 != null) {
               this.openTeamMenu(var1, var6);
            }
         }
      }
   }

   @EventHandler
   public void onInventoryClick(InventoryClickEvent var1) {
      Inventory var2 = var1.getView().getTopInventory();
      if (var2.getHolder() instanceof SakuraZTeam.TeamMenu var3) {
         var1.setCancelled(true);
         if (var1.getWhoClicked() instanceof Player var6 && var1.getClickedInventory() == var2) {
            this.handleMenuClick(var6, var3, var1.getRawSlot());
         }
      }
   }

   @EventHandler
   public void onInventoryDrag(InventoryDragEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof SakuraZTeam.TeamMenu) {
         var1.setCancelled(true);
      }
   }

   @EventHandler
   public void onQuit(PlayerQuitEvent var1) {
      UUID var2 = var1.getPlayer().getUniqueId();
      this.teamChat.remove(var2);
      this.teamViews.remove(var2);
   }

   private boolean hasPermission(Player var1, TeamStore.Team var2, TeamStore.MemberPermission var3) {
      return var1 != null && this.hasPermission(var1.getUniqueId(), var2, var3);
   }

   private boolean hasPermission(UUID var1, TeamStore.Team var2, TeamStore.MemberPermission var3) {
      if (var2.leader().equals(var1)) {
         return true;
      }

      TeamStore.MemberPermissions var4 = var2.memberPermissions().get(var1);
      return var4 != null && var4.has(var3);
   }

   private TeamStore.Team requireMember(Player var1) {
      TeamStore.Team var2 = this.store.forMember(var1.getUniqueId());
      if (var2 == null) {
         this.tell(var1, "not-in-team");
      }

      return var2;
   }

   private void notifyMembers(UUID var1, UUID var2, String var3, String... var4) {
      TeamStore.Team var5 = this.store.get(var1);
      if (var5 != null) {
         Component var6 = this.message(var3, var4);

         for (UUID var8 : var5.members()) {
            if (!var8.equals(var2)) {
               Player var9 = Bukkit.getPlayer(var8);
               if (var9 != null) {
                  var9.sendMessage(var6);
               }
            }
         }
      }
   }

   private void clearInvitations(UUID var1) {
      this.invitations.values().forEach(var1x -> var1x.remove(var1));
      this.invitations.values().removeIf(Map::isEmpty);
   }

   private String playerName(UUID var1) {
      OfflinePlayer var2 = Bukkit.getOfflinePlayer(var1);
      return var2.getName() == null ? var1.toString() : var2.getName();
   }

   private void showAvailableCommands(Player var1) {
      this.tell(var1, this.store.forMember(var1.getUniqueId()) == null ? "not-in-team-help" : "unknown-command");
   }

   private void saveFailed(Player var1, String var2, IOException var3) {
      this.getLogger().log(Level.SEVERE, "Could not " + var2 + "; team data was not changed.", var3);
      this.tell(var1, "save-failed");
   }

   private void tell(Player var1, String var2, String... var3) {
      var1.sendMessage(this.message(var2, var3));
   }

   private Component message(String var1, String... var2) {
      String var3 = this.configured("messages." + var1, "&cMissing message: " + var1);
      return color(replaceTokens(var3, var2));
   }

   private Component guiText(String var1, String... var2) {
      return color(replaceTokens(var1, var2));
   }

   static String replaceTokens(String var0, String... var1) {
      for (byte var2 = 0; var2 + 1 < var1.length; var2 += 2) {
         var0 = var0.replace("{" + var1[var2] + "}", var1[var2 + 1]);
      }

      return var0;
   }

   static List<Component> guiLore(String var0, String... var1) {
      String var2 = SuiteText.expandNewlines(replaceTokens(var0, var1));
      return var2.isEmpty()
         ? null
         : Arrays.stream(var2.split("\\R", -1)).map(SakuraZTeam::color).map(var0x -> var0x.decoration(TextDecoration.ITALIC, false)).toList();
   }

   private String configured(String var1, String var2) {
      FileConfiguration var3 = this.settingsConfig;
      String var4 = var3 == null ? null : var3.getString(var1);
      if (var4 != null) {
         return var4;
      }

      this.getLogger().warning("Missing config value " + var1 + "; using the built-in default.");
      return var2;
   }

   private static Component color(String var0) {
      Matcher var1 = HEX_COLOR.matcher(var0);
      StringBuffer var2 = new StringBuffer();

      while (var1.find()) {
         StringBuilder var3 = new StringBuilder("§x");

         for (char var7 : var1.group(1).toCharArray()) {
            var3.append('§').append(var7);
         }

         var1.appendReplacement(var2, Matcher.quoteReplacement(var3.toString()));
      }

      var1.appendTail(var2);
      return LegacyComponentSerializer.legacySection().deserialize(ChatColor.translateAlternateColorCodes('&', var2.toString()));
   }

   private int teamControl(String var1) {
      return this.gui.teamControls().get(var1);
   }

   private int playerControl(String var1) {
      return this.gui.playerControls().get(var1);
   }

   private void setGuiButton(Inventory var1, int var2, String var3, String... var4) {
      this.setGuiButton(var1, var2, var3, null, var4);
   }

   private void setGuiButton(Inventory var1, int var2, String var3, UUID var4, String... var5) {
      SakuraZTeam.GuiButton var6 = this.gui.button(var3);
      ItemStack var7 = new ItemStack(var6.material());
      ItemMeta var8 = var7.getItemMeta();
      boolean var9 = var4 != null && var8 instanceof SkullMeta;
      if (var4 != null && var8 instanceof SkullMeta var10) {
         var10.setOwningPlayer(Bukkit.getOfflinePlayer(var4));
      }

      var8.displayName(this.guiText(var6.name(), var5).decoration(TextDecoration.ITALIC, false));
      var8.lore(guiLore(var6.lore(), var5));
      var7.setItemMeta(var8);
      if (var9) {
         hideProfileTooltip(var7);
      }

      var1.setItem(var2, var7);
   }

   static void hideProfileTooltip(ItemStack var0) {
      var0.setData(DataComponentTypes.TOOLTIP_DISPLAY, profileTooltipDisplay());
   }

   static TooltipDisplay profileTooltipDisplay() {
      return (TooltipDisplay)TooltipDisplay.tooltipDisplay()
         .hideTooltip(false)
         .addHiddenComponents(new DataComponentType[]{DataComponentTypes.PROFILE})
         .build();
   }

   private void fill(Inventory var1) {
      ItemStack var2 = new ItemStack(this.gui.fillMaterial());
      ItemMeta var3 = var2.getItemMeta();
      var3.displayName(this.guiText(this.gui.fillName()).decoration(TextDecoration.ITALIC, false));
      if (!this.gui.fillLore().isEmpty()) {
         var3.lore(SuiteText.lines(this.gui.fillLore()).stream().map(SakuraZTeam::color).map(var0 -> var0.decoration(TextDecoration.ITALIC, false)).toList());
      }

      var2.setItemMeta(var3);

      for (int var4 = 0; var4 < var1.getSize(); var4++) {
         var1.setItem(var4, var2);
      }
   }

   private static String joinArgs(String[] var0, int var1) {
      if (var1 >= var0.length) {
         return "";
      }

      String var2 = String.join(" ", Arrays.copyOfRange(var0, var1, var0.length)).strip();
      return var2.length() >= 2 && var2.startsWith("\"") && var2.endsWith("\"") ? var2.substring(1, var2.length() - 1).strip() : var2;
   }

   private static List<String> matching(List<String> var0, String var1) {
      String var2 = var1.toLowerCase(Locale.ROOT);
      return var0.stream().filter(var1x -> var1x.toLowerCase(Locale.ROOT).startsWith(var2)).toList();
   }

   private record GuiButton(Material material, String name, String lore) {
   }

   private record GuiSettings(
      int teamSize,
      List<Integer> memberSlots,
      Map<String, Integer> teamControls,
      int playerSize,
      List<Integer> playerSlots,
      Map<String, Integer> playerControls,
      int permissionSize,
      Map<String, Integer> permissionControls,
      int emptyInviteSlot,
      int emptyKickSlot,
      Material fillMaterial,
      String fillName,
      String fillLore,
      String teamTitle,
      String permissionTitle,
      String memberKickTitle,
      int memberKickTargetSlot,
      String inviteTitle,
      String kickTitle,
      String onlineMemberStatus,
      String offlineMemberStatus,
      String pvpStatusOn,
      String pvpStatusOff,
      String leaderMemberAction,
      String managerMemberAction,
      String protectedMemberAction,
      Map<String, SakuraZTeam.GuiButton> buttons
   ) {
      GuiSettings(
         int teamSize,
         List<Integer> memberSlots,
         Map<String, Integer> teamControls,
         int playerSize,
         List<Integer> playerSlots,
         Map<String, Integer> playerControls,
         int permissionSize,
         Map<String, Integer> permissionControls,
         int emptyInviteSlot,
         int emptyKickSlot,
         Material fillMaterial,
         String fillName,
         String fillLore,
         String teamTitle,
         String permissionTitle,
         String memberKickTitle,
         int memberKickTargetSlot,
         String inviteTitle,
         String kickTitle,
         String onlineMemberStatus,
         String offlineMemberStatus,
         String pvpStatusOn,
         String pvpStatusOff,
         String leaderMemberAction,
         String managerMemberAction,
         String protectedMemberAction,
         Map<String, SakuraZTeam.GuiButton> buttons
      ) {
         memberSlots = List.copyOf(memberSlots);
         teamControls = Map.copyOf(teamControls);
         playerSlots = List.copyOf(playerSlots);
         playerControls = Map.copyOf(playerControls);
         permissionControls = Map.copyOf(permissionControls);
         buttons = Map.copyOf(buttons);
         this.teamSize = teamSize;
         this.memberSlots = memberSlots;
         this.teamControls = teamControls;
         this.playerSize = playerSize;
         this.playerSlots = playerSlots;
         this.playerControls = playerControls;
         this.permissionSize = permissionSize;
         this.permissionControls = permissionControls;
         this.emptyInviteSlot = emptyInviteSlot;
         this.emptyKickSlot = emptyKickSlot;
         this.fillMaterial = fillMaterial;
         this.fillName = fillName;
         this.fillLore = fillLore;
         this.teamTitle = teamTitle;
         this.permissionTitle = permissionTitle;
         this.memberKickTitle = memberKickTitle;
         this.memberKickTargetSlot = memberKickTargetSlot;
         this.inviteTitle = inviteTitle;
         this.kickTitle = kickTitle;
         this.onlineMemberStatus = onlineMemberStatus;
         this.offlineMemberStatus = offlineMemberStatus;
         this.pvpStatusOn = pvpStatusOn;
         this.pvpStatusOff = pvpStatusOff;
         this.leaderMemberAction = leaderMemberAction;
         this.managerMemberAction = managerMemberAction;
         this.protectedMemberAction = protectedMemberAction;
         this.buttons = buttons;
      }

      SakuraZTeam.GuiButton button(String var1) {
         return this.buttons.get(var1);
      }
   }

   private record Invitation(UUID teamId, long expiresAt) {
   }

   private enum MemberSort {
      JOIN_DATE,
      PERMISSIONS,
      MONEY,
      ALPHABETICAL,
      ONLINE;
   }

   private enum MenuType {
      TEAM,
      INVITE,
      KICK,
      PERMISSIONS,
      MEMBER_KICK;
   }

   private record PluginSettings(
      int maxMembers, int maxTeamNameLength, int inviteTimeoutSeconds, String chatFormat, String noTeamPlaceholder, SakuraZTeam.GuiSettings gui
   ) {
   }

   private static final class TeamMenu implements InventoryHolder {
      private final SakuraZTeam.MenuType type;
      private final UUID viewer;
      private final UUID teamId;
      private int page;
      private List<UUID> targets;
      private final UUID permissionTarget;
      private final Inventory inventory;

      TeamMenu(SakuraZTeam.MenuType var1, UUID var2, UUID var3, int var4, int var5, List<UUID> var6, Component var7) {
         this(var1, var2, var3, var4, var5, var6, null, var7);
      }

      TeamMenu(SakuraZTeam.MenuType var1, UUID var2, UUID var3, int var4, int var5, List<UUID> var6, UUID var7, Component var8) {
         this.type = var1;
         this.viewer = var2;
         this.teamId = var3;
         this.page = var4;
         this.targets = List.copyOf(var6);
         this.permissionTarget = var7;
         this.inventory = Bukkit.createInventory(this, var5, var8);
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private record TeamView(String query, SakuraZTeam.MemberSort sort) {
   }
}
