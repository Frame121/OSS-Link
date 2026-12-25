package dev.osslink.core;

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

   /** @param rate bytes a second each player may send; for a moment it may be four times as much */
   public Relay(int rate, Sight sight) {
      this.rate = Math.max(16 * 1024, rate);
      this.burst = (int)Math.min(Integer.MAX_VALUE, Math.max(4L * this.rate, 4L * Frames.MAX_FRAME));
      this.sight = sight;
   }

   /** Something came from a player. */
   public void receive(UUID player, boolean allowed, byte[] frame, Line line) {
      if (frame == null || frame.length == 0 || frame.length > Frames.MAX_FRAME) {
         return;
      }

      List<Out> out = new ArrayList<Out>();
      synchronized (this) {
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
            case Frames.BYE:
               this.forget(player, out);
               break;
            default:
               break;
         }
      }

      flush(out);
   }

   /** A player left. */
   public void left(UUID player) {
      List<Out> out = new ArrayList<Out>();
      synchronized (this) {
         this.forget(player, out);
      }

      flush(out);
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
         out.add(new Out(line, Frames.refused(Frames.OTHER_VERSION)));
         return;
      }

      if (f.length < 18 || f.length > 18 + Frames.MAX_NOTE) {
         return;
      }

      if (!allowed) {
         this.forget(player, out);
         out.add(new Out(line, Frames.refused(Frames.NOT_ALLOWED)));
         return;
      }

      UUID id = uuid(f, 2);
      Phone holder = this.byId.get(id);
      if (holder != null && !holder.player.equals(player)) {
         // The player the id belongs to always gets it; else whoever was first keeps it.
         if (!id.equals(player)) {
            out.add(new Out(line, Frames.refused(Frames.ID_TAKEN)));
            return;
         }

         this.forget(holder.player, out);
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
      out.add(new Out(to.line, Frames.from(Frames.FROM, from.id, f)));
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
      out.add(new Out(to.line, Frames.from(Frames.NOTED, from.near, f)));
   }

   private void forget(UUID player, List<Out> out) {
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

   private static void flush(List<Out> out) {
      for (Out o : out) {
         o.line.send(o.frame);
      }
   }

   private static UUID uuid(byte[] b, int at) {
      ByteBuffer w = ByteBuffer.wrap(b, at, 16);
      return new UUID(w.getLong(), w.getLong());
   }
}
