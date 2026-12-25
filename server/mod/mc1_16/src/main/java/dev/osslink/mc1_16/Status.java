package dev.osslink.mc1_16;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.osslink.core.Relay;
import dev.osslink.mod.Setup;
import java.util.List;
import net.fabricmc.fabric.api.command.v1.CommandRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.class_2168;
import net.minecraft.class_2561;
import net.minecraft.class_2960;
import net.minecraft.class_3222;

/** /osslink, for operators and the console; in a world opened to friends for everybody. It only shows numbers. */
final class Status {
   private Status() {
   }

   static void register(Relay relay, class_2960 channel) {
      CommandRegistrationCallback.EVENT.register((commands, dedicated) -> commands.register(
         LiteralArgumentBuilder.<class_2168>literal("osslink").requires(s -> s.method_9259(2) || s.method_9211() != null && !s.method_9211().method_3816()).executes(c -> show(relay, channel, c.getSource()))));
   }

   private static int show(Relay relay, class_2960 channel, class_2168 to) {
      List<class_3222> players = to.method_9211().method_3760().method_14571();
      int able = (int)players.stream().filter(p -> ServerPlayNetworking.canSend(p, channel)).count();
      for (String line : relay.report(Setup.version(), players.size(), able, null)) {
         class_2561 text = class_2561.method_30163(line);
         try {
            to.method_9226(() -> text, false);
         } catch (NoSuchMethodError e) {
            // Before 1.20.
            to.method_9226(text, false);
         }
      }

      return relay.phones();
   }
}
