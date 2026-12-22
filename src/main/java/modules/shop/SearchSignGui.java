import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.nbt.NBTByte;
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import com.github.retrooper.packetevents.protocol.nbt.NBTList;
import com.github.retrooper.packetevents.protocol.nbt.NBTString;
import com.github.retrooper.packetevents.protocol.packettype.PacketType.Play.Client;
import com.github.retrooper.packetevents.protocol.world.blockentity.BlockEntityTypes;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientUpdateSign;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockEntityData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerOpenSignEditor;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.stream.Stream;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

final class SearchSignGui implements Listener {
   private static final long TIMEOUT_TICKS = 1200L;
   private final IceCurrencies currencies;
   private final Plugin plugin;
   private final Map<UUID, SearchSignGui.Session> sessions = new ConcurrentHashMap<>();
   private final PacketListenerAbstract packetListener;

   SearchSignGui(IceCurrencies var1) {
      this.currencies = var1;
      this.plugin = var1.suite();
      this.packetListener = new PacketListenerAbstract(PacketListenerPriority.NORMAL) {
         public void onPacketReceive(PacketReceiveEvent var1) {
            SearchSignGui.this.receive(var1);
         }
      };
   }

   void start() {
      this.plugin.getServer().getPluginManager().registerEvents(this, this.plugin);
      PacketEvents.getAPI().getEventManager().registerListener(this.packetListener);
   }

   void open(Player var1, String var2, List<String> var3, String var4, Consumer<String> var5, Runnable var6) {
      this.plugin.getServer().getScheduler().runTask(this.plugin, () -> this.openNow(var1, var2, var3, var4, var5, var6));
   }

   private void openNow(Player var1, String var2, List<String> var3, String var4, Consumer<String> var5, Runnable var6) {
      if (var1.isOnline()) {
         if (var3 != null && (var3.size() == 3 || var3.size() == 4) && !var3.stream().anyMatch(var0 -> var0 == null)) {
            List var7 = var3.size() == 3 ? Stream.concat(var3.stream(), Stream.of("")).toList() : List.copyOf(var3);

            int var8;
            try {
               var8 = this.inputLine(var7);
            } catch (IllegalArgumentException var17) {
               this.currencies.getLogger().severe(var17.getMessage());
               var1.sendMessage(CurrencyMessages.colors("&cSearch sign is not configured correctly."));
               var6.run();
               return;
            }

            List var9 = var7.stream()
               .map(var1x -> ChatColor.stripColor(CurrencyMessages.colors(var1x)).replace("{search/query}", var2).replace("{query}", var2))
               .toList();
            SearchSignGui.Session var10 = this.sessions.remove(var1.getUniqueId());
            if (var10 != null) {
               this.restore(var1, var10);
               var10.timeout.cancel();
            }

            Block var11 = this.findAirBlock(var1.getLocation());
            if (var11 == null) {
               this.currencies.getLogger().warning("Could not find an air block for a search sign near " + var1.getName() + ".");
               var1.sendMessage(CurrencyMessages.colors("&cCould not open the search sign. Try again."));
               var6.run();
            } else {
               Location var12 = var11.getLocation();
               Vector3i var13 = new Vector3i(var11.getX(), var11.getY(), var11.getZ());
               SearchSignGui.Session var14 = new SearchSignGui.Session(
                  var13, var12, var11.getBlockData().clone(), var7, List.copyOf(var9), var8, var4, var5, var6
               );
               this.sessions.put(var1.getUniqueId(), var14);
               var14.timeout = this.plugin.getServer().getScheduler().runTaskLater(this.plugin, () -> {
                  if (this.sessions.remove(var1.getUniqueId(), var14) && var1.isOnline()) {
                     this.restore(var1, var14);
                     var1.sendMessage(CurrencyMessages.colors("&cSearch input expired."));
                     var14.cancel.run();
                  }
               }, 1200L);

               try {
                  var1.sendBlockChange(var12, Material.OAK_SIGN.createBlockData());
                  PacketEvents.getAPI()
                     .getPlayerManager()
                     .sendPacket(var1, new WrapperPlayServerBlockEntityData(var13, BlockEntityTypes.SIGN, this.signData(var9)));
                  PacketEvents.getAPI().getPlayerManager().sendPacket(var1, new WrapperPlayServerOpenSignEditor(var13, true));
               } catch (RuntimeException | LinkageError var16) {
                  this.sessions.remove(var1.getUniqueId(), var14);
                  var14.timeout.cancel();
                  this.restore(var1, var14);
                  this.currencies.getLogger().log(Level.SEVERE, "Could not open search sign for " + var1.getName() + ".", var16);
                  var1.sendMessage(CurrencyMessages.colors("&cCould not open the search sign. Try again."));
                  var6.run();
               }
            }
         } else {
            this.currencies.getLogger().severe("Search sign configuration must contain three or four lines.");
            var1.sendMessage(CurrencyMessages.colors("&cSearch sign is not configured correctly."));
            var6.run();
         }
      }
   }

   private int inputLine(List<String> var1) {
      int var2 = -1;

      for (int var3 = 0; var3 < var1.size(); var3++) {
         String var4 = (String)var1.get(var3);
         if (var4.contains("{search/query}") || var4.contains("{query}")) {
            if (var2 >= 0 && var2 != var3) {
               throw new IllegalArgumentException("Search sign configuration may place its query placeholder on only one line.");
            }

            var2 = var3;
         }
      }

      return var2 < 0 ? 1 : var2;
   }

   private Block findAirBlock(Location var1) {
      int var2 = var1.getBlockX();
      int var3 = var1.getBlockY();
      int var4 = var1.getBlockZ();
      int[][] var5 = new int[][]{
         {0, 2, 0}, {0, 1, 0}, {0, 3, 0}, {0, 0, 0}, {1, 1, 0}, {-1, 1, 0}, {0, 1, 1}, {0, 1, -1}, {1, 2, 0}, {-1, 2, 0}, {0, 2, 1}, {0, 2, -1}
      };

      for (int[] var9 : var5) {
         int var10 = var3 + var9[1];
         if (var10 >= var1.getWorld().getMinHeight() && var10 < var1.getWorld().getMaxHeight()) {
            Block var11 = var1.getWorld().getBlockAt(var2 + var9[0], var10, var4 + var9[2]);
            if (var11.getType().isAir()) {
               return var11;
            }
         }
      }

      return null;
   }

   private NBTCompound signData(List<String> var1) {
      NBTCompound var2 = new NBTCompound();
      var2.setTag("front_text", this.signSide(var1));
      var2.setTag("back_text", this.signSide(List.of("", "", "", "")));
      var2.setTag("is_waxed", new NBTByte(false));
      return var2;
   }

   private NBTCompound signSide(List<String> var1) {
      NBTList var2 = NBTList.createStringList();
      var1.forEach(var1x -> var2.addTag(new NBTString(var1x)));
      NBTList var3 = var2.copy();
      NBTCompound var4 = new NBTCompound();
      var4.setTag("messages", var2);
      var4.setTag("filtered_messages", var3);
      var4.setTag("color", new NBTString("black"));
      var4.setTag("has_glowing_text", new NBTByte(false));
      return var4;
   }

   private void receive(PacketReceiveEvent var1) {
      if (var1.getPacketType() == Client.UPDATE_SIGN) {
         Player var2 = (Player)var1.getPlayer();
         if (var2 != null) {
            SearchSignGui.Session var3 = this.sessions.get(var2.getUniqueId());
            if (var3 != null) {
               WrapperPlayClientUpdateSign var4 = new WrapperPlayClientUpdateSign(var1);
               if (var3.position.equals(var4.getBlockPosition())) {
                  var1.setCancelled(true);
                  String var5 = this.submittedValue(var3, var4.getTextLines());
                  this.plugin.getServer().getScheduler().runTask(this.plugin, () -> this.complete(var2, var3, var5));
               }
            }
         }
      }
   }

   private String submittedValue(SearchSignGui.Session var1, String[] var2) {
      if (var2 != null && var2.length != 0) {
         int var3 = Math.min(var1.inputLine, var2.length - 1);
         String var4 = var2[var3];
         if (!var4.equals(var1.renderedLines.get(var3))) {
            return var4.strip();
         }

         int var5 = Math.min(var2.length, var1.renderedLines.size());

         for (int var6 = 0; var6 < var5; var6++) {
            if (var6 != var3 && !var2[var6].isBlank() && !var2[var6].equals(var1.renderedLines.get(var6))) {
               return var2[var6].strip();
            }
         }

         return var4.strip();
      } else {
         return "";
      }
   }

   private void complete(Player var1, SearchSignGui.Session var2, String var3) {
      if (this.sessions.remove(var1.getUniqueId(), var2) && var1.isOnline()) {
         var2.timeout.cancel();
         this.restore(var1, var2);
         if (var3.length() > 80) {
            var1.sendMessage(CurrencyMessages.colors(var2.tooLongMessage));
            this.open(var1, var3, var2.lines, var2.tooLongMessage, var2.submit, var2.cancel);
         } else {
            var2.submit.accept(var3);
         }
      }
   }

   private void restore(Player var1, SearchSignGui.Session var2) {
      if (var1.isOnline()) {
         var1.sendBlockChange(var2.location, var2.original);
      }
   }

   @EventHandler
   public void onQuit(PlayerQuitEvent var1) {
      SearchSignGui.Session var2 = this.sessions.remove(var1.getPlayer().getUniqueId());
      if (var2 != null) {
         var2.timeout.cancel();
      }
   }

   void shutdown() {
      PacketEvents.getAPI().getEventManager().unregisterListener(this.packetListener);

      for (Entry var2 : this.sessions.entrySet()) {
         Player var3 = this.plugin.getServer().getPlayer((UUID)var2.getKey());
         SearchSignGui.Session var4 = (SearchSignGui.Session)var2.getValue();
         var4.timeout.cancel();
         if (var3 != null) {
            this.restore(var3, var4);
         }
      }

      this.sessions.clear();
   }

   private static final class Session {
      private final Vector3i position;
      private final Location location;
      private final BlockData original;
      private final List<String> lines;
      private final List<String> renderedLines;
      private final int inputLine;
      private final String tooLongMessage;
      private final Consumer<String> submit;
      private final Runnable cancel;
      private BukkitTask timeout;

      private Session(
         Vector3i var1, Location var2, BlockData var3, List<String> var4, List<String> var5, int var6, String var7, Consumer<String> var8, Runnable var9
      ) {
         this.position = var1;
         this.location = var2;
         this.original = var3;
         this.lines = var4;
         this.renderedLines = var5;
         this.inputLine = var6;
         this.tooLongMessage = var7;
         this.submit = var8;
         this.cancel = var9;
      }
   }
}
