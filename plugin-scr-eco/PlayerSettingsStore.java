import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

final class PlayerSettingsStore {
   private final File file;
   private final YamlConfiguration data = new YamlConfiguration();

   PlayerSettingsStore(SakuraZSuite var1) {
      var1.migrateLegacyModuleData("Settings");
      this.file = new File(var1.getModuleDataFolder("Settings"), "player-settings.yml");
      if (this.file.isFile()) {
         try {
            this.data.load(this.file);
         } catch (IOException | InvalidConfigurationException var3) {
            throw new IllegalStateException("Could not load player Settings.", var3);
         }
      }
   }

   synchronized String get(UUID var1, String var2, String var3) {
      return this.data.getString("players." + var1 + "." + var2, var3);
   }

   synchronized void set(UUID var1, String var2, String var3) throws IOException {
      String var4 = "players." + var1 + "." + var2;
      boolean var5 = this.data.contains(var4);
      Object var6 = this.data.get(var4);
      this.data.set(var4, var3);

      try {
         this.save();
      } catch (IOException var8) {
         this.data.set(var4, var5 ? var6 : null);
         throw var8;
      }
   }

   private void save() throws IOException {
      Path var1 = this.file.toPath().getParent();
      Files.createDirectories(var1);
      Path var2 = Files.createTempFile(var1, "player-settings-", ".tmp");

      try {
         Files.writeString(var2, this.data.saveToString(), StandardCharsets.UTF_8);

         try {
            Files.move(var2, this.file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
         } catch (AtomicMoveNotSupportedException var6) {
            Files.move(var2, this.file.toPath(), StandardCopyOption.REPLACE_EXISTING);
         }
      } catch (IOException var7) {
         try {
            Files.deleteIfExists(var2);
         } catch (IOException var5) {
            var7.addSuppressed(var5);
         }

         throw var7;
      }
   }
}
