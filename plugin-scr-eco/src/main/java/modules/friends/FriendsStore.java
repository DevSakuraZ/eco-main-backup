import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

final class FriendsStore {
   private final Path file;
   private Map<UUID, FriendsStore.Profile> profiles = Map.of();
   private boolean legacyFormatLoaded;

   FriendsStore(Path var1) throws IOException, InvalidConfigurationException {
      this.file = var1;
      this.load();
   }

   FriendsStore.Profile profile(UUID var1) {
      return this.profiles.get(var1);
   }

   int profileCount() {
      return this.profiles.size();
   }

   Set<UUID> following(UUID var1) {
      FriendsStore.Profile var2 = this.profiles.get(var1);
      return var2 == null ? Set.of() : var2.following();
   }

   Set<UUID> followers(UUID var1) {
      HashSet var2 = new HashSet();
      this.profiles.forEach((var2x, var3) -> {
         if (var3.following().contains(var1)) {
            var2.add(var2x);
         }
      });
      return Set.copyOf(var2);
   }

   Set<UUID> friends(UUID var1) {
      HashSet var2 = new HashSet<>(this.following(var1));
      var2.retainAll(this.followers(var1));
      return Set.copyOf(var2);
   }

   Set<UUID> allConnections(UUID var1) {
      HashSet var2 = new HashSet<>(this.following(var1));
      var2.addAll(this.followers(var1));
      return Set.copyOf(var2);
   }

   boolean follows(UUID var1, UUID var2) {
      return this.following(var1).contains(var2);
   }

   FriendsStore.FollowResult follow(UUID var1, String var2, UUID var3, String var4) throws IOException {
      if (var1.equals(var3)) {
         throw new IllegalArgumentException("A player cannot follow themself.");
      }

      if (this.friends(var1).contains(var3)) {
         return FriendsStore.FollowResult.ALREADY_FRIENDS;
      }

      if (this.follows(var1, var3)) {
         return FriendsStore.FollowResult.ALREADY_FOLLOWING;
      }

      boolean var5 = this.follows(var3, var1);
      HashMap var6 = new HashMap<>(this.profiles);
      FriendsStore.Profile var7 = this.profileOrEmpty(var1, var2);
      FriendsStore.Profile var8 = this.profileOrEmpty(var3, var4);
      HashSet var9 = new HashSet<>(var7.following());
      var9.add(var3);
      var6.put(var1, var7.withName(var2).withFollowing(var9));
      var6.put(var3, var8.withName(var4));
      this.commit(var6);
      return var5 ? FriendsStore.FollowResult.FRIENDSHIP_CREATED : FriendsStore.FollowResult.FOLLOWED;
   }

   boolean unfollow(UUID var1, UUID var2) throws IOException {
      FriendsStore.Profile var3 = this.profiles.get(var1);
      if (var3 != null && var3.following().contains(var2)) {
         HashMap var4 = new HashMap<>(this.profiles);
         HashSet var5 = new HashSet<>(var3.following());
         var5.remove(var2);
         var4.put(var1, var3.withFollowing(var5));
         this.commit(var4);
         return true;
      } else {
         return false;
      }
   }

   boolean removeConnection(UUID var1, UUID var2) throws IOException {
      boolean var3 = this.follows(var1, var2);
      boolean var4 = this.follows(var2, var1);
      if (!var3 && !var4) {
         return false;
      }

      HashMap var5 = new HashMap<>(this.profiles);
      if (var3) {
         removeFollow(var5, var1, var2);
      }

      if (var4) {
         removeFollow(var5, var2, var1);
      }

      this.commit(var5);
      return true;
   }

   private static void removeFollow(Map<UUID, FriendsStore.Profile> var0, UUID var1, UUID var2) {
      FriendsStore.Profile var3 = (FriendsStore.Profile)var0.get(var1);
      HashSet var4 = new HashSet<>(var3.following());
      var4.remove(var2);
      var0.put(var1, var3.withFollowing(var4));
   }

   private FriendsStore.Profile profileOrEmpty(UUID var1, String var2) {
      return this.profiles.getOrDefault(var1, new FriendsStore.Profile(var2, Set.of()));
   }

   private void load() throws IOException, InvalidConfigurationException {
      if (Files.exists(this.file)) {
         YamlConfiguration var1 = new YamlConfiguration();
         var1.load(this.file.toFile());
         int var2 = var1.getInt("version", -1);
         if (var2 != 1 && var2 != 2) {
            throw new IOException("Unsupported friends.yml version: " + var2);
         }

         HashMap var3 = new HashMap();
         ConfigurationSection var4 = var1.getConfigurationSection("players");
         if (var4 != null) {
            for (String var6 : var4.getKeys(false)) {
               UUID var7 = parseUuid(var6, "player id");
               ConfigurationSection var8 = var4.getConfigurationSection(var6);
               if (var8 == null) {
                  throw new IOException("Invalid friend profile: " + var6);
               }

               String var9 = var2 == 1 ? "friends" : "following";
               HashSet var10 = new HashSet();

               for (String var12 : var8.getStringList(var9)) {
                  UUID var13 = parseUuid(var12, var2 == 1 ? "friend id" : "following id");
                  if (var13.equals(var7) || !var10.add(var13)) {
                     throw new IOException("Invalid or duplicate relationship in profile " + var6);
                  }
               }

               var3.put(var7, new FriendsStore.Profile(var8.getString("name", ""), var10));
            }
         }

         if (var2 == 1) {
            verifyLegacyFriendships(var3);
            loadLegacyRequests(var1, var3);
            this.legacyFormatLoaded = true;
         }

         this.profiles = Map.copyOf(var3);
      }
   }

   private static void verifyLegacyFriendships(Map<UUID, FriendsStore.Profile> var0) throws IOException {
      for (Entry var2 : var0.entrySet()) {
         for (UUID var4 : ((FriendsStore.Profile)var2.getValue()).following()) {
            FriendsStore.Profile var5 = (FriendsStore.Profile)var0.get(var4);
            if (var5 == null || !var5.following().contains(var2.getKey())) {
               throw new IOException("Asymmetric legacy friendship in friends.yml for " + var2.getKey());
            }
         }
      }
   }

   private static void loadLegacyRequests(YamlConfiguration var0, Map<UUID, FriendsStore.Profile> var1) throws IOException {
      ConfigurationSection var2 = var0.getConfigurationSection("requests");
      if (var2 != null) {
         long var3 = System.currentTimeMillis();

         for (String var6 : var2.getKeys(false)) {
            UUID var7 = parseUuid(var6, "request recipient");
            ConfigurationSection var8 = var2.getConfigurationSection(var6);
            if (var8 == null) {
               throw new IOException("Invalid requests for " + var6);
            }

            for (String var10 : var8.getKeys(false)) {
               UUID var11 = parseUuid(var10, "request sender");
               if (var11.equals(var7) || !var8.isLong(var10)) {
                  throw new IOException("Invalid friend request from " + var10);
               }

               if (var8.getLong(var10) > var3) {
                  addLegacyFollow(var1, var11, var7);
               }
            }
         }
      }
   }

   private static void addLegacyFollow(Map<UUID, FriendsStore.Profile> var0, UUID var1, UUID var2) {
      FriendsStore.Profile var3 = var0.getOrDefault(var1, new FriendsStore.Profile("", Set.of()));
      FriendsStore.Profile var4 = var0.getOrDefault(var2, new FriendsStore.Profile("", Set.of()));
      HashSet var5 = new HashSet<>(var3.following());
      var5.add(var2);
      var0.put(var1, var3.withFollowing(var5));
      var0.putIfAbsent(var2, var4);
   }

   private static UUID parseUuid(String var0, String var1) throws IOException {
      try {
         return UUID.fromString(var0);
      } catch (IllegalArgumentException | NullPointerException var3) {
         throw new IOException("Invalid " + var1 + " in friends.yml: " + var0, var3);
      }
   }

   private void commit(Map<UUID, FriendsStore.Profile> var1) throws IOException {
      validate(var1);
      this.preserveLegacyFile();
      this.save(var1);
      this.profiles = Map.copyOf(var1);
      this.legacyFormatLoaded = false;
   }

   private void preserveLegacyFile() throws IOException {
      if (this.legacyFormatLoaded) {
         Path var1 = this.file.resolveSibling(this.file.getFileName() + ".v1.bak");
         if (!Files.exists(var1)) {
            Files.copy(this.file, var1);
         }
      }
   }

   private static void validate(Map<UUID, FriendsStore.Profile> var0) throws IOException {
      for (Entry var2 : var0.entrySet()) {
         if (((FriendsStore.Profile)var2.getValue()).following().contains(var2.getKey())) {
            throw new IOException("A player cannot follow themself: " + var2.getKey());
         }
      }
   }

   private void save(Map<UUID, FriendsStore.Profile> var1) throws IOException {
      YamlConfiguration var2 = new YamlConfiguration();
      var2.set("version", 2);

      for (Entry var4 : var1.entrySet()) {
         String var5 = "players." + var4.getKey();
         var2.set(var5 + ".name", ((FriendsStore.Profile)var4.getValue()).name());
         var2.set(var5 + ".following", ((FriendsStore.Profile)var4.getValue()).following().stream().map(UUID::toString).sorted().toList());
      }

      Path var17 = this.file.toAbsolutePath().getParent();
      Files.createDirectories(var17);
      Path var18 = Files.createTempFile(var17, "friends-", ".tmp");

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

   enum FollowResult {
      FOLLOWED,
      FRIENDSHIP_CREATED,
      ALREADY_FOLLOWING,
      ALREADY_FRIENDS;
   }

   record Profile(String name, Set<UUID> following) {
      Profile(String name, Set<UUID> following) {
         name = name == null ? "" : name.strip();
         following = Set.copyOf(following);
         this.name = name;
         this.following = following;
      }

      FriendsStore.Profile withName(String var1) {
         return new FriendsStore.Profile(var1, this.following);
      }

      FriendsStore.Profile withFollowing(Set<UUID> var1) {
         return new FriendsStore.Profile(this.name, var1);
      }
   }
}
