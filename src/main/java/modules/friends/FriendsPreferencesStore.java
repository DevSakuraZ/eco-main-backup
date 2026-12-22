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
import java.util.Map;
import java.util.UUID;
import java.util.Map.Entry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

final class FriendsPreferencesStore {
   private final Path file;
   private Map<UUID, Map<UUID, FriendsPreferencesStore.Preferences>> preferences = Map.of();

   FriendsPreferencesStore(Path var1) throws IOException, InvalidConfigurationException {
      this.file = var1;
      this.load();
   }

   FriendsPreferencesStore.Preferences get(UUID var1, UUID var2) {
      return this.preferences.getOrDefault(var1, Map.of()).getOrDefault(var2, FriendsPreferencesStore.Preferences.defaults());
   }

   void toggle(UUID var1, UUID var2, FriendsPreferencesStore.Setting var3, boolean var4) throws IOException {
      Map var5 = mutableCopy(this.preferences);
      FriendsPreferencesStore.Preferences var6 = var5.getOrDefault(var1, Map.of()).getOrDefault(var2, FriendsPreferencesStore.Preferences.defaults());
      HashMap var7 = new HashMap(var5.getOrDefault(var1, Map.of()));
      var7.put(var2, var6.with(var3, !var6.enabled(var3, var4)));
      var5.put(var1, Map.copyOf(var7));
      this.save(var5);
      this.preferences = Map.copyOf(var5);
   }

   private void load() throws IOException, InvalidConfigurationException {
      if (Files.exists(this.file)) {
         YamlConfiguration var1 = new YamlConfiguration();
         var1.load(this.file.toFile());
         int var2 = var1.getInt("version", -1);
         if (var2 != 1) {
            throw new IOException("Unsupported friends-preferences.yml version: " + var2);
         }

         HashMap var3 = new HashMap();
         ConfigurationSection var4 = var1.getConfigurationSection("players");
         if (var4 != null) {
            for (String var6 : var4.getKeys(false)) {
               UUID var7 = parseUuid(var6, "owner id");
               ConfigurationSection var8 = var4.getConfigurationSection(var6);
               if (var8 == null) {
                  throw new IOException("Invalid preferences for " + var6);
               }

               HashMap var9 = new HashMap();

               for (String var11 : var8.getKeys(false)) {
                  UUID var12 = parseUuid(var11, "target id");
                  if (var7.equals(var12)) {
                     throw new IOException("A player cannot have preferences for themself.");
                  }

                  String var13 = "players." + var6 + "." + var11 + ".";
                  var9.put(
                     var12,
                     new FriendsPreferencesStore.Preferences(
                        readBoolean(var1, var13 + "activity", true),
                        readBoolean(var1, var13 + "transactions", true),
                        readBoolean(var1, var13 + "messages", true),
                        readOptionalBoolean(var1, var13 + "tpa-requests"),
                        readOptionalBoolean(var1, var13 + "auto-accept-tpa"),
                        readBoolean(var1, var13 + "payments", true)
                     )
                  );
               }

               var3.put(var7, Map.copyOf(var9));
            }
         }

         this.preferences = Map.copyOf(var3);
      }
   }

   private static boolean readBoolean(YamlConfiguration var0, String var1, boolean var2) throws IOException {
      if (!var0.contains(var1)) {
         return var2;
      } else if (!var0.isBoolean(var1)) {
         throw new IOException("Invalid boolean preference at " + var1);
      } else {
         return var0.getBoolean(var1);
      }
   }

   private static Boolean readOptionalBoolean(YamlConfiguration var0, String var1) throws IOException {
      if (!var0.contains(var1)) {
         return null;
      } else if (!var0.isBoolean(var1)) {
         throw new IOException("Invalid boolean preference at " + var1);
      } else {
         return var0.getBoolean(var1);
      }
   }

   private static UUID parseUuid(String var0, String var1) throws IOException {
      try {
         return UUID.fromString(var0);
      } catch (IllegalArgumentException | NullPointerException var3) {
         throw new IOException("Invalid " + var1 + " in friends-preferences.yml: " + var0, var3);
      }
   }

   private static Map<UUID, Map<UUID, FriendsPreferencesStore.Preferences>> mutableCopy(Map<UUID, Map<UUID, FriendsPreferencesStore.Preferences>> var0) {
      HashMap var1 = new HashMap();
      var0.forEach((var1x, var2) -> var1.put(var1x, new HashMap(var2)));
      return var1;
   }

   private void save(Map<UUID, Map<UUID, FriendsPreferencesStore.Preferences>> var1) throws IOException {
      YamlConfiguration var2 = new YamlConfiguration();
      var2.set("version", 1);

      for (Entry var4 : var1.entrySet()) {
         for (Entry var6 : ((Map)var4.getValue()).entrySet()) {
            FriendsPreferencesStore.Preferences var7 = (FriendsPreferencesStore.Preferences)var6.getValue();
            String var8 = "players." + var4.getKey() + "." + var6.getKey();
            var2.set(var8 + ".activity", var7.activity());
            var2.set(var8 + ".transactions", var7.transactions());
            var2.set(var8 + ".messages", var7.messages());
            if (var7.tpaRequests() != null) {
               var2.set(var8 + ".tpa-requests", var7.tpaRequests());
            }

            if (var7.autoAcceptTpa() != null) {
               var2.set(var8 + ".auto-accept-tpa", var7.autoAcceptTpa());
            }

            var2.set(var8 + ".payments", var7.payments());
         }
      }

      Path var18 = this.file.toAbsolutePath().getParent();
      Files.createDirectories(var18);
      Path var19 = Files.createTempFile(var18, "friends-preferences-", ".tmp");

      try {
         try (FileChannel var20 = FileChannel.open(var19, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            ByteBuffer var21 = StandardCharsets.UTF_8.encode(var2.saveToString());

            while (var21.hasRemaining()) {
               var20.write(var21);
            }

            var20.force(true);
         }

         try {
            Files.move(var19, this.file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
         } catch (AtomicMoveNotSupportedException var15) {
            Files.move(var19, this.file, StandardCopyOption.REPLACE_EXISTING);
         }
      } finally {
         Files.deleteIfExists(var19);
      }
   }

   record Preferences(boolean activity, boolean transactions, boolean messages, Boolean tpaRequests, Boolean autoAcceptTpa, boolean payments) {
      static FriendsPreferencesStore.Preferences defaults() {
         return new FriendsPreferencesStore.Preferences(true, true, true, null, null, true);
      }

      boolean enabled(FriendsPreferencesStore.Setting var1, boolean var2) {
         return switch (var1) {
            case ACTIVITY -> this.activity;
            case TRANSACTIONS -> this.transactions;
            case MESSAGES -> this.messages;
            case TPA_REQUESTS -> this.tpaRequests == null ? var2 : this.tpaRequests;
            case AUTO_ACCEPT_TPA -> this.autoAcceptTpa == null ? var2 : this.autoAcceptTpa;
            case PAYMENTS -> this.payments;
         };
      }

      FriendsPreferencesStore.Preferences with(FriendsPreferencesStore.Setting var1, boolean var2) {
         return switch (var1) {
            case ACTIVITY -> new FriendsPreferencesStore.Preferences(
               var2, this.transactions, this.messages, this.tpaRequests, this.autoAcceptTpa, this.payments
            );
            case TRANSACTIONS -> new FriendsPreferencesStore.Preferences(
               this.activity, var2, this.messages, this.tpaRequests, this.autoAcceptTpa, this.payments
            );
            case MESSAGES -> new FriendsPreferencesStore.Preferences(
               this.activity, this.transactions, var2, this.tpaRequests, this.autoAcceptTpa, this.payments
            );
            case TPA_REQUESTS -> new FriendsPreferencesStore.Preferences(
               this.activity, this.transactions, this.messages, var2, this.autoAcceptTpa, this.payments
            );
            case AUTO_ACCEPT_TPA -> new FriendsPreferencesStore.Preferences(
               this.activity, this.transactions, this.messages, this.tpaRequests, var2, this.payments
            );
            case PAYMENTS -> new FriendsPreferencesStore.Preferences(
               this.activity, this.transactions, this.messages, this.tpaRequests, this.autoAcceptTpa, var2
            );
         };
      }
   }

   enum Setting {
      ACTIVITY,
      TRANSACTIONS,
      MESSAGES,
      TPA_REQUESTS,
      AUTO_ACCEPT_TPA,
      PAYMENTS;
   }
}
