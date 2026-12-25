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
      int rate = 256;
      try {
         if (Files.exists(f)) {
            try (InputStream in = Files.newInputStream(f)) {
               p.load(in);
            }

            rate = Integer.parseInt(p.getProperty(RATE, "256").trim());
         } else {
            p.setProperty(RATE, "256");
            Files.createDirectories(f.getParent());
            try (OutputStream out = Files.newOutputStream(f)) {
               p.store(out, "OSS Link: how much each player's phone may send, in KB a second. Counts after a restart.");
            }
         }
      } catch (IOException | IllegalArgumentException e) {
         System.err.println("[OSS Link] config/osslink.properties: " + e + "; using " + rate + " KB a second");
      }

      return new Relay(rate * 1024, (player, other) -> true);
   }
}
