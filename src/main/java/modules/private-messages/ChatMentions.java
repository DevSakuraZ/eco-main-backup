import io.papermc.paper.chat.ChatRenderer;
import io.papermc.paper.event.player.AsyncChatEvent;
import com.destroystokyo.paper.event.server.AsyncTabCompleteEvent;
import com.destroystokyo.paper.event.brigadier.AsyncPlayerSendSuggestionsEvent;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.IllegalFormatException;
import java.util.regex.Pattern;
import java.util.logging.Level;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.TextComponent;
import org.bukkit.event.Event;
import org.bukkit.event.EventException;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.Sound;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.Plugin;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.Bukkit;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;

final class ChatMentions implements Listener, CommandExecutor {
   private static final Pattern MENTION_TOKEN = Pattern.compile("(?<![A-Za-z0-9_])@[A-Za-z0-9_]{1,16}(?![A-Za-z0-9_])");
   private static final Pattern MENTION_COMPLETION = Pattern.compile("(?<![A-Za-z0-9_])@([A-Za-z0-9_]{0,16})$");
   private static final Pattern ENDER_CHEST_TOKEN = Pattern.compile("(?i)(?<![A-Za-z0-9_])\\[ec\\](?![A-Za-z0-9_])");
   private static final Pattern HELD_ITEM_TOKEN = Pattern.compile("(?i)(?<![A-Za-z0-9_])\\[item\\](?![A-Za-z0-9_])");
   private static final TextColor ENDER_CHEST_COLOR = TextColor.color(0x55FFFF);
   private final SakuraZSuite suite;
   private final ConcurrentMap<UUID, String> onlinePlayers = new ConcurrentHashMap<>();
   private boolean essentialsChat;

   ChatMentions(SakuraZSuite suite) {
      this.suite = suite;
   }

   void register() {
      for (Player player : this.suite.getServer().getOnlinePlayers()) {
         this.onlinePlayers.put(player.getUniqueId(), player.getName());
      }
      this.suite.getServer().getPluginManager().registerEvents(this, this.suite);
      if (this.suite.getCommand("ecpreview") != null) {
         this.suite.getCommand("ecpreview").setExecutor(this);
      }
      if (this.suite.getCommand("itempreview") != null) {
         this.suite.getCommand("itempreview").setExecutor(this);
      }

      Plugin essentials = this.suite.getServer().getPluginManager().getPlugin("Essentials");
      Plugin essentialsChat = this.suite.getServer().getPluginManager().getPlugin("EssentialsChat");
      if (essentials == null || !essentials.isEnabled() || essentialsChat == null || !essentialsChat.isEnabled()) {
         return;
      }

      try {
         this.essentialsChat = true;
         ClassLoader classLoader = essentials.getClass().getClassLoader();
         Class<? extends Event> globalChatEvent = Class.forName("net.essentialsx.api.v2.events.chat.GlobalChatEvent", true, classLoader)
            .asSubclass(Event.class);
         Class<? extends Event> localChatEvent = Class.forName("net.essentialsx.api.v2.events.chat.LocalChatEvent", true, classLoader)
            .asSubclass(Event.class);
         Method getPlayer = globalChatEvent.getMethod("getPlayer");
         Method getMessage = globalChatEvent.getMethod("getMessage");
         Method getFormat = globalChatEvent.getMethod("getFormat");
         Method getRecipients = globalChatEvent.getMethod("getRecipients");
         Method setCancelled = globalChatEvent.getMethod("setCancelled", boolean.class);
         EventExecutor executor = (listener, event) ->
            this.onEssentialsChat(event, getPlayer, getMessage, getFormat, getRecipients, setCancelled);
         this.suite.getServer().getPluginManager().registerEvent(
            globalChatEvent, this, EventPriority.HIGHEST, executor, this.suite, true
         );
         this.suite.getServer().getPluginManager().registerEvent(
            localChatEvent, this, EventPriority.HIGHEST, executor, this.suite, true
         );
      } catch (ReflectiveOperationException | LinkageError exception) {
         this.essentialsChat = false;
         this.suite.getLogger().log(Level.WARNING, "Could not enable EssentialsChat mention highlighting; using the Paper chat renderer.", exception);
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void onChat(AsyncChatEvent event) {
      if (this.essentialsChat) {
         return;
      }

      String plainMessage = PlainTextComponentSerializer.plainText().serialize(event.message());
      Set<UUID> mentionedRecipients = new HashSet<>();
      for (Audience viewer : event.viewers()) {
         if (viewer instanceof Player recipient && containsMention(plainMessage, recipient.getName())) {
            mentionedRecipients.add(recipient.getUniqueId());
         }
      }
      this.playMentionSound(mentionedRecipients);

      ChatRenderer originalRenderer = event.renderer();
      event.renderer((source, sourceDisplayName, message, viewer) -> {
         Component renderedMessage = message;
         if (viewer instanceof Player recipient) {
            Pattern mention = Pattern.compile(
               "(?i)(?<![A-Za-z0-9_])@" + Pattern.quote(recipient.getName()) + "(?![A-Za-z0-9_])"
            );
            renderedMessage = message.replaceText(
               TextReplacementConfig.builder()
                  .match(mention)
                  .replacement((match, builder) -> Component.text(match.group(), NamedTextColor.YELLOW))
                  .build()
            );
         }
         renderedMessage = addEnderChestPreview(renderedMessage, source);
         renderedMessage = addHeldItemPreview(renderedMessage, source);

         return originalRenderer.render(source, sourceDisplayName, renderedMessage, viewer);
      });
   }

   @Override
   public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
      if (!(sender instanceof Player viewer)) {
         sender.sendMessage("This command is available in-game.");
         return true;
      }
      if (args.length != 1) {
         return true;
      }

      Player owner;
      try {
         owner = this.suite.getServer().getPlayer(UUID.fromString(args[0]));
      } catch (IllegalArgumentException exception) {
         owner = this.suite.getServer().getPlayer(args[0]);
      }
      if (owner == null || !owner.isOnline()) {
         viewer.sendMessage(CurrencyMessages.colors("&cThat player is offline."));
         return true;
      }

      if (command.getName().equalsIgnoreCase("itempreview")) {
          ItemStack held = owner.getInventory().getItemInMainHand();
          if (held.getType().isAir()) {
             viewer.sendMessage(CurrencyMessages.colors("&cThat player is not holding an item."));
             return true;
          }
          HeldItemPreviewHolder holder = new HeldItemPreviewHolder(owner.getUniqueId(), owner.getName());
          Inventory inventory = Bukkit.createInventory(holder, 27, Component.text(owner.getName() + "'s Held Item", ENDER_CHEST_COLOR));
          inventory.setItem(13, held.clone());
          holder.inventory = inventory;
          viewer.openInventory(inventory);
          return true;
      }

      try {
         ItemStack[] contents = this.suite.currencies().managerEnderChestContents(owner);
         PreviewHolder holder = new PreviewHolder(owner.getUniqueId(), owner.getName());
         Inventory inventory = Bukkit.createInventory(holder, 54, Component.text(owner.getName() + "'s Ender Chest", ENDER_CHEST_COLOR));
         for (int slot = 0; slot < contents.length && slot < inventory.getSize(); slot++) {
            ItemStack item = contents[slot];
            inventory.setItem(slot, item == null ? null : item.clone());
         }
         holder.inventory = inventory;
         viewer.openInventory(inventory);
      } catch (RuntimeException exception) {
         this.suite.getLogger().log(Level.WARNING, "Could not open read-only Ender Chest preview.", exception);
         viewer.sendMessage(CurrencyMessages.colors("&cCould not open the Ender Chest preview."));
      }
      return true;
   }

   @EventHandler
   public void onPlayerJoin(PlayerJoinEvent event) {
      Player player = event.getPlayer();
      this.onlinePlayers.put(player.getUniqueId(), player.getName());
   }

   @EventHandler
   public void onPlayerQuit(PlayerQuitEvent event) {
      this.onlinePlayers.remove(event.getPlayer().getUniqueId());
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void onTabComplete(AsyncTabCompleteEvent event) {
      if (event.isCommand() || !(event.getSender() instanceof Player)) {
         return;
      }

      java.util.regex.Matcher matcher = MENTION_COMPLETION.matcher(event.getBuffer());
      if (!matcher.find()) {
         return;
      }

      String prefix = matcher.group(1);
      List<AsyncTabCompleteEvent.Completion> completions = this.onlinePlayers.values()
         .stream()
         .filter(name -> name.regionMatches(true, 0, prefix, 0, prefix.length()))
         .sorted(String.CASE_INSENSITIVE_ORDER)
         .map(name -> AsyncTabCompleteEvent.Completion.completion("@" + name))
         .toList();
      event.completions(completions);
      event.setHandled(true);
   }

   @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
   public void onChatSuggestions(AsyncPlayerSendSuggestionsEvent event) {
      String buffer = event.getBuffer();
      int at = buffer.lastIndexOf('@');
      if (at < 0) {
         return;
      }

      String prefix = buffer.substring(at + 1);
      if (!prefix.matches("[A-Za-z0-9_]*") || prefix.length() > 16) {
         return;
      }

      SuggestionsBuilder builder = new SuggestionsBuilder(buffer, at);
      for (String name : this.onlinePlayers.values()) {
         if (name.regionMatches(true, 0, prefix, 0, prefix.length())) {
            builder.suggest("@" + name);
         }
      }
      event.setSuggestions(builder.build());
   }

   private void onEssentialsChat(
      Event event, Method getPlayer, Method getMessage, Method getFormat, Method getRecipients, Method setCancelled
   ) throws EventException {
      Player source;
      String message;
      String format;
      Set<?> eventRecipients;
      try {
         source = (Player)getPlayer.invoke(event);
         message = (String)getMessage.invoke(event);
         format = (String)getFormat.invoke(event);
         eventRecipients = (Set<?>)getRecipients.invoke(event);
      } catch (IllegalAccessException | InvocationTargetException exception) {
         throw new EventException(exception);
      }

      if (message == null || format == null
         || (!MENTION_TOKEN.matcher(message).find()
            && !ENDER_CHEST_TOKEN.matcher(message).find()
            && !HELD_ITEM_TOKEN.matcher(message).find())
         || eventRecipients == null) {
         return;
      }

      List<Player> recipients = new ArrayList<>();
      Set<UUID> mentionedRecipients = new HashSet<>();
      for (Object eventRecipient : eventRecipients) {
         if (eventRecipient instanceof Player recipient) {
            recipients.add(recipient);
            if (containsMention(message, recipient.getName())) {
               mentionedRecipients.add(recipient.getUniqueId());
            }
         }
      }

      boolean hasEnderChestPreview = ENDER_CHEST_TOKEN.matcher(message).find();
      boolean hasHeldItemPreview = HELD_ITEM_TOKEN.matcher(message).find();
      if (mentionedRecipients.isEmpty() && !hasEnderChestPreview && !hasHeldItemPreview) {
         return;
      }

      String rendered;
      try {
         rendered = String.format(Locale.ROOT, format, source.getDisplayName(), message);
      } catch (IllegalFormatException exception) {
         this.suite.getLogger().log(Level.WARNING, "Could not format an EssentialsChat message with a mention.", exception);
         return;
      }

      try {
         setCancelled.invoke(event, true);
      } catch (IllegalAccessException | InvocationTargetException exception) {
         throw new EventException(exception);
      }

      String formattedMessage = rendered;
      this.suite.getServer().getScheduler().runTask(this.suite, () -> {
         Component component = LegacyComponentSerializer.legacySection().deserialize(CurrencyMessages.colors(formattedMessage));
         component = addEnderChestPreview(component, source);
         component = addHeldItemPreview(component, source);
         for (Player recipient : recipients) {
            if (recipient.isOnline()) {
               Component recipientMessage = mentionedRecipients.contains(recipient.getUniqueId())
                  ? highlightMention(component, recipient.getName())
                  : component;
               recipient.sendMessage(recipientMessage);
               if (mentionedRecipients.contains(recipient.getUniqueId())) {
                  playMentionSound(recipient);
               }
            }
         }
      });
   }

   private void playMentionSound(Set<UUID> recipients) {
      if (recipients.isEmpty()) {
         return;
      }

      this.suite.getServer().getScheduler().runTask(this.suite, () -> {
         for (UUID recipientId : recipients) {
            Player recipient = this.suite.getServer().getPlayer(recipientId);
            if (recipient != null && recipient.isOnline()) {
               playMentionSound(recipient);
            }
         }
      });
   }

   private static void playMentionSound(Player recipient) {
      recipient.playSound(recipient.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0F, 1.0F);
   }

   private static Component addEnderChestPreview(Component message, Player owner) {
      if (owner == null) {
         return message;
      }
      return message.replaceText(
         TextReplacementConfig.builder()
            .match(ENDER_CHEST_TOKEN)
            .replacement((match, builder) ->
               Component.text("[ec]", ENDER_CHEST_COLOR)
                  .clickEvent(ClickEvent.runCommand("/ecpreview " + owner.getName()))
                  .hoverEvent(net.kyori.adventure.text.event.HoverEvent.showText(
                     Component.text("View " + owner.getName() + "'s Ender Chest", ENDER_CHEST_COLOR)
                  ))
            )
            .build()
      );
   }

   private static Component addHeldItemPreview(Component message, Player owner) {
      if (owner == null) {
         return message;
      }
      ItemStack held = owner.getInventory().getItemInMainHand();
      if (held.getType().isAir()) {
         return message;
      }
      return message.replaceText(
         TextReplacementConfig.builder()
            .match(HELD_ITEM_TOKEN)
            .replacement((match, builder) ->
               Component.text("[item]", ENDER_CHEST_COLOR)
                  .clickEvent(ClickEvent.runCommand("/itempreview " + owner.getName()))
                  .hoverEvent(net.kyori.adventure.text.event.HoverEvent.showText(
                     Component.text("View " + owner.getName() + "'s held item", ENDER_CHEST_COLOR)
                  ))
            )
            .build()
      );
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onPreviewClick(InventoryClickEvent event) {
      if (event.getView().getTopInventory().getHolder() instanceof PreviewHolder) {
         event.setCancelled(true);
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onPreviewDrag(InventoryDragEvent event) {
      if (event.getView().getTopInventory().getHolder() instanceof PreviewHolder) {
         event.setCancelled(true);
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onHeldItemPreviewClick(InventoryClickEvent event) {
      if (event.getView().getTopInventory().getHolder() instanceof HeldItemPreviewHolder) {
         event.setCancelled(true);
      }
   }

   @EventHandler(priority = EventPriority.HIGHEST)
   public void onHeldItemPreviewDrag(InventoryDragEvent event) {
      if (event.getView().getTopInventory().getHolder() instanceof HeldItemPreviewHolder) {
         event.setCancelled(true);
      }
   }

   private static boolean containsMention(String message, String playerName) {
      Pattern mention = mentionPattern(playerName);
      return mention.matcher(message).find();
   }

   private static Component highlightMention(Component message, String playerName) {
      return message.replaceText(
         TextReplacementConfig.builder()
            .match(mentionPattern(playerName))
            .replacement((match, builder) -> Component.text(match.group(), NamedTextColor.YELLOW))
            .build()
      );
   }

   private static Pattern mentionPattern(String playerName) {
      return Pattern.compile("(?i)(?<![A-Za-z0-9_])@" + Pattern.quote(playerName) + "(?![A-Za-z0-9_])");
   }

   private static final class PreviewHolder implements InventoryHolder {
      private final UUID ownerId;
      private final String ownerName;
      private Inventory inventory;

      PreviewHolder(UUID ownerId, String ownerName) {
         this.ownerId = ownerId;
         this.ownerName = ownerName;
      }

      UUID ownerId() {
         return this.ownerId;
      }

      String ownerName() {
         return this.ownerName;
      }

      @Override
      public Inventory getInventory() {
         return this.inventory;
      }
   }

   private static final class HeldItemPreviewHolder implements InventoryHolder {
      private final UUID ownerId;
      private final String ownerName;
      private Inventory inventory;

      HeldItemPreviewHolder(UUID ownerId, String ownerName) {
         this.ownerId = ownerId;
         this.ownerName = ownerName;
      }

      @Override
      public Inventory getInventory() {
         return this.inventory;
      }
   }
}
