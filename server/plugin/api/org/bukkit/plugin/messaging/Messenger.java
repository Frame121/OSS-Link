package org.bukkit.plugin.messaging;
public interface Messenger {
   boolean isIncomingChannelRegistered(org.bukkit.plugin.Plugin p, String c);
   boolean isOutgoingChannelRegistered(org.bukkit.plugin.Plugin p, String c);
   void registerOutgoingPluginChannel(org.bukkit.plugin.Plugin p, String c);
   PluginMessageListenerRegistration registerIncomingPluginChannel(org.bukkit.plugin.Plugin p, String c, PluginMessageListener l);
}
