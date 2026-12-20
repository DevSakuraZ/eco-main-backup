import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

final class TeamStore {
   private static final int MAX_STORED_TEAM_NAME_LENGTH = 64;
   private static final int MAX_STORED_TEAM_MEMBERS = 1000;
   private final Path file;
   private volatile Map<UUID, TeamStore.Team> teams = Map.of();
   private volatile Map<UUID, TeamStore.Team> memberships = Map.of();

   TeamStore(Path var1) throws IOException, InvalidConfigurationException {
      this.file = var1;
      this.load();
   }

   static boolean validName(String var0) {
      return validName(var0, 12);
   }

   static boolean validName(String var0, int var1) {
      return var0 != null && var1 >= 1 && !var0.isBlank() && var0.equals(var0.strip()) && var0.codePointCount(0, var0.length()) <= var1
         ? var0.codePoints().noneMatch(var0x -> Character.isISOControl(var0x) || var0x == 38 || var0x == 167)
         : false;
   }

   TeamStore.Team get(UUID var1) {
      return this.teams.get(var1);
   }

   TeamStore.Team forMember(UUID var1) {
      return this.memberships.get(var1);
   }

   TeamStore.Team findByName(String var1) {
      return var1 == null ? null : this.teams.values().stream().filter(var1x -> var1x.name().equalsIgnoreCase(var1.strip())).findFirst().orElse(null);
   }

   List<TeamStore.Team> all() {
      return List.copyOf(this.teams.values());
   }

   void create(TeamStore.Team var1) throws IOException {
      if (this.teams.containsKey(var1.id())) {
         throw new IllegalArgumentException("Team already exists");
      }

      HashMap var2 = new HashMap<>(this.teams);
      var2.put(var1.id(), var1);
      this.commit(var2);
   }

   boolean replace(TeamStore.Team var1, TeamStore.Team var2) throws IOException {
      if (Objects.equals(this.teams.get(var1.id()), var1) && var1.id().equals(var2.id())) {
         HashMap var3 = new HashMap<>(this.teams);
         var3.put(var2.id(), var2);
         this.commit(var3);
         return true;
      } else {
         return false;
      }
   }

   boolean delete(TeamStore.Team var1) throws IOException {
      if (!Objects.equals(this.teams.get(var1.id()), var1)) {
         return false;
      }

      HashMap var2 = new HashMap<>(this.teams);
      var2.remove(var1.id());
      this.commit(var2);
      return true;
   }

   private void load() throws IOException, InvalidConfigurationException {
      if (Files.exists(this.file)) {
         YamlConfiguration var1 = new YamlConfiguration();
         var1.load(this.file.toFile());
         if (var1.getInt("version", -1) != 1) {
            throw new IOException("Unsupported teams.yml version");
         }

         ConfigurationSection var2 = var1.getConfigurationSection("teams");
         if (var2 == null) {
            throw new IOException("Missing teams section in teams.yml");
         }

         HashMap var3 = new HashMap();

         for (String var5 : var2.getKeys(false)) {
            UUID var6 = parseUuid(var5, "team id");
            ConfigurationSection var7 = var2.getConfigurationSection(var5);
            if (var7 == null) {
               throw new IOException("Invalid team entry: " + var5);
            }

            UUID var8 = parseUuid(requiredString(var7, "leader"), "team leader");
            ArrayList var9 = new ArrayList();

            for (String var11 : var7.getStringList("members")) {
               var9.add(parseUuid(var11, "team member"));
            }

            TeamStore.Home var24 = null;
            if (!var7.isConfigurationSection("home")) {
               if (var7.contains("home")) {
                  throw new IOException("Invalid team home for " + var5);
               }
            } else {
               ConfigurationSection var25 = var7.getConfigurationSection("home");
               String var12 = requiredString(var25, "world");

               for (String var14 : List.of("x", "y", "z", "yaw", "pitch")) {
                  if (!var25.isDouble(var14) && !var25.isInt(var14) && !var25.isLong(var14)) {
                     throw new IOException("Invalid team home coordinate: " + var14);
                  }
               }

               var24 = new TeamStore.Home(
                  var12, var25.getDouble("x"), var25.getDouble("y"), var25.getDouble("z"), (float)var25.getDouble("yaw"), (float)var25.getDouble("pitch")
               );
            }

            HashMap var26 = new HashMap();
            ConfigurationSection var27 = var7.getConfigurationSection("permissions");
            if (var27 != null) {
               for (String var30 : var27.getKeys(false)) {
                  UUID var15 = parseUuid(var30, "permission member");
                  ConfigurationSection var16 = var27.getConfigurationSection(var30);
                  if (var16 == null) {
                     throw new IOException("Invalid permissions for " + var30);
                  }

                  HashSet var17 = new HashSet();

                  for (TeamStore.MemberPermission var21 : TeamStore.MemberPermission.values()) {
                     String var22 = var21.configKey();
                     if (var16.contains(var22) && !var16.isBoolean(var22)) {
                        throw new IOException("Invalid permission value: " + var22);
                     }

                     if (var16.getBoolean(var22, false)) {
                        var17.add(var21);
                     }
                  }

                  if (!var17.isEmpty()) {
                     var26.put(var15, new TeamStore.MemberPermissions(var17));
                  }
               }
            }

            if (var7.contains("pvp-enabled") && !var7.isBoolean("pvp-enabled")) {
               throw new IOException("Invalid team PvP setting for " + var5);
            }

            TeamStore.Team var29;
            try {
               var29 = new TeamStore.Team(var6, requiredString(var7, "name"), var8, var9, var24, var7.getBoolean("pvp-enabled", false), var26);
            } catch (IllegalArgumentException var23) {
               throw new IOException("Invalid team data for " + var5, var23);
            }

            if (var3.put(var6, var29) != null) {
               throw new IOException("Duplicate team id: " + var5);
            }
         }

         validate(var3);
         this.publish(var3);
      }
   }

   private static UUID parseUuid(String var0, String var1) throws IOException {
      try {
         return UUID.fromString(var0);
      } catch (IllegalArgumentException | NullPointerException var3) {
         throw new IOException("Invalid " + var1 + " in teams.yml", var3);
      }
   }

   private static String requiredString(ConfigurationSection var0, String var1) throws IOException {
      String var2 = var0.getString(var1);
      if (var2 != null && !var2.isBlank()) {
         return var2;
      } else {
         throw new IOException("Missing " + var1 + " in teams.yml");
      }
   }

   private void commit(Map<UUID, TeamStore.Team> var1) throws IOException {
      validate(var1);
      this.save(var1);
      this.publish(var1);
   }

   private static void validate(Map<UUID, TeamStore.Team> var0) {
      HashSet var1 = new HashSet();
      HashSet var2 = new HashSet();

      for (TeamStore.Team var4 : var0.values()) {
         String var5 = var4.name().toLowerCase(Locale.ROOT);
         if (!var1.add(var5)) {
            throw new IllegalArgumentException("A team with that name already exists");
         }

         for (UUID var7 : var4.members()) {
            if (!var2.add(var7)) {
               throw new IllegalArgumentException("A player cannot join multiple teams");
            }
         }
      }
   }

   private void publish(Map<UUID, TeamStore.Team> var1) {
      HashMap var2 = new HashMap();

      for (TeamStore.Team var4 : var1.values()) {
         for (UUID var6 : var4.members()) {
            var2.put(var6, var4);
         }
      }

      this.teams = Map.copyOf(var1);
      this.memberships = Map.copyOf(var2);
   }

   private void save(Map<UUID, TeamStore.Team> var1) throws IOException {
      YamlConfiguration var2 = new YamlConfiguration();
      var2.set("version", 1);
      var2.createSection("teams");

      for (TeamStore.Team var4 : var1.values()) {
         String var5 = "teams." + var4.id();
         var2.set(var5 + ".name", var4.name());
         var2.set(var5 + ".leader", var4.leader().toString());
         var2.set(var5 + ".members", var4.members().stream().map(UUID::toString).toList());
         var2.set(var5 + ".pvp-enabled", var4.pvpEnabled());
         var4.memberPermissions().forEach((var2x, var3) -> {
            for (TeamStore.MemberPermission var7 : TeamStore.MemberPermission.values()) {
               var2.set(var5 + ".permissions." + var2x + "." + var7.configKey(), var3.has(var7));
            }
         });
         if (var4.home() != null) {
            var2.set(var5 + ".home.world", var4.home().world());
            var2.set(var5 + ".home.x", var4.home().x());
            var2.set(var5 + ".home.y", var4.home().y());
            var2.set(var5 + ".home.z", var4.home().z());
            var2.set(var5 + ".home.yaw", var4.home().yaw());
            var2.set(var5 + ".home.pitch", var4.home().pitch());
         }
      }

      Path var17 = this.file.toAbsolutePath().getParent();
      Files.createDirectories(var17);
      Path var18 = Files.createTempFile(var17, "teams-", ".tmp");

      try {
         try (FileChannel var19 = FileChannel.open(var18, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            ByteBuffer var6 = StandardCharsets.UTF_8.encode(var2.saveToString());

            while (var6.hasRemaining()) {
               var19.write(var6);
            }

            var19.force(true);
         }

         try {
            Files.move(var18, this.file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
         } catch (AtomicMoveNotSupportedException var14) {
            Files.move(var18, this.file, StandardCopyOption.REPLACE_EXISTING);
         }
      } finally {
         Files.deleteIfExists(var18);
      }
   }

   record Home(String world, double x, double y, double z, float yaw, float pitch) {
      Home(String world, double x, double y, double z, float yaw, float pitch) {
         if (world != null
            && !world.isBlank()
            && Double.isFinite(x)
            && Double.isFinite(y)
            && Double.isFinite(z)
            && Float.isFinite(yaw)
            && Float.isFinite(pitch)) {
            world = world.strip();
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.pitch = pitch;
         } else {
            throw new IllegalArgumentException("Invalid team home");
         }
      }
   }

   enum MemberPermission {
      MANAGE_MEMBERS("manage-members"),
      EDIT_HOME("edit-home"),
      VISIT_HOME("visit-home"),
      MANAGE_PVP("manage-pvp"),
      TEAM_CHAT("team-chat");

      private final String configKey;

      MemberPermission(String nullxx) {
         this.configKey = nullxx;
      }

      String configKey() {
         return this.configKey;
      }
   }

   record MemberPermissions(Set<TeamStore.MemberPermission> enabled) {
      MemberPermissions(Set<TeamStore.MemberPermission> enabled) {
         enabled = Set.copyOf(enabled);
         this.enabled = enabled;
      }

      static TeamStore.MemberPermissions none() {
         return new TeamStore.MemberPermissions(Set.of());
      }

      boolean has(TeamStore.MemberPermission var1) {
         return this.enabled.contains(var1);
      }

      TeamStore.MemberPermissions with(TeamStore.MemberPermission var1, boolean var2) {
         HashSet var3 = new HashSet<>(this.enabled);
         if (var2) {
            var3.add(var1);
         } else {
            var3.remove(var1);
         }

         return new TeamStore.MemberPermissions(var3);
      }
   }

   record Team(
      UUID id, String name, UUID leader, List<UUID> members, TeamStore.Home home, boolean pvpEnabled, Map<UUID, TeamStore.MemberPermissions> memberPermissions
   ) {
      Team(
         UUID id,
         String name,
         UUID leader,
         List<UUID> members,
         TeamStore.Home home,
         boolean pvpEnabled,
         Map<UUID, TeamStore.MemberPermissions> memberPermissions
      ) {
         Objects.requireNonNull(id, "id");
         Objects.requireNonNull(leader, "leader");
         if (!TeamStore.validName(name, 64)) {
            throw new IllegalArgumentException("Invalid team name");
         }

         name = name.strip();
         members = List.copyOf(members);
         if (!members.isEmpty() && members.size() <= 1000 && members.contains(leader) && new HashSet(members).size() == members.size()) {
            for (UUID var9 : memberPermissions.keySet()) {
               if (!members.contains(var9) || var9.equals(leader)) {
                  throw new IllegalArgumentException("Invalid team member permissions");
               }
            }

            memberPermissions = Map.copyOf(memberPermissions);
            this.id = id;
            this.name = name;
            this.leader = leader;
            this.members = members;
            this.home = home;
            this.pvpEnabled = pvpEnabled;
            this.memberPermissions = memberPermissions;
         } else {
            throw new IllegalArgumentException("Invalid team members");
         }
      }

      Team(UUID var1, String var2, UUID var3, List<UUID> var4, TeamStore.Home var5) {
         this(var1, var2, var3, var4, var5, false, Map.of());
      }

      TeamStore.Team withMembers(List<UUID> var1, UUID var2) {
         HashMap var3 = new HashMap<>(this.memberPermissions);
         var3.keySet().retainAll(var1);
         var3.remove(var2);
         return new TeamStore.Team(this.id, this.name, var2, var1, this.home, this.pvpEnabled, var3);
      }

      TeamStore.Team withHome(TeamStore.Home var1) {
         return new TeamStore.Team(this.id, this.name, this.leader, this.members, var1, this.pvpEnabled, this.memberPermissions);
      }

      TeamStore.Team withPvpEnabled(boolean var1) {
         return new TeamStore.Team(this.id, this.name, this.leader, this.members, this.home, var1, this.memberPermissions);
      }

      TeamStore.Team withPermission(UUID var1, TeamStore.MemberPermission var2, boolean var3) {
         if (!var1.equals(this.leader) && this.members.contains(var1)) {
            HashMap var4 = new HashMap<>(this.memberPermissions);
            TeamStore.MemberPermissions var5 = var4.getOrDefault(var1, TeamStore.MemberPermissions.none()).with(var2, var3);
            if (var5.enabled().isEmpty()) {
               var4.remove(var1);
            } else {
               var4.put(var1, var5);
            }

            return new TeamStore.Team(this.id, this.name, this.leader, this.members, this.home, this.pvpEnabled, var4);
         } else {
            throw new IllegalArgumentException("Permissions can only be changed for non-leader members");
         }
      }
   }
}
