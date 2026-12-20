import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

final class SecretShopStock {
   private final File file;
   private final Map<String, Integer> totalSold = new LinkedHashMap<>();
   private final Map<String, Map<UUID, Integer>> playerPurchases = new LinkedHashMap<>();

   SecretShopStock(File file) {
      this.file = file;
      this.load();
   }

   synchronized int globalRemaining(String productId, int stockLimit) {
      return Math.max(0, stockLimit - this.totalSold.getOrDefault(productId, 0));
   }

   synchronized int playerRemaining(String productId, int playerLimit, UUID playerId) {
      int purchased = this.playerPurchases.getOrDefault(productId, Map.of()).getOrDefault(playerId, 0);
      return Math.max(0, playerLimit - purchased);
   }

   synchronized int available(String productId, int stockLimit, int playerLimit, UUID playerId) {
      return Math.min(
         this.globalRemaining(productId, stockLimit),
         this.playerRemaining(productId, playerLimit, playerId)
      );
   }

   synchronized boolean reserve(String productId, UUID playerId, int quantity, int stockLimit, int playerLimit) throws IOException {
      if (quantity <= 0 || this.available(productId, stockLimit, playerLimit, playerId) < quantity) {
         return false;
      }

      this.addPurchase(productId, playerId, quantity);
      try {
         this.save();
      } catch (IOException exception) {
         this.removePurchase(productId, playerId, quantity);
         throw exception;
      }
      return true;
   }

   synchronized void release(String productId, UUID playerId, int quantity) throws IOException {
      this.removePurchase(productId, playerId, quantity);
      try {
         this.save();
      } catch (IOException exception) {
         this.addPurchase(productId, playerId, quantity);
         throw exception;
      }
   }

   private void load() {
      if (!this.file.isFile()) {
         return;
      }

      YamlConfiguration configuration = new YamlConfiguration();
      try {
         configuration.load(this.file);
      } catch (IOException | InvalidConfigurationException exception) {
         throw new IllegalStateException("Could not load SecretShop stock file " + this.file, exception);
      }

      ConfigurationSection products = configuration.getConfigurationSection("products");
      if (products == null) {
         return;
      }

      for (String productId : products.getKeys(false)) {
         if (!productId.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new IllegalStateException("Invalid product ID in SecretShop stock file: " + productId);
         }

         String path = "products." + productId;
         ConfigurationSection product = configuration.getConfigurationSection(path);
         if (product == null) {
            throw new IllegalStateException("Invalid SecretShop stock entry: " + productId);
         }

         int sold = this.readCount(product.get("sold"), path + ".sold");
         if (sold > 0) {
            this.totalSold.put(productId, sold);
         }

         ConfigurationSection players = product.getConfigurationSection("players");
         if (players == null) {
            continue;
         }

         Map<UUID, Integer> purchases = new LinkedHashMap<>();
         for (String playerKey : players.getKeys(false)) {
            UUID playerId;
            try {
               playerId = UUID.fromString(playerKey);
            } catch (IllegalArgumentException exception) {
               throw new IllegalStateException("Invalid player UUID in SecretShop stock file: " + playerKey, exception);
            }

            int amount = this.readCount(players.get(playerKey), path + ".players." + playerKey);
            if (amount > 0) {
               purchases.put(playerId, amount);
            }
         }
         if (!purchases.isEmpty()) {
            this.playerPurchases.put(productId, purchases);
         }
      }
   }

   private int readCount(Object value, String path) {
      if (value == null) {
         return 0;
      }

      int count;
      try {
         count = new BigDecimal(value.toString()).intValueExact();
      } catch (NumberFormatException | ArithmeticException exception) {
         throw new IllegalStateException("Invalid purchase count in SecretShop stock file at " + path, exception);
      }

      if (count < 0) {
         throw new IllegalStateException("Negative purchase count in SecretShop stock file at " + path);
      }
      return count;
   }

   private void addPurchase(String productId, UUID playerId, int quantity) {
      this.totalSold.merge(productId, quantity, Integer::sum);
      this.playerPurchases.computeIfAbsent(productId, ignored -> new LinkedHashMap<>()).merge(playerId, quantity, Integer::sum);
   }

   private void removePurchase(String productId, UUID playerId, int quantity) {
      Integer sold = this.totalSold.get(productId);
      Map<UUID, Integer> purchases = this.playerPurchases.get(productId);
      Integer playerSold = purchases == null ? null : purchases.get(playerId);
      if (quantity <= 0 || sold == null || sold < quantity || playerSold == null || playerSold < quantity) {
         throw new IllegalStateException("Could not release SecretShop stock reservation for " + productId);
      }

      this.setCount(this.totalSold, productId, sold - quantity);
      this.setCount(purchases, playerId, playerSold - quantity);
      if (purchases.isEmpty()) {
         this.playerPurchases.remove(productId);
      }
   }

   private <K> void setCount(Map<K, Integer> counts, K key, int count) {
      if (count == 0) {
         counts.remove(key);
      } else {
         counts.put(key, count);
      }
   }

   private void save() throws IOException {
      File parent = this.file.getParentFile();
      if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
         throw new IOException("Could not create SecretShop data folder: " + parent);
      }

      YamlConfiguration configuration = new YamlConfiguration();
      for (Map.Entry<String, Integer> entry : this.totalSold.entrySet()) {
         String path = "products." + entry.getKey();
         configuration.set(path + ".sold", entry.getValue());
         Map<UUID, Integer> purchases = this.playerPurchases.get(entry.getKey());
         if (purchases != null) {
            for (Map.Entry<UUID, Integer> playerEntry : purchases.entrySet()) {
               configuration.set(path + ".players." + playerEntry.getKey(), playerEntry.getValue());
            }
         }
      }

      configuration.save(this.file);
   }
}
