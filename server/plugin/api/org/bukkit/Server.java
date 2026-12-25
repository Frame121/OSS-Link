package org.bukkit;
public interface Server {
   org.bukkit.entity.Player getPlayer(java.util.UUID id);
   org.bukkit.plugin.messaging.Messenger getMessenger();
   org.bukkit.plugin.PluginManager getPluginManager();
}
