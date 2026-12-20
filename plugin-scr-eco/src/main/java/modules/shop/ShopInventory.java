import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

final class ShopInventory {
   static boolean isAir(ItemStack var0) {
      return var0.getType() == Material.AIR || var0.getType() == Material.CAVE_AIR || var0.getType() == Material.VOID_AIR;
   }

   static ItemStack[] fit(ItemStack[] var0, ItemStack var1, int var2) {
      ItemStack[] var3 = new ItemStack[var0.length];

      for (int var4 = 0; var4 < var3.length; var4++) {
         var3[var4] = var0[var4] == null ? null : var0[var4].clone();
      }

      int var8 = var2;
      int var5 = var1.getMaxStackSize();

      for (int var6 = 0; var6 < var3.length && var8 > 0; var6++) {
         if (var3[var6] != null && !isAir(var3[var6]) && var3[var6].isSimilar(var1)) {
            int var7 = Math.min(var8, Math.max(0, var5 - var3[var6].getAmount()));
            var3[var6].setAmount(var3[var6].getAmount() + var7);
            var8 -= var7;
         }
      }

      for (int var9 = 0; var9 < var3.length && var8 > 0; var9++) {
         if (var3[var9] == null || isAir(var3[var9])) {
            var3[var9] = var1.clone();
            int var10 = Math.min(var8, var5);
            var3[var9].setAmount(var10);
            var8 -= var10;
         }
      }

      return var8 == 0 ? var3 : null;
   }
}
