import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.object.ObjectContents;
import org.bukkit.Material;

final class OrderItemIcons {
   private static final Properties ITEMS = load();

   private static Properties load() {
      Properties var0 = new Properties();
      InputStream var1 = OrderItemIcons.class.getResourceAsStream("/modules/Order/order-items.properties");
      if (var1 == null) {
         throw new IllegalStateException("Missing bundled order item icon mapping: order-items.properties");
      }

      try (InputStreamReader var2 = new InputStreamReader(var1, StandardCharsets.UTF_8)) {
         var0.load(var2);
         return var0;
      } catch (IOException var7) {
         throw new UncheckedIOException(var7);
      }
   }

   static Component icon(Material var0) {
      if (var0.name().endsWith("_BED")) {
         return Component.text("\ud83d\udecf").font(Key.key("minecraft:uniform"));
      }

      String[] var1 = ITEMS.getProperty(var0.getKey().getKey(), "Item|item/paper").split("\\|", 2);
      String var2 = var1[1];
      return Component.object(ObjectContents.sprite(Key.key(var2.startsWith("block/") ? "minecraft:blocks" : "minecraft:items"), Key.key("minecraft:" + var2)));
   }

   static Component label(Material var0, String var1) {
      return ((TextComponent)Component.empty().append(icon(var0))).append(Component.text(" " + var1));
   }
}
