import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import org.bukkit.block.Container;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.OminousBottleMeta;
import org.bukkit.inventory.meta.PotionMeta;

final class SellQuote {
   static SellQuote.Quote total(ItemStack[] var0, Map<String, BigDecimal> var1, boolean var2) {
      return sum(var0, var1, var2, 0, new int[]{0});
   }

   static BigDecimal unitPrice(Map<String, BigDecimal> var0, String var1, List<String> var2) {
      if (!var2.isEmpty()) {
         BigDecimal var3 = BigDecimal.ZERO;

         for (String var5 : var2) {
            BigDecimal var6 = (BigDecimal)var0.get(var5);
            if (var6 == null) {
               return (BigDecimal)var0.get(var1);
            }

            var3 = var3.add(var6);
         }

         return var3;
      } else {
         return (BigDecimal)var0.get(var1);
      }
   }

   static String potionVariantKey(String var0, String var1) {
      String var2 = var1.toUpperCase(Locale.ROOT);
      String var3 = "";
      if (var2.startsWith("STRONG_")) {
         var2 = var2.substring("STRONG_".length());
         var3 = ":2";
      } else if (var2.startsWith("LONG_")) {
         var2 = var2.substring("LONG_".length());
      }

      return var0 + ":" + var2 + var3;
   }

   private static List<String> variantKeys(ItemStack var0) {
      ItemMeta var1 = var0.getItemMeta();
      if (var1 instanceof EnchantmentStorageMeta var2 && var2.hasStoredEnchants()) {
         ArrayList var3 = new ArrayList();

         for (Entry var5 : var2.getStoredEnchants().entrySet()) {
            Enchantment var6 = (Enchantment)var5.getKey();
            var3.add("ENCHANTED_BOOK:" + var6.getKey().getKey().toUpperCase(Locale.ROOT) + ":" + var5.getValue());
         }

         return var3;
      } else if (var1 instanceof PotionMeta var7 && var7.hasBasePotionType()) {
         return List.of(potionVariantKey(var0.getType().name(), var7.getBasePotionType().name()));
      } else {
         return var1 instanceof OminousBottleMeta var8 ? List.of("OMINOUS_BOTTLE:" + (var8.getAmplifier() + 1)) : List.of();
      }
   }

   private static SellQuote.Quote sum(ItemStack[] var0, Map<String, BigDecimal> var1, boolean var2, int var3, int[] var4) {
      if (var3 > 16) {
         throw new IllegalArgumentException("Container nesting is too deep");
      }

      BigDecimal var5 = BigDecimal.ZERO;
      int var6 = 0;

      for (ItemStack var10 : var0) {
         if (var10 != null && !ShopInventory.isAir(var10) && var10.getAmount() > 0 && !ShardItems.expired(var10, System.currentTimeMillis())) {
            if (++var4[0] > 100000) {
               throw new IllegalArgumentException("Too many nested items");
            }

            BigDecimal var11 = unitPrice(var1, var10.getType().name(), variantKeys(var10));
            if (var11 == null || var11.signum() <= 0) {
               throw new IllegalArgumentException("Missing sell price: " + var10.getType());
            }

            var5 = var5.add(var11.multiply(BigDecimal.valueOf(var10.getAmount())));
            var6 = Math.addExact(var6, var10.getAmount());
            if (var2 && var10.hasItemMeta()) {
               ItemMeta var12 = var10.getItemMeta();
               ItemStack[] var13 = null;
               if (var12 instanceof BlockStateMeta var14 && var14.hasBlockState() && var14.getBlockState() instanceof Container var15) {
                  var13 = var15.getInventory().getContents();
               } else if (var12 instanceof BundleMeta var16) {
                  var13 = var16.getItems().toArray(ItemStack[]::new);
               }

               if (var13 != null) {
                  SellQuote.Quote var18 = sum(var13, var1, true, var3 + 1, var4);
                  var5 = var5.add(var18.amount.multiply(BigDecimal.valueOf(var10.getAmount())));
                  var6 = Math.addExact(var6, Math.multiplyExact(var18.count, var10.getAmount()));
               }
            }
         }
      }

      return new SellQuote.Quote(var5, var6);
   }

   record Quote(BigDecimal amount, int count) {
   }
}
