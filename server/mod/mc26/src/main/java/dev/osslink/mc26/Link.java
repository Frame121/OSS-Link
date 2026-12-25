package dev.osslink.mc26;

import dev.osslink.core.Relay;
import dev.osslink.mod.Setup;
import java.util.UUID;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Minecraft 26: as before, with other names in Fabric. */
public final class Link implements ModInitializer {
   @Override
   public void onInitialize() {
      Relay relay = Setup.relay();
      register(PayloadTypeRegistry.serverboundPlay());
      register(PayloadTypeRegistry.clientboundPlay());
      ServerPlayNetworking.registerGlobalReceiver(Bytes.TYPE, (bytes, context) -> {
         MinecraftServer server = context.server();
         UUID id = context.player().getUUID();
         relay.receive(id, true, Bytes.of(bytes), frame -> {
            ServerPlayer to = server.getPlayerList().getPlayer(id);
            if (to != null && ServerPlayNetworking.canSend(to, Bytes.TYPE)) {
               ServerPlayNetworking.send(to, new Bytes(frame));
            }
         });
      });
      Setup.command(() -> Status.register(relay));
      ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> relay.left(handler.player.getUUID()));
   }

   private static void register(PayloadTypeRegistry<RegistryFriendlyByteBuf> kind) {
      try {
         kind.register(Bytes.TYPE, Bytes.CODEC);
      } catch (IllegalArgumentException e) {
         // OSS Phone is in this game too and was first.
      }
   }
}
