package dev.osslink.plugin;

import dev.osslink.core.Frames;
import dev.osslink.core.Relay;
import java.util.UUID;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;

/** The relay on Spigot, Paper and what comes from them. Uses only what the Bukkit API has had since 1.8. */
public final class OssLinkPlugin extends JavaPlugin implements PluginMessageListener, Listener {
   private Relay relay;

   @Override
   public void onEnable() {
      this.saveDefaultConfig();
      this.relay = new Relay(this.getConfig().getInt("kilobytes-per-second", 256) * 1024, new Relay.Sight() {
         @Override
         public boolean sees(UUID player, UUID other) {
            Player a = OssLinkPlugin.this.getServer().getPlayer(player);
            Player b = OssLinkPlugin.this.getServer().getPlayer(other);
            return a != null && b != null && a.canSee(b);
         }
      });
      this.getServer().getMessenger().registerOutgoingPluginChannel(this, Frames.CHANNEL);
      this.getServer().getMessenger().registerIncomingPluginChannel(this, Frames.CHANNEL, this);
      this.getServer().getPluginManager().registerEvents(this, this);
   }

   @Override
   public void onPluginMessageReceived(String channel, Player player, byte[] data) {
      if (!Frames.CHANNEL.equals(channel)) {
         return;
      }

      final UUID id = player.getUniqueId();
      this.relay.receive(id, player.hasPermission("osslink.use"), data, new Relay.Line() {
         @Override
         public void send(byte[] frame) {
            Player to = OssLinkPlugin.this.getServer().getPlayer(id);
            if (to != null && OssLinkPlugin.this.isEnabled()) {
               to.sendPluginMessage(OssLinkPlugin.this, Frames.CHANNEL, frame);
            }
         }
      });
   }

   @EventHandler
   public void onQuit(PlayerQuitEvent e) {
      this.relay.left(e.getPlayer().getUniqueId());
   }

   @Override
   public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
      long[] n = this.relay.counts();
      sender.sendMessage("OSS Link " + this.getDescription().getVersion() + ": " + this.relay.phones() + " phones here, " + n[0]
         + " messages (" + (n[1] + 1023) / 1024 + " KB) passed on, " + n[2] + " dropped for sending too much");
      return true;
   }
}
