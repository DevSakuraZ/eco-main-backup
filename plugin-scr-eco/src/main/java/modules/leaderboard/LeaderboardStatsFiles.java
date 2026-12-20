import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

final class LeaderboardStatsFiles {
   private LeaderboardStatsFiles() {
   }

   static List<Path> discoverWorldFolders(List<Path> var0, Path var1) throws IOException {
      LinkedHashSet var2 = new LinkedHashSet(var0);
      if (Files.isDirectory(var1)) {
         try (Stream var3 = Files.list(var1)) {
            for (Path var5 : var3.toList()) {
               if (hasStatsDirectory(var5)) {
                  var2.add(var5);
               }
            }
         }
      }

      return List.copyOf(var2);
   }

   static Map<UUID, Path> findStatsFiles(List<Path> var0) throws IOException {
      HashMap var1 = new HashMap();

      for (Path var3 : var0) {
         for (Path var5 : statsDirectories(var3)) {
            if (Files.isDirectory(var5)) {
               try (Stream var6 = Files.list(var5)) {
                  for (Path var8 : var6.filter(var0x -> Files.isRegularFile(var0x)).toList()) {
                     String var9 = var8.getFileName().toString();
                     if (var9.endsWith(".json")) {
                        try {
                           UUID var10 = UUID.fromString(var9.substring(0, var9.length() - 5));
                           var1.putIfAbsent(var10, var8);
                        } catch (IllegalArgumentException var12) {
                        }
                     }
                  }
               }
            }
         }
      }

      return var1;
   }

   static List<Path> statsDirectories(Path var0) {
      return List.of(var0.resolve("players").resolve("stats"), var0.resolve("stats"));
   }

   private static boolean hasStatsDirectory(Path var0) {
      for (Path var2 : statsDirectories(var0)) {
         if (Files.isDirectory(var2)) {
            return true;
         }
      }

      return false;
   }
}
