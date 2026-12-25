package org.bukkit.plugin.messaging;
public interface PluginMessageRecipient { void sendPluginMessage(org.bukkit.plugin.Plugin p, String c, byte[] d); java.util.Set<String> getListeningPluginChannels(); }
