import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Server;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerActionBar;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChatMessage;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSystemChatMessage;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.flags.StateFlag.State;
import com.sk89q.worldguard.protection.flags.registry.FlagConflictException;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.sakuraz.christmas.api.CandyService;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

public final class IceCurrencies extends SakuraZSuiteModule implements Listener {
   private final Map<UUID, BigDecimal[]> balances = new HashMap<>();
   private final Map<UUID, PlayerDataStore.CurrencyBalance> dirtyCurrencyBalances = new HashMap<>();
   private final Map<UUID, PlayerDataStore.CurrencyBalance> observedCurrencyBalances = new HashMap<>();
   private final Object currencyFlushLock = new Object();
   private final Map<UUID, List<IceCurrencies.PendingPayment>> pendingPayments = new HashMap<>();
   private final Set<UUID> disabledPayRecipients = new HashSet<>();
   private File data;
   private BukkitTask currencyFlushTask;
   private IceShop shop;
   private IceShop secretShop;
   private IceSell sell;
   private IcePriceLore priceLore;
   private SearchSignGui searchSignGui;
   private IceAuction auction;
   private IceOrders orders;
   private IceCombat combat;
   private Keyall keyall;
   private Leaderboards leaderboards;
   private ShardItems shardItems;
   private ShardMine shardMine;
   private ExpandedEnderChest expandedEnderChest;
   private StateFlag enderChestOnlyFlag;
   private final Map<UUID, BigDecimal> moneyMade = new HashMap<>();
   private PacketListenerAbstract spawnerMessageListener;
   private volatile boolean vaultMoneyReady;
   private volatile boolean shuttingDown;

   public IceCurrencies(SakuraZSuite var1) {
      super(var1, "SakuraZCurrencies");
   }

   @Override
   public void onLoad() {
      StateFlag existing = WorldGuard.getInstance().getFlagRegistry().get("ender-chest-only") instanceof StateFlag flag ? flag : null;
      if (existing != null) {
         if (existing.getDefault() != State.DENY) {
            this.getLogger().warning("Reusing existing WorldGuard flag ender-chest-only with default " + existing.getDefault() + ".");
         }

         this.enderChestOnlyFlag = existing;
         return;
      }

      StateFlag flag = new StateFlag("ender-chest-only", false);
      try {
         WorldGuard.getInstance().getFlagRegistry().register(flag);
      } catch (FlagConflictException exception) {
         if (!(WorldGuard.getInstance().getFlagRegistry().get(flag.getName()) instanceof StateFlag registeredFlag
            && registeredFlag.getDefault() == State.DENY)) {
            throw new IllegalStateException("WorldGuard flag ender-chest-only is registered with incompatible semantics", exception);
         }

         flag = registeredFlag;
      }

      this.enderChestOnlyFlag = flag;
   }

   @Override
   public void onEnable() {
      this.saveDefaultConfig();
      CompactAmount.configure(this.getConfig());
      this.shuttingDown = false;
      this.searchSignGui = new SearchSignGui(this);
      this.searchSignGui.start();
      MediaRank var1 = new MediaRank(this);
      this.getCommand("media").setExecutor(var1);
      this.getCommand("live").setExecutor(var1);
      this.getServer().getPluginManager().registerEvents(var1, this.suite);
      this.shop = new IceShop(this);
      this.getCommand("shop").setExecutor(this.shop);
      this.getCommand("shardshop").setExecutor(this.shop);
      this.getServer().getPluginManager().registerEvents(this.shop, this.suite);
      this.secretShop = new IceShop(this, "SecretShop", true);
      this.getCommand("secretshop").setExecutor(this.secretShop);
      this.getServer().getPluginManager().registerEvents(this.secretShop, this.suite);
      GuideMenus var2 = new GuideMenus(this);
      this.getCommand("guide").setExecutor(var2);
      this.getCommand("rules").setExecutor(var2);
      this.getServer().getPluginManager().registerEvents(var2, this.suite);
      this.getCommand("discord").setExecutor(this);
      this.getCommand("money").setExecutor(this);
      this.getCommand("money").setTabCompleter(this);
      this.getCommand("shard").setExecutor(this);
      this.getCommand("shard").setTabCompleter(this);
      this.getCommand("mmanage").setExecutor(this);
      this.getCommand("mmanage").setTabCompleter(this);
      this.getCommand("smanage").setExecutor(this);
      this.getCommand("smanage").setTabCompleter(this);
      this.getCommand("sharditem").setExecutor(this);
      this.getCommand("sharditem").setTabCompleter(this);
      this.getCommand("pay").setExecutor(this);
      this.getCommand("shardpay").setExecutor(this);
      this.getCommand("shardpay").setTabCompleter(this);
      this.getCommand("paytoggle").setExecutor(this);
      File legacyBalanceFile = new File(this.getDataFolder(), "balances.yml");
      this.data = new File(this.getDataFolder(), "economy-state.yml");
      File stateFile = this.data.isFile() ? this.data : legacyBalanceFile;
      YamlConfiguration var3 = new YamlConfiguration();

      try {
         if (stateFile.exists()) {
            var3.load(stateFile);
         }
      } catch (Exception var10) {
         throw new IllegalStateException("Cannot load economy state; refusing to reset player data", var10);
      }

      HashMap<UUID, PlayerDataStore.CurrencyBalance> legacyBalances = new HashMap<>();
      for (String var5 : var3.getKeys(false)) {
         if (!var5.equals("_auction")
            && !var5.equals("_orders")
            && !var5.equals("_playtime")
            && !var5.equals("_leaderboard")
            && !var5.equals("_pending-payments")
            && !var5.equals("_pay-disabled")) {
            try {
               BigDecimal var6 = new BigDecimal(var3.getString(var5 + ".money", "0"));
               BigDecimal var7 = new BigDecimal(var3.getString(var5 + ".shard", "0"));
               if (var6.signum() < 0 || var7.signum() < 0) {
                  throw new IllegalArgumentException();
               }

               legacyBalances.put(UUID.fromString(var5), new PlayerDataStore.CurrencyBalance(var6, var7));
            } catch (Exception var9) {
               throw new IllegalStateException("Invalid balance data for " + var5, var9);
            }
         }
      }

      Map<UUID, PlayerDataStore.CurrencyBalance> loadedBalances;
      try {
         loadedBalances = this.suite.playerDataStore().loadOrImportCurrencyBalances(legacyBalances);
      } catch (SQLException exception) {
         throw new IllegalStateException("Could not load or migrate Money and Shards in Modules/Data/data.db.", exception);
      }
      loadedBalances.forEach((uuid, balance) -> {
         this.balances.put(uuid, new BigDecimal[]{balance.money(), balance.shards()});
         this.observedCurrencyBalances.put(uuid, balance);
      });

      this.loadPendingPayments(var3);
      this.loadDisabledPayRecipients(var3);
      ConfigurationSection var11 = var3.getConfigurationSection("_leaderboard.money-made");
      if (var11 != null) {
         for (String var14 : var11.getKeys(false)) {
            try {
               BigDecimal var16 = new BigDecimal(var11.getString(var14, "0"));
               if (var16.signum() < 0 || var16.scale() > 2) {
                  throw new IllegalArgumentException("Invalid Money Made amount.");
               }

               this.moneyMade.put(UUID.fromString(var14), var16);
            } catch (Exception var8) {
               throw new IllegalStateException("Invalid Money Made data for " + var14, var8);
            }
         }
      }

      this.leaderboards = new Leaderboards(this);
      this.leaderboards.start();
      this.getCommand("leaderboards").setExecutor(this.leaderboards);
      this.getCommand("baltop").setExecutor(this.leaderboards);
      this.auction = new IceAuction(this, var3);
      this.getCommand("ah").setExecutor(this.auction);
      this.getCommand("ah").setTabCompleter(this.auction);
      this.getServer().getPluginManager().registerEvents(this.auction, this.suite);
      this.auction.start();
      this.sell = new IceSell(this);
      this.getCommand("sell").setExecutor(this.sell);
      this.getCommand("sell").setTabCompleter(this.sell);
      this.getServer().getPluginManager().registerEvents(this.sell, this.suite);
      if (this.getServer().getPluginManager().isPluginEnabled("packetevents")) {
         this.priceLore = new IcePriceLore(this, this.sell);
         this.priceLore.start();
      }

      this.registerSpawnerMessageFormatter();
      this.orders = new IceOrders(this, var3);
      this.getCommand("order").setExecutor(this.orders);
      this.getCommand("order").setTabCompleter(this.orders);
      this.getServer().getPluginManager().registerEvents(this.orders, this.suite);
      this.orders.start();
      this.combat = new IceCombat(this);
      this.getServer().getPluginManager().registerEvents(this.combat, this.suite);
      this.combat.start();
      this.keyall = new Keyall(this);
      this.keyall.start();
      this.shardItems = new ShardItems(this);
      this.shardItems.start();
      Plugin var13 = this.getServer().getPluginManager().getPlugin("SakuraZCrates");
      if (var13 == null) {
         var13 = this.getServer().getPluginManager().getPlugin("ExcellentCrates");
      }

      if (var13 != null && var13.isEnabled()) {
         ShardCrateRewards var15 = new ShardCrateRewards(this);
         var15.register(var13);
         this.shardItems.setCrateRewards(var15);
      }

      this.getServer().getPluginManager().registerEvents(this, this.suite);
      if (this.getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
         new CurrencyExpansion(this).register();
         if (this.keyall != null && !new KeyallExpansion(this.keyall).register()) {
            this.getLogger().warning("Could not register the %keyall_time% placeholder.");
         }
      }

      this.shardMine = new ShardMine(this);
      this.shardMine.start();
      this.expandedEnderChest = new ExpandedEnderChest(
         this, Objects.requireNonNull(this.enderChestOnlyFlag, "WorldGuard flag was not registered"), this::isShardMineBlock
      );
      this.expandedEnderChest.start();
      if (this.getServer().getPluginManager().isPluginEnabled("TAB")) {
         CurrencyTabIntegration.register(this);
      }

      this.vaultMoneyReady = true;
      long balanceFlushTicks = this.getConfig().getLong("persistence.balance-flush-ticks", 20L);
      balanceFlushTicks = Math.max(1L, Math.min(balanceFlushTicks, 1200L));
      this.currencyFlushTask = this.getServer().getScheduler().runTaskTimerAsynchronously(
         this.suite, () -> this.flushCurrencyBalances(), balanceFlushTicks, balanceFlushTicks
      );
      this.getLogger().info("Money and Shard ready. Data: " + this.data);
   }

   void registerVaultEconomy() {
      if (!this.getServer().getPluginManager().isPluginEnabled("Vault")) {
         this.getLogger().warning("Vault is not enabled; Sakura Money cannot be exposed to Vault plugins.");
      } else {
         SakuraVaultEconomy.register(this, this.suite);
      }
   }

   @Override
   void reloadModuleConfig() {
      this.reloadConfig();
      CompactAmount.configure(this.getConfig());
      if (this.shardItems != null) {
         this.shardItems.reloadTextConfig();
      }

      if (this.shop != null) {
         this.shop.reloadConfiguration();
      }

      if (this.secretShop != null) {
         this.secretShop.reloadConfiguration();
      }

      if (this.auction != null) {
         this.auction.reloadConfiguration();
      }

      if (this.sell != null) {
         this.sell.reloadConfiguration();
      }

      if (this.orders != null) {
         this.orders.reloadConfiguration();
      }

      if (this.combat != null) {
         this.combat.reload();
      }

      if (this.keyall != null && !this.keyall.reload()) {
         throw new IllegalStateException("Could not reload Keyall settings.");
      }

      if (this.leaderboards != null) {
         this.leaderboards.refreshPlaceholders();
      }

      if (this.shardMine != null) {
         this.shardMine.reload();
      }
   }

   private void registerSpawnerMessageFormatter() {
      if (this.getServer().getPluginManager().isPluginEnabled("packetevents")) {
         this.spawnerMessageListener = new PacketListenerAbstract(PacketListenerPriority.NORMAL) {
            public void onPacketSend(PacketSendEvent var1) {
               Component var2;
               if (var1.getPacketType() == Server.SYSTEM_CHAT_MESSAGE) {
                  var2 = new WrapperPlayServerSystemChatMessage(var1).getMessage();
               } else if (var1.getPacketType() == Server.CHAT_MESSAGE) {
                  var2 = new WrapperPlayServerChatMessage(var1).getMessage().getChatContent();
               } else {
                  if (var1.getPacketType() != Server.ACTION_BAR) {
                     return;
                  }

                  var2 = new WrapperPlayServerActionBar(var1).getActionBarText();
               }

               String var3 = PlainTextComponentSerializer.plainText().serialize(var2);
               Matcher var4 = Pattern.compile("(Sold items for\\s*)([0-9][0-9,.]*)(\\.?\\s*)$").matcher(var3);
               if (var4.find()) {
                  BigDecimal var5;
                  try {
                     var5 = new BigDecimal(var4.group(2).replace(",", ""));
                  } catch (NumberFormatException var8) {
                     return;
                  }

                  TextComponent var6 = Component.text(var4.group(1) + CompactAmount.format(var5) + ".", NamedTextColor.GREEN);
                  if (var1.getPacketType() == Server.SYSTEM_CHAT_MESSAGE) {
                     WrapperPlayServerSystemChatMessage var7 = new WrapperPlayServerSystemChatMessage(var1);
                     var7.setMessage(var6);
                  } else if (var1.getPacketType() == Server.ACTION_BAR) {
                     WrapperPlayServerActionBar var9 = new WrapperPlayServerActionBar(var1);
                     var9.setActionBarText(var6);
                  } else {
                     WrapperPlayServerChatMessage var10 = new WrapperPlayServerChatMessage(var1);
                     var10.getMessage().setChatContent(var6);
                     var10.setMessage(var10.getMessage());
                  }

                  var1.markForReEncode(true);
               }
            }
         };
         PacketEvents.getAPI().getEventManager().registerListener(this.spawnerMessageListener);
      }
   }

   SearchSignGui searchSignGui() {
      return this.searchSignGui;
   }

   private void sendBalance(CommandSender var1, String var2, OfflinePlayer var3, int var4, String var5) {
      String var6 = var4 == 0 ? "money" : "shard";
      String var7 = this.getConfig().getString("currency-labels." + var6, var4 == 0 ? "Money" : "Shard");
      String var8 = var2.equals("balance") ? "&b{currency}: {balance}" : "&a{player} {currency}: {balance}";
      String var9 = this.getConfig().getString("messages." + var6 + "." + var2, var8);
      var1.sendMessage(
         CurrencyMessages.format(var9, Objects.toString(var3.getName(), var3.getUniqueId().toString()), var7, this.value(var3.getUniqueId(), var4), var5)
      );
   }

   private String configured(String var1, String var2, String... var3) {
      String var4 = this.getConfig().getString(var1, var2);

      for (byte var5 = 0; var5 + 1 < var3.length; var5 += 2) {
         var4 = var4.replace("{" + var3[var5] + "}", var3[var5 + 1]);
      }

      return CurrencyMessages.colors(var4);
   }

   String currencyLabel(int var1, boolean var2) {
      String var3 = var1 == 0 ? "money" : (var2 ? "shards" : "shard");
      String var4 = var1 == 0 ? "Money" : (var2 ? "Shards" : "Shard");
      return this.getConfig().getString("currency-labels." + var3, var4);
   }

   String currencyLabel(IceShop.ShopCurrency var1, boolean var2) {
      return switch (var1) {
         case MONEY -> this.currencyLabel(0, var2);
         case SHARD -> this.currencyLabel(1, var2);
         case CANDY -> this.getConfig().getString("currency-labels.candy", "Candy");
      };
   }

   CandyService candyService() {
      return (CandyService)this.getServer().getServicesManager().load(CandyService.class);
   }

   String tabValue(UUID var1, int var2) {
      return this.value(var1, var2);
   }

   boolean hasKeyall() {
      return this.keyall != null;
   }

   String keyallTimeRemaining() {
      return this.keyall.timeRemaining();
   }

   synchronized String rawValue(UUID var1, int var2) {
      return this.balances.getOrDefault(var1, new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO})[var2].stripTrailingZeros().toPlainString();
   }

   synchronized String value(UUID var1, int var2) {
      return CompactAmount.format(new BigDecimal(this.rawValue(var1, var2)));
   }

   public synchronized BigDecimal managerBalance(UUID var1, int var2) {
      if (var1 == null) {
         throw new IllegalArgumentException("Player UUID is required.");
      } else if (var2 >= 0 && var2 <= 1) {
         return this.balances.getOrDefault(var1, new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO})[var2];
      } else {
         throw new IllegalArgumentException("Unknown currency.");
      }
   }

   boolean vaultMoneyReady() {
      return this.vaultMoneyReady;
   }

   synchronized BigDecimal vaultMoneyBalance(UUID var1) {
      if (var1 == null) {
         throw new IllegalArgumentException("Player UUID is required.");
      } else {
         return this.balances.getOrDefault(var1, new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO})[0];
      }
   }

   synchronized Optional<BigDecimal> changeVaultMoney(UUID var1, BigDecimal var2, boolean var3) throws IOException {
      if (var1 == null || var2 == null || var2.signum() <= 0 || var2.stripTrailingZeros().scale() > 2) {
         throw new IllegalArgumentException("Invalid Vault Money transaction.");
      }

      if (!this.vaultMoneyReady) {
         throw new IllegalStateException("Sakura Money data is not ready.");
      }

      BigDecimal[] var4 = this.balances.get(var1);
      BigDecimal[] var5 = var4 == null ? new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO} : (BigDecimal[])var4.clone();
      if (!var3 && var5[0].compareTo(var2) < 0) {
         return Optional.empty();
      }

      var5[0] = var3
         ? CompactAmount.addPreservingInfinity(var5[0], var2)
         : CompactAmount.subtractPreservingInfinity(var5[0], var2);
      this.balances.put(var1, var5);

      try {
         this.saveCurrencyBalance(var1);
      } catch (IOException | RuntimeException var7) {
         if (var4 == null) {
            this.balances.remove(var1);
         } else {
            this.balances.put(var1, var4);
         }

         throw var7;
      }

      return Optional.of(var5[0]);
   }

   public synchronized void creditRedeemRewards(UUID var1, BigDecimal var2, BigDecimal var3) throws IOException {
      this.validateRedeemBalances(var1, var2, var3);
      if (var2.signum() != 0 || var3.signum() != 0) {
         BigDecimal[] var4 = this.balances.getOrDefault(var1, new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
         BigDecimal[] var5 = new BigDecimal[]{
            CompactAmount.addPreservingInfinity(var4[0], var2),
            CompactAmount.addPreservingInfinity(var4[1], var3)
         };
         this.saveManagerBalances(var1, var5);
      }
   }

   public synchronized void restoreRedeemBalances(UUID var1, BigDecimal var2, BigDecimal var3) throws IOException {
      this.validateRedeemBalances(var1, var2, var3);
      this.saveManagerBalances(var1, new BigDecimal[]{var2, var3});
   }

   private void validateRedeemBalances(UUID var1, BigDecimal var2, BigDecimal var3) {
      if (var1 == null || var2 == null || var3 == null || var2.signum() < 0 || var2.scale() > 2 || var3.signum() < 0 || var3.stripTrailingZeros().scale() > 0) {
         throw new IllegalArgumentException("Invalid redeem currency balances.");
      }
   }

   private void saveManagerBalances(UUID var1, BigDecimal[] var2) throws IOException {
      BigDecimal[] var3 = this.balances.get(var1);
      this.balances.put(var1, var2);

      try {
         this.saveCurrencyBalance(var1);
      } catch (IOException | RuntimeException var5) {
         if (var3 == null) {
            this.balances.remove(var1);
         } else {
            this.balances.put(var1, var3);
         }

         throw var5;
      }
   }

   public synchronized BigDecimal adjustManagerBalance(UUID var1, int var2, String var3, BigDecimal var4) throws IOException {
      return AdminBalanceTransaction.adjust(this.balances, var1, var2, var3, var4, () -> this.saveCurrencyBalance(var1));
   }

   void openInputSign(Player player, List<String> lines, String tooLongMessage, Consumer<String> submit, Runnable cancel) {
      if (this.searchSignGui == null) {
         throw new IllegalStateException("The amount input sign is not ready.");
      }

      this.searchSignGui.open(player, "", lines, tooLongMessage, submit, cancel);
   }

   synchronized boolean reserveCoinflip(UUID player, int currency, BigDecimal stake) throws IOException {
      validateCoinflipAmount(currency, stake);
      if (this.managerBalance(player, currency).compareTo(stake) < 0) {
         return false;
      }

      this.adjustManagerBalance(player, currency, "REMOVE", stake);
      return true;
   }

   synchronized boolean settleCoinflip(
      UUID creator,
      UUID challenger,
      int currency,
      BigDecimal stake,
      UUID winner,
      BigDecimal prize
   ) throws IOException {
      validateCoinflipAmount(currency, stake);
      validateCoinflipAmount(currency, prize);
      if (creator == null || challenger == null || creator.equals(challenger) || (!creator.equals(winner) && !challenger.equals(winner))) {
         throw new IllegalArgumentException("Invalid Conflips settlement participants.");
      }

      BigDecimal[] oldChallenger = this.balances.get(challenger);
      BigDecimal[] newChallenger = oldChallenger == null
         ? new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO}
         : oldChallenger.clone();
      if (newChallenger[currency].compareTo(stake) < 0) {
         return false;
      }
      newChallenger[currency] = CompactAmount.subtractPreservingInfinity(newChallenger[currency], stake);

      BigDecimal[] oldWinner = this.balances.get(winner);
      BigDecimal[] newWinner;
      if (winner.equals(challenger)) {
         newChallenger[currency] = CompactAmount.addPreservingInfinity(newChallenger[currency], prize);
         newWinner = newChallenger;
      } else {
         newWinner = oldWinner == null ? new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO} : oldWinner.clone();
         newWinner[currency] = CompactAmount.addPreservingInfinity(newWinner[currency], prize);
      }

      this.balances.put(challenger, newChallenger);
      if (!winner.equals(challenger)) {
         this.balances.put(winner, newWinner);
      }

      try {
         this.saveCurrencyBalance(challenger);
         if (!winner.equals(challenger)) {
            this.saveCurrencyBalance(winner);
         }
      } catch (IOException | RuntimeException exception) {
         restoreBalance(this.balances, challenger, oldChallenger);
         if (!winner.equals(challenger)) {
            restoreBalance(this.balances, winner, oldWinner);
         }
         throw exception;
      }
      return true;
   }

   private static void validateCoinflipAmount(int currency, BigDecimal amount) {
      if (amount == null || amount.signum() <= 0 || currency < 0 || currency > 1) {
         throw new IllegalArgumentException("Invalid Conflips currency amount.");
      }

      int scale = amount.stripTrailingZeros().scale();
      if ((currency == 0 && scale > 2) || (currency == 1 && scale > 0)) {
         throw new IllegalArgumentException("Invalid Conflips currency precision.");
      }
   }

   private static void restoreBalance(Map<UUID, BigDecimal[]> balances, UUID player, BigDecimal[] previous) {
      if (previous == null) {
         balances.remove(player);
      } else {
         balances.put(player, previous);
      }
   }

   synchronized Map<UUID, BigDecimal> leaderboardBalances(int var1) {
      HashMap var2 = new HashMap();
      this.balances.forEach((var2x, var3) -> var2.put(var2x, var3[var1]));
      return Map.copyOf(var2);
   }

   synchronized Map<UUID, PlayerDataStore.CurrencyBalance> dataBalanceSnapshot() {
      HashMap var1 = new HashMap();
      this.balances.forEach((var1x, var2) -> var1.put(var1x, new PlayerDataStore.CurrencyBalance(var2[0], var2[1])));
      return Map.copyOf(var1);
   }

   synchronized PlayerDataStore.CurrencyBalance dataBalance(UUID var1) {
      BigDecimal[] var2 = this.balances.getOrDefault(var1, new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
      return new PlayerDataStore.CurrencyBalance(var2[0], var2[1]);
   }

   public boolean isShardMineBlock(Block var1) {
      return this.shardMine != null && this.shardMine.contains(var1);
   }

   public long getShardMineResetSecondsRemaining() {
      return this.shardMine == null ? -1L : this.shardMine.secondsUntilNextReset();
   }

   synchronized Map<UUID, BigDecimal> leaderboardMoneyMade() {
      return Map.copyOf(this.moneyMade);
   }

   String leaderboardTopPlaceholder(String var1) {
      return this.leaderboards == null ? "" : this.leaderboards.topPlaceholder(var1);
   }

   String leaderboardPlayerPlaceholder(String var1, UUID var2) {
      return this.leaderboards == null ? "" : this.leaderboards.playerPlaceholder(var1, var2);
   }

   String leaderboardPlayerStatPlaceholder(String var1, UUID var2) {
      return this.leaderboards == null ? "" : this.leaderboards.playerStatPlaceholder(var1, var2);
   }

   private void save() throws IOException {
      YamlConfiguration var1 = new YamlConfiguration();

      if (!this.pendingPayments.isEmpty()) {
         ConfigurationSection pendingSection = var1.createSection("_pending-payments");
         for (Entry<UUID, List<IceCurrencies.PendingPayment>> var19 : this.pendingPayments.entrySet()) {
            ArrayList<Map<String, Object>> var4 = new ArrayList<>();

            for (IceCurrencies.PendingPayment var6 : var19.getValue()) {
               LinkedHashMap<String, Object> var7 = new LinkedHashMap<>();
               var7.put("currency", var6.currency());
               var7.put("sender", var6.sender());
               var7.put("amount", var6.amount().toPlainString());
               var4.add(var7);
            }

            pendingSection.set(var19.getKey().toString(), var4);
         }
      }

      if (!this.disabledPayRecipients.isEmpty()) {
         ConfigurationSection disabledSection = var1.createSection("_pay-disabled");
         for (UUID playerId : this.disabledPayRecipients) {
            disabledSection.set(playerId.toString(), true);
         }
      }

      if (this.auction != null) {
         this.auction.write(var1);
      }

      if (this.orders != null) {
         this.orders.write(var1);
      }

      if (!this.moneyMade.isEmpty()) {
         ConfigurationSection moneyMadeSection = var1.createSection("_leaderboard.money-made");
         for (Entry<UUID, BigDecimal> entry : this.moneyMade.entrySet()) {
            moneyMadeSection.set(entry.getKey().toString(), entry.getValue().toPlainString());
         }
      }

      Files.createDirectories(this.getDataFolder().toPath());
      Path var18 = Files.createTempFile(this.getDataFolder().toPath(), "balances-", ".tmp");

      try {
         var1.save(var18.toFile());

         try {
            Files.move(var18, this.data.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
         } catch (AtomicMoveNotSupportedException var13) {
            Files.move(var18, this.data.toPath(), StandardCopyOption.REPLACE_EXISTING);
         }
      } finally {
         Files.deleteIfExists(var18);
      }
      this.markAllCurrencyChanges();
   }

   private synchronized void saveCurrencyBalance(UUID playerId) throws IOException {
      this.markCurrencyDirty(playerId);
   }

   private synchronized void markCurrencyDirty(UUID playerId) {
      BigDecimal[] balance = this.balances.getOrDefault(
         playerId, new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO}
      );
      PlayerDataStore.CurrencyBalance snapshot = new PlayerDataStore.CurrencyBalance(balance[0], balance[1]);
      synchronized (this.dirtyCurrencyBalances) {
         this.observedCurrencyBalances.put(playerId, snapshot);
         this.dirtyCurrencyBalances.put(playerId, snapshot);
      }
   }

   private synchronized void markAllCurrencyChanges() {
      for (Map.Entry<UUID, BigDecimal[]> entry : this.balances.entrySet()) {
         UUID playerId = entry.getKey();
         BigDecimal[] balance = entry.getValue();
         PlayerDataStore.CurrencyBalance observed = this.observedCurrencyBalances.get(playerId);
         if (observed == null || !balance[0].equals(observed.money()) || !balance[1].equals(observed.shards())) {
            PlayerDataStore.CurrencyBalance snapshot = new PlayerDataStore.CurrencyBalance(balance[0], balance[1]);
            synchronized (this.dirtyCurrencyBalances) {
               this.observedCurrencyBalances.put(playerId, snapshot);
               this.dirtyCurrencyBalances.put(playerId, snapshot);
            }
         }
      }

      Iterator<Map.Entry<UUID, PlayerDataStore.CurrencyBalance>> observedEntries = this.observedCurrencyBalances.entrySet().iterator();
      while (observedEntries.hasNext()) {
         UUID playerId = observedEntries.next().getKey();
         if (!this.balances.containsKey(playerId)) {
            observedEntries.remove();
            synchronized (this.dirtyCurrencyBalances) {
               this.dirtyCurrencyBalances.put(
                  playerId, new PlayerDataStore.CurrencyBalance(BigDecimal.ZERO, BigDecimal.ZERO)
               );
            }
         }
      }
   }

   private boolean flushCurrencyBalances() {
      synchronized (this.currencyFlushLock) {
         Map<UUID, PlayerDataStore.CurrencyBalance> batch;
         synchronized (this.dirtyCurrencyBalances) {
            if (this.dirtyCurrencyBalances.isEmpty()) {
               return true;
            }
            batch = new HashMap<>(this.dirtyCurrencyBalances);
            this.dirtyCurrencyBalances.clear();
         }

         try {
            this.suite.playerDataStore().syncCurrencyBalances(batch);
            return true;
         } catch (SQLException | RuntimeException exception) {
            synchronized (this.dirtyCurrencyBalances) {
               batch.forEach(this.dirtyCurrencyBalances::putIfAbsent);
            }
            this.getLogger().log(Level.SEVERE, "Could not persist a batch of Money and Shard balances to SQLite.", exception);
            return false;
         }
      }
   }

   private void loadPendingPayments(YamlConfiguration var1) {
      ConfigurationSection var2 = var1.getConfigurationSection("_pending-payments");
      if (var2 != null) {
         for (String var4 : var2.getKeys(false)) {
            try {
               UUID var5 = UUID.fromString(var4);
               ArrayList var6 = new ArrayList();
               Iterator var7 = var1.getMapList("_pending-payments." + var4).iterator();

               while (true) {
                  if (var7.hasNext()) {
                     Map var8 = (Map)var7.next();
                     if (!(var8.get("currency") instanceof Number var10)) {
                        throw new IllegalArgumentException("Invalid currency.");
                     }

                     int var11 = var10.intValue();
                     String var12 = Objects.toString(var8.get("sender"), "");
                     BigDecimal var13 = new BigDecimal(Objects.toString(var8.get("amount"), ""));
                     if (var11 >= 0
                        && var11 <= 1
                        && !var12.isBlank()
                        && var13.signum() > 0
                        && (var11 != 0 || var13.scale() <= 2)
                        && (var11 != 1 || var13.stripTrailingZeros().scale() <= 0)) {
                        var6.add(new IceCurrencies.PendingPayment(var11, var12, var13));
                        continue;
                     }

                     throw new IllegalArgumentException("Invalid pending payment.");
                  }

                  if (!var6.isEmpty()) {
                     this.pendingPayments.put(var5, var6);
                  }
                  break;
               }
            } catch (Exception var14) {
               throw new IllegalStateException("Invalid pending payment data for " + var4, var14);
            }
         }

         return;
      }
   }

   private void loadDisabledPayRecipients(YamlConfiguration var1) {
      ConfigurationSection var2 = var1.getConfigurationSection("_pay-disabled");
      if (var2 != null) {
         for (String var4 : var2.getKeys(false)) {
            UUID var5;
            try {
               var5 = UUID.fromString(var4);
            } catch (IllegalArgumentException var7) {
               throw new IllegalStateException("Invalid player UUID in disabled payment settings: " + var4, var7);
            }

            if (!var2.isBoolean(var4)) {
               throw new IllegalStateException("Invalid Money payment preference for " + var4 + ".");
            }

            if (var2.getBoolean(var4)) {
               this.disabledPayRecipients.add(var5);
            }
         }
      }
   }

   private synchronized void transferPayment(UUID var1, UUID var2, int var3, BigDecimal var4, IceCurrencies.PendingPayment var5) throws IOException {
      try {
         PaymentTransfer.transfer(this.balances, var1, var2, var3, var4, () -> {
            if (var5 != null) {
               this.pendingPayments.computeIfAbsent(var2, var0 -> new ArrayList<>()).add(var5);
            }

            try {
               if (var5 != null) {
                  this.save();
               } else {
                  this.markAllCurrencyChanges();
               }
            } catch (IOException var4x) {
               if (var5 != null) {
                  this.removePendingPayment(var2, var5);
               }

               throw var4x;
            } catch (RuntimeException var5x) {
               if (var5 != null) {
                  this.removePendingPayment(var2, var5);
               }

               throw new IOException("Could not save payment.", var5x);
            }
         });
      } catch (IllegalArgumentException var7) {
         throw var7;
      } catch (RuntimeException var8) {
         throw new IOException("Payment transaction failed.", var8);
      }
   }

   private void removePendingPayment(UUID var1, IceCurrencies.PendingPayment var2) {
      List var3 = this.pendingPayments.get(var1);
      if (var3 != null) {
         var3.remove(var2);
         if (var3.isEmpty()) {
            this.pendingPayments.remove(var1);
         }
      }
   }

   @EventHandler(priority = EventPriority.MONITOR)
   public synchronized void deliverPendingPayments(PlayerJoinEvent var1) {
      Player var2 = var1.getPlayer();
      UUID var3 = var2.getUniqueId();
      List<IceCurrencies.PendingPayment> var4 = this.pendingPayments.get(var3);
      if (var4 != null && !var4.isEmpty()) {
         for (IceCurrencies.PendingPayment var6 : List.copyOf(var4)) {
            this.payMessage(var2, "received", var6.currency(), var6.sender(), var2.getName(), var6.amount(), "pay");
         }

         this.pendingPayments.remove(var3);

         try {
            this.save();
         } catch (IOException | RuntimeException var7) {
            this.pendingPayments.put(var3, var4);
            this.getLogger().log(Level.SEVERE, "Could not clear delivered offline payment notifications for " + var3 + ".", var7);
         }
      }
   }

   private boolean manageBalanceCommand(CommandSender var1, String var2, String[] var3) {
      return this.manageBalanceCommand(var1, var2, var3, false);
   }

   private boolean manageBalanceCommand(CommandSender var1, String var2, String[] var3, boolean var4) {
      boolean var5 = var2.equalsIgnoreCase("mmanage");
      int var6 = var5 ? 0 : 1;
      String var7 = managerCommandPermission(var2);
      if (!var1.hasPermission(var7)) {
         var1.sendMessage(this.configured("messages.commands.no-permission", "&cNo permission."));
         return true;
      }

      if (var3.length != 3) {
         var1.sendMessage(
            this.configured(
               "messages.commands.manager-balance-usage",
               "&cUsage: /{command} give <online-player|*> <amount> or /{command} <remove|set> <online-player> <amount>. Examples: /{command} give Player 1k, /{command} give * 1k, /{command} remove Player 1k, /{command} set Player 1k",
               "command",
               var2
            )
         );
         return true;
      }

      String var8 = switch (var3[0].toLowerCase(Locale.ROOT)) {
         case "give" -> "ADD";
         case "remove" -> "REMOVE";
         case "set" -> "SET";
         default -> "";
      };
      if (var8.isEmpty()) {
         var1.sendMessage(
            this.configured(
               "messages.commands.manager-balance-usage",
               "&cUsage: /{command} give <online-player|*> <amount> or /{command} <remove|set> <online-player> <amount>. Examples: /{command} give Player 1k, /{command} give * 1k, /{command} remove Player 1k, /{command} set Player 1k",
               "command",
               var2
            )
         );
         return true;
      }

      if (var3[1].equals("*")) {
         if (!var8.equals("ADD")) {
            var1.sendMessage(
               this.configured(
                  "messages.commands.manager-balance-usage",
                  "&cUsage: /{command} give <online-player|*> <amount> or /{command} <remove|set> <online-player> <amount>. Examples: /{command} give Player 1k, /{command} give * 1k, /{command} remove Player 1k, /{command} set Player 1k",
                  "command",
                  var2
               )
            );
            return true;
         }

         try {
            SakuraZManager.parseAdjustmentAmount(var3[2], var6, var8);
         } catch (IllegalArgumentException var16) {
            var1.sendMessage(
               this.configured(
                  "messages.commands.manager-balance-invalid-amount",
                  "&cInvalid amount. Examples: 1k, 1m, 1b, 1t. Money allows decimals; Shards must be whole."
               )
            );
            return true;
         }

         if (this.getServer().getOnlinePlayers().isEmpty()) {
            var1.sendMessage(this.configured("messages.commands.manager-balance-target-offline", "&cChoose an online player, including yourself."));
            return true;
         }

         for (Player var23 : this.getServer().getOnlinePlayers()) {
            this.manageBalanceCommand(var1, var2, new String[]{var3[0], var23.getName(), var3[2]}, true);
         }

         return true;
      } else {
         Player var20 = this.getServer()
            .getOnlinePlayers()
            .stream()
            .filter(var1x -> var1x.getName().equalsIgnoreCase(var3[1]))
            .filter(var2x -> !(!var4 && var1 instanceof Player var3x) || managerTargetVisible(var3x.getName(), var2x.getName(), var3x.canSee(var2x)))
            .findFirst()
            .orElse(null);
         if (var20 == null) {
            var1.sendMessage(this.configured("messages.commands.manager-balance-target-offline", "&cChoose an online player, including yourself."));
            return true;
         }

         BigDecimal var22;
         try {
            var22 = SakuraZManager.parseAdjustmentAmount(var3[2], var6, var8);
         } catch (IllegalArgumentException var17) {
            var1.sendMessage(
               this.configured(
                  "messages.commands.manager-balance-invalid-amount",
                  "&cInvalid amount. Examples: 1k, 1m, 1b, 1t. Money allows decimals; Shards must be whole."
               )
            );
            return true;
         }

         try {
            BigDecimal var11 = this.adjustManagerBalance(var20.getUniqueId(), var6, var8, var22);
            String var12 = this.currencyLabel(var6, false);

            String var13 = switch (var8) {
               case "ADD" -> "Gave";
               case "REMOVE" -> "Removed";
               default -> "Set";
            };
            var1.sendMessage(
               this.configured(
                  "messages.commands.manager-balance-updated",
                  "&a{operation} {amount} {currency} for {player}. New balance: {balance}.",
                  "operation",
                  var13,
                  "amount",
                  CompactAmount.format(var22),
                  "currency",
                  var12,
                  "player",
                  var20.getName(),
                  "balance",
                  CompactAmount.format(var11)
               )
            );
         } catch (IllegalArgumentException var18) {
            if ("Balance cannot be negative.".equals(var18.getMessage())) {
               var1.sendMessage(
                  this.configured(
                     "messages.commands.manager-balance-insufficient",
                     "&cCannot remove more than {player}'s current {currency} balance.",
                     "player",
                     var20.getName(),
                     "currency",
                     this.currencyLabel(var6, false)
                  )
               );
            } else {
               var1.sendMessage(
                  this.configured(
                     "messages.commands.manager-balance-invalid-amount",
                     "&cInvalid amount. Examples: 1k, 1m, 1b, 1t. Money allows decimals; Shards must be whole."
                  )
               );
            }
         } catch (IOException | RuntimeException var19) {
            this.getLogger().log(Level.SEVERE, "Could not adjust " + (var5 ? "Money" : "Shard") + " balance for " + var20.getName() + ".", var19);
            var1.sendMessage(
               this.configured(
                  "messages.commands.manager-balance-failed",
                  "&cCould not update {player}'s {currency} balance.",
                  "player",
                  var20.getName(),
                  "currency",
                  this.currencyLabel(var6, false)
               )
            );
         }

         return true;
      }
   }

   @Override
   public synchronized boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var2.getName().equalsIgnoreCase("mmanage") || var2.getName().equalsIgnoreCase("smanage")) {
         return this.manageBalanceCommand(var1, var2.getName(), var4);
      }

      if (var2.getName().equals("paytoggle")) {
         return this.togglePayReceive(var1, var4);
      }

      if (var2.getName().equals("discord")) {
         for (String var26 : this.getConfig().getStringList("discord.messages")) {
            var1.sendMessage(CurrencyMessages.colors(var26));
         }

         if (var1 instanceof Player var21) {
            var21.playSound(var21.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0F, 1.0F);
         }

         return true;
      } else if (var2.getName().equals("sharddestruct")) {
         if (!var1.hasPermission("icecurrencies.admin")) {
            var1.sendMessage(this.configured("messages.commands.no-permission", "&cNo permission."));
            return true;
         }

         if (var4.length != 1) {
            var1.sendMessage(this.configured("messages.commands.sharddestruct-usage", "&cUsage: /sharddestruct <off|on|status>"));
            return true;
         }

         switch (var4[0].toLowerCase(Locale.ROOT)) {
            case "status":
               var1.sendMessage(
                  this.configured(
                     "messages.commands.sharddestruct-status",
                     "Shard self-destruct timer is {state}.",
                     "state",
                     this.configured(
                        this.shardItems.expiryPaused() ? "messages.commands.timer-state-paused" : "messages.commands.timer-state-running",
                        this.shardItems.expiryPaused() ? "paused." : "running."
                     )
                  )
               );
               break;
            case "off":
            case "on":
               boolean var25 = var4[0].equalsIgnoreCase("off");

               try {
                  boolean var28 = this.shardItems.setExpiryPaused(var25);
                  var1.sendMessage(
                     this.configured(
                        var28
                           ? (var25 ? "messages.commands.timer-paused" : "messages.commands.timer-resumed")
                           : (var25 ? "messages.commands.timer-already-paused" : "messages.commands.timer-already-running"),
                        var28
                           ? (var25 ? "&aShard self-destruct timer paused." : "&aShard self-destruct timer resumed.")
                           : (var25 ? "&aShard self-destruct timer is already paused." : "&aShard self-destruct timer is already running.")
                     )
                  );
               } catch (IOException var13) {
                  this.getLogger().log(Level.SEVERE, "Cannot save Shard self-destruct timer state", var13);
                  var1.sendMessage(this.configured("messages.commands.timer-update-failed", "&cCould not update the timer; its previous state is unchanged."));
               }
               break;
            default:
               var1.sendMessage(this.configured("messages.commands.sharddestruct-usage", "&cUsage: /sharddestruct <off|on|status>"));
         }

         return true;
      } else if (var2.getName().equals("sharditem")) {
         if (var1 instanceof Player && !var1.hasPermission("shard-tools")) {
            var1.sendMessage(this.configured("messages.commands.no-permission", "&cNo permission."));
            return true;
         }

         if (var4.length == 3 && var4[0].equalsIgnoreCase("give")) {
            List<ShardItems.Kind> var15;
            if (var4[2].equalsIgnoreCase("all")) {
               var15 = List.of(
                  ShardItems.Kind.PICKAXE_SILK,
                  ShardItems.Kind.PICKAXE_FORTUNE,
                  ShardItems.Kind.AXE,
                  ShardItems.Kind.SELL_AXE,
                  ShardItems.Kind.SHOVEL_SILK,
                  ShardItems.Kind.SHOVEL_FORTUNE,
                  ShardItems.Kind.BOOSTER_SPAWNER
               );
            } else {
               try {
                  var15 = List.of(ShardItems.Kind.valueOf(var4[2].toUpperCase(Locale.ROOT)));
               } catch (IllegalArgumentException var14) {
                  var1.sendMessage(
                     this.configured(
                        "messages.commands.sharditem-unknown", "&cUnknown Shard item. Use tab completion or /sharditem give <online-player|*> all."
                     )
                  );
                  return true;
               }
            }

            List<Player> var18;
            if (var4[1].equals("*")) {
               var18 = new ArrayList<>(this.getServer().getOnlinePlayers());
               if (var18.isEmpty()) {
                  var1.sendMessage(this.configured("messages.commands.target-offline", "&cThat player must be online."));
                  return true;
               }
            } else {
               Player var23 = this.getServer().getPlayerExact(var4[1]);
               if (var23 == null) {
                  var1.sendMessage(this.configured("messages.commands.target-offline", "&cThat player must be online."));
                  return true;
               }

               var18 = List.of(var23);
            }

            for (Player var27 : var18) {
               this.giveShardItemsToTarget(var1, var27, var15);
            }

            return true;
         } else {
            var1.sendMessage(
               this.configured(
                  "messages.commands.sharditem-usage",
                  "&cUsage: /sharditem give <online-player|*> <all|pickaxe_silk|pickaxe_fortune|axe|sell_axe|shovel_silk|shovel_fortune|haste|booster_spawner>"
               )
            );
            return true;
         }
      } else {
         if (var2.getName().equals("pay")) {
            return this.pay(var1, var3, var4);
         }
         if (var2.getName().equals("shardpay")) {
            return this.shardPay(var1, var3, var4);
         }

         String var5 = var2.getName();
         int var6 = var5.equals("money") ? 0 : 1;
         if (var4.length == 0) {
            if (var1 instanceof Player var22) {
               this.sendBalance(var1, "balance", var22, var6, var3);
            } else {
               var1.sendMessage(this.configured("messages.commands.balance-usage", "&cUsage: /{command} [player]", "command", var3));
            }

            return true;
         } else {
            if (requiresAdminForOtherBalance(var5) && !var1.hasPermission("icecurrencies.admin")) {
               var1.sendMessage(this.configured("messages.commands.no-permission", "&cNo permission."));
               return true;
            }

            if (var6 == 0 && var4.length == 3 && Set.of("add", "give", "take", "set").contains(var4[0].toLowerCase(Locale.ROOT))) {
               var1.sendMessage(
                  this.configured(
                     "messages.commands.admin-balance-disabled",
                     "&cAdmin balance changes are temporarily disabled. They will be available through SakuraZManager."
                  )
               );
               return true;
            }

            if (var4.length != 1) {
               var1.sendMessage(this.configured("messages.commands.balance-usage", "&cUsage: /{command} [player]", "command", var3));
               return true;
            }

            String var7 = var4[0];
            Object var8 = this.getServer().getPlayerExact(var7);
            if (var8 == null) {
               for (OfflinePlayer var12 : this.getServer().getOfflinePlayers()) {
                  if (var7.equalsIgnoreCase(var12.getName())) {
                     var8 = var12;
                     break;
                  }
               }
            }

            if (var8 == null) {
               var1.sendMessage(this.configured("messages.commands.player-not-found", "&cPlayer must have joined this server before."));
               return true;
            } else {
               this.sendBalance(var1, "balance-other", (OfflinePlayer)var8, var6, var3);
               return true;
            }
         }
      }
   }

   private void giveShardItemsToTarget(CommandSender var1, Player var2, List<ShardItems.Kind> var3) {
      ItemStack[] var4 = var2.getInventory().getStorageContents();
      ItemStack[] var5 = var4;
      long var6 = System.currentTimeMillis();

      for (ShardItems.Kind var9 : var3) {
         ItemStack var10 = ShardItems.issue(ShardItems.prototype(var9.name()), var2, var6);
         var5 = ShopInventory.fit(var5, var10, var10.getAmount());
         if (var5 == null) {
            var1.sendMessage(this.configured("messages.commands.inventory-full", "&cNot enough inventory space; no items were given."));
            return;
         }
      }

      var2.getInventory().setStorageContents(var5);
      var1.sendMessage(
         this.configured(
            "messages.commands.sharditem-given",
            "&aGave {count} Shard item(s) to {player} with a 24-hour timer.",
            "count",
            String.valueOf(var3.size()),
            "player",
            var2.getName()
         )
      );
      if (var1 != var2) {
         var2.sendMessage(
            this.configured(
               "messages.commands.sharditem-received",
               "&aAn admin gave you {count} Shard item(s). Their 24-hour timer has started.",
               "count",
               String.valueOf(var3.size())
            )
         );
      }
   }

   static boolean requiresAdminForOtherBalance(String var0) {
      return "money".equalsIgnoreCase(var0);
   }

   boolean moneyPaymentsEnabled(UUID var1) {
      return PayReceivePolicy.accepts(this.disabledPayRecipients, var1);
   }

   boolean setMoneyPaymentsEnabled(Player var1, boolean var2) {
      UUID var3 = var1.getUniqueId();
      if (this.moneyPaymentsEnabled(var3) == var2) {
         return true;
      }

      PayReceivePolicy.toggle(this.disabledPayRecipients, var3);

      try {
         this.save();
         return true;
      } catch (IOException var5) {
         PayReceivePolicy.toggle(this.disabledPayRecipients, var3);
         this.getLogger().log(Level.SEVERE, "Could not save Money payment preference for " + var3 + ".", var5);
         var1.sendMessage(
            this.configured("messages.commands.paytoggle-save-failed", "&cCould not save your payment preference; the previous setting remains active.")
         );
         return false;
      }
   }

   private boolean togglePayReceive(CommandSender var1, String[] var2) {
      if (var1 instanceof Player var3) {
         if (var2.length != 0) {
            var1.sendMessage(this.configured("messages.commands.paytoggle-usage", "&cUsage: /paytoggle"));
            return true;
         }

         UUID var4 = var3.getUniqueId();
         boolean var5 = PayReceivePolicy.toggle(this.disabledPayRecipients, var4);

         try {
            this.save();
         } catch (IOException var7) {
            PayReceivePolicy.toggle(this.disabledPayRecipients, var4);
            this.getLogger().log(Level.SEVERE, "Could not save Money payment preference for " + var4 + ".", var7);
            var3.sendMessage(
               this.configured("messages.commands.paytoggle-save-failed", "&cCould not save your payment preference; the previous setting remains active.")
            );
            return true;
         }

         var3.sendMessage(
            this.configured(
               var5 ? "messages.commands.paytoggle-enabled" : "messages.commands.paytoggle-disabled",
               var5 ? "&aYou can now receive Money payments." : "&cYou can no longer receive Money payments."
            )
         );
         return true;
      } else {
         var1.sendMessage(this.configured("messages.commands.paytoggle-player-only", "&cOnly players can toggle incoming Money payments."));
         return true;
      }
   }

   @Override
   public List<String> onTabComplete(CommandSender var1, Command var2, String var3, String[] var4) {
      String var5 = var2.getName().toLowerCase(Locale.ROOT);
      if (!var5.equals("mmanage") && !var5.equals("smanage")) {
         if (!var2.getName().equalsIgnoreCase("money") && !var2.getName().equalsIgnoreCase("shard")) {
            if (var2.getName().equals("sharddestruct")) {
               if (var1.hasPermission("icecurrencies.admin") && var4.length == 1) {
                  String var13 = var4[0].toLowerCase(Locale.ROOT);
                  return Stream.of("off", "on", "status").filter(var1x -> var1x.startsWith(var13)).toList();
               } else {
                  return Collections.emptyList();
               }
            } else if (var2.getName().equals("sharditem")) {
               if (!var1.hasPermission("shard-tools")) {
                  return Collections.emptyList();
               } else if (var4.length == 1) {
                  return "give".startsWith(var4[0].toLowerCase(Locale.ROOT)) ? List.of("give") : Collections.emptyList();
               } else if (var4.length == 2 && var4[0].equalsIgnoreCase("give")) {
                  return shardItemPlayerCompletions(this.getServer().getOnlinePlayers().stream().<String>map(Player::getName).toList(), var4[1]);
               } else if (var4.length == 3 && var4[0].equalsIgnoreCase("give")) {
                  String var12 = var4[2].toLowerCase(Locale.ROOT);
                  return Stream.of("all", "pickaxe_silk", "pickaxe_fortune", "axe", "sell_axe", "shovel_silk", "shovel_fortune", "haste", "booster_spawner")
                     .filter(var1x -> var1x.startsWith(var12))
                     .toList();
               } else {
                  return Collections.emptyList();
               }
            } else if (
               (var2.getName().equals("pay") || var2.getName().equals("shardpay")) && var1.hasPermission("icecurrencies.pay")
            ) {
               ArrayList<String> var11 = new ArrayList<>();
               if (var4.length == 1) {
                  for (Player var8 : this.getServer().getOnlinePlayers()) {
                     if (var1 instanceof Player var9 && var9.canSee(var8) && !var9.getUniqueId().equals(var8.getUniqueId())) {
                        var11.add(var8.getName());
                     }
                  }
               } else if (var4.length == 2) {
                  var11.addAll(
                     var2.getName().equals("shardpay")
                        ? List.of("1", "10", "100", "1k", "1m", "1b", "1t")
                        : List.of("1", "10", "100", "1000")
                  );
               }

               String var15 = var4.length == 0 ? "" : var4[var4.length - 1].toLowerCase(Locale.ROOT);
               var11.removeIf(var1x -> !var1x.toLowerCase(Locale.ROOT).startsWith(var15));
               var11.sort(String.CASE_INSENSITIVE_ORDER);
               return var11;
            } else {
               return Collections.emptyList();
            }
         } else {
            if (var4.length != 1) {
               return Collections.emptyList();
            }

            if (var2.getName().equalsIgnoreCase("money") && !var1.hasPermission("icecurrencies.admin")) {
               return Collections.emptyList();
            }

            String var10 = var4[0];
            return matchingOnlinePlayerNames(
               this.getServer()
                  .getOnlinePlayers()
                  .stream()
                  .filter(var1x -> !(var1 instanceof Player var2x && !var2x.canSee(var1x)))
                  .<String>map(Player::getName)
                  .toList(),
               var10
            );
         }
      } else {
         String var6 = managerCommandPermission(var5);
         if (!var1.hasPermission(var6)) {
            return Collections.emptyList();
         }

         List var7 = this.getServer()
            .getOnlinePlayers()
            .stream()
            .filter(var1x -> !(var1 instanceof Player var2x && !managerTargetVisible(var2x.getName(), var1x.getName(), var2x.canSee(var1x))))
            .map(Player::getName)
            .toList();
         return managerCommandCompletions(var4, var7);
      }
   }

   static List<String> matchingOnlinePlayerNames(Collection<String> var0, String var1) {
      String var2 = var1.toLowerCase(Locale.ROOT);
      return var0.stream().filter(var1x -> var1x.toLowerCase(Locale.ROOT).startsWith(var2)).sorted(String.CASE_INSENSITIVE_ORDER).toList();
   }

   static List<String> managerCommandCompletions(String[] var0, Collection<String> var1) {
      if (var0.length == 1) {
         return matchingOnlinePlayerNames(List.of("give", "remove", "set"), var0[0]);
      }

      if (var0.length == 2 && Set.of("give", "remove", "set").contains(var0[0].toLowerCase(Locale.ROOT))) {
         ArrayList var2 = new ArrayList();
         if (var0[0].equalsIgnoreCase("give")) {
            var2.add("*");
         }

         var2.addAll(var1);
         return matchingOnlinePlayerNames(var2, var0[1]);
      } else {
         return var0.length == 3 && Set.of("give", "remove", "set").contains(var0[0].toLowerCase(Locale.ROOT))
            ? matchingOnlinePlayerNames(List.of("1k", "1m", "1b", "1t"), var0[2])
            : Collections.emptyList();
      }
   }

   static List<String> shardItemPlayerCompletions(Collection<String> var0, String var1) {
      ArrayList var2 = new ArrayList();
      if ("*".startsWith(var1.toLowerCase(Locale.ROOT))) {
         var2.add("*");
      }

      var2.addAll(matchingOnlinePlayerNames(var0, var1));
      return List.copyOf(var2);
   }

   static String managerCommandPermission(String var0) {
      return var0.equalsIgnoreCase("mmanage") ? "manager-access" : "rank-manager";
   }

   static boolean managerTargetVisible(String var0, String var1, boolean var2) {
      return var0 != null && var1 != null && var0.equalsIgnoreCase(var1) || var2;
   }

   synchronized boolean buyShopProduct(
      Player var1, IceShop.Product var2, int var3, BigDecimal var4, YamlConfiguration var5, IceShop shop
   ) {
      ItemStack var6 = shop.displayItem(var2);
      if (var2.reward().type() == IceShop.ShopRewardType.NONE) {
         return this.buyShopItem(var1, var2.item(), var6, var3, var2.currency(), var4, var5);
      }

      IceShop.ShopReward var7 = var2.reward();
      byte var8 = 1;
      if (this.combatBlocked(var1, "shop")) {
         return false;
      }

      if (var4.signum() >= 0 && var3 == 1) {
         SakuraZRanks var9 = null;
         SakuraZRedeem var10 = null;

         try {
            if (var7.type() == IceShop.ShopRewardType.RANK) {
               if (this.suite.module("SakuraZRanks") instanceof SakuraZRanks var12 && var12.isEnabled()) {
                  var9 = var12;
               }

               if (var9 == null) {
                  throw new IllegalStateException("SakuraZRanks is unavailable.");
               }

               if (!var9.managerHasRank(var7.id())) {
                  throw new IllegalArgumentException("Unknown SakuraZ rank in Shop product: " + var7.id());
               }
            } else {
               if (this.suite.module("SakuraZRedeem") instanceof SakuraZRedeem var22 && var22.isEnabled()) {
                  var10 = var22;
               }

               if (var10 == null) {
                  throw new IllegalStateException("SakuraZRedeem is unavailable.");
               }

               var10.validateShopKey(var7.id());
            }
         } catch (IllegalArgumentException | IllegalStateException | LinkageError var18) {
            this.getLogger().log(Level.WARNING, "Shop reward preflight failed for " + var7.type() + " product '" + var7.id() + "'.", var18);
            this.shopMessage(var1, var5, "purchase-failed", var2.currency(), var4, var8, var6);
            return false;
         }

         UUID var21 = var1.getUniqueId();
         if (!var1.hasPermission("unlimited-shop")) {
            if (var2.currency() == IceShop.ShopCurrency.CANDY) {
               return this.buyCandyShopReward(var1, var21, var2, var7, var8, var4, var5, var9, var10, var6);
            }

            int var23 = var2.currency() == IceShop.ShopCurrency.MONEY ? 0 : 1;
            BigDecimal[] var13 = this.balances.get(var21);
            BigDecimal[] var14 = var13 == null ? new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO} : (BigDecimal[])var13.clone();
            if (var14[var23].compareTo(var4) < 0) {
               this.shopMessage(var1, var5, "insufficient-funds", var2.currency(), var4, var8, var6);
               return false;
            }

            var14[var23] = CompactAmount.subtractPreservingInfinity(var14[var23], var4);
            this.balances.put(var21, var14);

            try {
               this.saveCurrencyBalance(var21);
            } catch (IOException | RuntimeException var19) {
               if (var13 == null) {
                  this.balances.remove(var21);
               } else {
                  this.balances.put(var21, var13);
               }

               try {
                  this.saveCurrencyBalance(var21);
               } catch (IOException | RuntimeException var17) {
                  var19.addSuppressed(var17);
               }

               this.getLogger().log(Level.SEVERE, "Could not debit currency for a Shop reward.", var19);
               this.shopMessage(var1, var5, "purchase-failed", var2.currency(), var4, var8, var6);
               return false;
            }

            if (!this.grantShopReward(var1, var7, var8, var9, var10)) {
               boolean var15 = this.refundShopBalance(var21, var13);
               this.shopMessage(var1, var5, var15 ? "purchase-failed" : "purchase-recovery-failed", var2.currency(), var4, var8, var6);
               return false;
            } else {
               this.shopMessage(var1, var5, "purchase-success", var2.currency(), var4, var8, var6);
               return true;
            }
         } else if (!this.grantShopReward(var1, var7, var8, var9, var10)) {
            this.shopMessage(var1, var5, "purchase-failed", var2.currency(), BigDecimal.ZERO, var8, var6);
            return false;
         } else {
            this.shopMessage(var1, var5, "purchase-success", var2.currency(), BigDecimal.ZERO, var8, var6);
            return true;
         }
      } else {
         this.getLogger().warning("Rejected invalid Shop reward quantity or price for " + var7.type() + " product '" + var7.id() + "'.");
         this.shopMessage(var1, var5, "purchase-failed", var2.currency(), var4, var8, var6);
         return false;
      }
   }

   private boolean grantShopReward(Player var1, IceShop.ShopReward var2, int var3, SakuraZRanks var4, SakuraZRedeem var5) {
      try {
         if (var2.type() == IceShop.ShopRewardType.RANK) {
            if (var2.durationSeconds() > 0L) {
               var4.managerAssignTemporaryRank(var1.getUniqueId(), var2.id(), var2.durationSeconds());
            } else {
               var4.managerAssignRank(var1.getUniqueId(), var2.id());
            }

            return true;
         } else {
            if (var5.grantShopKey(var1, var2.id(), var3)) {
               return true;
            }

            this.getLogger().warning("ExcellentCrates rejected Shop key reward '" + var2.id() + "' for " + var1.getName() + ".");
            return false;
         }
      } catch (IOException | RuntimeException | LinkageError var7) {
         this.getLogger().log(Level.SEVERE, "Could not grant Shop reward " + var2.type() + " '" + var2.id() + "' to " + var1.getName() + ".", var7);
         return false;
      }
   }

   private boolean refundShopBalance(UUID var1, BigDecimal[] var2) {
      if (var2 == null) {
         this.balances.remove(var1);
      } else {
         this.balances.put(var1, var2);
      }

      try {
         this.saveCurrencyBalance(var1);
         return true;
      } catch (IOException | RuntimeException var4) {
         this.getLogger().log(Level.SEVERE, "Could not refund a failed Shop reward.", var4);
         return false;
      }
   }

   private boolean buyCandyShopReward(
      Player var1,
      UUID var2,
      IceShop.Product var3,
      IceShop.ShopReward var4,
      int var5,
      BigDecimal var6,
      YamlConfiguration var7,
      SakuraZRanks var8,
      SakuraZRedeem var9,
      ItemStack var10
   ) {
      CandyService var11 = this.candyService();
      if (var11 == null) {
         this.getLogger().severe("Shop reward purchase rejected because the Candy service is unavailable.");
         this.shopMessage(var1, var7, "purchase-failed", var3.currency(), var6, var5, var10);
         return false;
      }

      long var12;
      try {
         var12 = var6.longValueExact();
      } catch (ArithmeticException var18) {
         throw new IllegalArgumentException("Candy shop prices must be whole numbers.", var18);
      }

      boolean var14;
      try {
         var14 = var11.spendCandy(var2, var12);
      } catch (IOException | RuntimeException var17) {
         this.getLogger().log(Level.SEVERE, "Could not debit Candy for a Shop reward.", var17);
         this.shopMessage(var1, var7, "purchase-failed", var3.currency(), var6, var5, var10);
         return false;
      }

      if (!var14) {
         this.shopMessage(var1, var7, "insufficient-funds", var3.currency(), var6, var5, var10);
         return false;
      }

      if (this.grantShopReward(var1, var4, var5, var8, var9)) {
         this.shopMessage(var1, var7, "purchase-success", var3.currency(), var6, var5, var10);
         return true;
      }

      try {
         var11.addCandy(var2, var12);
         this.shopMessage(var1, var7, "purchase-failed", var3.currency(), var6, var5, var10);
      } catch (IOException | RuntimeException var16) {
         this.getLogger().log(Level.SEVERE, "Could not refund Candy for a failed Shop reward.", var16);
         this.shopMessage(var1, var7, "purchase-recovery-failed", var3.currency(), var6, var5, var10);
      }

      return false;
   }

   synchronized boolean buyShopItem(Player var1, ItemStack var2, ItemStack var3, int var4, IceShop.ShopCurrency var5, BigDecimal var6, YamlConfiguration var7) {
      if (this.combatBlocked(var1, "shop")) {
         return false;
      }

      if (var6.signum() < 0 || var4 <= 0 || var4 > 4096) {
         return false;
      }

      if (ShardItems.kind(var2) != null && var4 != 1) {
         return false;
      }

      UUID var8 = var1.getUniqueId();
      ItemStack[] var9 = var1.getInventory().getStorageContents();
      ItemStack var10 = ShardItems.issue(var2, var1, System.currentTimeMillis());
      ItemStack[] var11 = ShopInventory.fit(var9, var10, var4);
      if (var11 == null) {
         this.shopMessage(var1, var7, "inventory-full", var5, var6, var4, var3);
         return false;
      }

      if (var1.hasPermission("unlimited-shop")) {
         try {
            var1.getInventory().setStorageContents(var11);
         } catch (RuntimeException var17) {
            try {
               var1.getInventory().setStorageContents(var9);
            } catch (RuntimeException var16) {
               var17.addSuppressed(var16);
            }

            this.getLogger().log(Level.SEVERE, "Free shop purchase failed while delivering the item", var17);
            this.shopMessage(var1, var7, "purchase-failed", var5, BigDecimal.ZERO, var4, var3);
            return false;
         }

         this.shopMessage(var1, var7, "purchase-success", var5, BigDecimal.ZERO, var4, var3);
         return true;
      } else {
         if (var5 == IceShop.ShopCurrency.CANDY) {
            return this.buyCandyShopItem(var1, var8, var9, var11, var7, var6, var4, var2, var3);
         }

         int var12 = var5 == IceShop.ShopCurrency.MONEY ? 0 : 1;
         BigDecimal[] var13 = this.balances.get(var8);
         BigDecimal[] var14 = var13 == null ? new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO} : (BigDecimal[])var13.clone();
         if (var14[var12].compareTo(var6) < 0) {
            this.shopMessage(var1, var7, "insufficient-funds", var5, var6, var4, var3);
            return false;
         }

         var14[var12] = CompactAmount.subtractPreservingInfinity(var14[var12], var6);
         this.balances.put(var8, var14);

         try {
            var1.getInventory().setStorageContents(var11);
            this.saveCurrencyBalance(var8);
         } catch (Exception var18) {
            if (var13 == null) {
               this.balances.remove(var8);
            } else {
               this.balances.put(var8, var13);
            }

            var1.getInventory().setStorageContents(var9);
            this.getLogger().log(Level.SEVERE, "Shop purchase failed and was rolled back", var18);
            this.shopMessage(var1, var7, "purchase-failed", var5, var6, var4, var3);
            return false;
         }

         this.shopMessage(var1, var7, "purchase-success", var5, var6, var4, var3);
         return true;
      }
   }

   private boolean buyCandyShopItem(
      Player var1, UUID var2, ItemStack[] var3, ItemStack[] var4, YamlConfiguration var5, BigDecimal var6, int var7, ItemStack var8, ItemStack var9
   ) {
      CandyService var10 = this.candyService();
      if (var10 == null) {
         this.getLogger().severe("Candy shop purchase rejected because the Candy service is unavailable.");
         this.shopMessage(var1, var5, "purchase-failed", IceShop.ShopCurrency.CANDY, var6, var7, var9);
         return false;
      }

      long var11;
      try {
         var11 = var6.longValueExact();
      } catch (ArithmeticException var21) {
         throw new IllegalArgumentException("Candy shop prices must be whole numbers.", var21);
      }

      boolean var13;
      try {
         var13 = var10.spendCandy(var2, var11);
      } catch (Exception var20) {
         this.getLogger().log(Level.SEVERE, "Could not debit Candy for a shop purchase.", var20);
         this.shopMessage(var1, var5, "purchase-failed", IceShop.ShopCurrency.CANDY, var6, var7, var9);
         return false;
      }

      if (!var13) {
         this.shopMessage(var1, var5, "insufficient-funds", IceShop.ShopCurrency.CANDY, var6, var7, var9);
         return false;
      }

      try {
         var1.getInventory().setStorageContents(var4);
      } catch (RuntimeException var19) {
         boolean var15 = true;

         try {
            var10.addCandy(var2, var11);
         } catch (Exception var18) {
            var19.addSuppressed(var18);
            var15 = false;
         }

         try {
            var1.getInventory().setStorageContents(var3);
         } catch (RuntimeException var17) {
            var19.addSuppressed(var17);
            var15 = false;
         }

         this.getLogger().log(Level.SEVERE, "Candy shop purchase failed; rollback " + (var15 ? "succeeded" : "was incomplete"), var19);
         this.shopMessage(var1, var5, var15 ? "purchase-failed" : "purchase-recovery-failed", IceShop.ShopCurrency.CANDY, var6, var7, var9);
         return false;
      }

      this.shopMessage(var1, var5, "purchase-success", IceShop.ShopCurrency.CANDY, var6, var7, var9);
      return true;
   }

   synchronized void auctionCommit(Runnable var1) throws IOException {
      if (this.auction == null) {
         throw new IllegalStateException("Auction House is not ready");
      }

      AuctionTransaction.commit(this.balances, this.auction.book, var1, this::save);
   }

   synchronized void auctionTransfer(UUID var1, UUID var2, BigDecimal var3) {
      try {
         PaymentTransfer.transfer(this.balances, var1, var2, 0, var3, () -> {});
      } catch (IOException var5) {
         throw new UncheckedIOException(var5);
      }
   }

   synchronized void creditSale(UUID var1, BigDecimal var2, Runnable var3, Runnable var4) throws IOException {
      SaleTransaction.settle(this.balances, var1, var2, var3, var4, this::save);
   }

   synchronized void creditSellMenuSale(UUID var1, BigDecimal var2, Runnable var3, Runnable var4) throws IOException {
      SellIncomeTransaction.settle(this.moneyMade, var1, var2, () -> this.creditSale(var1, var2, var3, var4));
   }

   public synchronized void creditSpawnerSale(UUID var1, BigDecimal var2) throws IOException {
      if (var2.signum() < 0) {
         throw new IllegalArgumentException("Invalid spawner sale amount.");
      }

      BigDecimal[] var3 = this.balances.get(var1);
      BigDecimal[] var4 = var3 == null ? new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO} : (BigDecimal[])var3.clone();
      var4[0] = CompactAmount.addPreservingInfinity(var4[0], var2);
      this.balances.put(var1, var4);

      try {
         this.saveCurrencyBalance(var1);
      } catch (IOException | RuntimeException var6) {
         if (var3 == null) {
            this.balances.remove(var1);
         } else {
            this.balances.put(var1, var3);
         }

         throw var6;
      }
   }

   public synchronized void creditAFKShards(UUID var1, int var2) throws IOException {
      if (var2 <= 0) {
         throw new IllegalArgumentException("Invalid AFK shard amount.");
      }

      BigDecimal[] var3 = this.balances.get(var1);
      BigDecimal[] var4 = var3 == null ? new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO} : (BigDecimal[])var3.clone();
      var4[1] = CompactAmount.addPreservingInfinity(var4[1], BigDecimal.valueOf(var2));
      this.balances.put(var1, var4);

      try {
         this.saveCurrencyBalance(var1);
      } catch (IOException | RuntimeException var6) {
         if (var3 == null) {
            this.balances.remove(var1);
         } else {
            this.balances.put(var1, var3);
         }

         throw var6;
      }
   }

   synchronized void creditShardMineRewards(UUID var1, BigDecimal var2, int var3) throws IOException {
      if (var2.signum() < 0 || var2.scale() > 2 || var3 < 0) {
         throw new IllegalArgumentException("Invalid Shard Mine reward.");
      }

      if (var2.signum() != 0 || var3 != 0) {
         BigDecimal[] var4 = this.balances.get(var1);
         BigDecimal[] var5 = var4 == null ? new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO} : (BigDecimal[])var4.clone();
         var5[0] = CompactAmount.addPreservingInfinity(var5[0], var2);
         var5[1] = CompactAmount.addPreservingInfinity(var5[1], BigDecimal.valueOf(var3));
         this.balances.put(var1, var5);

         try {
            this.saveCurrencyBalance(var1);
         } catch (IOException | RuntimeException var7) {
            if (var4 == null) {
               this.balances.remove(var1);
            } else {
               this.balances.put(var1, var4);
            }

            throw var7;
         }
      }
   }

   synchronized void orderCommit(Runnable var1) throws IOException {
      OrderTransaction.commit(this.balances, this.auction.book, this.orders.book, this.orders.buffers, var1, this::save);
   }

   synchronized void orderDebit(UUID var1, BigDecimal var2) {
      if (var2.signum() <= 0) {
         throw new IllegalArgumentException("Invalid order price.");
      }

      BigDecimal[] var3 = (BigDecimal[])this.balances.getOrDefault(var1, new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO}).clone();
      if (var3[0].compareTo(var2) < 0) {
         throw new IllegalArgumentException("insufficient-funds");
      }

      var3[0] = CompactAmount.subtractPreservingInfinity(var3[0], var2);
      this.balances.put(var1, var3);
   }

   synchronized void orderCredit(UUID var1, BigDecimal var2) {
      if (var2.signum() < 0) {
         throw new IllegalArgumentException("Invalid order credit.");
      }

      BigDecimal[] var3 = (BigDecimal[])this.balances.getOrDefault(var1, new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO}).clone();
      var3[0] = CompactAmount.addPreservingInfinity(var3[0], var2);
      this.balances.put(var1, var3);
   }

   BigDecimal orderSellPrice(ItemStack[] var1) {
      return this.sell.priceItems(var1);
   }

   boolean updateSellPrice(Material var1, BigDecimal var2) {
      return this.sell.updatePrice(var1, var2);
   }

   public BigDecimal spawnerSalePrice(String var1) {
      try {
         return this.sell.spawnerSalePrice(Material.valueOf(var1));
      } catch (IllegalArgumentException var3) {
         return null;
      }
   }

   boolean sellContainer(Player var1, Inventory var2) {
      return this.sell.sellContainer(var1, var2);
   }

   boolean inCombat(Player var1) {
      return this.combat != null && this.combat.tagged(var1);
   }

   public ItemStack[] managerEnderChestContents(Player var1) {
      if (this.expandedEnderChest == null) {
         throw new IllegalStateException("Expanded Ender Chest is unavailable.");
      } else {
         return this.expandedEnderChest.managerContents(var1);
      }
   }

   public void saveManagerEnderChestContents(Player var1, ItemStack[] var2) {
      if (this.expandedEnderChest == null) {
         throw new IllegalStateException("Expanded Ender Chest is unavailable.");
      }

      this.expandedEnderChest.saveManagerContents(var1, var2);
   }

   boolean combatBlocked(Player var1, String var2) {
      return this.combat != null && this.combat.blocked(var1, var2);
   }

   void combatStarted(Player var1) {
      InventoryHolder var2 = var1.getOpenInventory().getTopInventory().getHolder();
      if (var2 != null && var2.getClass().getName().equals("IceRTP$Menu")) {
         var1.closeInventory();
      }

      if (this.keyall != null) {
         this.keyall.combatStarted(var1);
      }
   }

   void prepareCombatLogout(Player var1) {
      if (this.sell != null) {
         this.sell.prepareCombatLogout(var1);
      }

      if (this.orders != null) {
         this.orders.combatStarted(var1);
      }
   }

   @Override
   public void onDisable() {
      this.shuttingDown = true;
      this.vaultMoneyReady = false;
      if (this.currencyFlushTask != null) {
         this.currencyFlushTask.cancel();
         this.currencyFlushTask = null;
      }
      if (this.expandedEnderChest != null) {
         this.expandedEnderChest.stop();
      }

      if (this.spawnerMessageListener != null) {
         PacketEvents.getAPI().getEventManager().unregisterListener(this.spawnerMessageListener);
      }

      if (this.searchSignGui != null) {
         this.searchSignGui.shutdown();
      }

      if (this.shardMine != null) {
         this.shardMine.shutdown();
      }

      if (this.shardItems != null) {
         this.shardItems.stop();
      }

      if (this.combat != null) {
         this.combat.shutdown();
      }

      if (this.keyall != null) {
         this.keyall.stop();
      }

      if (this.orders != null) {
         this.orders.shutdown();
      }

      if (this.auction != null) {
         this.auction.shutdown();
      }

      if (this.sell != null) {
         this.sell.shutdown();
      }

      if (this.priceLore != null) {
         this.priceLore.stop();
      }

      try {
         this.save();
      } catch (IOException | RuntimeException exception) {
         this.getLogger().log(Level.SEVERE, "Could not persist economy state during shutdown.", exception);
      }

      for (int attempt = 1; attempt <= 3; attempt++) {
         if (this.flushCurrencyBalances()) {
            return;
         }
         if (attempt < 3) {
            try {
               Thread.sleep(100L);
            } catch (InterruptedException exception) {
               Thread.currentThread().interrupt();
               this.getLogger().log(Level.SEVERE, "Interrupted while flushing pending currency balances during shutdown.", exception);
               return;
            }
         }
      }
      this.getLogger().severe("Pending currency balance updates remain unpersisted after shutdown retries.");
   }

   private String shopItemName(ItemStack var1) {
      ItemMeta var2 = var1.getItemMeta();
      if (var2.hasDisplayName()) {
         return ChatColor.stripColor(var2.getDisplayName());
      }

      if (var2.hasItemName()) {
         return var2.getItemName();
      }

      String var3 = var1.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
      StringBuilder var4 = new StringBuilder();

      for (String var8 : var3.split(" ")) {
         if (!var4.isEmpty()) {
            var4.append(' ');
         }

         var4.append(Character.toUpperCase(var8.charAt(0))).append(var8.substring(1));
      }

      return var4.toString();
   }

   static String defaultShopMessage(String var0) {
      return switch (var0) {
         case "purchase-success" -> "&aPurchased {count}x {item} for {cost}.";
         case "purchase-failed" -> "&cPurchase failed. Please try again.";
         case "purchase-recovery-failed" -> "&cPurchase failed and the refund could not be completed. Contact staff.";
         case "insufficient-funds" -> "&cYou do not have enough currency for {item}.";
         case "inventory-full" -> "&cYour inventory is full.";
         default -> "&cShop transaction failed.";
      };
   }

   private void shopMessage(Player var1, YamlConfiguration var2, String var3, IceShop.ShopCurrency var4, BigDecimal var5, int var6, ItemStack var7) {
      String var8 = var2.getString("messages." + var3, defaultShopMessage(var3));
      if (var8 != null && !var8.isBlank()) {
         String var9 = var8.replace("{count}", String.valueOf(var6))
            .replace("{item}", this.shopItemName(var7))
            .replace("{cost}", CompactAmount.format(var5))
            .replace("{cost_raw}", var5.stripTrailingZeros().toPlainString());
         int var10 = var4 == IceShop.ShopCurrency.MONEY ? 0 : 1;
         String var11 = var4 == IceShop.ShopCurrency.CANDY ? this.candyBalanceText(var1.getUniqueId()) : this.value(var1.getUniqueId(), var10);
         var1.sendMessage(CurrencyMessages.format(var9, var1.getName(), this.currencyLabel(var4, true), var11, "shop"));
      }
   }

   private String candyBalanceText(UUID var1) {
      CandyService var2 = this.candyService();
      return var2 == null
         ? this.getConfig().getString("currency-labels.unavailable", "Unavailable")
         : CandyAmountFormat.format(var2.getCandyBalance(var1));
   }

   private boolean openPaymentConfirmation(Player var1, UUID var2, String var3, BigDecimal var4, int currency) {
      try {
         String var5 = "payment-confirmation";
         int var6 = this.getConfig().getInt(var5 + ".size-gui", 27);
         if (var6 >= 9 && var6 <= 54 && var6 % 9 == 0) {
            int var7 = this.paymentConfirmSlot(var5 + ".items.cancel.slot", var6);
            int var8 = this.paymentConfirmSlot(var5 + ".items.details.slot", var6);
            int var9 = this.paymentConfirmSlot(var5 + ".items.confirm.slot", var6);
            if (var7 != var8 && var7 != var9 && var8 != var9) {
               IceCurrencies.PaymentConfirmMenu var10 = new IceCurrencies.PaymentConfirmMenu(
                  var1.getUniqueId(), var2, var3, var4, currency, var7, var9
               );
               var10.inventory = Bukkit.createInventory(
                  var10, var6, CurrencyMessages.colors(this.getConfig().getString(var5 + ".gui-title", "&8Confirm Payment"))
               );
               ItemStack var11 = this.paymentConfirmItem(var10, var5 + ".filler", "GRAY_STAINED_GLASS_PANE", " ");

               for (int var12 = 0; var12 < var6; var12++) {
                  var10.inventory.setItem(var12, var11.clone());
               }

               var10.inventory.setItem(var7, this.paymentConfirmItem(var10, var5 + ".items.cancel", "RED_STAINED_GLASS_PANE", "&cCancel"));
               var10.inventory.setItem(var8, this.paymentConfirmItem(var10, var5 + ".items.details", "PAPER", "&ePayment Details"));
               var10.inventory.setItem(var9, this.paymentConfirmItem(var10, var5 + ".items.confirm", "LIME_STAINED_GLASS_PANE", "&aConfirm Payment"));
               var1.openInventory(var10.inventory);
               return true;
            } else {
               throw new IllegalArgumentException("Payment confirmation item slots must be distinct.");
            }
         } else {
            throw new IllegalArgumentException("payment-confirmation.size-gui must be 9-54 and divisible by 9.");
         }
      } catch (IllegalArgumentException var13) {
         this.getLogger().log(Level.SEVERE, "Invalid payment confirmation GUI configuration.", var13);
         var1.sendMessage(CurrencyMessages.colors("&cPayment confirmation is unavailable. Please contact an administrator."));
         return false;
      }
   }

   private int paymentConfirmSlot(String var1, int var2) {
      int var3 = this.getConfig().getInt(var1, -1);
      if (var3 >= 0 && var3 < var2) {
         return var3;
      } else {
         throw new IllegalArgumentException(var1 + " must be between 0 and " + (var2 - 1) + ".");
      }
   }

   private ItemStack paymentConfirmItem(IceCurrencies.PaymentConfirmMenu var1, String var2, String var3, String var4) {
      String var5 = this.getConfig().getString(var2 + ".material", var3);
      Material var6 = Material.matchMaterial(var5 == null ? "" : var5);
      if (var6 != null && var6.isItem() && !var6.isAir()) {
         ItemStack var7 = new ItemStack(var6);
         ItemMeta var8 = var7.getItemMeta();
         String var9 = this.getConfig().getString(var2 + ".name", var4);
         var8.setDisplayName(CurrencyMessages.colors(this.paymentConfirmText(var9, var1)));
         var8.setLore(
            SuiteText.formatLore(this.getConfig().getStringList(var2 + ".lore"), var2x -> CurrencyMessages.colors(this.paymentConfirmText(var2x, var1)))
         );
         var7.setItemMeta(var8);
         return var7;
      } else {
         throw new IllegalArgumentException("Invalid item material at " + var2 + ".material: " + var5);
      }
   }

   private String paymentConfirmText(String var1, IceCurrencies.PaymentConfirmMenu var2) {
      return var1.replace("{sender}", Objects.toString(this.getServer().getOfflinePlayer(var2.owner).getName(), ""))
         .replace("{receiver}", var2.receiver)
         .replace("{amount}", CompactAmount.format(var2.amount))
         .replace("{amount_raw}", var2.amount.stripTrailingZeros().toPlainString())
         .replace("{currency}", this.currencyLabel(var2.currency, false));
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void paymentConfirmClick(InventoryClickEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof IceCurrencies.PaymentConfirmMenu var2) {
         var1.setCancelled(true);
         if (var1.getWhoClicked() instanceof Player var5
            && var2.owner.equals(var5.getUniqueId())
            && var1.getClickedInventory() == var1.getView().getTopInventory()) {
            int var6 = var1.getRawSlot();
            if (var6 == var2.cancelSlot) {
               var5.closeInventory();
            } else if (var6 == var2.confirmSlot) {
               var5.closeInventory();
               if (var2.currency == 0) {
                  this.completePayment(var5, var2.recipient, var2.receiver, var2.amount);
               } else {
                  this.completeShardPayment(var5, var2.recipient, var2.receiver, var2.amount);
               }
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void paymentConfirmDrag(InventoryDragEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof IceCurrencies.PaymentConfirmMenu) {
         var1.setCancelled(true);
      }
   }

   private void completePayment(Player var1, UUID var2, String var3, BigDecimal var4) {
      if (!var1.hasPermission("icecurrencies.pay")) {
         var1.sendMessage(this.configured("messages.commands.no-permission", "&cNo permission."));
      } else if (PayReceivePolicy.accepts(this.disabledPayRecipients, var2) && this.suite.canReceiveFriendPayment(var2, var1.getUniqueId())) {
         Player var5 = this.getServer().getPlayer(var2);
         String var6 = var5 == null ? var3 : var5.getName();
         IceCurrencies.PendingPayment var7 = var5 == null ? new IceCurrencies.PendingPayment(0, var1.getName(), var4) : null;

         try {
            this.transferPayment(var1.getUniqueId(), var2, 0, var4, var7);
            this.payMessage(var1, "sent", 0, var1.getName(), var6, var4, "pay");
            if (var5 != null && this.suite.playerSettingEnabled(var5.getUniqueId(), "notifications.pay-alerts", true)) {
               this.payMessage(var5, "received", 0, var1.getName(), var5.getName(), var4, "pay");
            }
         } catch (IllegalArgumentException var9) {
            this.payMessage(var1, var9.getMessage(), 0, var1.getName(), var6, null, "pay");
         } catch (IOException var10) {
            this.getLogger().log(Level.SEVERE, "Payment save failed; transfer rolled back", var10);
            this.payMessage(var1, "save-failed", 0, var1.getName(), var6, null, "pay");
         }
      } else {
         this.payMessage(var1, "recipient-disabled", 0, var1.getName(), var3, null, "pay");
      }
   }

   private void completeShardPayment(Player sender, UUID recipientId, String receiverName, BigDecimal amount) {
      if (!sender.hasPermission("icecurrencies.pay")) {
         sender.sendMessage(this.configured("messages.commands.no-permission", "&cNo permission."));
         return;
      }

      Player recipient = this.getServer().getPlayer(recipientId);
      if (recipient == null || !recipient.isOnline()) {
         this.payMessage(sender, "player-not-found", 1, sender.getName(), receiverName, null, "shardpay");
         return;
      }
      if (!this.suite.canReceiveFriendPayment(recipientId, sender.getUniqueId())) {
         this.payMessage(sender, "recipient-disabled", 1, sender.getName(), recipient.getName(), null, "shardpay");
         return;
      }

      try {
         this.transferPayment(sender.getUniqueId(), recipientId, 1, amount, null);
         this.payMessage(sender, "sent", 1, sender.getName(), recipient.getName(), amount, "shardpay");
         if (this.suite.playerSettingEnabled(recipientId, "notifications.pay-alerts", true)) {
            this.payMessage(recipient, "received", 1, sender.getName(), recipient.getName(), amount, "shardpay");
         }
      } catch (IllegalArgumentException exception) {
         this.payMessage(sender, exception.getMessage(), 1, sender.getName(), recipient.getName(), null, "shardpay");
      } catch (IOException exception) {
         this.getLogger().log(Level.SEVERE, "Shard payment save failed; transfer rolled back", exception);
         this.payMessage(sender, "save-failed", 1, sender.getName(), recipient.getName(), null, "shardpay");
      }
   }

   private boolean shardPay(CommandSender sender, String command, String[] args) {
      if (!(sender instanceof Player player)) {
         sender.sendMessage(this.configured("messages.commands.pay-player-only", "&cOnly players can send payments."));
         return true;
      }
      if (!player.hasPermission("icecurrencies.pay")) {
         player.sendMessage(this.configured("messages.commands.no-permission", "&cNo permission."));
         return true;
      }
      if (args.length != 2) {
         this.payMessage(player, "usage", 1, player.getName(), "", null, command);
         return true;
      }

      Player recipient = this.getServer().getPlayerExact(args[0]);
      if (recipient == null) {
         this.payMessage(player, "player-not-found", 1, player.getName(), args[0], null, command);
         return true;
      }
      if (!this.suite.canReceiveFriendPayment(recipient.getUniqueId(), player.getUniqueId())) {
         this.payMessage(player, "recipient-disabled", 1, player.getName(), recipient.getName(), null, command);
         return true;
      }

      try {
         BigDecimal amount = PaymentTransfer.parse(args[1], 1);
         if (this.suite.playerSettingEnabled(player.getUniqueId(), "general.pay-confirm-menus", false)) {
            this.openPaymentConfirmation(player, recipient.getUniqueId(), recipient.getName(), amount, 1);
            return true;
         }
         this.completeShardPayment(player, recipient.getUniqueId(), recipient.getName(), amount);
      } catch (IllegalArgumentException exception) {
         this.payMessage(player, exception.getMessage(), 1, player.getName(), recipient.getName(), null, command);
      }
      return true;
   }

   private boolean pay(CommandSender var1, String var2, String[] var3) {
      if (!(var1 instanceof Player var4)) {
         var1.sendMessage(this.configured("messages.commands.pay-player-only", "&cOnly players can send payments."));
         return true;
      } else {
         if (!var1.hasPermission("icecurrencies.pay")) {
            var1.sendMessage(this.configured("messages.commands.no-permission", "&cNo permission."));
            return true;
         }

         if (var3.length != 2) {
            this.payMessage(var1, "usage", 0, var4.getName(), "", null, var2);
            return true;
         }

         OfflinePlayer var5 = this.getServer().getPlayerExact(var3[0]);
         if (var5 == null) {
            for (OfflinePlayer var9 : this.getServer().getOfflinePlayers()) {
               if (var3[0].equalsIgnoreCase(var9.getName())) {
                  var5 = var9;
                  break;
               }
            }
         }

         if (var5 == null) {
            this.payMessage(var1, "player-not-found", 0, var4.getName(), var3[0], null, var2);
            return true;
         }

         String var11 = Objects.toString(var5.getName(), var3[0]);
         if (!PayReceivePolicy.accepts(this.disabledPayRecipients, var5.getUniqueId())) {
            this.payMessage(var1, "recipient-disabled", 0, var4.getName(), var11, null, var2);
            return true;
         }

         if (!this.suite.canReceiveFriendPayment(var5.getUniqueId(), var4.getUniqueId())) {
            this.payMessage(var1, "recipient-disabled", 0, var4.getName(), var11, null, var2);
            return true;
         }

         try {
            BigDecimal var12 = PaymentTransfer.parse(var3[1], 0);
            if (this.suite.playerSettingEnabled(var4.getUniqueId(), "general.pay-confirm-menus", false)) {
               this.openPaymentConfirmation(var4, var5.getUniqueId(), var11, var12, 0);
               return true;
            }

            this.completePayment(var4, var5.getUniqueId(), var11, var12);
         } catch (IllegalArgumentException var10) {
            this.payMessage(var1, var10.getMessage(), 0, var4.getName(), var11, null, var2);
         }

         return true;
      }
   }

   private void payMessage(CommandSender var1, String var2, int var3, String var4, String var5, BigDecimal var6, String var7) {
      String var8 = this.currencyLabel(var3, false);

      String var9 = switch (var2) {
         case "usage" -> "&cUsage: /{command} <player> <amount>";
         case "sent" -> "&aYou sent {amount} {currency} to {receiver}.";
         case "received" -> "&aYou received {amount} {currency} from {sender}.";
         case "self-payment" -> "&cYou cannot pay yourself.";
         case "insufficient-funds" -> "&cYou do not have enough {currency}.";
         case "player-not-found" -> "&cThat player has not joined this server.";
         case "recipient-disabled" -> "&c{receiver} is not accepting {currency} transfers.";
         case "save-failed" -> "&cPayment failed. Your balance has not changed.";
         default -> "&cEnter a positive amount (K/M/B/T supported). Money: up to 2 decimals; Shard: whole numbers.";
      };
      String var13 = this.getConfig().getString("messages." + (var3 == 0 ? "money" : "shard") + ".pay." + var2, var9);
      var13 = var13.replace("{sender}", var4)
         .replace("{receiver}", var5)
         .replace("{amount}", var6 == null ? "" : CompactAmount.format(var6))
         .replace("{amount_raw}", var6 == null ? "" : var6.stripTrailingZeros().toPlainString());
      String var15 = var1 instanceof Player var12 ? this.value(var12.getUniqueId(), var3) : "0";
      var1.sendMessage(CurrencyMessages.format(var13, var5, var8, var15, var7));
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void chat(AsyncPlayerChatEvent var1) {
      var1.setFormat(
         var1.getFormat().replace("%money%", this.value(var1.getPlayer().getUniqueId(), 0)).replace("%shard%", this.value(var1.getPlayer().getUniqueId(), 1))
      );
   }

   private static final class PaymentConfirmMenu implements InventoryHolder {
      final UUID owner;
      final UUID recipient;
      final String receiver;
      final BigDecimal amount;
      final int currency;
      final int cancelSlot;
      final int confirmSlot;
      Inventory inventory;

      PaymentConfirmMenu(UUID var1, UUID var2, String var3, BigDecimal var4, int var5, int var6, int var7) {
         this.owner = var1;
         this.recipient = var2;
         this.receiver = var3;
         this.amount = var4;
         this.currency = var5;
         this.cancelSlot = var6;
         this.confirmSlot = var7;
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private record PendingPayment(int currency, String sender, BigDecimal amount) {
   }
}
