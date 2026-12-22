import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.logging.Logger;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

final class BanWebhook {
   private static final int MAX_TITLE_CODE_POINTS = 256;
   private static final int MAX_DESCRIPTION_CODE_POINTS = 4096;
   private static final Map<String, String> DEFAULT_TITLES = Map.of(
      "banned", "Banned",
      "ip-banned", "IP-Banned",
      "kick", "Kicked",
      "mute", "Muted",
      "unban", "Unbanned",
      "unmute", "Unmuted",
      "stp", "Staff Teleport",
      "stp-bring", "Staff Teleport"
   );
   private static final Map<String, String> DEFAULT_DESCRIPTIONS = Map.of(
      "banned",
      "%player% has been banned!\n\u2022 Banned by: %actor%\n\u2022 Duration: %duration%\n\u2022 Reason: %reason% (%ban_id%)",
      "ip-banned",
      "%player% has been IP-banned!\n\u2022 Banned by: %actor%\n\u2022 Duration: %duration%\n\u2022 Reason: %reason% (%ban_id%)",
      "kick",
      "%player% has been kicked!\n\u2022 Kicked by: %actor%\n\u2022 Reason: %reason%",
      "mute",
      "%player% has been muted!\n\u2022 Muted by: %actor%\n\u2022 Duration: %duration%\n\u2022 Reason: %reason%",
      "unban",
      "%target% has been unbanned!\n\u2022 Unbanned by: %actor%\n\u2022 Reason: %reason%",
      "unmute",
      "%target% has been unmuted!\n\u2022 Unmuted by: %actor%\n\u2022 Reason: %reason%",
      "stp",
      "%actor% teleported to %target%.",
      "stp-bring",
      "%actor% brought %target% to themselves."
   );

   private final File configFile;
   private final Logger logger;
   private final ExecutorService executor;
   private final HttpClient client;
   private volatile BanWebhook.Settings settings = BanWebhook.Settings.disabled();

   BanWebhook(File var1, Logger var2) {
      this.configFile = var1;
      this.logger = var2;
      this.executor = Executors.newSingleThreadExecutor(var1x -> {
         Thread var2x = new Thread(var1x, "SakuraZBan-webhook");
         var2x.setDaemon(true);
         return var2x;
      });
      this.client = HttpClient.newBuilder()
         .connectTimeout(Duration.ofSeconds(5L))
         .executor(this.executor)
         .followRedirects(HttpClient.Redirect.NEVER)
         .build();
   }

   void reload() {
      YamlConfiguration var1 = new YamlConfiguration();

      try {
         var1.load(this.configFile);
      } catch (IOException | InvalidConfigurationException var15) {
         throw new IllegalStateException("Could not load Ban webhook.yml.", var15);
      }

      boolean var2 = var1.getBoolean("enabled", false);
      String var3 = var1.getString("api", "").trim();
      URI var4 = var3.isEmpty() ? null : this.httpsUri(var3, "api");
      if (var2 && var4 == null) {
         throw new IllegalStateException("Ban webhook is enabled but webhook.yml has no API URL.");
      }

      String var5 = var1.getString("username", "SakuraZBan").trim();
      if (var5.isEmpty()) {
         var5 = "SakuraZBan";
      }

      if (var5.codePointCount(0, var5.length()) > 80) {
         throw new IllegalStateException("Ban webhook username must be at most 80 characters.");
      }

      String var6 = var1.getString("avatar-url", "").trim();
      if (!var6.isEmpty()) {
         this.httpsUri(var6, "avatar-url");
      }

      int var7 = var1.getInt("timeout-seconds", 5);
      if (var7 < 1 || var7 > 30) {
         throw new IllegalStateException("Ban webhook timeout-seconds must be between 1 and 30.");
      }

      LinkedHashMap<String, BanWebhook.EventSettings> var8 = new LinkedHashMap<>();

      for (Map.Entry<String, String> var10 : DEFAULT_TITLES.entrySet()) {
         ConfigurationSection var11 = var1.getConfigurationSection("events." + var10.getKey());
         boolean var12 = var11 == null || var11.getBoolean("enabled", true);
         String var13 = var11 == null ? var10.getValue() : var11.getString("title", var10.getValue());
         String var14 = DEFAULT_DESCRIPTIONS.get(var10.getKey());
         if (var11 != null) {
            String var15 = var11.getString("description");
            var14 = var15 == null ? var11.getString("message", var14) : var15;
         }

         if (var13 == null) {
            var13 = "";
         }

         if (var14 == null) {
            var14 = "";
         }

         int var16 = var11 == null ? -1 : var11.getInt("color", -1);
         if (var12 && (var13.isBlank() || var14.isBlank())) {
            throw new IllegalStateException("Enabled Ban webhook event has an empty title or description: " + var10.getKey());
         }

         if (var16 < -1 || var16 > 16777215) {
            throw new IllegalStateException("Ban webhook color must be -1 or a decimal RGB value: " + var10.getKey());
         }

         var8.put(var10.getKey(), new BanWebhook.EventSettings(var12, var13, var14, var16));
      }

      this.settings = new BanWebhook.Settings(var2, var4, var5, var6, var7, Map.copyOf(var8));
   }

   void send(String var1, Map<String, String> var2) {
      BanWebhook.Settings var3 = this.settings;
      BanWebhook.EventSettings var4 = var3.events().get(var1);
      if (var3.enabled() && var4 != null && var4.enabled()) {
         String var5 = this.truncate(this.expand(var4.title(), var2), MAX_TITLE_CODE_POINTS, var1, "title");
         String var6 = this.truncate(this.expand(var4.description(), var2), MAX_DESCRIPTION_CODE_POINTS, var1, "description");
         if (var5.isBlank() || var6.isBlank()) {
            this.logger.warning("Ban webhook embed for event '" + var1 + "' has an empty title or description; notification was not sent.");
            return;
         }

         String var7 = this.payload(var5, var6, var3, var4);
         HttpRequest var8 = HttpRequest.newBuilder(var3.api())
            .timeout(Duration.ofSeconds(var3.timeoutSeconds()))
            .header("Content-Type", "application/json; charset=UTF-8")
            .POST(HttpRequest.BodyPublishers.ofString(var7, StandardCharsets.UTF_8))
            .build();

         try {
            this.client.sendAsync(var8, HttpResponse.BodyHandlers.discarding()).whenComplete((var3x, var4x) -> {
               if (var4x != null) {
                  this.logger.warning("Ban webhook event '" + var1 + "' failed (" + var4x.getClass().getSimpleName() + ").");
               } else if (var3x.statusCode() < 200 || var3x.statusCode() >= 300) {
                  this.logger.warning("Ban webhook event '" + var1 + "' returned HTTP " + var3x.statusCode() + ".");
               }
            });
         } catch (IllegalArgumentException | RejectedExecutionException var9) {
            this.logger.warning("Could not queue Ban webhook event '" + var1 + "' (" + var9.getClass().getSimpleName() + ").");
         }
      }
   }

   private String expand(String var1, Map<String, String> var2) {
      String var3 = var1;

      for (Map.Entry<String, String> var5 : var2.entrySet()) {
         var3 = var3.replace("%" + var5.getKey() + "%", var5.getValue() == null ? "" : var5.getValue());
      }

      return var3;
   }

   private String truncate(String var1, int var2, String var3, String var4) {
      if (var1.codePointCount(0, var1.length()) <= var2) {
         return var1;
      } else {
         this.logger.warning("Ban webhook " + var4 + " for event '" + var3 + "' exceeded Discord's limit and was truncated.");
         return var1.substring(0, var1.offsetByCodePoints(0, var2 - 3)) + "...";
      }
   }

   void shutdown() {
      this.executor.shutdownNow();
   }

   private URI httpsUri(String var1, String var2) {
      URI var3;
      try {
         var3 = URI.create(var1);
      } catch (IllegalArgumentException var5) {
         throw new IllegalStateException("Ban webhook " + var2 + " must be a valid HTTPS URL.");
      }

      if (!"https".equalsIgnoreCase(var3.getScheme()) || var3.getHost() == null || var3.getUserInfo() != null || var3.getFragment() != null) {
         throw new IllegalStateException("Ban webhook " + var2 + " must be an absolute HTTPS URL without user info or fragments.");
      } else {
         return var3;
      }
   }

   private String payload(String var1, String var2, BanWebhook.Settings var3, BanWebhook.EventSettings var4) {
      StringBuilder var5 = new StringBuilder("{\"allowed_mentions\":{\"parse\":[]}");
      if (!var3.username().isBlank()) {
         var5.append(",\"username\":\"").append(jsonEscape(var3.username())).append('"');
      }

      if (!var3.avatarUrl().isBlank()) {
         var5.append(",\"avatar_url\":\"").append(jsonEscape(var3.avatarUrl())).append('"');
      }

      var5.append(",\"embeds\":[{\"title\":\"")
         .append(jsonEscape(var1))
         .append("\",\"description\":\"")
         .append(jsonEscape(var2))
         .append('"');
      if (var4.color() >= 0) {
         var5.append(",\"color\":").append(var4.color());
      }

      return var5.append("}]}").toString();
   }

   private static String jsonEscape(String var0) {
      StringBuilder var1 = new StringBuilder(var0.length() + 16);

      for (int var2 = 0; var2 < var0.length(); var2++) {
         char var3 = var0.charAt(var2);
         switch (var3) {
            case '"':
               var1.append("\\\"");
               break;
            case '\\':
               var1.append("\\\\");
               break;
            case '\b':
               var1.append("\\b");
               break;
            case '\f':
               var1.append("\\f");
               break;
            case '\n':
               var1.append("\\n");
               break;
            case '\r':
               var1.append("\\r");
               break;
            case '\t':
               var1.append("\\t");
               break;
            default:
               if (Character.isHighSurrogate(var3) && var2 + 1 < var0.length() && Character.isLowSurrogate(var0.charAt(var2 + 1))) {
                  var1.append(var3).append(var0.charAt(++var2));
               } else if (var3 < 32 || Character.isSurrogate(var3)) {
                  var1.append("\\u");
                  var1.append("0123456789abcdef".charAt(var3 >>> 12 & 15));
                  var1.append("0123456789abcdef".charAt(var3 >>> 8 & 15));
                  var1.append("0123456789abcdef".charAt(var3 >>> 4 & 15));
                  var1.append("0123456789abcdef".charAt(var3 & 15));
               } else {
                  var1.append(var3);
               }
         }
      }

      return var1.toString();
   }

   private record EventSettings(boolean enabled, String title, String description, int color) {
   }

   private record Settings(boolean enabled, URI api, String username, String avatarUrl, int timeoutSeconds, Map<String, BanWebhook.EventSettings> events) {
      private static BanWebhook.Settings disabled() {
         return new BanWebhook.Settings(false, null, "SakuraZBan", "", 5, Map.of());
      }
   }
}
