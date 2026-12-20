import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

final class CandyStore {
   private final Path file;
   private final Map<UUID, Long> balances;

   private CandyStore(Path var1, Map<UUID, Long> var2) {
      this.file = var1;
      this.balances = var2;
   }

   static CandyStore load(Path var0) throws IOException, InvalidConfigurationException {
      Path var1 = var0.toAbsolutePath().getParent();
      Files.createDirectories(var1);
      YamlConfiguration var2 = new YamlConfiguration();
      if (Files.exists(var0)) {
         var2.load(var0.toFile());
      }

      HashMap var3 = new HashMap();
      ConfigurationSection var4 = var2.getConfigurationSection("balances");
      if (var4 != null) {
         for (String var6 : var4.getKeys(false)) {
            UUID var7;
            try {
               var7 = UUID.fromString(var6);
            } catch (IllegalArgumentException var14) {
               throw new IllegalArgumentException("Invalid player UUID in balances: " + var6, var14);
            }

            if (!(var4.get(var6) instanceof Number var9)) {
               throw new IllegalArgumentException("Candy balance for " + var6 + " must be a whole number");
            }

            long var10;
            try {
               var10 = new BigDecimal(var9.toString()).longValueExact();
            } catch (NumberFormatException | ArithmeticException var13) {
               throw new IllegalArgumentException("Candy balance for " + var6 + " must be a whole number", var13);
            }

            if (var10 < 0L) {
               throw new IllegalArgumentException("Candy balance for " + var6 + " cannot be negative");
            }

            var3.put(var7, var10);
         }
      }

      CandyStore var15 = new CandyStore(var0, var3);
      if (!Files.exists(var0)) {
         var15.save(var3);
      }

      return var15;
   }

   synchronized long getBalance(UUID var1, long var2) {
      return this.balances.getOrDefault(var1, var2);
   }

   synchronized int size() {
      return this.balances.size();
   }

   synchronized Map<UUID, Long> snapshot() {
      return Map.copyOf(this.balances);
   }

   synchronized void setBalance(UUID var1, long var2) throws IOException {
      if (var1 == null) {
         throw new IllegalArgumentException("Player UUID cannot be null");
      }

      if (var2 < 0L) {
         throw new IllegalArgumentException("Candy balance cannot be negative");
      }

      HashMap var4 = new HashMap<>(this.balances);
      var4.put(var1, var2);
      this.commit(var4);
   }

   synchronized long addBalance(UUID var1, long var2, long var4) throws IOException {
      if (var1 == null) {
         throw new IllegalArgumentException("Player UUID cannot be null");
      }

      if (var2 <= 0L) {
         throw new IllegalArgumentException("Candy amount must be positive");
      }

      long var6 = this.balances.getOrDefault(var1, var4);
      if (var6 == Long.MAX_VALUE) {
         return var6;
      }

      var6 = Math.addExact(var6, var2);
      HashMap var8 = new HashMap<>(this.balances);
      var8.put(var1, var6);
      this.commit(var8);
      return var6;
   }

   synchronized boolean spendBalance(UUID var1, long var2, long var4) throws IOException {
      if (var1 == null) {
         throw new IllegalArgumentException("Player UUID cannot be null");
      }

      if (var2 <= 0L) {
         throw new IllegalArgumentException("Candy amount must be positive");
      }

      long var6 = this.balances.getOrDefault(var1, var4);
      if (var6 < var2) {
         return false;
      }

      if (var6 == Long.MAX_VALUE) {
         return true;
      }

      HashMap var8 = new HashMap<>(this.balances);
      var8.put(var1, var6 - var2);
      this.commit(var8);
      return true;
   }

   private void commit(Map<UUID, Long> var1) throws IOException {
      this.save(var1);
      this.balances.clear();
      this.balances.putAll(var1);
   }

   private void save(Map<UUID, Long> var1) throws IOException {
      YamlConfiguration var2 = new YamlConfiguration();
      ConfigurationSection var3 = var2.createSection("balances");
      var1.forEach((var1x, var2x) -> var3.set(var1x.toString(), var2x));
      Path var4 = this.file.toAbsolutePath().getParent();
      Path var5 = Files.createTempFile(var4, "candy-", ".tmp");

      try {
         Files.writeString(var5, var2.saveToString(), StandardCharsets.UTF_8);

         try {
            Files.move(var5, this.file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
         } catch (AtomicMoveNotSupportedException var10) {
            Files.move(var5, this.file, StandardCopyOption.REPLACE_EXISTING);
         }
      } finally {
         Files.deleteIfExists(var5);
      }
   }
}
