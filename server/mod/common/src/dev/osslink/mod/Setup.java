package dev.osslink.mod;

import dev.osslink.core.Relay;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;

/** What all versions share. */
public final class Setup {
   private static final String RATE = "kilobytes-per-second";

   private Setup() {
   }

   public static String version() {
      return FabricLoader.getInstance().getModContainer("osslink").map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("?");
   }

   /** /osslink is an extra: where a version of the game has no way for it that we know, the rest still works. */
   public static void command(Runnable register) {
      try {
         register.run();
      } catch (LinkageError e) {
         System.err.println("[OSS Link] no /osslink in this version of the game: " + e);
      }
   }

   /** A relay with the settings of config/osslink.properties, which is made if it is missing. */
   public static Relay relay() {
      Path f = FabricLoader.getInstance().getConfigDir().resolve("osslink.properties");
      Properties p = new Properties();
      try {
         if (Files.exists(f)) {
            try (InputStream in = Files.newInputStream(f)) {
               p.load(in);
            }
         }

         // Settings that are new since the file was made are added to it.
         if (p.putIfAbsent(RATE, "256") == null | p.putIfAbsent("calls-port", "0") == null | p.putIfAbsent("calls-address", "") == null
            | p.putIfAbsent("calls-kilobytes-per-second", "1024") == null) {
            Files.createDirectories(f.getParent());
            try (OutputStream out = Files.newOutputStream(f)) {
               p.store(out, "OSS Link. Changes count after a restart.\n"
                  + "kilobytes-per-second: how much each player's phone may send.\n"
                  + "calls-port: lets the server carry calls and the app for a real phone. 0: no; -1: on the number of the game's own port (UDP); or a port (UDP) that is open to the outside.\n"
                  + "calls-address: the server's address for everybody outside; empty: the one by which each player joined.\n"
                  + "calls-kilobytes-per-second: how much each player may use for that.");
            }
         }
      } catch (IOException | IllegalArgumentException e) {
         System.err.println("[OSS Link] config/osslink.properties: " + e);
      }

      Relay r = new Relay(number(p, RATE, 256) * 1024, (player, other) -> true);
      r.calls(number(p, "calls-port", 0), gamePort(), p.getProperty("calls-address", ""), number(p, "calls-kilobytes-per-second", 1024) * 1024);
      return r;
   }

   private static int number(Properties p, String name, int otherwise) {
      try {
         return Integer.parseInt(p.getProperty(name, "").trim());
      } catch (NumberFormatException e) {
         return otherwise;
      }
   }

   /** From server.properties; 0 in a game that is no server. */
   private static int gamePort() {
      Path f = FabricLoader.getInstance().getGameDir().resolve("server.properties");
      Properties p = new Properties();
      if (Files.exists(f)) {
         try (InputStream in = Files.newInputStream(f)) {
            p.load(in);
            return number(p, "server-port", 25565);
         } catch (IOException | IllegalArgumentException e) {
            return 0;
         }
      }

      return 0;
   }
}
