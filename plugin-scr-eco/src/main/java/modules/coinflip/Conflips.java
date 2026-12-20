import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.scheduler.BukkitTask;

public final class Conflips extends SakuraZSuiteModule implements Listener {
   private static final int MONEY = 0;
   private static final int SHARDS = 1;
   private static final int MAX_PAGE_SIZE = 45;
   private static final BigDecimal TWO = BigDecimal.valueOf(2L);

   private final IceCurrencies currencies;
   private final Map<UUID, Game> games = new LinkedHashMap<>();
   private final Map<UUID, FlipAnimation> animations = new LinkedHashMap<>();

   Conflips(SakuraZSuite suite, IceCurrencies currencies) {
      super(suite, "Conflips");
      this.currencies = Objects.requireNonNull(currencies);
   }

   @Override
   public void onEnable() {
      this.saveDefaultConfig();
      this.animationSteps();
      this.animationFastSteps();
      this.animationStartIntervalTicks();
      this.animationIntervalIncreaseTicks();
      this.animationResultHoldTicks();
      this.validateSignLines("sign.money-lines");
      this.validateSignLines("sign.shards-lines");
      this.payoutRate();
   }

   void registerCommands() {
      this.registerCommand("coinflip");
      this.registerCommand("conflips");
      this.getServer().getPluginManager().registerEvents(this, this.suite);
   }

   @Override
   public void onDisable() {
      for (FlipAnimation animation : this.animations.values()) {
         if (animation.task != null) {
            animation.task.cancel();
         }
      }
      this.animations.clear();
      for (Game game : new ArrayList<>(this.games.values())) {
         this.cancelGame(game, null);
      }
   }

   @Override
   public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
      if (!(sender instanceof Player player)) {
         sender.sendMessage(this.message("prefix") + this.message("player-only"));
         return true;
      }

      if (args.length == 0) {
         this.openLobby(player, 0);
      } else if (args.length == 1 && args[0].equalsIgnoreCase("create")) {
         this.openCreateMenu(player);
      } else if (args.length == 3 && args[0].equalsIgnoreCase("create")) {
         int currency = this.currencyFromArgument(args[1]);
         if (currency == -1) {
            this.send(player, "usage", "command", label);
         } else if (!this.isEnabled()) {
            this.send(player, "module-not-ready");
         } else {
            this.reviewGame(player, currency, args[2]);
         }
      } else {
         this.send(player, "usage", "command", label);
      }
      return true;
   }

   @Override
   public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
      if (args.length == 0) {
         return List.of();
      }

      String input = args[args.length - 1].toLowerCase(Locale.ROOT);
      if (args.length == 1) {
         return this.matchingSuggestions(List.of("create"), input);
      }

      if (args.length == 2 && args[0].equalsIgnoreCase("create")) {
         return this.matchingSuggestions(List.of("Money", "Shard"), input);
      }

      if (args.length == 3 && args[0].equalsIgnoreCase("create") && this.currencyFromArgument(args[1]) != -1) {
         return this.matchingSuggestions(List.of("1K", "1M", "1B", "1T"), input);
      }

      return List.of();
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onInventoryClick(InventoryClickEvent event) {
      Inventory topInventory = event.getView().getTopInventory();
      if (!(topInventory.getHolder() instanceof Menu menu)) {
         return;
      }

      event.setCancelled(true);
      if (!(event.getWhoClicked() instanceof Player player)
         || !menu.owner.equals(player.getUniqueId())
         || event.getClickedInventory() != topInventory) {
         return;
      }

      this.playConfiguredSoundForPlayer("sounds.gui-click", player.getUniqueId());

      int slot = event.getRawSlot();
      if (slot < 0 || slot >= menu.inventory.getSize()) {
         return;
      }

      switch (menu.type) {
         case LOBBY -> this.handleLobbyClick(player, menu, slot);
         case CREATE -> this.handleCreateClick(player, menu, slot);
         case CREATE_CONFIRM -> this.handleCreateConfirmation(player, menu, slot);
         case JOIN_CONFIRM -> this.handleJoinConfirmation(player, menu, slot);
         case CANCEL_CONFIRM -> this.handleCancelConfirmation(player, menu, slot);
         case ANIMATION -> {
         }
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onInventoryDrag(InventoryDragEvent event) {
      if (event.getView().getTopInventory().getHolder() instanceof Menu) {
         event.setCancelled(true);
      }
   }

   @EventHandler
   public void onPlayerQuit(PlayerQuitEvent event) {
      for (FlipAnimation animation : new ArrayList<>(this.animations.values())) {
         if (animation.challenger.equals(event.getPlayer().getUniqueId())) {
            this.stopAnimation(animation, true);
         }
      }

      Game game = this.gameFor(event.getPlayer().getUniqueId());
      if (game != null) {
         this.cancelGame(game, null);
      }
   }

   private void registerCommand(String name) {
      PluginCommand command = Objects.requireNonNull(this.getCommand(name), "Missing " + name + " command in plugin.yml");
      command.setExecutor(this);
      command.setTabCompleter(this);
   }

   private void openLobby(Player player, int requestedPage) {
      Menu menu = new Menu(player.getUniqueId(), MenuType.LOBBY);
      menu.inventory = Bukkit.createInventory(menu, 54, this.configText("gui.lobby-title"));
      menu.page = requestedPage;
      this.renderLobby(menu);
      player.openInventory(menu.inventory);
   }

   private void renderLobby(Menu menu) {
      List<Game> availableGames = new ArrayList<>();
      for (Game game : this.games.values()) {
         if (!game.creator().equals(menu.owner) && !this.animations.containsKey(game.id())) {
            availableGames.add(game);
         }
      }

      int pageSize = this.pageSize();
      int pageCount = Math.max(1, (availableGames.size() + pageSize - 1) / pageSize);
      menu.page = Math.max(0, Math.min(menu.page, pageCount - 1));
      menu.gameSlots.clear();
      menu.inventory.clear();

      for (int slot = MAX_PAGE_SIZE; slot < 54; slot++) {
         menu.inventory.setItem(
            slot,
            this.guiItem("background", Material.GRAY_STAINED_GLASS_PANE, "gui.background-name", "gui.background-lore")
         );
      }

      int start = menu.page * pageSize;
      int end = Math.min(availableGames.size(), start + pageSize);
      int gameStart = this.gameStart();
      for (int index = start; index < end; index++) {
         Game game = availableGames.get(index);
         int slot = gameStart + index - start;
         menu.inventory.setItem(slot, this.gameItem(game));
         menu.gameSlots.put(slot, game.id());
      }

      if (availableGames.isEmpty()) {
         menu.inventory.setItem(
            this.guiSlot("lobby.no-games", 22),
            this.guiItem("empty-games", Material.PAPER, "gui.no-games-name", "gui.no-games-lore")
         );
      }

      menu.inventory.setItem(
         this.guiSlot("lobby.previous-page", 45),
         menu.page > 0
            ? this.guiItem("previous-page", Material.ARROW, "gui.previous-page", "gui.previous-page-lore")
            : this.guiItem("background", Material.GRAY_STAINED_GLASS_PANE, "gui.background-name", "gui.background-lore")
      );
      menu.inventory.setItem(
         this.guiSlot("lobby.refresh", 48),
         this.guiItem("refresh", Material.CLOCK, "gui.refresh", "gui.refresh-lore")
      );
      menu.inventory.setItem(
         this.guiSlot("lobby.create-game", 49),
         this.guiItem("create-game", Material.EMERALD, "gui.create-game", "gui.create-game-lore")
      );

      Game ownGame = this.gameFor(menu.owner);
      menu.inventory.setItem(
         this.guiSlot("lobby.own-game", 50),
         ownGame == null
            ? this.guiItem("no-own-game", Material.GRAY_STAINED_GLASS_PANE, "gui.no-own-game", "gui.no-own-game-lore")
            : this.guiItem("cancel-own-game", Material.REDSTONE_BLOCK, "gui.cancel-own-game", "gui.cancel-own-game-lore")
      );

      menu.inventory.setItem(
         this.guiSlot("lobby.next-page", 53),
         menu.page + 1 < pageCount
            ? this.guiItem("next-page", Material.ARROW, "gui.next-page", "gui.next-page-lore")
            : this.guiItem("background", Material.GRAY_STAINED_GLASS_PANE, "gui.background-name", "gui.background-lore")
      );
   }

   private ItemStack gameItem(Game game) {
      return this.gameItem(game, "game-money", "game-shards");
   }

   private ItemStack confirmationGameItem(Game game) {
      return this.gameItem(game, "confirm-summary-money", "confirm-summary-shards");
   }

   private ItemStack gameItem(Game game, String moneyMaterial, String shardsMaterial) {
      return this.item(
         this.guiMaterial(
            game.currency() == MONEY ? moneyMaterial : shardsMaterial,
            game.currency() == MONEY ? Material.GOLD_INGOT : Material.AMETHYST_SHARD
         ),
         this.replace(this.configText("gui.game-name"), "creator", game.creatorName()),
         this.replace(this.configText("gui.game-stake"), "amount", format(game.stake()), "currency", currencyName(game.currency())),
         this.replace(
            this.configText("gui.game-prize"),
            "amount",
            format(payout(game.currency(), game.stake())),
            "currency",
            currencyName(game.currency())
         ),
         this.configText("gui.game-join")
      );
   }

   private void openCreateMenu(Player player) {
      Menu menu = new Menu(player.getUniqueId(), MenuType.CREATE);
      int size = this.guiSize("create", 27);
      menu.inventory = Bukkit.createInventory(menu, size, this.configText("gui.create-title"));
      this.fillFrame(menu.inventory);
      menu.inventory.setItem(
         this.guiSlot("create.intro", 4, size),
         this.guiItem("create-intro", Material.BOOK, "gui.create-intro-name", "gui.create-intro-lore")
      );
      menu.inventory.setItem(
         this.guiSlot("create.money", 11, size),
         this.guiItem("money-option", Material.GOLD_INGOT, "gui.money-option", "gui.money-option-lore", "gui.enter-stake")
      );
      menu.inventory.setItem(
         this.guiSlot("create.shards", 15, size),
         this.guiItem("shards-option", Material.AMETHYST_SHARD, "gui.shards-option", "gui.shards-option-lore", "gui.enter-stake")
      );
      menu.inventory.setItem(
         this.guiSlot("create.back", 22, size),
         this.guiItem("back", Material.BARRIER, "gui.back", "gui.back-lore")
      );
      player.openInventory(menu.inventory);
   }

   private void openCreateConfirmation(Player player, int currency, BigDecimal stake) {
      Menu menu = new Menu(player.getUniqueId(), MenuType.CREATE_CONFIRM);
      menu.currency = currency;
      menu.stake = stake;
      int size = this.guiSize("confirmation", 27);
      menu.inventory = Bukkit.createInventory(menu, size, this.configText("gui.create-confirm-title"));
      this.fillFrame(menu.inventory);
      menu.inventory.setItem(
         this.guiSlot("create-confirm.confirm", 11, size),
         this.guiItem("confirm-create", Material.LIME_WOOL, "gui.confirm-create", "gui.confirm-create-lore")
      );
      menu.inventory.setItem(
         this.guiSlot("create-confirm.summary", 13, size),
         this.item(
            this.guiMaterial(
               currency == MONEY ? "create-summary-money" : "create-summary-shards",
               currency == MONEY ? Material.GOLD_INGOT : Material.AMETHYST_SHARD
            ),
            this.configText("gui.create-summary-name"),
            this.replace(this.configText("gui.create-summary-stake"), "amount", format(stake), "currency", currencyName(currency)),
            this.replace(
               this.configText("gui.create-summary-prize"),
               "amount",
               format(payout(currency, stake)),
               "currency",
               currencyName(currency)
            ),
            this.configText("gui.create-summary-warning")
         )
      );
      menu.inventory.setItem(
         this.guiSlot("create-confirm.cancel", 15, size),
         this.guiItem("cancel-create", Material.RED_WOOL, "gui.cancel-create", "gui.cancel-create-lore")
      );
      player.openInventory(menu.inventory);
   }

   private void openConfirmation(Player player, Game game, MenuType type) {
      Menu menu = new Menu(player.getUniqueId(), type);
      menu.gameId = game.id();
      String title = type == MenuType.JOIN_CONFIRM ? "gui.join-title" : "gui.cancel-title";
      int size = this.guiSize("confirmation", 27);
      menu.inventory = Bukkit.createInventory(menu, size, this.configText(title));
      String confirmSlot = type == MenuType.JOIN_CONFIRM ? "join-confirm.confirm" : "cancel-confirm.confirm";
      String summarySlot = type == MenuType.JOIN_CONFIRM ? "join-confirm.summary" : "cancel-confirm.summary";
      String backSlot = type == MenuType.JOIN_CONFIRM ? "join-confirm.back" : "cancel-confirm.back";
      String confirmName = type == MenuType.JOIN_CONFIRM ? "gui.confirm-join" : "gui.confirm-cancel";
      String confirmLore = type == MenuType.JOIN_CONFIRM ? "gui.confirm-join-lore" : "gui.confirm-cancel-lore";
      String confirmMaterial = type == MenuType.JOIN_CONFIRM ? "confirm-join" : "confirm-cancel";
      String backName = "gui.go-back";
      String backLore = "gui.go-back-lore";
      menu.inventory.setItem(
         this.guiSlot(confirmSlot, 11, size),
         this.guiItem(confirmMaterial, Material.LIME_WOOL, confirmName, confirmLore)
      );
      menu.inventory.setItem(this.guiSlot(summarySlot, 13, size), this.confirmationGameItem(game));
      menu.inventory.setItem(
         this.guiSlot(backSlot, 15, size),
         this.guiItem("confirm-back", Material.RED_WOOL, backName, backLore)
      );
      player.openInventory(menu.inventory);
   }

   private void handleLobbyClick(Player player, Menu menu, int slot) {
      if (slot == this.guiSlot("lobby.previous-page", 45) && menu.page > 0) {
         this.openLobby(player, menu.page - 1);
      } else if (slot == this.guiSlot("lobby.refresh", 48)) {
         this.renderLobby(menu);
      } else if (slot == this.guiSlot("lobby.create-game", 49)) {
         this.openCreateMenu(player);
      } else if (slot == this.guiSlot("lobby.own-game", 50)) {
         Game game = this.gameFor(player.getUniqueId());
         if (game != null) {
            this.openConfirmation(player, game, MenuType.CANCEL_CONFIRM);
         }
      } else if (slot == this.guiSlot("lobby.next-page", 53)) {
         this.openLobby(player, menu.page + 1);
      } else {
         UUID gameId = menu.gameSlots.get(slot);
         Game game = gameId == null ? null : this.games.get(gameId);
         if (game == null) {
            this.renderLobby(menu);
         } else if (game.creator().equals(player.getUniqueId())) {
            this.send(player, "own-game");
         } else {
            this.openConfirmation(player, game, MenuType.JOIN_CONFIRM);
         }
      }
   }

   private void handleCreateClick(Player player, Menu menu, int slot) {
      if (slot == this.guiSlot("create.money", 11, menu.inventory.getSize())) {
         this.openStakeSignIfAvailable(player, MONEY);
      } else if (slot == this.guiSlot("create.shards", 15, menu.inventory.getSize())) {
         this.openStakeSignIfAvailable(player, SHARDS);
      } else if (slot == this.guiSlot("create.back", 22, menu.inventory.getSize())) {
         this.openLobby(player, 0);
      }
   }

   private void handleCreateConfirmation(Player player, Menu menu, int slot) {
      if (slot == this.guiSlot("create-confirm.confirm", 11, menu.inventory.getSize())) {
         this.createGame(player, menu.currency, menu.stake);
      } else if (slot == this.guiSlot("create-confirm.cancel", 15, menu.inventory.getSize())) {
         this.openCreateMenu(player);
      }
   }

   private void openStakeSignIfAvailable(Player player, int currency) {
      if (!this.isEnabled()) {
         this.send(player, "module-not-ready");
         return;
      }

      if (this.gameFor(player.getUniqueId()) != null) {
         this.send(player, "already-has-game");
         return;
      }

      this.openStakeSign(player, currency);
   }

   private void handleJoinConfirmation(Player player, Menu menu, int slot) {
      if (slot == this.guiSlot("join-confirm.confirm", 11, menu.inventory.getSize())) {
         this.joinGame(player, menu.gameId);
      } else if (slot == this.guiSlot("join-confirm.back", 15, menu.inventory.getSize())) {
         this.openLobby(player, 0);
      }
   }

   private void handleCancelConfirmation(Player player, Menu menu, int slot) {
      if (slot == this.guiSlot("cancel-confirm.confirm", 11, menu.inventory.getSize())) {
         Game game = this.games.get(menu.gameId);
         if (game == null || !game.creator().equals(player.getUniqueId())) {
            this.send(player, "game-unavailable");
            this.openLobby(player, 0);
         } else if (this.cancelGame(game, player)) {
            this.openLobby(player, 0);
         }
      } else if (slot == this.guiSlot("cancel-confirm.back", 15, menu.inventory.getSize())) {
         this.openLobby(player, 0);
      }
   }

   private void openStakeSign(Player player, int currency) {
      player.closeInventory();
      String linesPath = currency == MONEY ? "sign.money-lines" : "sign.shards-lines";
      List<String> lines = this.getConfig().getStringList(linesPath);
      this.currencies.openInputSign(
         player,
         lines,
         this.message("prefix") + this.message("sign-too-long"),
         amount -> this.reviewGame(player, currency, amount),
         () -> {
            if (player.isOnline()) {
               this.openCreateMenu(player);
            }
         }
      );
   }

   private void reviewGame(Player player, int currency, String input) {
      if (!player.isOnline()) {
         return;
      }

      if (this.gameFor(player.getUniqueId()) != null) {
         this.send(player, "already-has-game");
         this.openLobby(player, 0);
         return;
      }

      BigDecimal stake;
      try {
         stake = PaymentTransfer.parse(input, currency);
      } catch (IllegalArgumentException exception) {
         this.send(player, "invalid-stake");
         this.openCreateMenu(player);
         return;
      }

      this.openCreateConfirmation(player, currency, stake);
   }

   private void createGame(Player player, int currency, BigDecimal stake) {
      if (!player.isOnline()) {
         return;
      }

      if (!this.isEnabled()) {
         this.send(player, "module-not-ready");
         this.openCreateMenu(player);
         return;
      }

      if (this.gameFor(player.getUniqueId()) != null) {
         this.send(player, "already-has-game");
         this.openLobby(player, 0);
         return;
      }

      try {
         if (!this.currencies.reserveCoinflip(player.getUniqueId(), currency, stake)) {
            this.send(player, "insufficient-funds");
            this.openCreateMenu(player);
            return;
         }
      } catch (IOException exception) {
         this.getLogger().log(Level.SEVERE, "Could not reserve a Conflips stake for " + player.getName() + ".", exception);
         this.send(player, "save-failed");
         this.openCreateMenu(player);
         return;
      }

      Game game = new Game(UUID.randomUUID(), player.getUniqueId(), player.getName(), currency, stake);
      this.games.put(game.id(), game);
      this.broadcast(
         "broadcast-created",
         "creator",
         player.getName(),
         "amount",
         format(stake),
         "currency",
         currencyName(currency)
      );
      this.playConfiguredSoundForAllExcept("sounds.game-created", player.getUniqueId());
      this.openLobby(player, 0);
      this.refreshOpenMenus();
   }

   private void joinGame(Player player, UUID gameId) {
      Game game = this.games.get(gameId);
      if (game == null) {
         this.send(player, "game-unavailable");
         this.openLobby(player, 0);
         return;
      }
      if (game.creator().equals(player.getUniqueId())) {
         this.send(player, "own-game");
         this.openLobby(player, 0);
         return;
      }

      if (this.isChallengerAnimating(player.getUniqueId())) {
         this.send(player, "animation-in-progress");
         this.openLobby(player, 0);
         return;
      }

      if (this.animations.containsKey(game.id())) {
         this.send(player, "game-unavailable");
         this.openLobby(player, 0);
         return;
      }

      if (this.currencies.managerBalance(player.getUniqueId(), game.currency()).compareTo(game.stake()) < 0) {
         this.send(player, "insufficient-funds");
         this.openLobby(player, 0);
         return;
      }

      Player creator = this.getServer().getPlayer(game.creator());
      if (creator == null || !creator.isOnline()) {
         this.cancelGame(game, null);
         this.send(player, "game-unavailable");
         this.openLobby(player, 0);
         return;
      }

      UUID selected = ThreadLocalRandom.current().nextBoolean() ? game.creator() : player.getUniqueId();
      FlipAnimation animation = new FlipAnimation(
         game,
         player.getUniqueId(),
         player.getName(),
         this.animationSteps(),
         selected
      );
      this.animations.put(game.id(), animation);
      this.refreshOpenMenus();
      this.openAnimationMenu(creator, animation, selected);
      this.openAnimationMenu(player, animation, selected);
      this.scheduleAnimationTick(animation, this.animationStartIntervalTicks());
   }

   private void tickAnimation(FlipAnimation animation) {
      if (this.animations.get(animation.game.id()) != animation) {
         this.stopAnimation(animation, true);
         return;
      }

      Player challenger = this.getServer().getPlayer(animation.challenger);
      if (challenger == null || !challenger.isOnline() || this.games.get(animation.game.id()) != animation.game) {
         this.stopAnimation(animation, true);
         return;
      }

      animation.step++;
      boolean finished = animation.step >= animation.totalSteps;
      UUID winner = finished
         ? (ThreadLocalRandom.current().nextBoolean() ? animation.game.creator() : animation.challenger)
         : null;
      UUID selected = finished
         ? winner
         : animation.selected.equals(animation.game.creator()) ? animation.challenger : animation.game.creator();
      boolean selectionChanged = !selected.equals(animation.selected);
      animation.selected = selected;
      this.updateAnimationMenus(animation, selected);
      if (selectionChanged) {
         this.playConfiguredSoundForPlayer("sounds.animation", animation.game.creator());
         this.playConfiguredSoundForPlayer("sounds.animation", animation.challenger);
      }

      if (finished) {
         this.scheduleAnimationFinish(animation, winner);
      } else {
         long slowdownSteps = Math.max(0, animation.step - this.animationFastSteps());
         long delay = this.animationStartIntervalTicks()
            + slowdownSteps * this.animationIntervalIncreaseTicks();
         this.scheduleAnimationTick(animation, delay);
      }
   }

   private void scheduleAnimationTick(FlipAnimation animation, long delay) {
      animation.task = this.getServer().getScheduler().runTaskLater(this.suite, () -> this.tickAnimation(animation), delay);
   }

   private void scheduleAnimationFinish(FlipAnimation animation, UUID winner) {
      animation.task = this.getServer().getScheduler().runTaskLater(this.suite, () -> {
         if (this.animations.get(animation.game.id()) != animation) {
            return;
         }
         this.stopAnimation(animation, false);
         this.settleGame(animation, winner);
      }, this.animationResultHoldTicks());
   }

   private void openAnimationMenu(Player player, FlipAnimation animation, UUID selected) {
      Menu menu = new Menu(player.getUniqueId(), MenuType.ANIMATION);
      menu.gameId = animation.game.id();
      int size = this.guiSize("animation", 27);
      menu.inventory = Bukkit.createInventory(
         menu,
         size,
         this.replace(
            this.configText("gui.animation-title"),
            "creator",
            animation.game.creatorName(),
            "challenger",
            animation.challengerName
         )
      );
      this.fillFrame(menu.inventory);
      menu.inventory.setItem(
         this.guiSlot("animation.creator", 11, size),
         this.playerHead(animation.game.creator(), "gui.animation-creator-name", "gui.animation-creator-lore", animation.game.creatorName())
      );
      menu.inventory.setItem(
         this.guiSlot("animation.challenger", 15, size),
         this.playerHead(animation.challenger, "gui.animation-challenger-name", "gui.animation-challenger-lore", animation.challengerName)
      );
      menu.inventory.setItem(this.guiSlot("animation.selector", 13, size), this.animationSelectionHead(animation, selected));
      player.openInventory(menu.inventory);
   }

   private void updateAnimationMenus(FlipAnimation animation, UUID selected) {
      for (Player player : this.getServer().getOnlinePlayers()) {
         Inventory inventory = player.getOpenInventory().getTopInventory();
         if (inventory.getHolder() instanceof Menu menu
            && menu.type == MenuType.ANIMATION
            && animation.game.id().equals(menu.gameId)) {
            inventory.setItem(
               this.guiSlot("animation.selector", 13, inventory.getSize()),
               this.animationSelectionHead(animation, selected)
            );
         }
      }
   }

   private ItemStack animationSelectionHead(FlipAnimation animation, UUID selected) {
      boolean creatorSelected = selected.equals(animation.game.creator());
      String playerName = creatorSelected ? animation.game.creatorName() : animation.challengerName;
      return this.playerHead(
         selected,
         "gui.animation-selected-name",
         "gui.animation-selected-lore",
         playerName
      );
   }

   private ItemStack playerHead(UUID playerId, String namePath, String lorePath, String playerName) {
      ItemStack head = this.item(
         Material.PLAYER_HEAD,
         this.replace(this.configText(namePath), "player", playerName),
         this.replace(this.configText(lorePath), "player", playerName)
      );
      ItemMeta meta = head.getItemMeta();
      if (!(meta instanceof SkullMeta skullMeta)) {
         throw new IllegalStateException("Could not create a player head for the Coinflip animation.");
      }
      skullMeta.setOwningPlayer(this.getServer().getOfflinePlayer(playerId));
      head.setItemMeta(skullMeta);
      return head;
   }

   private void settleGame(FlipAnimation animation, UUID winner) {
      Game game = animation.game;
      Player challenger = this.getServer().getPlayer(animation.challenger);
      if (this.games.get(game.id()) != game || challenger == null || !challenger.isOnline()) {
         this.refreshOpenMenus();
         return;
      }

      BigDecimal prize = payout(game.currency(), game.stake());
      try {
         if (!this.currencies.settleCoinflip(
            game.creator(),
            animation.challenger,
            game.currency(),
            game.stake(),
            winner,
            prize
         )) {
            this.send(challenger, "insufficient-funds");
            Player creator = this.getServer().getPlayer(game.creator());
            if (creator != null) {
               this.send(creator, "challenge-failed");
               if (creator.isOnline()) {
                  this.openLobby(creator, 0);
               }
            }
            this.openLobby(challenger, 0);
            this.refreshOpenMenus();
            return;
         }
      } catch (IOException exception) {
         this.getLogger().log(Level.SEVERE, "Could not settle Conflips game " + game.id() + ".", exception);
         this.send(challenger, "save-failed");
         Player creator = this.getServer().getPlayer(game.creator());
         if (creator != null) {
            this.send(creator, "save-failed");
            if (creator.isOnline()) {
               this.openLobby(creator, 0);
            }
         }
         this.openLobby(challenger, 0);
         this.refreshOpenMenus();
         return;
      }

      this.games.remove(game.id());
      Player creator = this.getServer().getPlayer(game.creator());
      String winnerName = winner.equals(game.creator()) ? game.creatorName() : animation.challengerName;
      String loserName = winner.equals(game.creator()) ? animation.challengerName : game.creatorName();
      this.broadcast(
         "broadcast-finished",
         "winner",
         winnerName,
         "loser",
         loserName,
         "amount",
         format(prize),
         "currency",
         currencyName(game.currency())
      );
      this.playConfiguredSoundForAllExcept("sounds.game-finished", game.creator(), animation.challenger);
      this.playConfiguredSoundForPlayer("sounds.winner", winner);
      this.playConfiguredSoundForPlayer("sounds.loser", winner.equals(game.creator()) ? animation.challenger : game.creator());
      this.openLobby(challenger, 0);
      if (creator != null && creator.isOnline()) {
         this.openLobby(creator, 0);
      }
      this.refreshOpenMenus();
   }

   private void stopAnimation(FlipAnimation animation, boolean returnPlayersToLobby) {
      this.animations.remove(animation.game.id(), animation);
      if (animation.task != null) {
         animation.task.cancel();
      }

      if (returnPlayersToLobby) {
         for (Player player : this.getServer().getOnlinePlayers()) {
            Inventory inventory = player.getOpenInventory().getTopInventory();
            if (inventory.getHolder() instanceof Menu menu
               && menu.type == MenuType.ANIMATION
               && animation.game.id().equals(menu.gameId)) {
               this.openLobby(player, 0);
            }
         }
      }
   }

   private boolean isChallengerAnimating(UUID playerId) {
      for (FlipAnimation animation : this.animations.values()) {
         if (animation.challenger.equals(playerId)) {
            return true;
         }
      }
      return false;
   }

   private boolean cancelGame(Game game, Player messagePlayer) {
      if (this.games.get(game.id()) != game) {
         return false;
      }

      FlipAnimation animation = this.animations.get(game.id());
      if (animation != null) {
         this.stopAnimation(animation, true);
      }

      try {
         this.currencies.adjustManagerBalance(game.creator(), game.currency(), "ADD", game.stake());
      } catch (IOException exception) {
         this.getLogger().log(Level.SEVERE, "Could not refund Conflips stake for " + game.creatorName() + ".", exception);
         if (messagePlayer != null) {
            this.send(messagePlayer, "save-failed");
         }
         this.refreshOpenMenus();
         return false;
      }

      this.games.remove(game.id());
      if (messagePlayer != null) {
         this.send(
            messagePlayer,
            "game-cancelled",
            "amount",
            format(game.stake()),
            "currency",
            currencyName(game.currency())
         );
      }
      this.refreshOpenMenus();
      return true;
   }

   private Game gameFor(UUID playerId) {
      for (Game game : this.games.values()) {
         if (game.creator().equals(playerId)) {
            return game;
         }
      }
      return null;
   }

   private void refreshOpenMenus() {
      for (Player player : this.getServer().getOnlinePlayers()) {
         Inventory top = player.getOpenInventory().getTopInventory();
         if (top.getHolder() instanceof Menu menu
            && menu.type == MenuType.LOBBY
            && menu.owner.equals(player.getUniqueId())) {
            this.renderLobby(menu);
         }
      }
   }

   private ItemStack item(Material material, String name, String... lore) {
      ItemStack item = new ItemStack(material);
      ItemMeta meta = item.getItemMeta();
      meta.setDisplayName(color(name));
      if (lore.length > 0) {
         meta.setLore(java.util.Arrays.stream(lore).map(Conflips::color).toList());
      }
      item.setItemMeta(meta);
      return item;
   }

   private ItemStack guiItem(String materialKey, Material fallback, String nameKey, String... loreKeys) {
      String[] lore = java.util.Arrays.stream(loreKeys).map(this::configText).toArray(String[]::new);
      return this.item(this.guiMaterial(materialKey, fallback), this.configText(nameKey), lore);
   }

   private Material guiMaterial(String key, Material fallback) {
      String configured = this.getConfig().getString("gui.materials." + key, fallback.name());
      Material material = Material.matchMaterial(configured);
      if (material == null || material.isAir()) {
         this.getLogger().warning("Invalid Coinflip GUI material '" + configured + "' at gui.materials." + key + "; using " + fallback + ".");
         return fallback;
      }
      return material;
   }

   private int guiSlot(String key, int fallback) {
      return this.guiSlot(key, fallback, 54);
   }

   private int guiSlot(String key, int fallback, int inventorySize) {
      int slot = this.getConfig().getInt("gui.slots." + key, fallback);
      if (slot < 0 || slot >= inventorySize) {
         this.getLogger().warning(
            "Invalid Coinflip GUI slot " + slot + " at gui.slots." + key + "; using " + fallback + "."
         );
         return fallback;
      }
      return slot;
   }

   private int guiSize(String key, int fallback) {
      int size = this.getConfig().getInt("gui.sizes." + key, fallback);
      if (size < 27 || size > 54 || size % 9 != 0) {
         this.getLogger().warning("Invalid Coinflip GUI size " + size + " at gui.sizes." + key + "; using " + fallback + ".");
         return fallback;
      }
      return size;
   }

   private int pageSize() {
      int pageSize = this.getConfig().getInt("gui.page-size", MAX_PAGE_SIZE);
      int maxPageSize = MAX_PAGE_SIZE - this.gameStart();
      if (pageSize < 1 || pageSize > maxPageSize) {
         this.getLogger().warning("Invalid Coinflip GUI page size " + pageSize + "; using " + maxPageSize + ".");
         return maxPageSize;
      }
      return pageSize;
   }

   private int gameStart() {
      int gameStart = this.getConfig().getInt("gui.slots.lobby.game-start", 0);
      if (gameStart < 0 || gameStart >= MAX_PAGE_SIZE) {
         this.getLogger().warning("Invalid Coinflip game list start slot " + gameStart + "; using 0.");
         return 0;
      }
      return gameStart;
   }

   private void fillFrame(Inventory inventory) {
      ItemStack pane = this.guiItem("background", Material.GRAY_STAINED_GLASS_PANE, "gui.background-name", "gui.background-lore");
      for (int slot = 0; slot < inventory.getSize(); slot++) {
         int row = slot / 9;
         int column = slot % 9;
         if (row == 0 || slot >= inventory.getSize() - 9 || column == 0 || column == 8) {
            inventory.setItem(slot, pane);
         }
      }
   }

   private String configText(String path) {
      String value = this.getConfig().getString(path);
      if (value == null) {
         throw new IllegalStateException("Missing Conflips configuration value: " + path);
      }
      return color(value);
   }

   private int animationSteps() {
      int steps = this.getConfig().getInt("animation.steps", 18);
      if (steps < 2 || steps > 200) {
         throw new IllegalStateException("Coinflip animation.steps must be between 2 and 200.");
      }
      return steps;
   }

   private int animationFastSteps() {
      int fastSteps = this.getConfig().getInt("animation.fast-steps", 8);
      if (fastSteps < 0 || fastSteps >= this.animationSteps()) {
         throw new IllegalStateException("Coinflip animation.fast-steps must be between 0 and animation.steps - 1.");
      }
      return fastSteps;
   }

   private long animationStartIntervalTicks() {
      long interval = this.getConfig().getLong("animation.start-interval-ticks", 2L);
      if (interval < 1L || interval > 100L) {
         throw new IllegalStateException("Coinflip animation.start-interval-ticks must be between 1 and 100.");
      }
      return interval;
   }

   private long animationIntervalIncreaseTicks() {
      long interval = this.getConfig().getLong("animation.interval-increase-ticks", 1L);
      if (interval < 0L || interval > 100L) {
         throw new IllegalStateException("Coinflip animation.interval-increase-ticks must be between 0 and 100.");
      }
      return interval;
   }

   private long animationResultHoldTicks() {
      long delay = this.getConfig().getLong("animation.result-hold-ticks", 20L);
      if (delay < 0L || delay > 200L) {
         throw new IllegalStateException("Coinflip animation.result-hold-ticks must be between 0 and 200.");
      }
      return delay;
   }

   private void validateSignLines(String path) {
      if (this.getConfig().getStringList(path).size() != 4) {
         throw new IllegalStateException("Coinflip " + path + " must contain exactly four sign lines.");
      }
   }

   private String message(String key) {
      String value = this.getConfig().getString("messages." + key);
      if (value == null) {
         throw new IllegalStateException("Missing Conflips message: " + key);
      }
      return color(value);
   }

   private void send(Player player, String key, String... replacements) {
      player.sendMessage(this.formattedMessage(key, replacements));
   }

   private void broadcast(String key, String... replacements) {
      this.getServer().broadcastMessage(this.formattedMessage(key, replacements));
   }

   private String formattedMessage(String key, String... replacements) {
      String value = this.message(key);
      for (int index = 0; index + 1 < replacements.length; index += 2) {
         value = value.replace("{" + replacements[index] + "}", replacements[index + 1]);
      }
      return this.message("prefix") + value;
   }

   private void playConfiguredSound(String path) {
      this.playConfiguredSound(path, new ArrayList<>(this.getServer().getOnlinePlayers()));
   }

   private void playConfiguredSoundForAllExcept(String path, UUID... excludedPlayerIds) {
      List<Player> recipients = new ArrayList<>();
      for (Player player : this.getServer().getOnlinePlayers()) {
         boolean excluded = false;
         for (UUID excludedPlayerId : excludedPlayerIds) {
            if (player.getUniqueId().equals(excludedPlayerId)) {
               excluded = true;
               break;
            }
         }
         if (!excluded) {
            recipients.add(player);
         }
      }
      this.playConfiguredSound(path, recipients);
   }

   private void playConfiguredSoundForPlayer(String path, UUID playerId) {
      Player player = this.getServer().getPlayer(playerId);
      if (player != null && player.isOnline()) {
         this.playConfiguredSound(path, List.of(player));
      }
   }

   private void playConfiguredSound(String path, List<Player> recipients) {
      String sound = this.getConfig().getString(path + ".name", "entity.experience_orb.pickup");
      if (sound.isBlank()) {
         return;
      }

      float volume = (float)this.getConfig().getDouble(path + ".volume", 1.0);
      float pitch = (float)this.getConfig().getDouble(path + ".pitch", 1.0);
      if (!Float.isFinite(volume) || volume < 0.0F || !Float.isFinite(pitch) || pitch <= 0.0F) {
         this.getLogger().warning("Invalid Coinflip sound volume or pitch at " + path + ".");
         return;
      }

      for (Player player : recipients) {
         try {
            player.playSound(player.getLocation(), sound, volume, pitch);
         } catch (RuntimeException exception) {
            this.getLogger().warning("Could not play Coinflip sound '" + sound + "': " + exception.getMessage());
            return;
         }
      }
   }

   private String replace(String value, String... replacements) {
      String result = value;
      for (int index = 0; index + 1 < replacements.length; index += 2) {
         result = result.replace("{" + replacements[index] + "}", replacements[index + 1]);
      }
      return result;
   }

   private BigDecimal payout(int currency, BigDecimal stake) {
      int scale = currency == MONEY ? 2 : 0;
      return stake.multiply(TWO).multiply(this.payoutRate()).setScale(scale, RoundingMode.DOWN).stripTrailingZeros();
   }

   private static String format(BigDecimal amount) {
      return CompactAmount.format(amount).toUpperCase(Locale.ROOT);
   }

   private BigDecimal payoutRate() {
      BigDecimal rate = new BigDecimal(this.getConfig().getString("game.payout-rate", "0.90"));
      if (rate.signum() <= 0 || rate.compareTo(BigDecimal.ONE) > 0) {
         throw new IllegalStateException("Coinflip game.payout-rate must be greater than 0 and no more than 1.");
      }
      return rate;
   }

   private String currencyName(int currency) {
      return this.configText(currency == MONEY ? "currency-names.money" : "currency-names.shards");
   }

   private int currencyFromArgument(String argument) {
      if (argument.equalsIgnoreCase("money")) {
         return MONEY;
      }
      if (argument.equalsIgnoreCase("shard") || argument.equalsIgnoreCase("shards")) {
         return SHARDS;
      }
      return -1;
   }

   private List<String> matchingSuggestions(List<String> suggestions, String input) {
      return suggestions.stream()
         .filter(suggestion -> suggestion.toLowerCase(Locale.ROOT).startsWith(input))
         .toList();
   }

   private static String color(String text) {
      return ChatColor.translateAlternateColorCodes('&', text);
   }

   private enum MenuType {
      LOBBY,
      CREATE,
      CREATE_CONFIRM,
      JOIN_CONFIRM,
      CANCEL_CONFIRM,
      ANIMATION
   }

   private record Game(UUID id, UUID creator, String creatorName, int currency, BigDecimal stake) {}

   private static final class FlipAnimation {
      private final Game game;
      private final UUID challenger;
      private final String challengerName;
      private final int totalSteps;
      private UUID selected;
      private int step;
      private BukkitTask task;

      private FlipAnimation(Game game, UUID challenger, String challengerName, int totalSteps, UUID selected) {
         this.game = game;
         this.challenger = challenger;
         this.challengerName = challengerName;
         this.totalSteps = totalSteps;
         this.selected = selected;
      }
   }

   private static final class Menu implements InventoryHolder {
      private final UUID owner;
      private final MenuType type;
      private final Map<Integer, UUID> gameSlots = new LinkedHashMap<>();
      private int page;
      private UUID gameId;
      private int currency;
      private BigDecimal stake;
      private Inventory inventory;

      private Menu(UUID owner, MenuType type) {
         this.owner = owner;
         this.type = type;
      }

      @Override
      public Inventory getInventory() {
         return this.inventory;
      }
   }
}
