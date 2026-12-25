package dev.osslink.mc1_20_5;

import dev.osslink.core.Relay;
import dev.osslink.mod.Setup;
import java.util.List;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** /osslink, for operators and the console; in a world opened to friends for everybody. It only shows numbers. */
final class Status {
   private Status() {
   }

   static void register(Relay relay) {
      CommandRegistrationCallback.EVENT.register((commands, access, where) -> commands.register(Commands.literal("osslink")
         .requires(s -> may(s) || s.getServer() != null && !s.getServer().isDedicatedServer())
         .executes(c -> show(relay, c.getSource()))));
   }

   private static int show(Relay relay, CommandSourceStack to) {
      List<ServerPlayer> players = to.getServer().getPlayerList().getPlayers();
      int able = (int)players.stream().filter(p -> ServerPlayNetworking.canSend(p, Bytes.TYPE)).count();
      for (String line : relay.report(Setup.version(), players.size(), able, null)) {
         to.sendSuccess(() -> Component.literal(line), false);
      }

      return relay.phones();
   }

   private static boolean may(CommandSourceStack who) {
      try {
         return Now.may(who);
      } catch (LinkageError e) {
         // Before 1.21.11 permissions were numbers.
         try {
            return (Boolean)CommandSourceStack.class.getMethod("method_9259", int.class).invoke(who, 2);
         } catch (ReflectiveOperationException f) {
            return who.getEntity() == null;
         }
      }
   }

   /** Apart, because older versions don't have these classes. */
   private static final class Now {
      static boolean may(CommandSourceStack who) {
         return Commands.hasPermission(Commands.LEVEL_GAMEMASTERS).test(who);
      }
   }
}
