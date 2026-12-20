import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

final class SellDefaults {
   static BigDecimal price(String var0, YamlConfiguration var1) {
      String var2 = switch (var0) {
         case "DIRT", "COARSE_DIRT", "ROOTED_DIRT", "SAND", "RED_SAND", "GRAVEL", "NETHERRACK" -> "0.05";
         case "STONE", "COBBLESTONE", "DEEPSLATE", "COBBLED_DEEPSLATE", "END_STONE", "BASALT", "BLACKSTONE" -> "0.10";
         case "DIAMOND" -> "100";
         case "DIAMOND_BLOCK" -> "900";
         case "DIAMOND_ORE", "DEEPSLATE_DIAMOND_ORE" -> "150";
         case "EMERALD" -> "25";
         case "EMERALD_BLOCK" -> "225";
         case "NETHERITE_INGOT" -> "1000";
         case "NETHERITE_BLOCK" -> "9000";
         case "NETHERITE_SCRAP", "ANCIENT_DEBRIS" -> "200";
         case "IRON_INGOT", "RAW_IRON" -> "5";
         case "IRON_BLOCK", "RAW_IRON_BLOCK" -> "45";
         case "GOLD_INGOT", "RAW_GOLD" -> "10";
         case "GOLD_BLOCK", "RAW_GOLD_BLOCK" -> "90";
         case "COPPER_INGOT", "RAW_COPPER" -> "1";
         case "COPPER_BLOCK", "RAW_COPPER_BLOCK" -> "9";
         case "COAL", "CHARCOAL", "REDSTONE", "LAPIS_LAZULI" -> "1";
         case "COAL_BLOCK", "REDSTONE_BLOCK", "LAPIS_BLOCK" -> "9";
         case "NETHER_STAR", "HEAVY_CORE" -> "1000";
         case "ELYTRA" -> "5000";
         case "DRAGON_EGG" -> "10000";
         case "ENCHANTED_GOLDEN_APPLE" -> "500";
         case "TOTEM_OF_UNDYING" -> "300";
         case "ENDER_CHEST" -> "500";
         case "SHULKER_SHELL" -> "70";
         case "SPAWNER", "TRIAL_SPAWNER" -> "250";
         case "OBSIDIAN", "CRYING_OBSIDIAN" -> "20";
         case "END_CRYSTAL" -> "70";
         case "RESPAWN_ANCHOR" -> "200";
         case "ENDER_PEARL" -> "15";
         case "GOLDEN_APPLE" -> "50";
         case "EXPERIENCE_BOTTLE" -> "20";
         case "DRAGON_BREATH" -> "200";
         case "GHAST_TEAR" -> "70";
         case "BLAZE_ROD" -> "30";
         case "POTATO", "CARROT" -> "1";
         case "SWEET_BERRIES", "MELON_SLICE" -> "0.5";
         case "APPLE" -> "5";
         case "COOKED_CHICKEN" -> "8";
         case "COOKED_BEEF" -> "7";
         case "GOLDEN_CARROT" -> "20";
         default -> var0.endsWith("SHULKER_BOX")
            ? "160"
            : (
               var0.startsWith("NETHERITE_")
                  ? "1000"
                  : (
                     var0.startsWith("DIAMOND_")
                        ? "150"
                        : (!var0.endsWith("_LOG") && !var0.endsWith("_WOOD") && !var0.endsWith("_STEM") ? (var0.endsWith("_PLANKS") ? "0.20" : "0.50") : "1")
                  )
            );
      };
      BigDecimal var13 = new BigDecimal(var2);
      ConfigurationSection var14 = var1.getConfigurationSection("categories");
      if (var14 != null) {
         for (String var6 : var14.getKeys(false)) {
            ConfigurationSection var7 = var14.getConfigurationSection(var6);

            for (Map var9 : var7.getMapList("items")) {
               Object var10 = var9.containsKey("type") ? var9.get("type") : var7.getString("currency", "MONEY");
               String var11 = String.valueOf(var10);
               if (var11.equalsIgnoreCase("MONEY") && var0.equals(String.valueOf(var9.get("material")))) {
                  BigDecimal var12 = new BigDecimal(var9.get("price").toString())
                     .divide(new BigDecimal(var9.get("amount").toString()), 8, RoundingMode.DOWN)
                     .multiply(new BigDecimal("0.25"))
                     .setScale(2, RoundingMode.DOWN)
                     .max(new BigDecimal("0.01"));
                  var13 = var13.min(var12);
               }
            }
         }
      }

      return var13;
   }
}
