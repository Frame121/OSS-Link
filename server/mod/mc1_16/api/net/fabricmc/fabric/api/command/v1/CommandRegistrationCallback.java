package net.fabricmc.fabric.api.command.v1;

import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.class_2168;

public interface CommandRegistrationCallback {
   Event<CommandRegistrationCallback> EVENT = null;

   void register(CommandDispatcher<class_2168> dispatcher, boolean dedicated);
}
