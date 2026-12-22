import io.papermc.paper.datacomponent.DataComponentType;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction;
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry.Builder;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback.Options;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.object.ObjectContents;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

public final class SakuraZFriends extends SakuraZSuiteModule implements Listener {
   private static final int DIALOG_COLUMNS = 2;
   static final String ADD_PLAYER_INPUT_KEY = "player_name";
   private static final Duration DIALOG_CALLBACK_LIFETIME = Duration.ofMinutes(5L);
   private static final List<SakuraZFriends.Filter> FILTER_ORDER = List.of(
      SakuraZFriends.Filter.ALL, SakuraZFriends.Filter.FRIENDS, SakuraZFriends.Filter.FOLLOWING, SakuraZFriends.Filter.FOLLOWERS
   );
   private static final List<String> FILTER_KEYS = List.of("all", "friends", "following", "followers");
   private final Map<UUID, SakuraZFriends.Filter> selectedFilters = new ConcurrentHashMap<>();
   private FriendsStore store;
   private FriendsPreferencesStore preferencesStore;

   public SakuraZFriends(SakuraZSuite var1) {
      super(var1, "SakuraZFriends");
   }

   @Override
   public void onEnable() {
      this.saveDefaultConfig();

      try {
         this.store = new FriendsStore(this.getDataFolder().toPath().resolve("friends.yml"));
         this.preferencesStore = new FriendsPreferencesStore(this.getDataFolder().toPath().resolve("friends-preferences.yml"));
      } catch (IOException | InvalidConfigurationException var2) {
         throw new IllegalStateException("Friends data or preferences could not be loaded; existing data was not modified.", var2);
      }

      this.validateGuiConfig();
      PluginCommand var1 = this.getCommand("friend");
      if (var1 == null) {
         throw new IllegalStateException("The friend command is missing from plugin.yml");
      }

      var1.setExecutor(this);
      var1.setTabCompleter(this);
      this.getServer().getPluginManager().registerEvents(this, this.suite);
      this.getLogger().info("Loaded Friends data for " + this.store.profileCount() + " players.");
   }

   @Override
   void reloadModuleConfig() {
      super.reloadModuleConfig();
      this.validateGuiConfig();
   }

   @Override
   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var1 instanceof Player var5) {
         if (!var5.hasPermission("sakurazfriends.use")) {
            this.send(var5, "no-permission");
            return true;
         }

         if (var4.length == 0) {
            this.openFriends(var5, 0, this.selectedFilters.getOrDefault(var5.getUniqueId(), SakuraZFriends.Filter.ALL));
            return true;
         }

         switch (var4[0].toLowerCase(Locale.ROOT)) {
            case "add":
               this.follow(var5, var4);
               break;
            case "remove":
               this.unfollow(var5, var4);
               break;
            case "list":
               this.listConnections(var5);
               break;
            case "gui":
               this.openFriends(var5, 0, this.selectedFilters.getOrDefault(var5.getUniqueId(), SakuraZFriends.Filter.ALL));
               break;
            default:
               this.send(var5, "usage-main");
         }

         return true;
      } else {
         this.send(var1, "player-only");
         return true;
      }
   }

   private void follow(Player var1, String[] var2) {
      if (var2.length != 2) {
         this.send(var1, "usage-add");
      } else {
         Player var3 = this.onlinePlayer(var2[1]);
         if (var3 == null) {
            this.send(var1, "player-not-online", "player", var2[1]);
         } else if (var3.equals(var1)) {
            this.send(var1, "cannot-follow-self");
         } else {
            FriendsStore.FollowResult var4;
            try {
               var4 = this.store.follow(var1.getUniqueId(), var1.getName(), var3.getUniqueId(), var3.getName());
            } catch (IOException var6) {
               this.saveFailed(var1, var6);
               return;
            } catch (IllegalArgumentException var7) {
               this.send(var1, "cannot-follow-self");
               return;
            }

            switch (var4) {
               case FOLLOWED:
                  this.send(var1, "followed", "player", var3.getName());
                  if (this.suite.playerSettingEnabled(var3.getUniqueId(), "notifications.follow-alerts", true)) {
                     this.send(var3, "new-follower", "player", var1.getName());
                  }
                  break;
               case FRIENDSHIP_CREATED:
                  this.send(var1, "friendship-created", "player", var3.getName());
                  this.send(var3, "friendship-created-notice", "player", var1.getName());
                  break;
               case ALREADY_FOLLOWING:
                  this.send(var1, "already-following", "player", var3.getName());
                  break;
               case ALREADY_FRIENDS:
                  this.send(var1, "already-friends", "player", var3.getName());
            }
         }
      }
   }

   private void unfollow(Player var1, String[] var2) {
      if (var2.length != 2) {
         this.send(var1, "usage-remove");
      } else {
         UUID var3 = this.findConnection(var1, var2[1]);
         if (var3 != null && this.store.follows(var1.getUniqueId(), var3)) {
            String var4 = this.playerName(var3);

            try {
               if (!this.store.unfollow(var1.getUniqueId(), var3)) {
                  this.send(var1, "not-following", "player", var4);
                  return;
               }
            } catch (IOException var6) {
               this.saveFailed(var1, var6);
               return;
            }

            this.send(var1, "unfollowed", "player", var4);
            Player var5 = Bukkit.getPlayer(var3);
            if (var5 != null && this.suite.playerSettingEnabled(var5.getUniqueId(), "notifications.follow-alerts", true)) {
               this.send(var5, "unfollowed-notice", "player", var1.getName());
            }
         } else {
            this.send(var1, "not-following", "player", var2[1]);
         }
      }
   }

   private void listConnections(Player var1) {
      List var2 = this.sortedEntries(var1.getUniqueId(), SakuraZFriends.Filter.ALL);
      if (var2.isEmpty()) {
         this.send(var1, "connections-empty");
      } else {
         this.send(var1, "connections-header", "count", String.valueOf(var2.size()));

         for (UUID var4 : var2) {
            this.send(
               var1,
               "connections-entry",
               "player",
               this.playerName(var4),
               "relation",
               this.relationName(var1.getUniqueId(), var4),
               "status",
               this.onlineStatus(var4)
            );
         }
      }
   }

   private void openFriends(Player var1, int var2, SakuraZFriends.Filter var3) {
      if (DialogClientSupport.supportsNativeDialogs(this.suite, var1)) {
         this.openFriendsDialog(var1, var3);
      } else {
         UUID var4 = var1.getUniqueId();
         List var5 = this.sortedEntries(var4, var3);
         List var6 = this.getConfig().getIntegerList("gui.slots.player-items");
         int var7 = Math.max(1, (var5.size() + var6.size() - 1) / var6.size());
         int var8 = Math.max(0, Math.min(var2, var7 - 1));
         this.selectedFilters.put(var4, var3);
         String var9 = this.getConfig()
            .getString("gui.title", "&8Friends - {page}/{pages}")
            .replace("{page}", String.valueOf(var8 + 1))
            .replace("{pages}", String.valueOf(var7));
         SakuraZFriends.FriendsMenu var10 = new SakuraZFriends.FriendsMenu(
            var4, var3, var8, var5, this.getConfig().getInt("gui.size", 54), this.component(var9)
         );
         int var11 = var8 * var6.size();

         for (int var12 = var11; var12 < Math.min(var5.size(), var11 + var6.size()); var12++) {
            UUID var13 = (UUID)var5.get(var12);
            var10.inventory.setItem((Integer)var6.get(var12 - var11), this.playerHead(var13, var4));
         }

         var10.inventory.setItem(this.slot("gui.slots.previous-page"), this.button("gui.items.previous-page"));
         var10.inventory.setItem(this.slot("gui.slots.filter"), this.filterButton(var3));
         var10.inventory.setItem(this.slot("gui.slots.refresh"), this.refreshHead(var1));
         var10.inventory.setItem(this.slot("gui.slots.next-page"), this.button("gui.items.next-page"));
         var1.openInventory(var10.inventory);
      }
   }

   private void openFriendsDialog(Player var1, SakuraZFriends.Filter var2) {
      UUID var3 = var1.getUniqueId();
      List var4 = this.sortedEntries(var3, var2);
      this.selectedFilters.put(var3, var2);
      String var5 = replace(
         this.getConfig().getString("gui.dialog.title", "&fFriends {friends} friends / {following} following"),
         "friends",
         String.valueOf(this.store.friends(var3).size()),
         "following",
         String.valueOf(this.store.following(var3).size())
      );
      ArrayList var6 = new ArrayList();
      var6.add(
         this.dialogButton(
            var1,
            this.component(this.getConfig().getString("gui.items.filter.item_name", "&eFilter")),
            this.filterTooltip(var2),
            () -> this.openFriendsDialog(var1, FILTER_ORDER.get((FILTER_ORDER.indexOf(var2) + 1) % FILTER_ORDER.size()))
         )
      );
      var6.add(
         this.dialogButton(
            var1,
            this.component(this.getConfig().getString("gui.dialog.search-label", "&eSearch")),
            this.component(this.getConfig().getString("gui.dialog.search-tooltip", "&7Search friends, followers, and following")),
            () -> this.openFriendsSearchDialog(var1, var2, "")
         )
      );

      for (UUID var8 : var4) {
         var6.add(this.dialogPlayerButton(var1, var8, var2));
         var6.add(this.dialogFollowButton(var1, var2));
      }

      if (var4.isEmpty()) {
         var6.add(this.dialogFollowButton(var1, var2));
      }

      List var9 = var4.isEmpty()
         ? List.of(DialogBody.plainMessage(this.component(this.getConfig().getString("gui.dialog.empty-message", "&7No players match this filter"))))
         : List.of();
      DialogBase var10 = DialogBase.builder(this.component(var5)).body(var9).pause(false).canCloseWithEscape(true).afterAction(DialogAfterAction.NONE).build();
      var1.showDialog(Dialog.create(var2x -> ((Builder)var2x.empty()).base(var10).type(DialogType.multiAction(var6).columns(2).build())));
   }

   private ActionButton dialogFollowButton(Player var1, SakuraZFriends.Filter var2) {
      return this.dialogButton(
         var1,
         this.component(this.getConfig().getString("gui.dialog.follow-label", "&a+ Follow")),
         this.component(this.getConfig().getString("gui.dialog.follow-tooltip", "&7Add a player to follow")),
         () -> this.openAddPlayerDialog(var1, var2, "")
      );
   }

   private void openAddPlayerDialog(Player var1, SakuraZFriends.Filter var2, String var3) {
      this.openPlayerNameDialog(
         var1, var2, var3, this.getConfig().getString("gui.dialog.add-player.title", "&fFollow Player"), var3x -> this.submitAddPlayerSearch(var1, var2, var3x)
      );
   }

   private void openFriendsSearchDialog(Player var1, SakuraZFriends.Filter var2, String var3) {
      this.openPlayerNameDialog(
         var1, var2, var3, this.getConfig().getString("gui.dialog.search-title", "&fSearch Friends"), var3x -> this.submitFriendsSearch(var1, var2, var3x)
      );
   }

   private void openPlayerNameDialog(Player var1, SakuraZFriends.Filter var2, String var3, String var4, Consumer<String> var5) {
      int var6 = Math.max(80, Math.min(500, this.getConfig().getInt("gui.dialog.add-player.input-width", 280)));
      int var7 = Math.max(1, Math.min(32, this.getConfig().getInt("gui.dialog.add-player.input-max-length", 16)));
      int var8 = Math.max(80, Math.min(500, this.getConfig().getInt("gui.dialog.add-player.button-width", 210)));
      TextDialogInput var9 = DialogInput.text("player_name", this.component(this.getConfig().getString("gui.dialog.add-player.input-label", "&fPlayer Name")))
         .width(var6)
         .maxLength(var7)
         .initial(var3 != null && var3.length() <= var7 ? var3 : "")
         .build();
      ActionButton var10 = this.dialogInputButton(
         var1, this.component(this.getConfig().getString("gui.dialog.add-player.search-label", "&aSearch")), var8, "player_name", var5
      );
      ActionButton var11 = this.dialogButton(
         var1,
         this.component(this.getConfig().getString("gui.dialog.add-player.cancel-label", "&cCancel")),
         Component.empty(),
         var8,
         () -> this.openFriendsDialog(var1, var2)
      );
      DialogBase var12 = DialogBase.builder(this.component(var4))
         .inputs(List.of(var9))
         .pause(false)
         .canCloseWithEscape(true)
         .afterAction(DialogAfterAction.NONE)
         .build();
      var1.showDialog(Dialog.create(var3x -> ((Builder)var3x.empty()).base(var12).type(DialogType.multiAction(List.of(var10, var11)).columns(2).build())));
   }

   private void submitFriendsSearch(Player var1, SakuraZFriends.Filter var2, String var3) {
      String var4 = var3 == null ? "" : var3.strip();
      if (var4.isEmpty()) {
         this.send(var1, "add-player-name-required");
         this.openFriendsSearchDialog(var1, var2, "");
      } else {
         String var5 = var4.toLowerCase(Locale.ROOT);
         List var6 = this.sortedEntries(var1.getUniqueId(), SakuraZFriends.Filter.ALL)
            .stream()
            .filter(var2x -> this.playerName(var2x).toLowerCase(Locale.ROOT).contains(var5))
            .toList();
         this.openSearchResultsDialog(var1, var2, var6);
      }
   }

   private void openSearchResultsDialog(Player var1, SakuraZFriends.Filter var2, List<UUID> var3) {
      ArrayList var4 = new ArrayList();

      for (UUID var6 : var3) {
         var4.add(this.dialogPlayerButton(var1, var6, var2));
      }

      var4.add(
         this.dialogButton(
            var1, this.component(this.getConfig().getString("gui.dialog.back-label", "&fBack")), Component.empty(), () -> this.openFriendsDialog(var1, var2)
         )
      );
      List var7 = var3.isEmpty()
         ? List.of(
            DialogBody.plainMessage(
               this.component(this.getConfig().getString("gui.dialog.search-empty-message", "&7No Friends, Followers, or Following match this search"))
            )
         )
         : List.of();
      DialogBase var8 = DialogBase.builder(this.component(this.getConfig().getString("gui.dialog.search-results-title", "&fSearch Results")))
         .body(var7)
         .pause(false)
         .canCloseWithEscape(true)
         .afterAction(DialogAfterAction.NONE)
         .build();
      var1.showDialog(Dialog.create(var2x -> ((Builder)var2x.empty()).base(var8).type(DialogType.multiAction(var4).columns(2).build())));
   }

   private void submitAddPlayerSearch(Player var1, SakuraZFriends.Filter var2, String var3) {
      String var4 = var3 == null ? "" : var3.strip();
      if (var4.isEmpty()) {
         this.send(var1, "add-player-name-required");
         this.openAddPlayerDialog(var1, var2, "");
      } else if (this.onlinePlayer(var4) == null) {
         this.send(var1, "player-not-online", "player", var4);
         this.openAddPlayerDialog(var1, var2, var4);
      } else {
         this.follow(var1, new String[]{"add", var4});
         this.openFriendsDialog(var1, var2);
      }
   }

   private ActionButton dialogInputButton(Player var1, Component var2, int var3, String var4, Consumer<String> var5) {
      UUID var6 = var1.getUniqueId();
      return ActionButton.builder(var2).width(var3).action(DialogAction.customClick((var4x, var5x) -> {
         if (var5x instanceof Player var6x && var6.equals(var6x.getUniqueId())) {
            String var7 = var4x.getText(var4);
            this.getServer().getScheduler().runTask(this.suite, () -> {
               if (this.isEnabled() && var6x.isOnline()) {
                  var5.accept(var7);
               }
            });
         }
      }, (Options)Options.builder().uses(1).lifetime(DIALOG_CALLBACK_LIFETIME).build())).build();
   }

   private ActionButton dialogPlayerButton(Player var1, UUID var2, SakuraZFriends.Filter var3) {
      String var4 = this.playerName(var2);
      String var5 = this.relationName(var1.getUniqueId(), var2);
      String var6 = this.onlineStatus(var2);
      Component var7 = Component.object(ObjectContents.playerHead(var2))
         .append(
            this.component(
               this.getConfig()
                  .getString("gui.items.player.item_name", "&f{player}")
                  .replace("{player}", var4)
                  .replace("%player%", var4)
                  .replace("%status_friends%", var5)
                  .replace("%status%", var6)
            )
         );
      List var8 = this.getConfig().getStringList("gui.items.player.lore");
      String var9 = String.join("\n", var8.stream().map(var3x -> replace(var3x, "player", var4, "status_friends", var5, "status", var6)).toList());
      return this.dialogButton(var1, var7, this.component(var9), () -> {
         var1.closeDialog();
         this.openEditMenu(var1, var2, var3, 0);
      });
   }

   private Component filterTooltip(SakuraZFriends.Filter var1) {
      String var2 = this.getConfig().getString("gui.items.filter.item_name", "&eFilter");

      for (String var4 : this.getConfig().getStringList("gui.items.filter.lore")) {
         String var5 = var4;

         for (int var6 = 0; var6 < FILTER_KEYS.size(); var6++) {
            SakuraZFriends.Filter var7 = FILTER_ORDER.get(var6);
            String var8 = FILTER_KEYS.get(var6);
            String var9 = this.getConfig().getString(var1 == var7 ? "gui.filter.selected-prefix" : "gui.filter.normal-prefix", var1 == var7 ? "&a• " : "&8• ");
            String var10 = this.getConfig().getString("gui.filter.options." + var8, var8);
            var5 = var5.replace("{filter_" + var8 + "}", var9 + var10);
         }

         var2 = var2 + "\n" + var5;
      }

      return this.component(var2);
   }

   private ActionButton dialogButton(Player var1, Component var2, Component var3, Runnable var4) {
      return this.dialogButton(var1, var2, var3, 140, var4);
   }

   private ActionButton dialogButton(Player var1, Component var2, Component var3, int var4, Runnable var5) {
      UUID var6 = var1.getUniqueId();
      return ActionButton.builder(var2).tooltip(var3).width(var4).action(DialogAction.customClick((var3x, var4x) -> {
         if (var4x instanceof Player var5x && var6.equals(var5x.getUniqueId())) {
            this.getServer().getScheduler().runTask(this.suite, () -> {
               if (this.isEnabled() && var5x.isOnline()) {
                  var5.run();
               }
            });
         }
      }, (Options)Options.builder().uses(1).lifetime(DIALOG_CALLBACK_LIFETIME).build())).build();
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void menuClick(InventoryClickEvent var1) {
      InventoryHolder var2 = var1.getView().getTopInventory().getHolder();
      if (var2 instanceof SakuraZFriends.FriendsMenu || var2 instanceof SakuraZFriends.FriendsEditMenu || var2 instanceof SakuraZFriends.RemoveConfirmMenu) {
         var1.setCancelled(true);
         if (var1.getWhoClicked() instanceof Player var3 && var1.getClickedInventory() == var1.getView().getTopInventory()) {
            if (var2 instanceof SakuraZFriends.FriendsEditMenu var11) {
               this.editMenuClick(var3, var11, var1.getRawSlot());
            } else if (var2 instanceof SakuraZFriends.RemoveConfirmMenu var10) {
               this.removeConfirmClick(var3, var10, var1.getRawSlot());
            } else {
               SakuraZFriends.FriendsMenu var9 = (SakuraZFriends.FriendsMenu)var2;
               if (var9.owner.equals(var3.getUniqueId())) {
                  int var5 = var1.getRawSlot();
                  if (var5 == this.slot("gui.slots.previous-page")) {
                     if (var9.page > 0) {
                        IceMenuSounds.page(var3);
                        this.openFriends(var3, var9.page - 1, var9.filter);
                     }
                  } else if (var5 == this.slot("gui.slots.next-page")) {
                     int var6 = Math.max(1, (var9.entries.size() + this.itemSlots().size() - 1) / this.itemSlots().size());
                     if (var9.page + 1 < var6) {
                        IceMenuSounds.page(var3);
                        this.openFriends(var3, var9.page + 1, var9.filter);
                     }
                  } else if (var5 == this.slot("gui.slots.refresh")) {
                     this.openFriends(var3, var9.page, var9.filter);
                  } else if (var5 == this.slot("gui.slots.filter")) {
                     int var12 = var1.getClick() == ClickType.RIGHT ? FILTER_ORDER.size() - 1 : 1;
                     SakuraZFriends.Filter var7 = var9.filter;
                     SakuraZFriends.Filter var8 = FILTER_ORDER.get((FILTER_ORDER.indexOf(var7) + var12) % FILTER_ORDER.size());
                     this.openFriends(var3, 0, var8);
                  } else {
                     int var13 = this.itemSlots().indexOf(var5);
                     int var14 = var9.page * this.itemSlots().size() + var13;
                     if (var13 >= 0 && var14 < var9.entries.size()) {
                        this.openEditMenu(var3, var9.entries.get(var14), var9.filter, var9.page);
                     }
                  }
               }
            }
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void menuDrag(InventoryDragEvent var1) {
      InventoryHolder var2 = var1.getView().getTopInventory().getHolder();
      if ((var2 instanceof SakuraZFriends.FriendsMenu || var2 instanceof SakuraZFriends.FriendsEditMenu || var2 instanceof SakuraZFriends.RemoveConfirmMenu)
         && var1.getRawSlots().stream().anyMatch(var1x -> var1x < var1.getView().getTopInventory().getSize())) {
         var1.setCancelled(true);
      }
   }

   private void openEditMenu(Player var1, UUID var2, SakuraZFriends.Filter var3, int var4) {
      UUID var5 = var1.getUniqueId();
      if (!this.isConnection(var5, var2)) {
         this.send(var1, "connection-no-longer-exists", "player", this.playerName(var2));
         this.openFriends(var1, var4, var3);
      } else {
         String var6 = replace(
            this.getConfig().getString("gui.edit.title", "&8Friends -> {player}"),
            "player",
            this.playerName(var2),
            "status_friends",
            this.relationName(var5, var2)
         );
         SakuraZFriends.FriendsEditMenu var7 = new SakuraZFriends.FriendsEditMenu(
            var5, var2, var3, var4, this.getConfig().getInt("gui.edit.size-gui", 27), this.component(var6)
         );
         var7.inventory.setItem(this.slot("gui.edit.slots.back"), this.configuredButton("gui.edit.items.back"));
         var7.inventory.setItem(this.slot("gui.edit.slots.player"), this.playerHead(var2, var5, "gui.edit.items.player"));

         for (FriendsPreferencesStore.Setting var11 : FriendsPreferencesStore.Setting.values()) {
            String var12 = settingKey(var11);
            var7.inventory.setItem(this.slot("gui.edit.slots." + var12), this.preferenceButton(var5, var2, var11));
         }

         var7.inventory
            .setItem(
               this.slot("gui.edit.slots.remove"),
               this.configuredButton("gui.edit.items.remove", "player", this.playerName(var2), "status_friends", this.relationName(var5, var2))
            );
         var1.openInventory(var7.inventory);
      }
   }

   private void editMenuClick(Player var1, SakuraZFriends.FriendsEditMenu var2, int var3) {
      if (var2.owner.equals(var1.getUniqueId())) {
         if (!this.isConnection(var2.owner, var2.target)) {
            this.send(var1, "connection-no-longer-exists", "player", this.playerName(var2.target));
            this.openFriends(var1, var2.page, var2.filter);
         } else if (var3 == this.slot("gui.edit.slots.back")) {
            this.openFriends(var1, var2.page, var2.filter);
         } else if (var3 == this.slot("gui.edit.slots.remove")) {
            this.openRemoveConfirm(var1, var2.target, var2.filter, var2.page);
         } else {
            for (FriendsPreferencesStore.Setting var7 : FriendsPreferencesStore.Setting.values()) {
               if (var3 == this.slot("gui.edit.slots." + settingKey(var7))) {
                  boolean var8 = this.inheritedPreference(var2.target, var7);

                  try {
                     this.preferencesStore.toggle(var2.owner, var2.target, var7, var8);
                  } catch (IOException var10) {
                     this.getLogger().log(Level.SEVERE, "Could not save Friends preferences for " + var2.owner + " -> " + var2.target + ".", var10);
                     this.send(var1, "preference-save-failed");
                     return;
                  }

                  this.openEditMenu(var1, var2.target, var2.filter, var2.page);
                  return;
               }
            }
         }
      }
   }

   private void openRemoveConfirm(Player var1, UUID var2, SakuraZFriends.Filter var3, int var4) {
      String var5 = replace(
         this.getConfig().getString("gui.remove-confirm.title", "&8Remove {player}?"),
         "player",
         this.playerName(var2),
         "status_friends",
         this.relationName(var1.getUniqueId(), var2)
      );
      SakuraZFriends.RemoveConfirmMenu var6 = new SakuraZFriends.RemoveConfirmMenu(
         var1.getUniqueId(), var2, var3, var4, this.getConfig().getInt("gui.remove-confirm.size-gui", 27), this.component(var5)
      );
      var6.inventory.setItem(this.slot("gui.remove-confirm.slots.target"), this.playerHead(var2, var1.getUniqueId(), "gui.remove-confirm.items.target"));
      var6.inventory
         .setItem(
            this.slot("gui.remove-confirm.slots.confirm"),
            this.configuredButton(
               "gui.remove-confirm.items.confirm", "player", this.playerName(var2), "status_friends", this.relationName(var1.getUniqueId(), var2)
            )
         );
      var6.inventory.setItem(this.slot("gui.remove-confirm.slots.cancel"), this.configuredButton("gui.remove-confirm.items.cancel"));
      var1.openInventory(var6.inventory);
   }

   private void removeConfirmClick(Player var1, SakuraZFriends.RemoveConfirmMenu var2, int var3) {
      if (var2.owner.equals(var1.getUniqueId())) {
         if (var3 == this.slot("gui.remove-confirm.slots.cancel")) {
            this.openEditMenu(var1, var2.target, var2.filter, var2.page);
         } else if (var3 == this.slot("gui.remove-confirm.slots.confirm")) {
            String var4 = this.playerName(var2.target);
            String var5 = this.relationName(var2.owner, var2.target);

            try {
               if (!this.store.removeConnection(var2.owner, var2.target)) {
                  this.send(var1, "connection-no-longer-exists", "player", var4);
                  this.openFriends(var1, var2.page, var2.filter);
                  return;
               }
            } catch (IOException var7) {
               this.saveFailed(var1, var7);
               return;
            }

            this.send(var1, "connection-removed", "player", var4, "status_friends", var5);
            Player var6 = Bukkit.getPlayer(var2.target);
            if (var6 != null) {
               this.send(var6, "connection-removed-notice", "player", var1.getName());
            }

            this.openFriends(var1, var2.page, var2.filter);
         }
      }
   }

   private ItemStack preferenceButton(UUID var1, UUID var2, FriendsPreferencesStore.Setting var3) {
      String var4 = settingKey(var3);
      boolean var5 = this.preferencesStore.get(var1, var2).enabled(var3, this.inheritedPreference(var2, var3));
      String var6 = this.getConfig().getString(var5 ? "gui.edit.status.enabled" : "gui.edit.status.disabled", var5 ? "&aON" : "&cOFF");
      return this.configuredButton(
         "gui.edit.items." + var4, "player", this.playerName(var2), "status_friends", this.relationName(var1, var2), var4 + "_status", var6
      );
   }

   private boolean inheritedPreference(UUID var1, FriendsPreferencesStore.Setting var2) {
      return switch (var2) {
         case TPA_REQUESTS -> this.suite.tpaRequestsEnabled(var1);
         case AUTO_ACCEPT_TPA -> this.suite.autoAcceptTpa(var1);
         default -> false;
      };
   }

   private static String settingKey(FriendsPreferencesStore.Setting var0) {
      return switch (var0) {
         case TPA_REQUESTS -> "tpa_requests";
         case AUTO_ACCEPT_TPA -> "auto_accept_tpa";
         case ACTIVITY -> "activity";
         case TRANSACTIONS -> "transactions";
         case MESSAGES -> "messages";
         case PAYMENTS -> "payments";
      };
   }

   public boolean isConnection(UUID var1, UUID var2) {
      return this.store != null && this.store.allConnections(var1).contains(var2);
   }

   public boolean canReceiveActivity(UUID var1, UUID var2) {
      return !this.isConnection(var1, var2) || this.preferencesStore.get(var1, var2).enabled(FriendsPreferencesStore.Setting.ACTIVITY, true);
   }

   public boolean canReceiveTransactions(UUID var1, UUID var2) {
      return !this.isConnection(var1, var2) || this.preferencesStore.get(var1, var2).enabled(FriendsPreferencesStore.Setting.TRANSACTIONS, true);
   }

   public boolean canReceiveDirectMessage(UUID var1, UUID var2) {
      return !this.isConnection(var1, var2) || this.preferencesStore.get(var1, var2).enabled(FriendsPreferencesStore.Setting.MESSAGES, true);
   }

   public boolean canReceivePayments(UUID var1, UUID var2) {
      return !this.isConnection(var1, var2) || this.preferencesStore.get(var1, var2).enabled(FriendsPreferencesStore.Setting.PAYMENTS, true);
   }

   public boolean canReceiveTpaRequests(UUID var1, UUID var2, boolean var3) {
      return !this.isConnection(var1, var2) || this.preferencesStore.get(var1, var2).enabled(FriendsPreferencesStore.Setting.TPA_REQUESTS, var3);
   }

   public boolean autoAcceptTpaFrom(UUID var1, UUID var2, boolean var3) {
      return this.isConnection(var1, var2) && this.preferencesStore.get(var1, var2).enabled(FriendsPreferencesStore.Setting.AUTO_ACCEPT_TPA, var3);
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void playerJoin(PlayerJoinEvent var1) {
      Component var2 = var1.joinMessage();
      var1.joinMessage(null);
      this.broadcastActivity(var1.getPlayer(), var2);
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void playerQuit(PlayerQuitEvent var1) {
      Component var2 = var1.quitMessage();
      var1.quitMessage(null);
      this.broadcastActivity(var1.getPlayer(), var2);
   }

   private void broadcastActivity(Player var1, Component var2) {
      if (var2 != null) {
         UUID var3 = var1.getUniqueId();
         Set var4 = this.store.allConnections(var3);

         for (Player var6 : Bukkit.getOnlinePlayers()) {
            UUID var7 = var6.getUniqueId();
            if (!var7.equals(var3)) {
               String var8 = this.suite.settingsConfig().getString("settings-dialog.pages.chat.settings.join-leave-message.default", "FRIENDS_FOLLOWED");
               String var9 = this.suite.playerSetting(var7, "chat.join-leave-message", var8);

               boolean var10 = switch (var9.toUpperCase(Locale.ROOT)) {
                  case "EVERYONE" -> true;
                  case "OFF" -> false;
                  default -> var4.contains(var7) && this.canReceiveActivity(var7, var3);
               };
               if (var10) {
                  var6.sendMessage(var2);
               }
            }
         }
      }
   }

   private List<UUID> sortedEntries(UUID var1, SakuraZFriends.Filter var2) {
      Set var3 = switch (var2) {
         case ALL -> this.store.allConnections(var1);
         case FRIENDS -> this.store.friends(var1);
         case FOLLOWING -> difference(this.store.following(var1), this.store.friends(var1));
         case FOLLOWERS -> difference(this.store.followers(var1), this.store.friends(var1));
      };
      return var3.stream()
         .sorted(Comparator.<UUID>comparingInt(var0 -> Bukkit.getPlayer(var0) == null ? 1 : 0).thenComparing(this::playerName, String.CASE_INSENSITIVE_ORDER))
         .toList();
   }

   private static Set<UUID> difference(Set<UUID> var0, Set<UUID> var1) {
      HashSet var2 = new HashSet(var0);
      var2.removeAll(var1);
      return var2;
   }

   private ItemStack playerHead(UUID var1, UUID var2) {
      return this.playerHead(var1, var2, "gui.items.player");
   }

   private ItemStack playerHead(UUID var1, UUID var2, String var3) {
      ItemStack var4 = new ItemStack(this.material(var3));
      if (var4.getItemMeta() instanceof SkullMeta var6) {
         String var7 = this.playerName(var1);
         String var8 = this.relationName(var2, var1);
         this.setDisplay(
            var6, this.getConfig().getString(var3 + ".item_name", "{player}"), "player", var7, "status_friends", var8, "status", this.onlineStatus(var1)
         );
         var6.setLore(
            SuiteText.formatLore(
               this.getConfig().getStringList(var3 + ".lore"),
               var4x -> color(replace(var4x, "player", var7, "status_friends", var8, "status", this.onlineStatus(var1)))
            )
         );
         var6.setOwningPlayer(Bukkit.getOfflinePlayer(var1));
         var4.setItemMeta(var6);
         var4.setData(
            DataComponentTypes.TOOLTIP_DISPLAY,
            (TooltipDisplay)TooltipDisplay.tooltipDisplay().hideTooltip(false).addHiddenComponents(new DataComponentType[]{DataComponentTypes.PROFILE}).build()
         );
         return var4;
      } else {
         throw new IllegalStateException("Friends player item must use a player-head material.");
      }
   }

   private ItemStack refreshHead(Player var1) {
      String var2 = "gui.items.refresh";
      ItemStack var3 = new ItemStack(this.material(var2));
      if (var3.getItemMeta() instanceof SkullMeta var5) {
         this.setDisplay(var5, this.getConfig().getString(var2 + ".item_name", "&fFriends"), "player", var1.getName());
         var5.setLore(SuiteText.formatLore(this.getConfig().getStringList(var2 + ".lore"), var1x -> color(replace(var1x, "player", var1.getName()))));
         var5.setOwningPlayer(var1);
         var3.setItemMeta(var5);
         return var3;
      } else {
         throw new IllegalStateException("Friends refresh item must use a player-head material.");
      }
   }

   private ItemStack filterButton(SakuraZFriends.Filter var1) {
      String var2 = "gui.items.filter";
      ItemStack var3 = new ItemStack(this.material(var2));
      ItemMeta var4 = var3.getItemMeta();
      this.setDisplay(var4, this.getConfig().getString(var2 + ".item_name", "&fFilter"));
      ArrayList var5 = new ArrayList();

      for (String var7 : this.getConfig().getStringList(var2 + ".lore")) {
         String var8 = var7;

         for (int var9 = 0; var9 < FILTER_KEYS.size(); var9++) {
            SakuraZFriends.Filter var10 = FILTER_ORDER.get(var9);
            String var11 = FILTER_KEYS.get(var9);
            String var12 = this.getConfig()
               .getString(var1 == var10 ? "gui.filter.selected-prefix" : "gui.filter.normal-prefix", var1 == var10 ? "&a• " : "&8• ");
            String var13 = this.getConfig().getString("gui.filter.options." + var11, var11);
            var8 = var8.replace("{filter_" + var11 + "}", var12 + var13);
         }

         var5.addAll(SuiteText.lines(color(var8)));
      }

      var4.setLore(var5);
      var3.setItemMeta(var4);
      return var3;
   }

   private ItemStack button(String var1) {
      ItemStack var2 = new ItemStack(this.material(var1));
      ItemMeta var3 = var2.getItemMeta();
      this.setDisplay(var3, this.getConfig().getString(var1 + ".item_name", "&f"));
      var3.setLore(SuiteText.formatLore(this.getConfig().getStringList(var1 + ".lore"), SakuraZFriends::color));
      var2.setItemMeta(var3);
      return var2;
   }

   private ItemStack configuredButton(String var1, String... var2) {
      ItemStack var3 = new ItemStack(this.material(var1));
      ItemMeta var4 = var3.getItemMeta();
      this.setDisplay(var4, replace(this.getConfig().getString(var1 + ".item_name", "&f"), var2));
      var4.setLore(SuiteText.formatLore(this.getConfig().getStringList(var1 + ".lore"), var1x -> color(replace(var1x, var2))));
      var3.setItemMeta(var4);
      return var3;
   }

   private String relationName(UUID var1, UUID var2) {
      String var3;
      if (this.store.friends(var1).contains(var2)) {
         var3 = "friends";
      } else if (this.store.follows(var1, var2)) {
         var3 = "following";
      } else {
         var3 = "followers";
      }

      return this.getConfig().getString("gui.filter.options." + var3, var3);
   }

   private String onlineStatus(UUID var1) {
      return this.getConfig()
         .getString(Bukkit.getPlayer(var1) == null ? "gui.status.offline" : "gui.status.online", Bukkit.getPlayer(var1) == null ? "&cOffline" : "&aOnline");
   }

   private UUID findConnection(Player var1, String var2) {
      return this.store.allConnections(var1.getUniqueId()).stream().filter(var2x -> this.playerName(var2x).equalsIgnoreCase(var2)).findFirst().orElse(null);
   }

   private Player onlinePlayer(String var1) {
      return Bukkit.getOnlinePlayers().stream().filter(var1x -> var1x.getName().equalsIgnoreCase(var1)).findFirst().orElse(null);
   }

   private String playerName(UUID var1) {
      FriendsStore.Profile var2 = this.store.profile(var1);
      if (var2 != null && !var2.name().isBlank()) {
         return var2.name();
      }

      OfflinePlayer var3 = Bukkit.getOfflinePlayer(var1);
      return var3.getName() == null ? var1.toString().substring(0, 8) : var3.getName();
   }

   private void send(CommandSender var1, String var2, String... var3) {
      String var4 = this.getConfig().getString("messages." + var2, "&cMissing Friends message: " + var2);
      var1.sendMessage(this.component(replace(var4, var3)));
   }

   private Component component(String var1) {
      return LegacyComponentSerializer.legacySection().deserialize(color(var1)).decoration(TextDecoration.ITALIC, false);
   }

   private void setDisplay(ItemMeta var1, String var2, String... var3) {
      var1.setDisplayName(color(replace(var2, var3)));
   }

   private static String replace(String var0, String... var1) {
      String var2 = var0;

      for (byte var3 = 0; var3 + 1 < var1.length; var3 += 2) {
         String var4 = var1[var3];
         String var5 = var1[var3 + 1];
         var2 = var2.replace("{" + var4 + "}", var5).replace("%" + var4 + "%", var5);
      }

      return var2;
   }

   private static String color(String var0) {
      return CurrencyMessages.colors(var0);
   }

   private Material material(String var1) {
      String var2 = this.getConfig().getString(var1 + ".material", "PLAYER_HEAD");
      Material var3 = Material.matchMaterial(var2);
      if (var3 != null && var3.isItem() && !var3.isAir()) {
         return var3;
      } else {
         throw new IllegalStateException("Invalid Friends GUI material at " + var1 + ": " + var2);
      }
   }

   private List<Integer> itemSlots() {
      int var1 = this.getConfig().getInt("gui.size", 54);
      return this.getConfig().getIntegerList("gui.slots.player-items").stream().filter(var1x -> var1x < var1).toList();
   }

   private int slot(String var1) {
      return this.getConfig().getInt(var1);
   }

   private void validateGuiConfig() {
      int var1 = this.getConfig().getInt("gui.size", 54);
      validateSize("gui.size", var1);
      List var2 = this.getConfig().getIntegerList("gui.slots.player-items");
      HashSet var3 = new HashSet();

      for (int var5 : var2) {
         if (var5 < 0 || var5 >= 54 || !var3.add(var5)) {
            throw new IllegalStateException("Invalid or duplicate Friends player-item slot: " + var5);
         }
      }

      List var10 = this.itemSlots();
      if (var10.isEmpty()) {
         throw new IllegalStateException("Friends GUI requires player item slots.");
      }

      var3.clear();
      var3.addAll(var10);

      for (String var6 : List.of("gui.slots.previous-page", "gui.slots.filter", "gui.slots.refresh", "gui.slots.next-page")) {
         int var7 = this.slot(var6);
         if (var7 < 0 || var7 >= var1 || !var3.add(var7)) {
            throw new IllegalStateException("Invalid or overlapping Friends GUI control slot: " + var6);
         }
      }

      if (this.material("gui.items.player") != Material.PLAYER_HEAD || this.material("gui.items.refresh") != Material.PLAYER_HEAD) {
         throw new IllegalStateException("Friends entries and refresh control must use PLAYER_HEAD.");
      }

      if (this.material("gui.items.filter") != Material.HOPPER) {
         throw new IllegalStateException("Friends filter control must use HOPPER.");
      }

      int var12 = this.getConfig().getInt("gui.edit.size-gui", 27);
      validateSize("gui.edit.size-gui", var12);
      this.validateScreenSlots(
         "gui.edit.slots", var12, List.of("back", "player", "activity", "transactions", "messages", "tpa_requests", "auto_accept_tpa", "payments", "remove")
      );

      for (String var15 : List.of("back", "player", "activity", "transactions", "messages", "tpa_requests", "auto_accept_tpa", "payments", "remove")) {
         this.material("gui.edit.items." + var15);
      }

      if (this.material("gui.edit.items.player") != Material.PLAYER_HEAD) {
         throw new IllegalStateException("Friends edit player item must use PLAYER_HEAD.");
      }

      int var14 = this.getConfig().getInt("gui.remove-confirm.size-gui", 27);
      validateSize("gui.remove-confirm.size-gui", var14);
      this.validateScreenSlots("gui.remove-confirm.slots", var14, List.of("target", "confirm", "cancel"));

      for (String var8 : List.of("target", "confirm", "cancel")) {
         this.material("gui.remove-confirm.items." + var8);
      }

      if (this.material("gui.remove-confirm.items.target") != Material.PLAYER_HEAD) {
         throw new IllegalStateException("Friends remove-confirm target must use PLAYER_HEAD.");
      }

      for (SakuraZFriends.Filter var18 : FILTER_ORDER) {
         String var9 = FILTER_KEYS.get(FILTER_ORDER.indexOf(var18));
         if (this.getConfig().getString("gui.filter.options." + var9) == null) {
            throw new IllegalStateException("Missing Friends filter label: " + var9);
         }
      }
   }

   private static void validateSize(String var0, int var1) {
      if (var1 < 9 || var1 > 54 || var1 % 9 != 0) {
         throw new IllegalStateException("Friends GUI size at " + var0 + " must be a multiple of 9 from 9 to 54.");
      }
   }

   private void validateScreenSlots(String var1, int var2, List<String> var3) {
      HashSet var4 = new HashSet();

      for (String var6 : var3) {
         String var7 = var1 + "." + var6;
         int var8 = this.getConfig().getInt(var7, -1);
         if (!this.getConfig().isInt(var7) || var8 < 0 || var8 >= var2 || !var4.add(var8)) {
            throw new IllegalStateException("Invalid or overlapping Friends GUI slot: " + var7);
         }
      }
   }

   private void saveFailed(Player var1, IOException var2) {
      this.getLogger().log(Level.SEVERE, "Could not save Friends data for " + var1.getUniqueId() + ".", var2);
      this.send(var1, "save-failed");
   }

   @Override
   public List<String> onTabComplete(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var1 instanceof Player var5) {
         if (var4.length == 1) {
            return List.of("add", "remove", "list", "gui").stream().filter(var1x -> var1x.startsWith(var4[0].toLowerCase(Locale.ROOT))).toList();
         }

         if (var4.length == 2) {
            List var6 = switch (var4[0].toLowerCase(Locale.ROOT)) {
               case "add" -> Bukkit.getOnlinePlayers().stream().filter(var1x -> !var1x.equals(var5)).map(Player::getName).toList();
               case "remove" -> this.store
                  .allConnections(var5.getUniqueId())
                  .stream()
                  .filter(var2x -> this.store.follows(var5.getUniqueId(), var2x))
                  .map(this::playerName)
                  .toList();
               default -> List.of();
            };
            return var6.stream().filter(var1x -> var1x.toLowerCase(Locale.ROOT).startsWith(var4[1].toLowerCase(Locale.ROOT))).toList();
         } else {
            return List.of();
         }
      } else {
         return List.of();
      }
   }

   private enum Filter {
      ALL,
      FRIENDS,
      FOLLOWING,
      FOLLOWERS;
   }

   private static final class FriendsEditMenu implements InventoryHolder {
      private final UUID owner;
      private final UUID target;
      private final SakuraZFriends.Filter filter;
      private final int page;
      private final Inventory inventory;

      FriendsEditMenu(UUID var1, UUID var2, SakuraZFriends.Filter var3, int var4, int var5, Component var6) {
         this.owner = var1;
         this.target = var2;
         this.filter = var3;
         this.page = var4;
         this.inventory = Bukkit.createInventory(this, var5, var6);
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private static final class FriendsMenu implements InventoryHolder {
      private final UUID owner;
      private final SakuraZFriends.Filter filter;
      private final int page;
      private final List<UUID> entries;
      private final Inventory inventory;

      FriendsMenu(UUID var1, SakuraZFriends.Filter var2, int var3, List<UUID> var4, int var5, Component var6) {
         this.owner = var1;
         this.filter = var2;
         this.page = var3;
         this.entries = List.copyOf(var4);
         this.inventory = Bukkit.createInventory(this, var5, var6);
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private static final class RemoveConfirmMenu implements InventoryHolder {
      private final UUID owner;
      private final UUID target;
      private final SakuraZFriends.Filter filter;
      private final int page;
      private final Inventory inventory;

      RemoveConfirmMenu(UUID var1, UUID var2, SakuraZFriends.Filter var3, int var4, int var5, Component var6) {
         this.owner = var1;
         this.target = var2;
         this.filter = var3;
         this.page = var4;
         this.inventory = Bukkit.createInventory(this, var5, var6);
      }

      public Inventory getInventory() {
         return this.inventory;
      }
   }
}
