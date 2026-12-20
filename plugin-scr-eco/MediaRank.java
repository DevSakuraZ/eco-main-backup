import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

final class MediaRank implements CommandExecutor, Listener {
   private final IceCurrencies plugin;

   MediaRank(IceCurrencies var1) {
      this.plugin = var1;
   }

   public boolean onCommand(CommandSender var1, Command var2, String var3, String[] var4) {
      if (var2.getName().equalsIgnoreCase("live")) {
         return this.announceLive(var1, var4);
      }

      if (var1 instanceof Player var5) {
         MediaRank.Menu var6 = new MediaRank.Menu();
         String var7 = this.color(this.plugin.getConfig().getString("media.menu-title", "&#AAAAAAMedia Rank"));
         var6.inventory = Bukkit.createInventory(var6, 27, var7);

         Material var8;
         try {
            var8 = Material.valueOf(this.plugin.getConfig().getString("media.material", "PINK_DYE").toUpperCase(Locale.ROOT));
         } catch (IllegalArgumentException var13) {
            this.plugin.getLogger().severe("Invalid media.material in config.yml; expected a Bukkit material name.");
            var5.sendMessage(
               this.color(
                  this.plugin.getConfig().getString("media.messages.invalid-menu", "&cMedia Rank menu is misconfigured. Please contact an administrator.")
               )
            );
            return true;
         }

         if (!var8.isItem()) {
            this.plugin.getLogger().severe("Invalid media.material in config.yml; expected an item material.");
            var5.sendMessage(
               this.color(
                  this.plugin.getConfig().getString("media.messages.invalid-menu", "&cMedia Rank menu is misconfigured. Please contact an administrator.")
               )
            );
            return true;
         } else {
            int var9 = this.plugin.getConfig().getInt("media.slot", 13);
            if (var9 >= 0 && var9 < var6.inventory.getSize()) {
               ItemStack var10 = new ItemStack(var8);
               ItemMeta var11 = var10.getItemMeta();
               var11.setDisplayName(this.color(this.plugin.getConfig().getString("media.title", "&#FF55FFMedia Rank")));
               List var12 = this.plugin.getConfig().getStringList("media.lore");
               var11.setLore(SuiteText.formatLore(var12, this::color));
               var10.setItemMeta(var11);
               var6.inventory.setItem(var9, var10);
               var5.openInventory(var6.inventory);
               return true;
            } else {
               this.plugin.getLogger().severe("Invalid media.slot in config.yml; expected a slot from 0 to 26.");
               var5.sendMessage(
                  this.color(
                     this.plugin.getConfig().getString("media.messages.invalid-menu", "&cMedia Rank menu is misconfigured. Please contact an administrator.")
                  )
               );
               return true;
            }
         }
      } else {
         var1.sendMessage(this.color(this.plugin.getConfig().getString("media.messages.player-only", "&cOnly players can use /media.")));
         return true;
      }
   }

   private boolean announceLive(CommandSender sender, String[] args) {
      if (!(sender instanceof Player player)) {
         sender.sendMessage(this.color(this.plugin.getConfig().getString("media.messages.live.player-only", "&cOnly players can use /live.")));
         return true;
      }

      if (args.length != 0) {
         player.sendMessage(this.color(this.plugin.getConfig().getString("media.messages.live.usage", "&eUsage: /live")));
         return true;
      }

      String link = this.playerLiveLink(player);
      URI liveUri = this.validLiveUri(link);
      if (liveUri == null) {
         String key = link == null ? "player-link-missing" : "invalid-link";
         if (link != null) {
            this.plugin.getLogger().warning("Invalid live link configured for Media player '" + player.getName() + "'.");
         }
         player.sendMessage(
            this.color(this.plugin.getConfig().getString("media.messages.live." + key, "&cYour live link is not configured correctly."))
         );
         return true;
      }

      String soundName = this.plugin.getConfig().getString("media.live.sound", "minecraft:block.note_block.harp");
      NamespacedKey soundKey;
      try {
         soundKey = NamespacedKey.fromString(soundName.toLowerCase(Locale.ROOT));
      } catch (IllegalArgumentException exception) {
         soundKey = null;
      }

      Sound sound = soundKey == null ? null : Registry.SOUNDS.get(soundKey);
      if (sound == null) {
         this.plugin.getLogger().severe("Invalid media.live.sound in Modules/Media/config.yml: " + soundName);
         player.sendMessage(
            this.color(this.plugin.getConfig().getString("media.messages.live.invalid-sound", "&cThe live announcement sound is misconfigured."))
         );
         return true;
      }

      double configuredVolume = this.plugin.getConfig().getDouble("media.live.volume", 1.0);
      double configuredPitch = this.plugin.getConfig().getDouble("media.live.pitch", 1.0);
      if (!Double.isFinite(configuredVolume) || configuredVolume < 0.0 || configuredVolume > 16.0
         || !Double.isFinite(configuredPitch) || configuredPitch < 0.0 || configuredPitch > 2.0) {
         this.plugin.getLogger().severe("Invalid media.live volume or pitch in Modules/Media/config.yml.");
         player.sendMessage(
            this.color(this.plugin.getConfig().getString("media.messages.live.invalid-sound", "&cThe live announcement sound is misconfigured."))
         );
         return true;
      }

      for (int line = 1; line <= 6; line++) {
         String key = "media.messages.live.line" + line;
         String message = this.plugin.getConfig().getString(key);
         if (message == null) {
            this.plugin.getLogger().severe("Missing " + key + " in Modules/Media/message.yml.");
            player.sendMessage(this.color("&cThe live announcement is misconfigured. Please contact an administrator."));
            return true;
         }

         String rendered = message.replace("{player}", player.getName()).replace("{link}", liveUri.toString());
         Component component = LegacyComponentSerializer.legacySection().deserialize(this.color(rendered));
         if (message.contains("{link}")) {
            component = component.clickEvent(ClickEvent.openUrl(liveUri.toString()));
         }

         for (Player onlinePlayer : this.plugin.getServer().getOnlinePlayers()) {
            onlinePlayer.sendMessage(component);
         }
      }

      float volume = (float)configuredVolume;
      float pitch = (float)configuredPitch;
      for (Player onlinePlayer : this.plugin.getServer().getOnlinePlayers()) {
         onlinePlayer.playSound(onlinePlayer.getLocation(), sound, SoundCategory.MASTER, volume, pitch);
      }

      return true;
   }

   private String playerLiveLink(Player player) {
      for (Map<?, ?> playerSettings : this.plugin.getConfig().getMapList("media.live.players")) {
         Object username = playerSettings.get("username");
         Object link = playerSettings.get("link");
         if (username instanceof String configuredUsername && configuredUsername.equalsIgnoreCase(player.getName())) {
            return link instanceof String configuredLink ? configuredLink : null;
         }
      }

      return null;
   }

   private URI validLiveUri(String link) {
      if (link == null || link.isBlank()) {
         return null;
      }

      try {
         URI uri = URI.create(link.trim());
         String scheme = uri.getScheme();
         return uri.isAbsolute() && uri.getHost() != null && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
            ? uri
            : null;
      } catch (IllegalArgumentException exception) {
         return null;
      }
   }

   @EventHandler
   public void onClick(InventoryClickEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof MediaRank.Menu) {
         var1.setCancelled(true);
      }
   }

   @EventHandler
   public void onDrag(InventoryDragEvent var1) {
      if (var1.getView().getTopInventory().getHolder() instanceof MediaRank.Menu) {
         var1.setCancelled(true);
      }
   }

   private String color(String var1) {
      return CurrencyMessages.colors(var1);
   }

   private static final class Menu implements InventoryHolder {
      private Inventory inventory;

      public Inventory getInventory() {
         return this.inventory;
      }
   }
}
