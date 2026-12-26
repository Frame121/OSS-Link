package org.bukkit.plugin.java;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;

public abstract class JavaPlugin extends org.bukkit.plugin.PluginBase {
   public void onEnable() {}
   public void onDisable() {}
   public void saveDefaultConfig() { throw new Error(); }
   public org.bukkit.configuration.file.FileConfiguration getConfig() { throw new Error(); }
   public final org.bukkit.Server getServer() { throw new Error(); }
   public final boolean isEnabled() { throw new Error(); }
   public final org.bukkit.plugin.PluginDescriptionFile getDescription() { throw new Error(); }
   public boolean onCommand(CommandSender s, Command c, String l, String[] a) { throw new Error(); }
}
