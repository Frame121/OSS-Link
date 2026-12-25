package org.bukkit.entity;
public interface Player extends org.bukkit.command.CommandSender, org.bukkit.plugin.messaging.PluginMessageRecipient {
   java.util.UUID getUniqueId();
   boolean canSee(Player p);
}
