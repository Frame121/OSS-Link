package net.fabricmc.fabric.api.networking.v1;

import net.fabricmc.fabric.api.event.Event;
import net.minecraft.class_3244;
import net.minecraft.server.MinecraftServer;

public final class ServerPlayConnectionEvents {
   public static final Event<Disconnect> DISCONNECT = null;

   public interface Disconnect {
      void onPlayDisconnect(class_3244 handler, MinecraftServer server);
   }
}
