import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

final class PrivateMessages extends SakuraZSuiteModule {
   private boolean receivedSoundEnabled;
   private Sound receivedSound = Sound.ENTITY_EXPERIENCE_ORB_PICKUP;
   private float receivedVolume = 1.0F;
   private float receivedPitch = 1.0F;

   PrivateMessages(SakuraZSuite var1) {
      super(var1, "PrivateMessages");
   }

   @Override
   public void onEnable() {
      this.saveDefaultConfig();
      this.reloadSoundSettings();
      if (this.getServer().getPluginManager().getPlugin("Essentials") == null) {
         this.getLogger().warning("PrivateMessages is configured, but EssentialsX is not installed; /msg and /r integration is inactive.");
      } else {
         this.getServer().getPluginManager().registerEvents(new EssentialsPrivateMessagesListener(this), this.suite());
      }
   }

   @Override
   void reloadModuleConfig() {
      super.reloadModuleConfig();
      this.reloadSoundSettings();
   }

   boolean isModuleActive() {
      return this.getConfig().getBoolean("enabled", true);
   }

   String formatBody(String var1, String var2, String var3) {
      return renderBody(this.getConfig().getString("messages.body-format", "{message}"), var2, var3, var1);
   }

   static String renderBody(String var0, String var1, String var2, String var3) {
      String var4 = "SZPM" + UUID.randomUUID().toString().replace("-", "") + "S";
      String var5 = "SZPM" + UUID.randomUUID().toString().replace("-", "") + "R";
      String var6 = "SZPM" + UUID.randomUUID().toString().replace("-", "") + "M";
      var0 = var0.replace("{sender}", var4).replace("{recipient}", var5).replace("{message}", var6);
      String var7 = CurrencyMessages.colors(var0);
      TextComponent var8 = LegacyComponentSerializer.legacySection().deserialize(var7);
      String var9 = (String)MiniMessage.miniMessage().serialize(var8);
      return var9.replace(var4, (CharSequence)MiniMessage.miniMessage().serialize(Component.text(var1)))
         .replace(var5, (CharSequence)MiniMessage.miniMessage().serialize(Component.text(var2)))
         .replace(var6, (CharSequence)MiniMessage.miniMessage().serialize(Component.text(var3)));
   }

   void playReceivedSound(Player var1) {
      if (this.isModuleActive() && this.receivedSoundEnabled && this.suite().playerSettingEnabled(var1.getUniqueId(), "notifications.server-sounds", true)) {
         var1.playSound(var1.getLocation(), this.receivedSound, this.receivedVolume, this.receivedPitch);
      }
   }

   private void reloadSoundSettings() {
      this.receivedSoundEnabled = this.getConfig().getBoolean("sound.received.enabled", true);
      if (this.receivedSoundEnabled) {
         String var1 = this.getConfig().getString("sound.received.name", "entity.experience_orb.pickup");
         NamespacedKey var2 = NamespacedKey.fromString(var1);
         if (var2 == null) {
            this.receivedSoundEnabled = false;
            this.getLogger().warning("Invalid PrivateMessages sound.received.name '" + var1 + "'; incoming message sounds are disabled.");
         } else {
            this.receivedSound = (Sound)Registry.SOUNDS.get(var2);
            if (this.receivedSound == null) {
               this.receivedSoundEnabled = false;
               this.getLogger().warning("Unknown PrivateMessages sound.received.name '" + var1 + "'; incoming message sounds are disabled.");
            } else {
               double var3 = this.getConfig().getDouble("sound.received.volume", 1.0);
               double var5 = this.getConfig().getDouble("sound.received.pitch", 1.0);
               if (Double.isFinite(var3) && !(var3 < 0.0) && Double.isFinite(var5) && !(var5 <= 0.0) && !(var3 > Float.MAX_VALUE) && !(var5 > Float.MAX_VALUE)) {
                  this.receivedVolume = (float)var3;
                  this.receivedPitch = (float)var5;
               } else {
                  this.receivedSoundEnabled = false;
                  this.getLogger().warning("Invalid PrivateMessages sound.received volume or pitch; incoming message sounds are disabled.");
               }
            }
         }
      }
   }
}
