package dev.osslink.mc26;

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
         .requires(s -> Commands.hasPermission(Commands.LEVEL_GAMEMASTERS).test(s) || s.getServer() != null && !s.getServer().isDedicatedServer())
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
}
