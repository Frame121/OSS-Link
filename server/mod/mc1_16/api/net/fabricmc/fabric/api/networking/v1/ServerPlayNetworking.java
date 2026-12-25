package net.fabricmc.fabric.api.networking.v1;

import net.minecraft.class_2540;
import net.minecraft.class_2960;
import net.minecraft.class_3222;
import net.minecraft.class_3244;
import net.minecraft.server.MinecraftServer;

public final class ServerPlayNetworking {
   public static boolean registerGlobalReceiver(class_2960 channel, PlayChannelHandler h) { throw new Error(); }
   public static boolean canSend(class_3222 to, class_2960 channel) { throw new Error(); }
   public static void send(class_3222 to, class_2960 channel, class_2540 b) { throw new Error(); }

   public interface PlayChannelHandler {
      void receive(MinecraftServer server, class_3222 player, class_3244 handler, class_2540 b, PacketSender answer);
   }
}
