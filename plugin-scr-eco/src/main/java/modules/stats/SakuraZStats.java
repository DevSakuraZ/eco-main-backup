import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction;
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry.Builder;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback.Options;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

public final class SakuraZStats extends SakuraZSuiteModule implements Listener {
   private static final Duration CALLBACK_LIFETIME = Duration.ofMinutes(2L);
   private static final List<String> PROFILE_KEYS = List.of(
      "money", "shards", "kills", "deaths", "playtime", "blocks-placed", "blocks-broken", "mob-kills", "sell-earned"
   );
   private static final List<Material> ITEM_BLOCKS = Arrays.stream(Material.values()).filter(var0 -> var0.isBlock() && var0.isItem() && !var0.isAir()).toList();

   public SakuraZStats(SakuraZSuite var1) {
      super(var1, "Stats");
   }

   @Override
   public void onEnable() {
      this.saveDefaultConfig();
      this.validateGuiConfig();
      PluginCommand var1 = this.getCommand("stats");
      if (var1 == null) {
         throw new IllegalStateException("Missing stats command in plugin.yml.");
      }

      var1.setExecutor(this);
      var1.setTabCompleter(this);
      this.getServer().getPluginManager().registerEvents(this, this.suite);
   }

   @Override
   void reloadModuleConfig() {
      super.reloadModuleConfig();
      this.validateGuiConfig();
   }

   @Override
   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (!(var1 instanceof Player var5)) {
         var1.sendMessage(this.message("player-only", "&cOnly players can use /stats."));
         return true;
      } else if (var4.length > 1) {
         var5.sendMessage(this.message("usage", "&cUsage: /stats [player]"));
         return true;
      } else {
         Object var6 = var4.length == 0 ? var5 : this.findTarget(var4[0]);
         if (var6 == null || var6.getName() == null || !var6.isOnline() && !var6.hasPlayedBefore()) {
            var5.sendMessage(
               this.message("target-not-found", "&cPlayer {player} has not joined before.", "player", var4.length == 0 ? var5.getName() : var4[0])
            );
            return true;
         } else if (!DialogClientSupport.supportsNativeDialogs(this.suite, var5)) {
            this.openLegacyProfile(var5, (OfflinePlayer)var6);
            return true;
         } else {
            this.showStats(var5, (OfflinePlayer)var6);
            return true;
         }
      }
   }

   @Override
   public List<String> onTabComplete(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var4.length != 1) {
         return List.of();
      }

      String var5 = var4[0].toLowerCase(Locale.ROOT);
      return Bukkit.getOnlinePlayers()
         .stream()
         .<String>map(Player::getName)
         .filter(var1x -> var1x.toLowerCase(Locale.ROOT).startsWith(var5))
         .sorted(String.CASE_INSENSITIVE_ORDER)
         .toList();
   }

   private OfflinePlayer findTarget(String var1) {
      Player var2 = Bukkit.getPlayerExact(var1);
      return (OfflinePlayer)(var2 != null ? var2 : Bukkit.getOfflinePlayerIfCached(var1));
   }

   private void showStats(Player var1, OfflinePlayer var2) {
      List var3 = this.metrics(var2);
      ArrayList var4 = new ArrayList();
      ItemStack var5 = new ItemStack(Material.PLAYER_HEAD);
      if (var5.getItemMeta() instanceof SkullMeta var6) {
         var6.setOwningPlayer(var2);
         var5.setItemMeta(var6);
      }

      var4.add(DialogBody.item(var5).showTooltip(false).showDecorations(false).width(16).height(16).build());

      for (String var12 : List.of("money", "shards", "kills", "deaths", "playtime", "blocks-placed", "blocks-broken", "mob-kills", "sell-earned")) {
         SakuraZStats.Metric var8 = var3.stream().filter(var1x -> var1x.key().equals(var12)).findFirst().orElse(null);
         if (var8 != null) {
            var4.add(this.line(var12, this.summaryFallback(var12), "value", var8.value(), "amount", var8.value()));
         }
      }

      Component var11 = this.configuredText("dialog.title", "&f{player}", "player", var2.getName());
      DialogBase var13 = DialogBase.builder(var11).body(var4).canCloseWithEscape(true).afterAction(DialogAfterAction.CLOSE).build();
      ActionButton var14 = this.button(var1, "dialog.view-profile-label", "&aView Full Profile", () -> this.openLegacyProfile(var1, var2));
      ActionButton var9 = this.button(var1, "dialog.back-label", "&fBack", () -> {});
      var1.showDialog(Dialog.create(var3x -> ((Builder)var3x.empty()).base(var13).type(DialogType.multiAction(List.of(var14, var9)).columns(2).build())));
   }

   private void openLegacyProfile(Player var1, OfflinePlayer var2) {
      List var3 = this.metrics(var2);
      int var4 = this.getConfig().getInt("gui.size-gui", 36);
      SakuraZStats.StatsMenu var5 = new SakuraZStats.StatsMenu(
         var1.getUniqueId(), var4, this.configuredText("gui.title", "&8_SakuraZ Stats", "player", var2.getName())
      );

      for (SakuraZStats.Metric var7 : var3) {
         int var8 = this.getConfig().getInt("gui.slots." + var7.key());
         var5.inventory.setItem(var8, this.profileItem(var7));
      }

      var1.openInventory(var5.inventory);
   }

   private ItemStack profileItem(SakuraZStats.Metric var1) {
      String var2 = "gui.items." + var1.key();
      String var3 = this.getConfig().getString(var2 + ".material");
      Material var4 = Material.matchMaterial(var3 == null ? "" : var3);
      if (var4 != null && var4.isItem() && !var4.isAir()) {
         ItemStack var5 = new ItemStack(var4);
         ItemMeta var6 = var5.getItemMeta();
         String var7 = this.replaceTokens(this.getConfig().getString(var2 + ".item_name", "&f"), "player", "", "value", var1.value(), "amount", var1.value());
         var6.setDisplayName(CurrencyMessages.colors(var7));
         List var8 = SuiteText.formatLore(
            this.getConfig().getStringList(var2 + ".lore"),
            var2x -> CurrencyMessages.colors(this.replaceTokens(var2x, "player", "", "value", var1.value(), "amount", var1.value()))
         );
         var6.setLore(var8);
         var5.setItemMeta(var6);
         return var5;
      } else {
         throw new IllegalStateException("Invalid Stats GUI item material at " + var2 + ": " + var3);
      }
   }

   private List<SakuraZStats.Metric> metrics(OfflinePlayer var1) {
      UUID var2 = var1.getUniqueId();
      BigDecimal var3 = this.suite.currencies().managerBalance(var2, 0);
      BigDecimal var4 = this.suite.currencies().managerBalance(var2, 1);
      BigDecimal var5 = this.suite.currencies().leaderboardMoneyMade().getOrDefault(var2, BigDecimal.ZERO);
      long var6 = this.totalBlockStatistic(var1, Statistic.USE_ITEM);
      long var8 = this.totalBlockStatistic(var1, Statistic.MINE_BLOCK);
      ArrayList var10 = new ArrayList();
      if (this.suite.playerSettingEnabled(var2, "scoreboard.show-money", true)) {
         var10.add(new SakuraZStats.Metric("money", CompactAmount.format(var3)));
      }

      if (this.suite.playerSettingEnabled(var2, "scoreboard.show-shards", true)) {
         var10.add(new SakuraZStats.Metric("shards", CompactAmount.format(var4)));
      }

      if (this.suite.playerSettingEnabled(var2, "scoreboard.show-kills", true)) {
         var10.add(new SakuraZStats.Metric("kills", Integer.toString(var1.getStatistic(Statistic.PLAYER_KILLS))));
      }

      if (this.suite.playerSettingEnabled(var2, "scoreboard.show-deaths", true)) {
         var10.add(new SakuraZStats.Metric("deaths", Integer.toString(var1.getStatistic(Statistic.DEATHS))));
      }

      if (this.suite.playerSettingEnabled(var2, "scoreboard.show-playtime", true)) {
         var10.add(
            new SakuraZStats.Metric(
               "playtime",
               StatsValueFormat.playtime(
                  var1.getStatistic(Statistic.PLAY_ONE_MINUTE),
                  this.getConfig().getString("dialog.playtime.days", "{days}d {hours}h"),
                  this.getConfig().getString("dialog.playtime.hours", "{hours}h {minutes}m"),
                  this.getConfig().getString("dialog.playtime.minutes", "{minutes}m")
               )
            )
         );
      }

      var10.add(new SakuraZStats.Metric("blocks-placed", CompactAmount.formatWhole(BigDecimal.valueOf(var6))));
      var10.add(new SakuraZStats.Metric("blocks-broken", CompactAmount.formatWhole(BigDecimal.valueOf(var8))));
      var10.add(new SakuraZStats.Metric("mob-kills", Integer.toString(var1.getStatistic(Statistic.MOB_KILLS))));
      var10.add(new SakuraZStats.Metric("sell-earned", CompactAmount.format(var5)));
      return List.copyOf(var10);
   }

   private String summaryFallback(String var1) {
      return switch (var1) {
         case "money" -> "&7Money: &a$ &f{value}";
         case "shards" -> "&7Shards: &d{value}";
         case "kills" -> "&7Kills: &f{value}";
         case "deaths" -> "&7Deaths: &f{value}";
         case "playtime" -> "&7Playtime: &f{value}";
         case "blocks-placed" -> "&7Blocks Placed: &f{value}";
         case "blocks-broken" -> "&7Blocks Broken: &f{value}";
         case "mob-kills" -> "&7Mob Kills: &f{value}";
         case "sell-earned" -> "&7/Sell Earned: &a$ &f{value}";
         default -> throw new IllegalArgumentException("Unknown Stats metric: " + var1);
      };
   }

   private long totalBlockStatistic(OfflinePlayer var1, Statistic var2) {
      long var3 = 0L;

      for (Material var6 : ITEM_BLOCKS) {
         var3 += var1.getStatistic(var2, var6);
      }

      return var3;
   }

   private DialogBody line(String var1, String var2, String... var3) {
      return DialogBody.plainMessage(this.configuredText("dialog.lines." + var1, var2, var3), this.getConfig().getInt("dialog.row-width", 300));
   }

   private ActionButton button(Player var1, String var2, String var3, Runnable var4) {
      Options var5 = (Options)Options.builder().uses(1).lifetime(CALLBACK_LIFETIME).build();
      return ActionButton.builder(this.configuredText(var2, var3))
         .width(this.getConfig().getInt("dialog.button-width", 150))
         .action(DialogAction.customClick((var3x, var4x) -> {
            if (this.isEnabled() && var4x instanceof Player var5x && var5x.getUniqueId().equals(var1.getUniqueId())) {
               this.getServer().getScheduler().runTask(this.suite, var4);
            }
         }, var5))
         .build();
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onInventoryClick(InventoryClickEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof SakuraZStats.StatsMenu var2) {
         var1.setCancelled(true);
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onInventoryDrag(InventoryDragEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof SakuraZStats.StatsMenu) {
         var1.setCancelled(true);
      }
   }

   private void validateGuiConfig() {
      int var1 = this.getConfig().getInt("gui.size-gui", 36);
      if (var1 >= 9 && var1 <= 54 && var1 % 9 == 0) {
         ArrayList var2 = new ArrayList();

         for (String var4 : PROFILE_KEYS) {
            int var5 = this.getConfig().getInt("gui.slots." + var4, -1);
            if (var5 >= 0 && var5 < var1 && !var2.contains(var5)) {
               var2.add(var5);
               String var6 = this.getConfig().getString("gui.items." + var4 + ".material");
               Material var7 = Material.matchMaterial(var6 == null ? "" : var6);
               if (var7 != null && var7.isItem() && !var7.isAir()) {
                  continue;
               }

               throw new IllegalStateException("Invalid Stats GUI item material for " + var4 + ": " + var6);
            }

            throw new IllegalStateException("Invalid or duplicate Stats GUI slot for " + var4 + ": " + var5);
         }
      } else {
         throw new IllegalStateException("Stats gui.size-gui must be a multiple of 9 from 9 to 54.");
      }
   }

   private String message(String var1, String var2, String... var3) {
      String var4 = this.getConfig().getString("messages." + var1, var2);
      return CurrencyMessages.colors(this.replaceTokens(var4, var3));
   }

   private Component configuredText(String var1, String var2, String... var3) {
      String var4 = this.getConfig().getString(var1, var2);
      return LegacyComponentSerializer.legacySection()
         .deserialize(CurrencyMessages.colors(this.replaceTokens(var4, var3)))
         .decoration(TextDecoration.ITALIC, false);
   }

   private String replaceTokens(String var1, String... var2) {
      for (byte var3 = 0; var3 + 1 < var2.length; var3 += 2) {
         var1 = var1.replace("{" + var2[var3] + "}", var2[var3 + 1]);
      }

      return var1;
   }

   private record Metric(String key, String value) {
   }

   private static final class StatsMenu implements InventoryHolder {
      private final UUID viewer;
      private final Inventory inventory;

      private StatsMenu(UUID var1, int var2, Component var3) {
         this.viewer = var1;
         this.inventory = Bukkit.createInventory(this, var2, var3);
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }
}
