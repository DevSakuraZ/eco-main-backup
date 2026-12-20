import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;

final class ShopLayout {
   static void size(int var0) {
      if (var0 < 9 || var0 > 54 || var0 % 9 != 0) {
         throw new IllegalArgumentException("Menu size must be a multiple of 9 between 9 and 54");
      }
   }

   static void claim(Set<Integer> var0, int var1, int var2) {
      if (var1 < 0 || var1 >= var2 || !var0.add(var1)) {
         throw new IllegalArgumentException("Invalid or overlapping slot: " + var1);
      }
   }

   static void validate(YamlConfiguration var0) {
      int var1 = var0.getInt("menus.main.size", 27);
      int var2 = var0.getInt("menus.quantity.size", 27);
      int var3 = var0.getInt("menus.reward-confirm.size", 27);
      size(var1);
      size(var2);
      size(var3);
      int var4 = var0.getInt("menus.quantity.min", 1);
      int var5 = var0.getInt("menus.quantity.max", 64);
      if (var4 >= 1 && var5 <= 64 && var4 <= var5) {
         HashSet var6 = new HashSet();
         claim(var6, var0.getInt("menus.quantity.preview-slot", 13), var2);

         for (String var8 : List.of("main", "category", "quantity")) {
            for (String var10 : var8.equals("quantity")
               ? List.of("subtract-stack", "subtract-large", "subtract", "add", "add-large", "add-stack", "back", "buy")
               : (var8.equals("category") ? List.of("back", "locked") : List.of("back"))) {
               String var11 = "menus." + var8 + "." + var10;
               if (!var0.isConfigurationSection(var11)) {
                  throw new IllegalArgumentException("Missing " + var11);
               }

               Material var12 = Material.valueOf(var0.getString(var11 + ".material"));
               if (var12 == Material.AIR || var12 == Material.CAVE_AIR || var12 == Material.VOID_AIR) {
                  throw new IllegalArgumentException("Button material cannot be air");
               }

               if (var0.getString(var11 + ".name") == null) {
                  throw new IllegalArgumentException("Missing button name");
               }

               if (var8.equals("quantity")) {
                  claim(var6, var0.getInt(var11 + ".slot"), var2);
               }
            }
         }

         for (String var15 : List.of("subtract-stack", "subtract-large", "subtract", "add", "add-large", "add-stack")) {
            int var17 = var0.getInt("menus.quantity." + var15 + ".step");
            if (var17 == 0 || Math.abs((long)var17) > 64L || (var15.startsWith("subtract") ? var17 > 0 : var17 < 0)) {
               throw new IllegalArgumentException("Invalid quantity step: " + var15);
            }
         }

         HashSet var14 = new HashSet();
         claim(var14, var0.getInt("menus.reward-confirm.preview-slot", 13), var3);

         for (String var18 : List.of("cancel", "confirm")) {
            String var19 = "menus.reward-confirm." + var18;
            if (!var0.isConfigurationSection(var19)) {
               throw new IllegalArgumentException("Missing " + var19);
            }

            Material var20 = Material.valueOf(var0.getString(var19 + ".material"));
            if (var20 == Material.AIR || var20 == Material.CAVE_AIR || var20 == Material.VOID_AIR) {
               throw new IllegalArgumentException("Button material cannot be air");
            }

            if (var0.getString(var19 + ".name") == null) {
               throw new IllegalArgumentException("Missing button name");
            }

            claim(var14, var0.getInt(var19 + ".slot"), var3);
         }

         for (String direction : List.of("previous", "next")) {
            String path = "menus.category.pagination." + direction;
            if (var0.isConfigurationSection(path)) {
               Material material = Material.valueOf(var0.getString(path + ".material", "ARROW"));
               if (material == Material.AIR || material == Material.CAVE_AIR || material == Material.VOID_AIR) {
                  throw new IllegalArgumentException("Pagination button material cannot be air: " + path);
               }
            }
         }
      } else {
         throw new IllegalArgumentException("Quantity bounds must be between 1 and 64");
      }
   }
}
