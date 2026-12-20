import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.Map.Entry;

final class LeaderboardStatsJson {
   private LeaderboardStatsJson() {
   }

   static long sum(Path var0, String var1, Set<String> var2) throws IOException {
      try (BufferedReader var3 = Files.newBufferedReader(var0, StandardCharsets.UTF_8)) {
         return sum(JsonParser.parseReader(var3), var1, var2);
      }
   }

   static long sum(String var0, String var1, Set<String> var2) {
      return sum(JsonParser.parseString(var0), var1, var2);
   }

   static LeaderboardStatsJson.PlayerStats playerStats(Path var0, Set<String> var1, Set<String> var2) throws IOException {
      try (BufferedReader var3 = Files.newBufferedReader(var0, StandardCharsets.UTF_8)) {
         return playerStats(JsonParser.parseReader(var3), var1, var2);
      }
   }

   static LeaderboardStatsJson.PlayerStats playerStats(String var0, Set<String> var1, Set<String> var2) {
      return playerStats(JsonParser.parseString(var0), var1, var2);
   }

   static String placeholderValue(LeaderboardStatsJson.PlayerStats var0, String var1) {
      return switch (var1) {
         case "kill_stats" -> Long.toString(var0.kills());
         case "death_stats" -> Long.toString(var0.deaths());
         case "mob_kill_stats" -> Long.toString(var0.mobsKilled());
         case "block_place_stats" -> Long.toString(var0.blocksPlaced());
         case "block_broken_stats" -> Long.toString(var0.blocksBroken());
         default -> throw new IllegalArgumentException("Unknown player statistics placeholder: " + var1);
      };
   }

   private static LeaderboardStatsJson.PlayerStats playerStats(JsonElement var0, Set<String> var1, Set<String> var2) {
      JsonElement var3 = category(var0, "minecraft:custom");
      return new LeaderboardStatsJson.PlayerStats(
         readNumber(var3, "minecraft:player_kills"),
         readNumber(var3, "minecraft:deaths"),
         readFirstNumber(var3, "minecraft:play_time", "minecraft:play_one_minute"),
         readNumber(var3, "minecraft:mob_kills"),
         sum(var0, "minecraft:used", var1),
         sum(var0, "minecraft:mined", var2)
      );
   }

   private static long sum(JsonElement var0, String var1, Set<String> var2) {
      JsonElement var3 = category(var0, var1);
      if (var3 == null) {
         return 0L;
      }

      long var4 = 0L;

      for (Entry var7 : var3.getAsJsonObject().entrySet()) {
         if (var2.contains(var7.getKey())) {
            var4 = Math.addExact(var4, readNumber(var3, (String)var7.getKey()));
         }
      }

      return var4;
   }

   private static JsonElement category(JsonElement var0, String var1) {
      if (!var0.isJsonObject()) {
         throw new JsonParseException("Player stats root must be an object.");
      } else {
         JsonElement var2 = var0.getAsJsonObject().get("stats");
         if (var2 == null || var2.isJsonNull()) {
            return null;
         } else if (!var2.isJsonObject()) {
            throw new JsonParseException("Player stats field must be an object.");
         } else {
            JsonElement var3 = var2.getAsJsonObject().get(var1);
            if (var3 == null || var3.isJsonNull()) {
               return null;
            } else if (!var3.isJsonObject()) {
               throw new JsonParseException("Statistic category must be an object.");
            } else {
               return var3;
            }
         }
      }
   }

   private static long readFirstNumber(JsonElement var0, String... var1) {
      for (String var5 : var1) {
         JsonElement var6 = var0 == null ? null : var0.getAsJsonObject().get(var5);
         if (var6 != null) {
            return readNumber(var0, var5);
         }
      }

      return 0L;
   }

   private static long readNumber(JsonElement var0, String var1) {
      JsonElement var2 = var0 == null ? null : var0.getAsJsonObject().get(var1);
      if (var2 == null || var2.isJsonNull()) {
         return 0L;
      } else if (var2.isJsonPrimitive() && var2.getAsJsonPrimitive().isNumber()) {
         return var2.getAsLong();
      } else {
         throw new JsonParseException("Statistic value must be numeric: " + var1);
      }
   }

   record PlayerStats(long kills, long deaths, long playtime, long mobsKilled, long blocksPlaced, long blocksBroken) {
   }
}
