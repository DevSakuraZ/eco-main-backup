import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;

final class ManagerOfflinePlayerData {
   private static final String ENDER_CHEST_EXTRA_KEY = "iceworldrules:ender_chest_extra_v1";

   private ManagerOfflinePlayerData() {
   }

   static ManagerOfflinePlayerData.Snapshot load(UUID var0) throws IOException {
      Path var1 = playerDataPath(var0);
      if (!Files.isRegularFile(var1)) {
         throw new IOException("Player data file does not exist: " + var1);
      }

      byte[] var2 = digest(var1);
      Object var3 = readNbt(var1);
      if (!Arrays.equals(var2, digest(var1))) {
         throw new IOException("Player data changed while it was being loaded.");
      }

      ItemStack[] var4 = new ItemStack[36];
      ItemStack[] var5 = new ItemStack[4];
      ItemStack[] var6 = new ItemStack[54];
      ItemStack[] var7 = new ItemStack[]{null};
      readItems(var3, "Inventory", (var3x, var4x) -> {
         if (var3x >= 0 && var3x < 36) {
            var4[var3x] = var4x;
         } else if (var3x >= 100 && var3x <= 103) {
            var5[var3x - 100] = var4x;
         } else if (var3x == -106) {
            var7[0] = var4x;
         }
      }, true);
      readItems(var3, "EnderItems", (var1x, var2x) -> {
         if (var1x >= 0 && var1x < 27) {
            var6[var1x] = var2x;
         }
      }, false);
      Object var8 = compoundGetOrEmpty(var3, "BukkitValues");
      byte[] var9 = compoundGetByteArray(var8, "iceworldrules:ender_chest_extra_v1");
      if (var9 != null) {
         ItemStack[] var10 = ItemStack.deserializeItemsFromBytes(var9);
         if (var10.length != 27) {
            throw new IOException("Invalid expanded Ender Chest slot count: " + var10.length);
         }

         System.arraycopy(var10, 0, var6, 27, 27);
      }

      return new ManagerOfflinePlayerData.Snapshot(var0, var1, var3, var2, var4, var5, var7[0], var6);
   }

   private static Path playerDataPath(UUID var0) throws IOException {
      List var1 = Bukkit.getWorlds().stream().map(var0x -> var0x.getWorldFolder().toPath()).toList();
      if (var1.isEmpty()) {
         throw new IOException("No world is available.");
      } else {
         return resolvePlayerDataPath(var1, var0);
      }
   }

   static Path resolvePlayerDataPath(Path var0, UUID var1) throws IOException {
      return resolvePlayerDataPath(List.of(var0), var1);
   }

   static Path resolvePlayerDataPath(Collection<Path> var0, UUID var1) throws IOException {
      String var2 = var1 + ".dat";

      for (Path var4 : var0) {
         Path var5 = var4.resolve("players").resolve("data").resolve(var2);
         if (Files.isRegularFile(var5)) {
            return var5;
         }

         Path var6 = var4.resolve("playerdata").resolve(var2);
         if (Files.isRegularFile(var6)) {
            return var6;
         }
      }

      throw new IOException("Player data file does not exist in any loaded world for " + var1 + ".");
   }

   private static Object readNbt(Path var0) throws IOException {
      try {
         Class var1 = Class.forName("net.minecraft.nbt.NbtAccounter");
         Object var2 = var1.getMethod("unlimitedHeap").invoke(null);
         Class var3 = Class.forName("net.minecraft.nbt.NbtIo");
         return var3.getMethod("readCompressed", Path.class, var1).invoke(null, var0, var2);
      } catch (ReflectiveOperationException | LinkageError var4) {
         throw new IOException("Could not read Minecraft player NBT.", unwrap(var4));
      }
   }

   private static void readItems(Object var0, String var1, ManagerOfflinePlayerData.ItemConsumer var2, boolean var3) throws IOException {
      try {
         Object var4 = invoke(var0, "getListOrEmpty", new Class[]{String.class}, var1);
         int var5 = (Integer)invoke(var4, "size", new Class[0]);

         for (int var6 = 0; var6 < var5; var6++) {
            Object var7 = invoke(var4, "getCompoundOrEmpty", new Class[]{int.class}, var6);
            byte var8 = ((Number)invoke(var7, "getByteOr", new Class[]{String.class, byte.class}, "Slot", (byte)0)).byteValue();
            if (var3 && var8 == -106) {
               ItemStack var9 = decodeItem(var7);
               var2.accept(var8, var9);
            } else if (!var3 || (var8 < 0 || var8 >= 36) && (var8 < 100 || var8 > 103)) {
               if (!var3 && var8 >= 0 && var8 < 27) {
                  var2.accept(var8, decodeItem(var7));
               }
            } else {
               var2.accept(var8, decodeItem(var7));
            }
         }
      } catch (IOException var10) {
         throw var10;
      } catch (ReflectiveOperationException | LinkageError var11) {
         throw new IOException("Could not read the " + var1 + " list from player NBT.", unwrap(var11));
      }
   }

   private static ItemStack decodeItem(Object var0) throws IOException {
      try {
         Object var1 = invoke(var0, "copy", new Class[0]);
         invoke(var1, "remove", new Class[]{String.class}, "Slot");
         Object var2 = registryOps();
         Object var3 = itemStackCodec();
         Object var4 = Class.forName("com.mojang.serialization.Codec")
            .getMethod("parse", Class.forName("com.mojang.serialization.DynamicOps"), Object.class)
            .invoke(var3, var2, var1);
         Object var5 = Class.forName("com.mojang.serialization.DataResult").getMethod("getOrThrow").invoke(var4);
         Class var6 = Class.forName("net.minecraft.world.item.ItemStack");
         Class var7 = Class.forName("org.bukkit.craftbukkit.inventory.CraftItemStack");
         return (ItemStack)var7.getMethod("asBukkitCopy", var6).invoke(null, var5);
      } catch (ReflectiveOperationException | LinkageError var8) {
         throw new IOException("Could not decode an item from player NBT.", unwrap(var8));
      }
   }

   private static void replaceItems(Object var0, String var1, ManagerOfflinePlayerData.SlotItems var2) throws IOException {
      try {
         Object var3 = invoke(var0, "getListOrEmpty", new Class[]{String.class}, var1);

         for (int var4 = (Integer)invoke(var3, "size", new Class[0]) - 1; var4 >= 0; var4--) {
            Object var5 = invoke(var3, "getCompoundOrEmpty", new Class[]{int.class}, var4);
            byte var6 = ((Number)invoke(var5, "getByteOr", new Class[]{String.class, byte.class}, "Slot", (byte)0)).byteValue();
            if (var2.owns(var6)) {
               invoke(var3, "remove", new Class[]{int.class}, var4);
            }
         }

         for (int var7 : var2.slots()) {
            ItemStack var8 = var2.get(var7);
            if (var8 != null && !var8.getType().isAir()) {
               Object var9 = encodeItem(var8);
               invoke(var9, "put", new Class[]{String.class, Class.forName("net.minecraft.nbt.Tag")}, "Slot", byteTag((byte)var7));
               int var10 = (Integer)invoke(var3, "size", new Class[0]);
               invoke(var3, "add", new Class[]{int.class, Class.forName("net.minecraft.nbt.Tag")}, var10, var9);
            }
         }

         invoke(var0, "put", new Class[]{String.class, Class.forName("net.minecraft.nbt.ListTag")}, var1, var3);
      } catch (IOException var11) {
         throw var11;
      } catch (ReflectiveOperationException | LinkageError var12) {
         throw new IOException("Could not encode the " + var1 + " list to player NBT.", unwrap(var12));
      }
   }

   private static Object encodeItem(ItemStack var0) throws IOException {
      try {
         Class var1 = Class.forName("org.bukkit.craftbukkit.inventory.CraftItemStack");
         Class var2 = Class.forName("net.minecraft.world.item.ItemStack");
         Object var3 = var1.getMethod("asNMSCopy", ItemStack.class).invoke(null, var0);
         Object var4 = itemStackCodec();
         Object var5 = Class.forName("com.mojang.serialization.Codec")
            .getMethod("encodeStart", Class.forName("com.mojang.serialization.DynamicOps"), Object.class)
            .invoke(var4, registryOps(), var3);
         return Class.forName("com.mojang.serialization.DataResult").getMethod("getOrThrow").invoke(var5);
      } catch (ReflectiveOperationException | LinkageError var6) {
         throw new IOException("Could not encode an item to player NBT.", unwrap(var6));
      }
   }

   private static Object itemStackCodec() throws ReflectiveOperationException {
      Field var0 = Class.forName("net.minecraft.world.item.ItemStack").getField("CODEC");
      return var0.get(null);
   }

   private static Object registryOps() throws ReflectiveOperationException {
      Class var0 = Class.forName("net.minecraft.server.MinecraftServer");
      Object var1 = var0.getMethod("getServer").invoke(null);
      Object var2 = var0.getMethod("registryAccess").invoke(var1);
      Class var3 = Class.forName("com.mojang.serialization.DynamicOps");
      Object var4 = Class.forName("net.minecraft.nbt.NbtOps").getField("INSTANCE").get(null);
      Class var5 = Class.forName("net.minecraft.core.HolderLookup$Provider");
      return Class.forName("net.minecraft.resources.RegistryOps").getMethod("create", var3, var5).invoke(null, var4, var2);
   }

   private static Object compoundGetOrEmpty(Object var0, String var1) throws IOException {
      try {
         return invoke(var0, "getCompoundOrEmpty", new Class[]{String.class}, var1);
      } catch (ReflectiveOperationException | LinkageError var3) {
         throw new IOException("Could not access player NBT compound " + var1 + ".", unwrap(var3));
      }
   }

   private static byte[] compoundGetByteArray(Object var0, String var1) throws IOException {
      try {
         return invoke(var0, "getByteArray", new Class[]{String.class}, var1) instanceof Optional var3 ? var3.map(byte[].class::cast).orElse(null) : null;
      } catch (ReflectiveOperationException | LinkageError var4) {
         throw new IOException("Could not read expanded Ender Chest storage.", unwrap(var4));
      }
   }

   private static void putByteArray(Object var0, String var1, byte[] var2) throws IOException {
      try {
         Class var3 = Class.forName("net.minecraft.nbt.ByteArrayTag");
         Object var4 = var3.getConstructor(byte[].class).newInstance(var2);
         invoke(var0, "put", new Class[]{String.class, Class.forName("net.minecraft.nbt.Tag")}, var1, var4);
      } catch (ReflectiveOperationException | LinkageError var5) {
         throw new IOException("Could not write expanded Ender Chest storage.", unwrap(var5));
      }
   }

   private static Object byteTag(byte var0) throws ReflectiveOperationException {
      Class var1 = Class.forName("net.minecraft.nbt.ByteTag");
      return var1.getMethod("valueOf", byte.class).invoke(null, var0);
   }

   private static Object invoke(Object var0, String var1, Class<?>[] var2, Object... var3) throws ReflectiveOperationException {
      try {
         return var0.getClass().getMethod(var1, var2).invoke(var0, var3);
      } catch (InvocationTargetException var7) {
         if (var7.getCause() instanceof ReflectiveOperationException var6) {
            throw var6;
         } else {
            throw var7;
         }
      }
   }

   private static byte[] digest(Path var0) throws IOException {
      try {
         return MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(var0));
      } catch (NoSuchAlgorithmException var2) {
         throw new IOException("SHA-256 is unavailable.", var2);
      }
   }

   private static Throwable unwrap(Throwable var0) {
      return var0 instanceof InvocationTargetException var1 && var1.getCause() != null ? var1.getCause() : var0;
   }

   private static ItemStack copy(ItemStack var0) {
      return var0 != null && !var0.getType().isAir() ? var0.clone() : null;
   }

   private static ItemStack[] cloneItems(ItemStack[] var0) {
      ItemStack[] var1 = new ItemStack[var0.length];

      for (int var2 = 0; var2 < var0.length; var2++) {
         var1[var2] = copy(var0[var2]);
      }

      return var1;
   }

   @FunctionalInterface
   private interface ItemConsumer {
      void accept(int var1, ItemStack var2) throws IOException;
   }

   private static final class MapSlots {
      private static ManagerOfflinePlayerData.SlotItems inventory(final ItemStack[] var0, final ItemStack[] var1, final ItemStack var2) {
         return new ManagerOfflinePlayerData.SlotItems() {
            @Override
            public ItemStack get(int var1x) {
               if (var1x >= 0 && var1x < 36) {
                  return var0[var1x];
               } else if (var1x >= 100 && var1x <= 103) {
                  return var1[var1x - 100];
               } else {
                  return var1x == -106 ? var2 : null;
               }
            }

            @Override
            public boolean owns(int var1x) {
               return var1x >= 0 && var1x < 36 || var1x >= 100 && var1x <= 103 || var1x == -106;
            }

            @Override
            public int[] slots() {
               int[] var1x = new int[41];
               int var2x = 0;

               while (var2x < 36) {
                  var1x[var2x] = var2x++;
               }

               for (int var3 = 0; var3 < 4; var3++) {
                  var1x[36 + var3] = 100 + var3;
               }

               var1x[40] = -106;
               return var1x;
            }
         };
      }

      private static ManagerOfflinePlayerData.SlotItems enderChest(final ItemStack[] var0) {
         return new ManagerOfflinePlayerData.SlotItems() {
            @Override
            public ItemStack get(int var1) {
               return var1 >= 0 && var1 < 27 ? var0[var1] : null;
            }

            @Override
            public boolean owns(int var1) {
               return var1 >= 0 && var1 < 27;
            }

            @Override
            public int[] slots() {
               int[] var1 = new int[27];
               int var2 = 0;

               while (var2 < 27) {
                  var1[var2] = var2++;
               }

               return var1;
            }
         };
      }
   }

   private interface SlotItems {
      ItemStack get(int var1);

      boolean owns(int var1);

      int[] slots();
   }

   static final class Snapshot {
      private final UUID playerId;
      private final Path file;
      private final Object root;
      private final byte[] originalDigest;
      private final ItemStack[] storage;
      private final ItemStack[] armor;
      private final ItemStack offhand;
      private final ItemStack[] enderChest;

      private Snapshot(UUID var1, Path var2, Object var3, byte[] var4, ItemStack[] var5, ItemStack[] var6, ItemStack var7, ItemStack[] var8) {
         this.playerId = var1;
         this.file = var2;
         this.root = var3;
         this.originalDigest = var4;
         this.storage = ManagerOfflinePlayerData.cloneItems(var5);
         this.armor = ManagerOfflinePlayerData.cloneItems(var6);
         this.offhand = ManagerOfflinePlayerData.copy(var7);
         this.enderChest = ManagerOfflinePlayerData.cloneItems(var8);
      }

      ItemStack[] storage() {
         return ManagerOfflinePlayerData.cloneItems(this.storage);
      }

      ItemStack[] armor() {
         return ManagerOfflinePlayerData.cloneItems(this.armor);
      }

      ItemStack offhand() {
         return ManagerOfflinePlayerData.copy(this.offhand);
      }

      ItemStack[] enderChest() {
         return ManagerOfflinePlayerData.cloneItems(this.enderChest);
      }

      void saveInventory(ItemStack[] var1, ItemStack[] var2, ItemStack var3) throws IOException {
         if (var1.length == 36 && var2.length == 4) {
            ManagerOfflinePlayerData.replaceItems(this.root, "Inventory", ManagerOfflinePlayerData.MapSlots.inventory(var1, var2, var3));
            this.commit();
         } else {
            throw new IllegalArgumentException("Invalid offline player inventory dimensions.");
         }
      }

      void saveEnderChest(ItemStack[] var1) throws IOException {
         if (var1.length != 54) {
            throw new IllegalArgumentException("Expanded Ender Chest must contain 54 slots.");
         }

         ItemStack[] var2 = Arrays.copyOfRange(var1, 0, 27);
         ManagerOfflinePlayerData.replaceItems(this.root, "EnderItems", ManagerOfflinePlayerData.MapSlots.enderChest(var2));
         Object var3 = ManagerOfflinePlayerData.compoundGetOrEmpty(this.root, "BukkitValues");
         byte[] var4 = ItemStack.serializeItemsAsBytes(Arrays.copyOfRange(var1, 27, 54));
         ManagerOfflinePlayerData.putByteArray(var3, "iceworldrules:ender_chest_extra_v1", var4);

         try {
            ManagerOfflinePlayerData.invoke(this.root, "put", new Class[]{String.class, Class.forName("net.minecraft.nbt.Tag")}, "BukkitValues", var3);
         } catch (ReflectiveOperationException | LinkageError var6) {
            throw new IOException("Could not write expanded Ender Chest storage.", ManagerOfflinePlayerData.unwrap(var6));
         }

         this.commit();
      }

      private void commit() throws IOException {
         if (Bukkit.getPlayer(this.playerId) != null) {
            throw new IOException("Player reconnected; offline data was not changed.");
         }

         if (!Arrays.equals(this.originalDigest, ManagerOfflinePlayerData.digest(this.file))) {
            throw new IOException("Player data changed while it was being edited.");
         }

         Path var1 = null;

         try {
            var1 = Files.createTempFile(this.file.getParent(), this.file.getFileName().toString(), ".manager.tmp");
            Class var2 = Class.forName("net.minecraft.nbt.NbtIo");
            var2.getMethod("writeCompressed", Class.forName("net.minecraft.nbt.CompoundTag"), Path.class).invoke(null, this.root, var1);
            if (Bukkit.getPlayer(this.playerId) != null) {
               throw new IOException("Player reconnected; offline data was not changed.");
            }

            if (!Arrays.equals(this.originalDigest, ManagerOfflinePlayerData.digest(this.file))) {
               throw new IOException("Player data changed while it was being edited.");
            }

            Files.move(var1, this.file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            var1 = null;
         } catch (IOException var7) {
            throw var7;
         } catch (ReflectiveOperationException | LinkageError var8) {
            throw new IOException("Could not write Minecraft player NBT.", ManagerOfflinePlayerData.unwrap(var8));
         } finally {
            if (var1 != null) {
               Files.deleteIfExists(var1);
            }
         }
      }
   }
}
