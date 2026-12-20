import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

final class IceBounty implements CommandExecutor, TabCompleter, Listener {
   private static final int PAGE_SIZE = 45;
   private static final int MENU_SIZE = 54;
   private static final int PREVIOUS_SLOT = 45;
   private static final int NEXT_SLOT = 53;
   private static final Pattern PLAYER_NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
   private final IceCurrencies plugin;
   private final File dataFile;
   private final Map<UUID, IceBounty.Entry> bounties = new HashMap<>();
   private YamlConfiguration config;

   IceBounty(IceCurrencies var1) {
      this.plugin = Objects.requireNonNull(var1);
      this.reload();
      this.dataFile = new File(this.plugin.suite().getModuleDataFolder("Bounty"), "bounties.yml");
      this.loadBounties();
      PluginCommand var2 = this.plugin.getCommand("bounty");
      if (var2 == null) {
         throw new IllegalStateException("Missing /bounty command in plugin.yml.");
      }

      var2.setExecutor(this);
      var2.setTabCompleter(this);
      this.plugin.getServer().getPluginManager().registerEvents(this, this.plugin.suite());
   }

   void reload() {
      this.config = CurrencyConfig.load(this.plugin, "Bounty");
   }

   private void loadBounties() {
      if (this.dataFile.isFile()) {
         YamlConfiguration var1 = new YamlConfiguration();

         try {
            var1.load(this.dataFile);
         } catch (IOException | InvalidConfigurationException var7) {
            throw new IllegalStateException("Could not load Bounty bounties.yml; refusing to discard bounty data.", var7);
         }

         ConfigurationSection var2 = var1.getConfigurationSection("bounties");
         if (var2 != null) {
            for (String var4 : var2.getKeys(false)) {
               ConfigurationSection var5 = var2.getConfigurationSection(var4);
               if (var5 == null) {
                  throw new IllegalStateException("Invalid bounty record for " + var4 + ".");
               }

               try {
                  UUID var6 = UUID.fromString(var4);
                  String var8 = var5.getString("name");
                  BigDecimal var9 = new BigDecimal(var5.getString("amount", ""));
                  if (var8 != null
                     && PLAYER_NAME.matcher(var8).matches()
                     && var9.signum() > 0
                     && var9.stripTrailingZeros().scale() <= 2) {
                     this.bounties.put(var6, new IceBounty.Entry(var6, var8, var9.stripTrailingZeros()));
                     continue;
                  }
               } catch (IllegalArgumentException var10) {
                  throw new IllegalStateException("Invalid bounty record for " + var4 + ".", var10);
               }

               throw new IllegalStateException("Invalid bounty record for " + var4 + ".");
            }
         }
      }
   }

   private void saveBounties(Map<UUID, IceBounty.Entry> var1) throws IOException {
      YamlConfiguration var2 = new YamlConfiguration();
      ArrayList<IceBounty.Entry> var3 = new ArrayList<>(var1.values());
      var3.sort(Comparator.comparing(IceBounty.Entry::target));

      for (IceBounty.Entry var5 : var3) {
         String var6 = "bounties." + var5.target();
         var2.set(var6 + ".name", var5.name());
         var2.set(var6 + ".amount", var5.amount().stripTrailingZeros().toPlainString());
      }

      File var7 = this.dataFile.getParentFile();
      if (var7 != null && !var7.isDirectory() && !var7.mkdirs()) {
         throw new IOException("Could not create Bounty data folder: " + var7);
      }

      File var8 = new File(var7, this.dataFile.getName() + ".tmp");

      try {
         var2.save(var8);

         try {
            Files.move(var8.toPath(), this.dataFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
         } catch (AtomicMoveNotSupportedException var10) {
            Files.move(var8.toPath(), this.dataFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
         }
      } catch (IOException var11) {
         try {
            Files.deleteIfExists(var8.toPath());
         } catch (IOException var9) {
            var11.addSuppressed(var9);
         }

         throw var11;
      }
   }

   @Override
   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var4.length == 0) {
         if (var1 instanceof Player var5) {
            this.open(var5);
         } else {
            var1.sendMessage(this.message("player-only"));
         }

         return true;
      } else if (var4.length == 3 && var4[0].equalsIgnoreCase("add")) {
         if (!(var1 instanceof Player var6)) {
            var1.sendMessage(this.message("player-only"));
            return true;
         }

         IceBounty.Target var7 = this.resolveTarget(var4[1]);
         if (var7 == null) {
            var1.sendMessage(this.message("player-not-found"));
            return true;
         }

         BigDecimal var8;
         try {
            var8 = SakuraZManager.parseAdjustmentAmount(var4[2], 0, "ADD");
            if (var8.stripTrailingZeros().scale() > 2) {
               throw new IllegalArgumentException("Money supports at most two decimal places.");
            }
         } catch (IllegalArgumentException var10) {
            var1.sendMessage(this.message("invalid-amount"));
            return true;
         }

         this.addBounty(var6, var7, var8);
         return true;
      } else if (var4.length == 1 && !var4[0].equalsIgnoreCase("add")) {
         this.checkBounty(var1, var4[0]);
         return true;
      } else {
         var1.sendMessage(this.message("usage"));
         return true;
      }
   }

   private synchronized void addBounty(Player var1, IceBounty.Target var2, BigDecimal var3) {
      if (var1.getUniqueId().equals(var2.id())) {
         var1.sendMessage(this.message("self-bounty"));
         return;
      }

      UUID var4 = var1.getUniqueId();

      try {
         this.plugin.adjustManagerBalance(var4, 0, "REMOVE", var3);
      } catch (IllegalArgumentException var12) {
         var1.sendMessage(this.message("Balance cannot be negative.".equals(var12.getMessage()) ? "insufficient-funds" : "invalid-amount"));
         return;
      } catch (IOException var13) {
         this.plugin.getLogger().log(Level.SEVERE, "Could not debit Bounty funding from " + var1.getName() + ".", var13);
         var1.sendMessage(this.message("transaction-failed"));
         return;
      }

      IceBounty.Entry var5 = this.bounties.get(var2.id());
      BigDecimal var6 = (var5 == null ? BigDecimal.ZERO : var5.amount()).add(var3).stripTrailingZeros();
      IceBounty.Entry var7 = new IceBounty.Entry(var2.id(), var2.name(), var6);
      HashMap<UUID, IceBounty.Entry> var8 = new HashMap<>(this.bounties);
      var8.put(var2.id(), var7);

      try {
         this.saveBounties(var8);
      } catch (IOException var11) {
         boolean var9 = true;

         try {
            this.plugin.adjustManagerBalance(var4, 0, "ADD", var3);
         } catch (IOException | RuntimeException var10) {
            var11.addSuppressed(var10);
            var9 = false;
         }

         this.plugin.getLogger().log(Level.SEVERE, "Could not save bounty for " + var2.name() + ".", var11);
         var1.sendMessage(this.message(var9 ? "add-failed" : "refund-failed"));
         return;
      }

      this.bounties.clear();
      this.bounties.putAll(var8);
      var1.sendMessage(this.message("add-confirm", "target", var2.name(), "amount", this.money(var3), "total", this.money(var6)));
      this.broadcast(this.message("announcement", "target", var2.name(), "total", this.money(var6)));
   }

   private void checkBounty(CommandSender var1, String var2) {
      IceBounty.Target var3 = this.resolveTarget(var2);
      if (var3 == null) {
         var1.sendMessage(this.message("player-not-found"));
      } else {
         IceBounty.Entry var4 = this.bounties.get(var3.id());
         if (var4 == null) {
            var1.sendMessage(this.message("no-bounty", "target", var3.name()));
         } else {
            var1.sendMessage(this.message("check", "target", var4.name(), "amount", this.money(var4.amount())));
         }
      }
   }

   private IceBounty.Target resolveTarget(String var1) {
      if (var1 != null && PLAYER_NAME.matcher(var1).matches()) {
         for (Player var3 : this.plugin.getServer().getOnlinePlayers()) {
            if (var3.getName().equalsIgnoreCase(var1)) {
               return new IceBounty.Target(var3.getUniqueId(), var3.getName());
            }
         }

         OfflinePlayer var4 = this.plugin.getServer().getOfflinePlayer(var1);
         if (var4.hasPlayedBefore()) {
            return new IceBounty.Target(var4.getUniqueId(), Objects.requireNonNullElse(var4.getName(), var1));
         }
      }

      return null;
   }

   private void open(Player var1) {
      IceBounty.Menu var2 = new IceBounty.Menu(var1.getUniqueId());
      var2.inventory = Bukkit.createInventory(var2, MENU_SIZE, this.gui("title", "&8Bounty"));
      this.render(var2);
      var1.openInventory(var2.inventory);
   }

   private void render(IceBounty.Menu var1) {
      List<IceBounty.Entry> var2 = this.bounties.values()
         .stream()
         .sorted(Comparator.comparing(IceBounty.Entry::amount).reversed().thenComparing(IceBounty.Entry::name, String.CASE_INSENSITIVE_ORDER))
         .toList();
      int var3 = Math.max(1, (var2.size() + PAGE_SIZE - 1) / PAGE_SIZE);
      var1.page = Math.max(0, Math.min(var1.page, var3 - 1));
      var1.inventory.clear();

      if (var2.isEmpty()) {
         var1.inventory.setItem(22, this.button(Material.BARRIER, this.gui("empty", "&cNo active bounties")));
      } else {
         for (int var4 = 0; var4 < PAGE_SIZE; var4++) {
            int var5 = var1.page * PAGE_SIZE + var4;
            if (var5 >= var2.size()) {
               break;
            }

            IceBounty.Entry var6 = (IceBounty.Entry)var2.get(var5);
            ItemStack var7 = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta var8 = (SkullMeta)var7.getItemMeta();
            OfflinePlayer var9 = this.plugin.getServer().getOfflinePlayer(var6.target());
            String var10 = Objects.requireNonNullElse(var9.getName(), var6.name());
            var8.setOwningPlayer(var9);
            var8.displayName(this.gui("target-name", "&e{target}", "target", var10));
            var8.lore(List.of(this.gui("amount", "&7Bounty: &a${amount}", "amount", this.money(var6.amount()))));
            var7.setItemMeta(var8);
            var1.inventory.setItem(var4, var7);
         }
      }

      if (var1.page > 0) {
         var1.inventory.setItem(
            PREVIOUS_SLOT,
            this.button(Material.ARROW, this.gui("previous", "&ePrevious page"), this.gui("page", "&7Page {page}/{pages}", "page", Integer.toString(var1.page + 1), "pages", Integer.toString(var3)))
         );
      }

      if (var1.page + 1 < var3) {
         var1.inventory.setItem(
            NEXT_SLOT,
            this.button(Material.ARROW, this.gui("next", "&eNext page"), this.gui("page", "&7Page {page}/{pages}", "page", Integer.toString(var1.page + 1), "pages", Integer.toString(var3)))
         );
      }
   }

   private ItemStack button(Material var1, Component var2) {
      return this.button(var1, var2, null);
   }

   private ItemStack button(Material var1, Component var2, Component var3) {
      ItemStack var4 = new ItemStack(var1);
      ItemMeta var5 = var4.getItemMeta();
      var5.displayName(var2);
      if (var3 != null) {
         var5.lore(List.of(var3));
      }

      var4.setItemMeta(var5);
      return var4;
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
   public void click(InventoryClickEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof IceBounty.Menu var2) {
         var1.setCancelled(true);
         if (var1.getWhoClicked() instanceof Player var3 && var2.owner.equals(var3.getUniqueId())) {
            int var4 = var1.getRawSlot();
            if (var4 == PREVIOUS_SLOT && var2.page > 0) {
               var2.page--;
               this.render(var2);
            } else if (var4 == NEXT_SLOT) {
               var2.page++;
               this.render(var2);
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
   public void drag(InventoryDragEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof IceBounty.Menu) {
         var1.setCancelled(true);
      }
   }

   @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
   public synchronized void death(PlayerDeathEvent var1) {
      Player var2 = var1.getEntity();
      Player var3 = var2.getKiller();
      if (var3 != null && !var3.getUniqueId().equals(var2.getUniqueId()) && var3.isOnline()) {
         IceBounty.Entry var4 = this.bounties.get(var2.getUniqueId());
         if (var4 != null) {
            HashMap<UUID, IceBounty.Entry> var5 = new HashMap<>(this.bounties);
            var5.remove(var2.getUniqueId());

            try {
               this.saveBounties(var5);
            } catch (IOException var10) {
               this.plugin.getLogger().log(Level.SEVERE, "Could not remove claimed bounty for " + var4.name() + ".", var10);
               return;
            }

            try {
               this.plugin.adjustManagerBalance(var3.getUniqueId(), 0, "ADD", var4.amount());
            } catch (IOException | RuntimeException var9) {
               try {
                  this.saveBounties(this.bounties);
               } catch (IOException var8) {
                  var9.addSuppressed(var8);
               }

               this.plugin.getLogger().log(Level.SEVERE, "Could not pay bounty to " + var3.getName() + " for killing " + var4.name() + ".", var9);
               var3.sendMessage(this.message("payout-failed"));
               return;
            }

            this.bounties.clear();
            this.bounties.putAll(var5);
            var3.sendMessage(this.message("claimed", "killer", var3.getName(), "target", var4.name(), "amount", this.money(var4.amount())));
         }
      }
   }

   void shutdown() {
      for (Player var2 : this.plugin.getServer().getOnlinePlayers()) {
         if (var2.getOpenInventory().getTopInventory().getHolder() instanceof IceBounty.Menu) {
            var2.closeInventory();
         }
      }
   }

   @Override
   public List<String> onTabComplete(CommandSender var1, Command var2, String var3, String[] var4) {
      ArrayList<String> var5 = new ArrayList<>();
      if (var4.length == 1) {
         var5.add("add");
         var5.addAll(this.knownPlayers());
      } else if (var4.length == 2 && var4[0].equalsIgnoreCase("add")) {
         var5.addAll(this.knownPlayers());
      } else if (var4.length == 3 && var4[0].equalsIgnoreCase("add")) {
         var5.addAll(List.of("100", "1k", "10k"));
      }

      String var6 = var4[var4.length - 1].toLowerCase(Locale.ROOT);
      return var5.stream().filter(var1x -> var1x.toLowerCase(Locale.ROOT).startsWith(var6)).distinct().toList();
   }

   private List<String> knownPlayers() {
      Set<String> var1 = new LinkedHashSet<>();

      for (Player var3 : this.plugin.getServer().getOnlinePlayers()) {
         var1.add(var3.getName());
      }

      for (IceBounty.Entry var5 : this.bounties.values()) {
         var1.add(var5.name());
      }

      return List.copyOf(var1);
   }

   private void broadcast(Component var1) {
      for (Player var3 : this.plugin.getServer().getOnlinePlayers()) {
         var3.sendMessage(var1);
      }
   }

   private Component message(String var1, String... var2) {
      String var3 = this.config.getString("messages." + var1);
      if (var3 == null) {
         throw new IllegalStateException("Missing Bounty message: messages." + var1);
      }

      var3 = var3.replace("{prefix}", this.config.getString("prefix", "Bounty &#888888\u00BB"));
      for (int var4 = 0; var4 + 1 < var2.length; var4 += 2) {
         var3 = var3.replace("{" + var2[var4] + "}", var2[var4 + 1]);
      }

      return LegacyComponentSerializer.legacySection().deserialize(CurrencyMessages.colors(var3));
   }

   private Component gui(String var1, String var2, String... var3) {
      String var4 = this.config.getString("gui." + var1, var2);
      for (int var5 = 0; var5 + 1 < var3.length; var5 += 2) {
         var4 = var4.replace("{" + var3[var5] + "}", var3[var5 + 1]);
      }

      return LegacyComponentSerializer.legacySection().deserialize(CurrencyMessages.colors(var4));
   }

   private String money(BigDecimal var1) {
      return CompactAmount.format(var1);
   }

   private record Target(UUID id, String name) {
   }

   private record Entry(UUID target, String name, BigDecimal amount) {
   }

   private static final class Menu implements InventoryHolder {
      private final UUID owner;
      private int page;
      private Inventory inventory;

      private Menu(UUID var1) {
         this.owner = var1;
      }

      @Override
      public Inventory getInventory() {
         return this.inventory;
      }
   }
}
