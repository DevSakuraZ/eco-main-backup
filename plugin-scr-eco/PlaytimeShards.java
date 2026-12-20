import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Statistic;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

final class PlaytimeShards extends SakuraZSuiteModule {
   private static final long TICKS_PER_MINUTE = 1200L;
   private static final LegacyComponentSerializer SERIALIZER = LegacyComponentSerializer.builder().character('&').hexColors().build();
   private final Map<UUID, Long> lastRewardTicks = new HashMap<>();
   private final Set<UUID> failedPlayers = new HashSet<>();
   private File progressFile;
   private BukkitTask rewardTask;
   private boolean rewardsEnabled;
   private int rewardAmount;
   private long rewardIntervalTicks;
   private String rewardMessage;

   PlaytimeShards(SakuraZSuite suite) {
      super(suite, "PlaytimeShards");
   }

   @Override
   public void onEnable() {
      this.saveDefaultConfig();
      this.saveResource("message.yml", false);
      this.progressFile = new File(this.getDataFolder(), "playtime.yml");
      this.loadProgress();
      this.reloadSettings();
      this.rewardTask = this.getServer().getScheduler().runTaskTimer(this.suite, this::rewardOnlinePlayers, 20L, 20L);
   }

   @Override
   protected void onConfigReload() {
      this.reloadSettings();
   }

   @Override
   public void onDisable() {
      if (this.rewardTask != null) {
         this.rewardTask.cancel();
         this.rewardTask = null;
      }
   }

   private void reloadSettings() {
      String enabledPath = "playtime-shards.enabled";
      String amountPath = "playtime-shards.amount";
      String intervalPath = "playtime-shards.interval-minutes";
      if (this.getConfig().contains(amountPath) && !this.getConfig().isInt(amountPath)) {
         throw new IllegalStateException(amountPath + " must be an integer.");
      }
      if (this.getConfig().contains(intervalPath) && !this.getConfig().isInt(intervalPath)) {
         throw new IllegalStateException(intervalPath + " must be an integer.");
      }

      boolean enabled = this.getConfig().getBoolean(enabledPath, true);
      int amount = this.getConfig().getInt(amountPath, 5);
      int intervalMinutes = this.getConfig().getInt(intervalPath, 2);
      if (amount < 1 || amount > 1000) {
         throw new IllegalStateException(amountPath + " must be between 1 and 1000.");
      }
      if (intervalMinutes < 1 || intervalMinutes > 1440) {
         throw new IllegalStateException(intervalPath + " must be between 1 and 1440.");
      }

      YamlConfiguration messages = new YamlConfiguration();
      try {
         messages.load(new File(this.getDataFolder(), "message.yml"));
      } catch (IOException | InvalidConfigurationException exception) {
         throw new IllegalStateException("Could not load PlaytimeShards/message.yml.", exception);
      }
      String message = messages.getString("playtime-shards.message");
      if (message == null || message.isBlank()) {
         throw new IllegalStateException("PlaytimeShards/message.yml is missing playtime-shards.message.");
      }

      this.rewardsEnabled = enabled;
      this.rewardAmount = amount;
      this.rewardIntervalTicks = (long) intervalMinutes * TICKS_PER_MINUTE;
      this.rewardMessage = message;
   }

   private void loadProgress() {
      YamlConfiguration progress = new YamlConfiguration();
      if (!this.progressFile.isFile()) {
         return;
      }

      try {
         progress.load(this.progressFile);
      } catch (IOException | InvalidConfigurationException exception) {
         throw new IllegalStateException("Could not load PlaytimeShards/playtime.yml; refusing to reset reward progress.", exception);
      }

      for (String key : progress.getKeys(false)) {
         try {
            UUID playerId = UUID.fromString(key);
            Object storedTicks = progress.get(key);
            if (!(storedTicks instanceof Number number) || number.longValue() < 0L) {
               throw new IllegalArgumentException("Invalid reward tick value.");
            }
            this.lastRewardTicks.put(playerId, number.longValue());
         } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("Invalid player reward progress in PlaytimeShards/playtime.yml: " + key, exception);
         }
      }
   }

   private void rewardOnlinePlayers() {
      if (!this.rewardsEnabled) {
         return;
      }

      for (Player player : this.getServer().getOnlinePlayers()) {
         UUID playerId = player.getUniqueId();
         long currentTicks = player.getStatistic(Statistic.PLAY_ONE_MINUTE);
         Long previousTicks = this.lastRewardTicks.get(playerId);
         if (previousTicks == null || currentTicks < previousTicks) {
            this.saveProgress(player, currentTicks, previousTicks);
            continue;
         }

         long intervals = (currentTicks - previousTicks) / this.rewardIntervalTicks;
         if (intervals <= 0L) {
            continue;
         }

         long rewardTicks = previousTicks + intervals * this.rewardIntervalTicks;
         long totalReward = intervals * this.rewardAmount;
         if (totalReward > Integer.MAX_VALUE) {
            this.logFailure(player, new IllegalStateException("Accumulated Playtime Shards reward exceeds the supported amount."));
            continue;
         }

         this.payReward(player, (int) totalReward, previousTicks, rewardTicks);
      }
   }

   private void saveProgress(Player player, long ticks, Long previousTicks) {
      this.lastRewardTicks.put(player.getUniqueId(), ticks);
      try {
         this.saveProgressFile();
         this.failedPlayers.remove(player.getUniqueId());
      } catch (IOException | RuntimeException exception) {
         this.restoreProgress(player.getUniqueId(), previousTicks);
         this.logFailure(player, exception);
      }
   }

   private void payReward(Player player, int amount, long previousTicks, long rewardTicks) {
      UUID playerId = player.getUniqueId();
      this.lastRewardTicks.put(playerId, rewardTicks);
      try {
         this.saveProgressFile();
         this.suite.currencies().creditAFKShards(playerId, amount);
         this.failedPlayers.remove(playerId);
         player.sendMessage(SERIALIZER.deserialize(this.rewardMessage.replace("{amount}", Integer.toString(amount))));
      } catch (IOException | RuntimeException exception) {
         this.restoreProgress(playerId, previousTicks);
         try {
            this.saveProgressFile();
         } catch (IOException | RuntimeException rollbackException) {
            exception.addSuppressed(rollbackException);
         }
         this.logFailure(player, exception);
      }
   }

   private void restoreProgress(UUID playerId, Long previousTicks) {
      if (previousTicks == null) {
         this.lastRewardTicks.remove(playerId);
      } else {
         this.lastRewardTicks.put(playerId, previousTicks);
      }
   }

   private void logFailure(Player player, Exception exception) {
      if (this.failedPlayers.add(player.getUniqueId())) {
         this.getLogger().log(Level.SEVERE, "Could not process Playtime Shards reward for " + player.getName() + ".", exception);
      }
   }

   private void saveProgressFile() throws IOException {
      Path directory = this.progressFile.toPath().getParent();
      Files.createDirectories(directory);
      YamlConfiguration progress = new YamlConfiguration();
      this.lastRewardTicks.forEach((playerId, ticks) -> progress.set(playerId.toString(), ticks));
      Path temporaryFile = Files.createTempFile(directory, "playtime-", ".tmp");
      try {
         progress.save(temporaryFile.toFile());
         try {
            Files.move(temporaryFile, this.progressFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
         } catch (AtomicMoveNotSupportedException exception) {
            Files.move(temporaryFile, this.progressFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
         }
      } finally {
         Files.deleteIfExists(temporaryFile);
      }
   }
}
