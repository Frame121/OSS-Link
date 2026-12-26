package org.bukkit;
public interface Server {
   int getPort();
   java.util.Collection<? extends org.bukkit.entity.Player> getOnlinePlayers();
   org.bukkit.entity.Player getPlayer(java.util.UUID id);
   org.bukkit.plugin.messaging.Messenger getMessenger();
   org.bukkit.plugin.PluginManager getPluginManager();
}
