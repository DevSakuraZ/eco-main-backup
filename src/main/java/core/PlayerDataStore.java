import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.Map.Entry;

final class PlayerDataStore implements AutoCloseable {
   private final Connection connection;
   private final Map<UUID, PlayerDataStore.CurrencyBalance> currencyCache = new HashMap<>();
   private final Map<UUID, Long> candyCache = new HashMap<>();

   PlayerDataStore(Path var1) throws IOException, SQLException {
      Path var2 = var1.toAbsolutePath().normalize();
      Files.createDirectories(var2.getParent());

      try {
         Class.forName("org.sqlite.JDBC");
      } catch (ClassNotFoundException var8) {
         throw new SQLException("SQLite JDBC driver is unavailable.", var8);
      }

      this.connection = DriverManager.getConnection("jdbc:sqlite:" + var2);

      try {
         try (Statement var3 = this.connection.createStatement()) {
            var3.execute("PRAGMA foreign_keys=ON");
            var3.execute(
               "CREATE TABLE IF NOT EXISTS players(\n uuid TEXT PRIMARY KEY NOT NULL,\n username TEXT,\n money TEXT NOT NULL DEFAULT '0',\n shards TEXT NOT NULL DEFAULT '0',\n candies INTEGER NOT NULL DEFAULT 0\n)\n"
            );
            var3.execute(
               "CREATE TABLE IF NOT EXISTS storage_metadata(\n key TEXT PRIMARY KEY NOT NULL,\n value TEXT NOT NULL\n)\n"
            );
            var3.execute(
               "CREATE TABLE IF NOT EXISTS homes(\n player_uuid TEXT NOT NULL,\n slot INTEGER NOT NULL,\n x REAL NOT NULL,\n y REAL NOT NULL,\n z REAL NOT NULL,\n PRIMARY KEY(player_uuid,slot),\n FOREIGN KEY(player_uuid) REFERENCES players(uuid) ON DELETE CASCADE\n)\n"
            );
         }
      } catch (SQLException var10) {
         try {
            this.connection.close();
         } catch (SQLException var6) {
            var10.addSuppressed(var6);
         }
         throw var10;
      }
   }

   synchronized Map<UUID, PlayerDataStore.CurrencyBalance> loadOrImportCurrencyBalances(
      Map<UUID, PlayerDataStore.CurrencyBalance> legacyBalances
   ) throws SQLException {
      boolean migrated;
      try (PreparedStatement statement = this.connection.prepareStatement("SELECT value FROM storage_metadata WHERE key=?")) {
         statement.setString(1, "currency-balances-sqlite-v1");
         try (var result = statement.executeQuery()) {
            migrated = result.next();
         }
      }

      if (!migrated) {
         this.transaction(() -> {
            this.writeCurrencyBalanceBatch(legacyBalances);
            try (PreparedStatement statement = this.connection.prepareStatement(
               "INSERT INTO storage_metadata(key,value) VALUES(?,?)"
            )) {
               statement.setString(1, "currency-balances-sqlite-v1");
               statement.setString(2, "complete");
               statement.executeUpdate();
            }
         });
      }

      HashMap<UUID, PlayerDataStore.CurrencyBalance> loaded = new HashMap<>();
      try (Statement statement = this.connection.createStatement();
           var result = statement.executeQuery("SELECT uuid,money,shards FROM players")) {
         while (result.next()) {
            UUID uuid;
            PlayerDataStore.CurrencyBalance balance;
            try {
               uuid = UUID.fromString(result.getString("uuid"));
               balance = new PlayerDataStore.CurrencyBalance(
                  new BigDecimal(result.getString("money")),
                  new BigDecimal(result.getString("shards"))
               );
            } catch (IllegalArgumentException exception) {
               throw new SQLException("Invalid currency balance row for UUID " + result.getString("uuid"), exception);
            }
            if (balance.money().signum() < 0 || balance.shards().signum() < 0) {
               throw new SQLException("Negative currency balance stored for UUID " + uuid);
            }
            loaded.put(uuid, balance);
         }
      }
      this.currencyCache.clear();
      this.currencyCache.putAll(loaded);
      return Map.copyOf(loaded);
   }

   synchronized void updateUsername(UUID var1, String var2) throws SQLException {
      Objects.requireNonNull(var1, "Player UUID is required.");
      if (var2 != null && !var2.isBlank()) {
         try (PreparedStatement var3 = this.connection
               .prepareStatement("INSERT INTO players(uuid,username) VALUES(?,?)\nON CONFLICT(uuid) DO UPDATE SET username=excluded.username\n")) {
            var3.setString(1, var1.toString());
            var3.setString(2, var2);
            var3.executeUpdate();
         }
      } else {
         throw new IllegalArgumentException("Player username is required.");
      }
   }

   synchronized void syncCurrencyBalance(UUID var1, BigDecimal var2, BigDecimal var3) throws SQLException {
      this.syncCurrencyBalances(Map.of(var1, new PlayerDataStore.CurrencyBalance(var2, var3)));
   }

   synchronized void syncCurrencyBalances(Map<UUID, PlayerDataStore.CurrencyBalance> var1) throws SQLException {
      HashMap<UUID, PlayerDataStore.CurrencyBalance> var2 = new HashMap<>();
      var1.forEach((var2x, var3) -> {
         Objects.requireNonNull(var2x, "Player UUID is required.");
         Objects.requireNonNull(var3, "Currency balance is required.");
         if (!var3.equals(this.currencyCache.get(var2x))) {
            var2.put(var2x, var3);
         }
      });
      if (!var2.isEmpty()) {
         this.transaction(
            () -> this.writeCurrencyBalanceBatch(var2)
         );
         this.currencyCache.putAll(var2);
      }
   }

   private void writeCurrencyBalanceBatch(Map<UUID, PlayerDataStore.CurrencyBalance> balances) throws SQLException {
      try (PreparedStatement statement = this.connection.prepareStatement(
         "INSERT INTO players(uuid,money,shards) VALUES(?,?,?)\n"
            + "ON CONFLICT(uuid) DO UPDATE SET money=excluded.money,shards=excluded.shards\n"
      )) {
         for (Entry<UUID, PlayerDataStore.CurrencyBalance> entry : balances.entrySet()) {
            PlayerDataStore.CurrencyBalance balance = Objects.requireNonNull(entry.getValue(), "Currency balance is required.");
            if (balance.money().signum() < 0 || balance.shards().signum() < 0) {
               throw new IllegalArgumentException("Currency balances cannot be negative.");
            }
            statement.setString(1, Objects.requireNonNull(entry.getKey(), "Player UUID is required.").toString());
            statement.setString(2, balance.money().toPlainString());
            statement.setString(3, balance.shards().toPlainString());
            statement.addBatch();
         }
         statement.executeBatch();
      }
   }

   synchronized void syncCandyBalance(UUID var1, long var2) throws SQLException {
      this.syncCandyBalances(Map.of(var1, var2));
   }

   synchronized void syncCandyBalances(Map<UUID, Long> var1) throws SQLException {
      HashMap<UUID, Long> var2 = new HashMap<>();
      var1.forEach((var2x, var3) -> {
         Objects.requireNonNull(var2x, "Player UUID is required.");
         if (var3 < 0L) {
            throw new IllegalArgumentException("Candy balance cannot be negative.");
         }

         if (!Objects.equals(var3, this.candyCache.get(var2x))) {
            var2.put(var2x, var3);
         }
      });
      if (!var2.isEmpty()) {
         this.transaction(
            () -> {
               try (PreparedStatement var2x = this.connection
                     .prepareStatement("INSERT INTO players(uuid,candies) VALUES(?,?)\nON CONFLICT(uuid) DO UPDATE SET candies=excluded.candies\n")) {
                  for (Entry<UUID, Long> var4 : var2.entrySet()) {
                     var2x.setString(1, var4.getKey().toString());
                     var2x.setLong(2, var4.getValue());
                     var2x.addBatch();
                  }

                  var2x.executeBatch();
               }
            }
         );
         this.candyCache.putAll(var2);
      }
   }

   synchronized void replaceHomeSnapshot(Map<UUID, Map<Integer, PlayerDataStore.HomeCoordinates>> var1) throws SQLException {
      this.transaction(() -> {
         try (Statement var2 = this.connection.createStatement()) {
            var2.executeUpdate("DELETE FROM homes");
         }

         try (
            PreparedStatement var12 = this.connection.prepareStatement("INSERT OR IGNORE INTO players(uuid) VALUES(?)");
            PreparedStatement var3 = this.connection.prepareStatement("INSERT INTO homes(player_uuid,slot,x,y,z) VALUES(?,?,?,?,?)");
         ) {
            for (Entry var5 : var1.entrySet()) {
               var12.setString(1, ((UUID)var5.getKey()).toString());
               var12.executeUpdate();
               addHomes(var3, (UUID)var5.getKey(), (Map<Integer, PlayerDataStore.HomeCoordinates>)var5.getValue());
            }

            var3.executeBatch();
         }
      });
   }

   synchronized void replaceHomes(UUID var1, Map<Integer, PlayerDataStore.HomeCoordinates> var2) throws SQLException {
      Objects.requireNonNull(var1, "Player UUID is required.");
      this.transaction(() -> {
         try (PreparedStatement var3 = this.connection.prepareStatement("INSERT OR IGNORE INTO players(uuid) VALUES(?)")) {
            var3.setString(1, var1.toString());
            var3.executeUpdate();
         }

         try (PreparedStatement var12 = this.connection.prepareStatement("DELETE FROM homes WHERE player_uuid=?")) {
            var12.setString(1, var1.toString());
            var12.executeUpdate();
         }

         try (PreparedStatement var13 = this.connection.prepareStatement("INSERT INTO homes(player_uuid,slot,x,y,z) VALUES(?,?,?,?,?)")) {
            addHomes(var13, var1, var2);
            var13.executeBatch();
         }
      });
   }

   private static void addHomes(PreparedStatement var0, UUID var1, Map<Integer, PlayerDataStore.HomeCoordinates> var2) throws SQLException {
      for (Entry var4 : var2.entrySet()) {
         if ((Integer)var4.getKey() < 1) {
            throw new IllegalArgumentException("Home slot must be positive.");
         }

         PlayerDataStore.HomeCoordinates var5 = Objects.requireNonNull((PlayerDataStore.HomeCoordinates)var4.getValue());
         var0.setString(1, var1.toString());
         var0.setInt(2, (Integer)var4.getKey());
         var0.setDouble(3, var5.x());
         var0.setDouble(4, var5.y());
         var0.setDouble(5, var5.z());
         var0.addBatch();
      }
   }

   private void transaction(PlayerDataStore.SqlAction var1) throws SQLException {
      boolean var2 = this.connection.getAutoCommit();
      this.connection.setAutoCommit(false);

      try {
         var1.run();
         this.connection.commit();
      } catch (SQLException | RuntimeException var10) {
         try {
            this.connection.rollback();
         } catch (SQLException var9) {
            var10.addSuppressed(var9);
         }

         throw var10;
      } finally {
         this.connection.setAutoCommit(var2);
      }
   }

   @Override
   public synchronized void close() throws SQLException {
      this.connection.close();
   }

   record CurrencyBalance(BigDecimal money, BigDecimal shards) {
      CurrencyBalance(BigDecimal money, BigDecimal shards) {
         Objects.requireNonNull(money);
         Objects.requireNonNull(shards);
         this.money = money;
         this.shards = shards;
      }
   }

   record HomeCoordinates(double x, double y, double z) {
      HomeCoordinates(double x, double y, double z) {
         if (Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)) {
            this.x = x;
            this.y = y;
            this.z = z;
         } else {
            throw new IllegalArgumentException("Home coordinates must be finite.");
         }
      }
   }

   @FunctionalInterface
   private interface SqlAction {
      void run() throws SQLException;
   }
}
