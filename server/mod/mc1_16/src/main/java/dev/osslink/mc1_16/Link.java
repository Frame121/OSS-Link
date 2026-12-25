package dev.osslink.mc1_16;

import dev.osslink.core.Frames;
import dev.osslink.core.Relay;
import dev.osslink.mod.Setup;
import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.class_2540;
import net.minecraft.class_2960;
import net.minecraft.class_3222;

/**
 * Minecraft 1.16.5 to 1.20.4: packets are a channel's name and bytes. Written with Fabric's own names for the game's
 * classes, which are the same in all these versions (api/ says what they are).
 */
public final class Link implements ModInitializer {
   private static final class_2960 CHANNEL = new class_2960(Frames.CHANNEL);

   @Override
   public void onInitialize() {
      Relay relay = Setup.relay();
      ServerPlayNetworking.registerGlobalReceiver(CHANNEL, (server, player, handler, buf, answer) -> {
         byte[] data = new byte[buf.readableBytes()];
         buf.readBytes(data);
         UUID id = player.method_5667();
         relay.receive(id, true, data, frame -> {
            class_3222 to = server.method_3760().method_14602(id);
            if (to != null && ServerPlayNetworking.canSend(to, CHANNEL)) {
               ServerPlayNetworking.send(to, CHANNEL, new class_2540(Unpooled.wrappedBuffer(frame)));
            }
         });
      });
      Setup.command(() -> Status.register(relay, CHANNEL));
      ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> relay.left(handler.field_14140.method_5667()));
   }
}
