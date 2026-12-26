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
import org.bukkit.plugin.messaging.Messenger;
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
      this.relay.calls(this.getConfig().getInt("calls-port", 0), this.getServer().getPort(), this.getConfig().getString("calls-address", ""),
         this.getConfig().getInt("calls-kilobytes-per-second", 1024) * 1024);
      this.getServer().getMessenger().registerOutgoingPluginChannel(this, Frames.CHANNEL);
      this.getServer().getMessenger().registerIncomingPluginChannel(this, Frames.CHANNEL, this);
      this.getServer().getPluginManager().registerEvents(this, this);
   }

   @Override
   public void onDisable() {
      if (this.relay != null) {
         this.relay.close();
      }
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
      int able = 0;
      for (Player p : this.getServer().getOnlinePlayers()) {
         if (p.getListeningPluginChannels().contains(Frames.CHANNEL)) {
            able++;
         }
      }

      Messenger m = this.getServer().getMessenger();
      boolean open = m.isIncomingChannelRegistered(this, Frames.CHANNEL) && m.isOutgoingChannelRegistered(this, Frames.CHANNEL);
      for (String line : this.relay.report(this.getDescription().getVersion(), this.getServer().getOnlinePlayers().size(), able,
         open ? null : "the server closed its channel: restart the server")) {
         sender.sendMessage(line);
      }

      return true;
   }
}
