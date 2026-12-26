package dev.osslink.core;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Hands what one phone sends to the phone it is for. Knows nothing of Minecraft, and can't read what it carries:
 * the phones encrypt it for each other. May be used from any thread.
 */
public final class Relay {
   /** The way to a player. */
   public interface Line {
      void send(byte[] frame);
   }

   /** Says whether one player may know that another is here (vanished players). */
   public interface Sight {
      boolean sees(UUID player, UUID other);
   }

   private static final class Phone {
      final UUID player;
      final UUID id;
      Line line;
      byte[] note = new byte[0];
      /** The name they have for players close by (Air), or null. */
      UUID near;
      /** Whom they wrote to or heard from: these are told when they leave. */
      final Set<UUID> spoken = new LinkedHashSet<UUID>();
      double budget;
      long at;

      Phone(UUID player, UUID id, Line line) {
         this.player = player;
         this.id = id;
         this.line = line;
      }
   }

   /** A frame that is to be sent once the lock is free. */
   private static final class Out {
      final Line line;
      final byte[] frame;

      Out(Line line, byte[] frame) {
         this.line = line;
         this.frame = frame;
      }
   }

   private final int rate;
   private final int burst;
   private final Sight sight;
   private final Map<UUID, Phone> byPlayer = new HashMap<UUID, Phone>();
   private final Map<UUID, Phone> byId = new HashMap<UUID, Phone>();
   private final Map<UUID, Phone> byNear = new HashMap<UUID, Phone>();
   private long frames;
   private long bytes;
   private long dropped;
   private final long since = System.nanoTime();
   private long passedAt;
   /** Players whose phone was turned away, and why. */
   private final Map<UUID, Byte> refused = new HashMap<UUID, Byte>();
   private long errors;
   private long errorAt;
   private String error;
   /** Carries calls too, if the owner switched that on. */
   private Turn turn;
   private InetAddress turnAddress;
   private String turnTrouble;

   /** @param rate bytes a second each player may send; for a moment it may be four times as much */
   public Relay(int rate, Sight sight) {
      this.rate = Math.max(16 * 1024, rate);
      this.burst = (int)Math.min(Integer.MAX_VALUE, Math.max(4L * this.rate, 4L * Frames.MAX_FRAME));
      this.sight = sight;
   }

   /**
    * Lets it carry calls as well.
    *
    * @param port 0: not; -1: the number of the game's own port, but UDP
    * @param address of this server for everybody outside; empty: as each player reaches it
    */
   public synchronized void calls(int port, int gamePort, String address, int rate) {
      if (port == 0) {
         return;
      }

      int at = port < 0 ? gamePort : port;
      try {
         if (at <= 0 || at > 65535) {
            throw new IllegalArgumentException("the game's port is not known here: set calls-port to a number");
         }

         this.turnAddress = address == null || address.trim().isEmpty() ? null : InetAddress.getByName(address.trim());
         this.turn = new Turn(at, rate, false);
      } catch (java.io.IOException e) {
         this.turnTrouble = "port " + at + " (UDP): " + e.getMessage();
      } catch (IllegalArgumentException e) {
         this.turnTrouble = e.getMessage();
      }

      if (this.turnTrouble != null) {
         System.err.println("[OSS Link] calls are not carried, " + this.turnTrouble);
      }
   }

   /** The server stops, or the plugin is switched off. */
   public synchronized void close() {
      if (this.turn != null) {
         this.turn.close();
         this.turn = null;
      }
   }

   /** Something came from a player. */
   public void receive(UUID player, boolean allowed, byte[] frame, Line line) {
      if (frame == null || frame.length == 0 || frame.length > Frames.MAX_FRAME) {
         return;
      }

      List<Out> out = new ArrayList<Out>();
      synchronized (this) {
         try {
            this.read(player, allowed, frame, line, out);
         } catch (RuntimeException e) {
            this.failed(e);
         }
      }

      this.flush(out);
   }

   private void read(UUID player, boolean allowed, byte[] frame, Line line, List<Out> out) {
      switch (frame[0]) {
         case Frames.HELLO:
            this.hello(player, allowed, frame, line, out);
            break;
         case Frames.TO:
            this.pass(player, frame, out);
            break;
         case Frames.NEAR:
            this.near(player, frame);
            break;
         case Frames.NOTE:
            this.note(player, frame, out);
            break;
         case Frames.CALLS:
            this.callsFor(player, frame, line, out);
            break;
         case Frames.BYE:
            this.refused.remove(player);
            this.forget(player, out);
            break;
         default:
            break;
      }
   }

   /** A player left. */
   public void left(UUID player) {
      List<Out> out = new ArrayList<Out>();
      synchronized (this) {
         this.refused.remove(player);
         this.forget(player, out);
      }

      this.flush(out);
   }

   /** How many phones are here. */
   public synchronized int phones() {
      return this.byPlayer.size();
   }

   /** Frames and bytes handed on, and frames dropped because somebody sent too much. */
   public synchronized long[] counts() {
      return new long[]{this.frames, this.bytes, this.dropped};
   }

   private void hello(UUID player, boolean allowed, byte[] f, Line line, List<Out> out) {
      if (f.length < 2) {
         return;
      }

      if (f[1] != Frames.VERSION) {
         if (!this.byPlayer.containsKey(player)) {
            this.refused.put(player, Frames.OTHER_VERSION);
         }

         out.add(new Out(line, Frames.refused(Frames.OTHER_VERSION)));
         return;
      }

      if (f.length < 18 || f.length > 18 + Frames.MAX_NOTE) {
         return;
      }

      if (!allowed) {
         this.forget(player, out);
         this.refused.put(player, Frames.NOT_ALLOWED);
         out.add(new Out(line, Frames.refused(Frames.NOT_ALLOWED)));
         return;
      }

      UUID id = uuid(f, 2);
      Phone holder = this.byId.get(id);
      if (holder != null && !holder.player.equals(player)) {
         // The player the id belongs to always gets it; else whoever was first keeps it.
         if (!id.equals(player)) {
            if (!this.byPlayer.containsKey(player)) {
               this.refused.put(player, Frames.ID_TAKEN);
            }

            out.add(new Out(line, Frames.refused(Frames.ID_TAKEN)));
            return;
         }

         this.forget(holder.player, out);
         this.refused.put(holder.player, Frames.ID_TAKEN);
         out.add(new Out(holder.line, Frames.refused(Frames.ID_TAKEN)));
      }

      Phone p = this.byPlayer.get(player);
      if (p == null || !p.id.equals(id)) {
         this.forget(player, out);
         p = new Phone(player, id, line);
         p.budget = this.burst;
         p.at = System.nanoTime();
         this.byPlayer.put(player, p);
         this.byId.put(id, p);
      }

      this.refused.remove(player);
      p.line = line;
      p.note = Arrays.copyOfRange(f, 18, f.length);
      out.add(new Out(line, Frames.welcome(this.rate)));
   }

   private void pass(UUID player, byte[] f, List<Out> out) {
      Phone from = this.byPlayer.get(player);
      if (from == null || f.length < 18) {
         return;
      }

      UUID id = uuid(f, 1);
      if (!this.pays(from, f.length)) {
         out.add(new Out(from.line, Frames.gone(id)));
         return;
      }

      Phone to = this.byId.get(id);
      if (to == null) {
         // Not a phone's id. Servers without account checks call players by ids of their own: say who that is.
         Phone other = this.byPlayer.get(id);
         if (other != null && other != from && other.note.length > 0 && this.sight.sees(player, other.player)) {
            out.add(new Out(from.line, Frames.moved(id, other.note)));
            return;
         }
      }

      // Someone who already wrote to them knows they are here.
      if (to == null || to == from || !from.spoken.contains(to.player) && !this.sight.sees(player, to.player)) {
         out.add(new Out(from.line, Frames.gone(id)));
         return;
      }

      from.spoken.add(to.player);
      to.spoken.add(player);
      this.frames++;
      this.bytes += f.length;
      this.passedAt = System.nanoTime();
      out.add(new Out(to.line, Frames.from(Frames.FROM, from.id, f)));
   }

   private void callsFor(UUID player, byte[] f, Line line, List<Out> out) {
      if (!this.byPlayer.containsKey(player)) {
         return;
      }

      InetAddress at = this.turnAddress;
      if (at == null && (f.length == 5 || f.length == 17)) {
         try {
            at = InetAddress.getByAddress(Arrays.copyOfRange(f, 1, f.length));
         } catch (UnknownHostException e) {
            // None, then.
         }
      }

      if (this.turn == null || at == null) {
         out.add(new Out(line, Frames.callsBy(0, new byte[0], "", "")));
         return;
      }

      String[] in = this.turn.admit(player, at);
      out.add(new Out(line, Frames.callsBy(this.turn.port(), at.getAddress(), in[0], in[1])));
   }

   private boolean pays(Phone from, int size) {
      long now = System.nanoTime();
      from.budget = Math.min(this.burst, from.budget + (now - from.at) / 1.0E9 * this.rate);
      from.at = now;
      if (from.budget < size) {
         this.dropped++;
         return false;
      }

      from.budget -= size;
      return true;
   }

   private void near(UUID player, byte[] f) {
      Phone p = this.byPlayer.get(player);
      if (p == null || f.length != 1 && f.length != 17) {
         return;
      }

      if (p.near != null) {
         this.byNear.remove(p.near);
         p.near = null;
      }

      UUID name = f.length == 17 ? uuid(f, 1) : null;
      if (name != null && !this.byNear.containsKey(name)) {
         p.near = name;
         this.byNear.put(name, p);
      }
   }

   /** Air: a short note between players close by, who only have names for each other. */
   private void note(UUID player, byte[] f, List<Out> out) {
      Phone from = this.byPlayer.get(player);
      if (from == null || from.near == null || f.length < 18) {
         return;
      }

      UUID name = uuid(f, 1);
      Phone to = this.byNear.get(name);
      if (!this.pays(from, f.length) || to == null || to == from || !this.sight.sees(player, to.player)) {
         out.add(new Out(from.line, Frames.nobody(name)));
         return;
      }

      this.frames++;
      this.bytes += f.length;
      this.passedAt = System.nanoTime();
      out.add(new Out(to.line, Frames.from(Frames.NOTED, from.near, f)));
   }

   private void forget(UUID player, List<Out> out) {
      if (this.turn != null) {
         this.turn.revoke(player);
      }

      Phone p = this.byPlayer.remove(player);
      if (p == null) {
         return;
      }

      this.byId.remove(p.id);
      if (p.near != null) {
         this.byNear.remove(p.near);
      }

      for (UUID o : p.spoken) {
         Phone other = this.byPlayer.get(o);
         if (other != null) {
            other.spoken.remove(player);
            out.add(new Out(other.line, Frames.gone(p.id)));
         }
      }
   }

   /** One phone that can't be reached must not keep the others from getting theirs. */
   private void flush(List<Out> out) {
      for (Out o : out) {
         try {
            o.line.send(o.frame);
         } catch (RuntimeException e) {
            this.failed(e);
         } catch (LinkageError e) {
            this.failed(e);
         }
      }
   }

   private synchronized void failed(Throwable e) {
      if (this.errors++ == 0) {
         System.err.println("[OSS Link] the first error (/osslink counts them):");
         e.printStackTrace();
      }

      this.error = e.toString();
      this.errorAt = System.nanoTime();
   }

   /**
    * What /osslink says, line by line.
    *
    * @param players how many are on the server
    * @param able how many of them have a phone that knows OSS Link
    * @param problem why nothing can work at all, or null
    */
   public synchronized List<String> report(String version, int players, int able, String problem) {
      long now = System.nanoTime();
      int here = this.byPlayer.size();
      int[] why = new int[4];
      for (byte w : this.refused.values()) {
         why[w]++;
      }

      able = Math.max(able, here + this.refused.size());
      boolean trouble = this.errors > 0 && now - this.errorAt < 300_000_000_000L;
      List<String> l = new ArrayList<String>();
      l.add("OSS Link " + version + ": " + (problem != null ? "NOT WORKING, " + problem : trouble ? "running, but with errors" : "working")
         + " (running for " + time(now - this.since) + ")");
      l.add("Phones: " + here + " connected. " + able + " of " + players + (players == 1 ? " player has" : " players have")
         + " a phone that knows OSS Link");
      tell(l, why[Frames.OTHER_VERSION], "of another version of OSS Link: update the phone or the server");
      tell(l, why[Frames.NOT_ALLOWED], "without the permission osslink.use");
      tell(l, why[Frames.ID_TAKEN], "with the account of somebody else who is here");
      tell(l, able - here - this.refused.size(), "asleep until it is needed, or switched off");
      l.add("Can be used now: " + (problem != null ? "no" : here >= 2 ? "yes, by " + here + " phones" : "not yet, it takes two connected phones"));
      l.add("Passed on: " + this.frames + " messages, " + (this.bytes + 1023) / 1024 + " KB"
         + (this.frames == 0 ? "" : ", the last one " + time(now - this.passedAt) + " ago") + ". Dropped for sending too much: " + this.dropped);
      if (this.turn != null) {
         long[] c = this.turn.counts();
         l.add("Calls: carried on port " + this.turn.port() + " (UDP), " + c[0] + " open, " + (c[1] + 1023) / 1024 + " KB. Dropped for sending too much: " + c[2]);
      } else {
         l.add("Calls: " + (this.turnTrouble != null ? "NOT carried, " + this.turnTrouble : "not carried (calls-port is 0)"));
      }

      l.add("Errors: " + this.errors + (this.errors == 0 ? "" : ", the last one " + time(now - this.errorAt) + " ago: " + this.error));
      return l;
   }

   private static void tell(List<String> l, int n, String what) {
      if (n > 0) {
         l.add("  not connected: " + n + " " + what);
      }
   }

   private static String time(long ns) {
      long s = Math.max(0L, ns / 1_000_000_000L);
      return s < 60 ? s + " s" : s < 3600 ? s / 60 + " min" : s < 86400 ? s / 3600 + " h " + s / 60 % 60 + " min" : s / 86400 + " d " + s / 3600 % 24 + " h";
   }

   private static UUID uuid(byte[] b, int at) {
      ByteBuffer w = ByteBuffer.wrap(b, at, 16);
      return new UUID(w.getLong(), w.getLong());
   }
}
