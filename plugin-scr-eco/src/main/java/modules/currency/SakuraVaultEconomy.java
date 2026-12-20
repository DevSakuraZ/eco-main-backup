import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Level;
import net.milkbowl.vault.economy.AbstractEconomy;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import net.milkbowl.vault.economy.EconomyResponse.ResponseType;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.ServicePriority;

final class SakuraVaultEconomy extends AbstractEconomy {
   private final IceCurrencies currencies;
   private final SakuraZSuite suite;

   private SakuraVaultEconomy(IceCurrencies var1, SakuraZSuite var2) {
      this.currencies = var1;
      this.suite = var2;
   }

   static void register(IceCurrencies var0, SakuraZSuite var1) {
      var1.getServer().getServicesManager().register(Economy.class, new SakuraVaultEconomy(var0, var1), var1, ServicePriority.Highest);
      var1.getLogger().info("Registered Sakura Money as the primary Vault economy.");
   }

   static BigDecimal parseAmount(double var0) {
      if (Double.isFinite(var0) && !(var0 < 0.0)) {
         return BigDecimal.valueOf(var0).setScale(2, RoundingMode.HALF_UP);
      } else {
         throw new IllegalArgumentException("Vault amount must be finite and non-negative.");
      }
   }

   public boolean isEnabled() {
      return this.suite.isEnabled() && this.currencies.vaultMoneyReady();
   }

   public String getName() {
      return "SakuraMainEconomy";
   }

   public boolean hasBankSupport() {
      return false;
   }

   public int fractionalDigits() {
      return 2;
   }

   public String format(double var1) {
      if (!Double.isFinite(var1)) {
         return Double.toString(var1);
      }

      DecimalFormat var3 = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.US));
      return "$" + var3.format(var1);
   }

   public String currencyNamePlural() {
      return this.currencies.currencyLabel(0, true);
   }

   public String currencyNameSingular() {
      return this.currencies.currencyLabel(0, false);
   }

   private OfflinePlayer player(String var1) {
      if (var1 != null && !var1.isBlank()) {
         try {
            return this.suite.getServer().getOfflinePlayer(UUID.fromString(var1));
         } catch (IllegalArgumentException var3) {
            return this.suite.getServer().getOfflinePlayer(var1);
         }
      } else {
         return null;
      }
   }

   private BigDecimal balance(OfflinePlayer var1) {
      return var1 == null ? BigDecimal.ZERO : this.currencies.vaultMoneyBalance(var1.getUniqueId());
   }

   private boolean hasBalance(OfflinePlayer var1, double var2) {
      if (var1 == null) {
         return false;
      }

      try {
         return this.balance(var1).compareTo(parseAmount(var2)) >= 0;
      } catch (IllegalArgumentException var5) {
         return false;
      }
   }

   private EconomyResponse failure(double var1, OfflinePlayer var3, String var4) {
      return new EconomyResponse(Double.isFinite(var1) ? var1 : 0.0, this.balance(var3).doubleValue(), ResponseType.FAILURE, var4);
   }

   private EconomyResponse transaction(OfflinePlayer var1, double var2, boolean var4) {
      if (var1 == null) {
         return this.failure(0.0, null, "A valid player account is required.");
      }

      BigDecimal var5;
      try {
         var5 = parseAmount(var2);
      } catch (IllegalArgumentException var8) {
         return this.failure(0.0, var1, var8.getMessage());
      }

      BigDecimal var6 = this.balance(var1);
      if (var5.signum() == 0) {
         return new EconomyResponse(0.0, var6.doubleValue(), ResponseType.SUCCESS, null);
      }

      try {
         Optional var7 = this.currencies.changeVaultMoney(var1.getUniqueId(), var5, var4);
         return var7.isEmpty()
            ? this.failure(var2, var1, "Insufficient funds.")
            : new EconomyResponse(var2, ((BigDecimal)var7.get()).doubleValue(), ResponseType.SUCCESS, null);
      } catch (IOException | RuntimeException var9) {
         this.suite.getLogger().log(Level.SEVERE, "Vault " + (var4 ? "deposit" : "withdrawal") + " failed for " + var1.getUniqueId() + ".", var9);
         return this.failure(var2, var1, var9.getMessage() == null ? "Transaction could not be saved." : var9.getMessage());
      }
   }

   public boolean hasAccount(String var1) {
      return this.player(var1) != null;
   }

   public boolean hasAccount(String var1, String var2) {
      return this.hasAccount(var1);
   }

   public boolean hasAccount(OfflinePlayer var1) {
      return var1 != null;
   }

   public boolean hasAccount(OfflinePlayer var1, String var2) {
      return this.hasAccount(var1);
   }

   public double getBalance(String var1) {
      return this.balance(this.player(var1)).doubleValue();
   }

   public double getBalance(String var1, String var2) {
      return this.getBalance(var1);
   }

   public double getBalance(OfflinePlayer var1) {
      return this.balance(var1).doubleValue();
   }

   public double getBalance(OfflinePlayer var1, String var2) {
      return this.getBalance(var1);
   }

   public boolean has(String var1, double var2) {
      return this.hasBalance(this.player(var1), var2);
   }

   public boolean has(String var1, String var2, double var3) {
      return this.has(var1, var3);
   }

   public boolean has(OfflinePlayer var1, double var2) {
      return this.hasBalance(var1, var2);
   }

   public boolean has(OfflinePlayer var1, String var2, double var3) {
      return this.hasBalance(var1, var3);
   }

   public EconomyResponse withdrawPlayer(String var1, double var2) {
      return this.transaction(this.player(var1), var2, false);
   }

   public EconomyResponse withdrawPlayer(String var1, String var2, double var3) {
      return this.withdrawPlayer(var1, var3);
   }

   public EconomyResponse withdrawPlayer(OfflinePlayer var1, double var2) {
      return this.transaction(var1, var2, false);
   }

   public EconomyResponse withdrawPlayer(OfflinePlayer var1, String var2, double var3) {
      return this.withdrawPlayer(var1, var3);
   }

   public EconomyResponse depositPlayer(String var1, double var2) {
      return this.transaction(this.player(var1), var2, true);
   }

   public EconomyResponse depositPlayer(String var1, String var2, double var3) {
      return this.depositPlayer(var1, var3);
   }

   public EconomyResponse depositPlayer(OfflinePlayer var1, double var2) {
      return this.transaction(var1, var2, true);
   }

   public EconomyResponse depositPlayer(OfflinePlayer var1, String var2, double var3) {
      return this.depositPlayer(var1, var3);
   }

   public EconomyResponse createBank(String var1, String var2) {
      return this.unsupportedBank();
   }

   public EconomyResponse createBank(String var1, OfflinePlayer var2) {
      return this.unsupportedBank();
   }

   public EconomyResponse deleteBank(String var1) {
      return this.unsupportedBank();
   }

   public EconomyResponse bankBalance(String var1) {
      return this.unsupportedBank();
   }

   public EconomyResponse bankHas(String var1, double var2) {
      return this.unsupportedBank();
   }

   public EconomyResponse bankWithdraw(String var1, double var2) {
      return this.unsupportedBank();
   }

   public EconomyResponse bankDeposit(String var1, double var2) {
      return this.unsupportedBank();
   }

   public EconomyResponse isBankOwner(String var1, String var2) {
      return this.unsupportedBank();
   }

   public EconomyResponse isBankOwner(String var1, OfflinePlayer var2) {
      return this.unsupportedBank();
   }

   public EconomyResponse isBankMember(String var1, String var2) {
      return this.unsupportedBank();
   }

   public EconomyResponse isBankMember(String var1, OfflinePlayer var2) {
      return this.unsupportedBank();
   }

   public List<String> getBanks() {
      return List.of();
   }

   public boolean createPlayerAccount(String var1) {
      return this.hasAccount(var1);
   }

   public boolean createPlayerAccount(String var1, String var2) {
      return this.createPlayerAccount(var1);
   }

   public boolean createPlayerAccount(OfflinePlayer var1) {
      return var1 != null;
   }

   public boolean createPlayerAccount(OfflinePlayer var1, String var2) {
      return this.createPlayerAccount(var1);
   }

   private EconomyResponse unsupportedBank() {
      return new EconomyResponse(0.0, 0.0, ResponseType.NOT_IMPLEMENTED, "Bank accounts are not supported.");
   }
}
