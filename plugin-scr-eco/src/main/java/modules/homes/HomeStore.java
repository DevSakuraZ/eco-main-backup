import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.Map.Entry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

final class HomeStore {
   private final Path file;
   private Map<UUID, Map<Integer, HomeStore.Home>> homes = Map.of();

   HomeStore(Path var1) throws Exception {
      this.file = var1;
      this.load();
   }

   static boolean validName(String var0) {
      return var0 != null && !var0.isBlank() && var0.length() <= 40 && var0.codePoints().noneMatch(var0x -> Character.isISOControl(var0x) || var0x == 167);
   }

   HomeStore.Home get(UUID var1, int var2) {
      return this.homes.getOrDefault(var1, Map.of()).get(var2);
   }

   private void load() throws Exception {
      if (Files.exists(this.file)) {
         YamlConfiguration var1 = new YamlConfiguration();
         var1.load(this.file.toFile());
         if (var1.getInt("version", -1) == 1 && var1.isConfigurationSection("players")) {
            HashMap var2 = new HashMap();
            ConfigurationSection var3 = var1.getConfigurationSection("players");

            for (String var5 : var3.getKeys(false)) {
               UUID var6 = UUID.fromString(var5);
               ConfigurationSection var7 = var3.getConfigurationSection(var5);
               if (var7 == null) {
                  throw new IOException("Invalid player homes");
               }

               HashMap var8 = new HashMap();

               for (String var10 : var7.getKeys(false)) {
                  int var11 = Integer.parseInt(var10);
                  if (var11 < 1 || var11 > 90 || !var10.equals(String.valueOf(var11))) {
                     throw new IOException("Invalid home slot");
                  }

                  ConfigurationSection var12 = var7.getConfigurationSection(var10);
                  if (var12 == null) {
                     throw new IOException("Invalid home entry");
                  }

                  for (String var14 : List.of("x", "y", "z", "yaw", "pitch")) {
                     if (!var12.isDouble(var14) && !var12.isInt(var14) && !var12.isLong(var14)) {
                        throw new IOException("Missing coordinate: " + var14);
                     }
                  }

                  var8.put(
                     var11,
                     new HomeStore.Home(
                        UUID.fromString(var12.getString("generation", "")),
                        var12.getString("name"),
                        var12.getString("icon"),
                        UUID.fromString(var12.getString("world", "")),
                        var12.getDouble("x"),
                        var12.getDouble("y"),
                        var12.getDouble("z"),
                        (float)var12.getDouble("yaw"),
                        (float)var12.getDouble("pitch")
                     )
                  );
               }

               var2.put(var6, Map.copyOf(var8));
            }

            this.homes = Map.copyOf(var2);
         } else {
            throw new IOException("Invalid homes.yml format");
         }
      }
   }

   Map<Integer, HomeStore.Home> getAll(UUID var1) {
      return this.homes.getOrDefault(var1, Map.of());
   }

   Map<UUID, Map<Integer, HomeStore.Home>> snapshot() {
      return this.homes;
   }

   List<Entry<Integer, HomeStore.Home>> findByName(UUID var1, String var2) {
      return this.getAll(var1).entrySet().stream().filter(var1x -> var1x.getValue().name().equalsIgnoreCase(var2)).sorted(Entry.comparingByKey()).toList();
   }

   boolean replace(UUID var1, int var2, HomeStore.Home var3, HomeStore.Home var4) throws IOException {
      if (var2 >= 1 && var2 <= 90) {
         if (!Objects.equals(this.get(var1, var2), var3)) {
            return false;
         }

         HashMap var5 = new HashMap<>(this.homes);
         HashMap var6 = new HashMap(var5.getOrDefault(var1, Map.of()));
         if (var4 == null) {
            var6.remove(var2);
         } else {
            var6.put(var2, var4);
         }

         if (var6.isEmpty()) {
            var5.remove(var1);
         } else {
            var5.put(var1, Map.copyOf(var6));
         }

         this.save(var5);
         this.homes = Map.copyOf(var5);
         return true;
      } else {
         throw new IllegalArgumentException("Invalid slot");
      }
   }

   private void save(Map<UUID, Map<Integer, HomeStore.Home>> var1) throws IOException {
      YamlConfiguration var2 = new YamlConfiguration();
      var2.set("version", 1);
      var2.createSection("players");

      for (Entry var4 : var1.entrySet()) {
         for (Entry var6 : ((Map)var4.getValue()).entrySet()) {
            String var7 = "players." + var4.getKey() + "." + var6.getKey();
            HomeStore.Home var8 = (HomeStore.Home)var6.getValue();
            var2.set(var7 + ".generation", var8.generation().toString());
            var2.set(var7 + ".name", var8.name());
            var2.set(var7 + ".icon", var8.icon());
            var2.set(var7 + ".world", var8.world().toString());
            var2.set(var7 + ".x", var8.x());
            var2.set(var7 + ".y", var8.y());
            var2.set(var7 + ".z", var8.z());
            var2.set(var7 + ".yaw", var8.yaw());
            var2.set(var7 + ".pitch", var8.pitch());
         }
      }

      Files.createDirectories(this.file.toAbsolutePath().getParent());
      Path var16 = Files.createTempFile(this.file.toAbsolutePath().getParent(), "homes-", ".tmp");

      try {
         try (FileChannel var17 = FileChannel.open(var16, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            ByteBuffer var18 = StandardCharsets.UTF_8.encode(var2.saveToString());

            while (var18.hasRemaining()) {
               var17.write(var18);
            }

            var17.force(true);
         }

         Files.move(var16, this.file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      } finally {
         Files.deleteIfExists(var16);
      }
   }

   record Home(UUID generation, String name, String icon, UUID world, double x, double y, double z, float yaw, float pitch) {
      Home(UUID generation, String name, String icon, UUID world, double x, double y, double z, float yaw, float pitch) {
         Objects.requireNonNull(generation);
         Objects.requireNonNull(world);
         if (HomeStore.validName(name)
            && icon != null
            && icon.matches("[A-Z0-9_]+")
            && Double.isFinite(x)
            && Double.isFinite(y)
            && Double.isFinite(z)
            && Float.isFinite(yaw)
            && Float.isFinite(pitch)) {
            this.generation = generation;
            this.name = name;
            this.icon = icon;
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.pitch = pitch;
         } else {
            throw new IllegalArgumentException("Invalid home");
         }
      }

      HomeStore.Home renamed(String var1) {
         return new HomeStore.Home(this.generation, var1, this.icon, this.world, this.x, this.y, this.z, this.yaw, this.pitch);
      }

      HomeStore.Home icon(String var1) {
         return new HomeStore.Home(this.generation, this.name, var1, this.world, this.x, this.y, this.z, this.yaw, this.pitch);
      }
   }
}
