package dev.osslink.core;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Carries calls, and the picture for the app on a real phone, where two devices can't reach each other directly: a TURN server
 * (RFC 8656, over UDP) as every browser knows it. What it carries is encrypted between the two ends.
 *
 * <p>Unlike others it needs a single port, for the ones it serves and for everybody they talk to, so that it can use the number
 * of the game's own port. Who a packet is for is seen from where it comes and from the names in the first messages of a
 * connection (ICE). Only players who are here may use it, each with a password of their own.
 */
public final class Turn {
   private static final int MAGIC = 0x2112A442;
   private static final String REALM = "osslink";
   private static final int ALLOCATE = 3;
   private static final int REFRESH = 4;
   private static final int SEND = 6;
   private static final int DATA = 7;
   private static final int PERMIT = 8;
   private static final int CHANNEL = 9;
   private static final int LIFE = 600;
   private static final long PERMIT_NS = 300_000_000_000L;
   private static final long CHANNEL_NS = 600_000_000_000L;
   private static final int MOST_EACH = 8;
   private static final int MOST_PEERS = 64;
   /** Addresses with their ports whose packets one place gets: far more than a call needs, far fewer than there is room for. */
   private static final int MOST_KNOWN = 256;

   private static final class User {
      final UUID player;
      final String name;
      final String password;
      final byte[] key;
      /** The server as this player reaches it. */
      final InetAddress seen;
      int open;
      double budget;
      long at = System.nanoTime();

      User(UUID player, String name, String password, InetAddress seen) {
         this.player = player;
         this.name = name;
         this.password = password;
         this.seen = seen;
         try {
            this.key = MessageDigest.getInstance("MD5").digest((name + ":" + REALM + ":" + password).getBytes(StandardCharsets.UTF_8));
         } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
         }
      }
   }

   private static final class Allocation {
      final User user;
      final InetSocketAddress client;
      final byte[] id;
      long until;
      /** The name of its side in ICE. */
      String ice;
      /** The other one, if that is served here too. */
      Allocation partner;
      /** How many entries of {@link #peers} are its own. */
      int known;
      final Map<InetAddress, Long> permits = new HashMap<InetAddress, Long>();
      final Map<Integer, InetSocketAddress> channels = new HashMap<Integer, InetSocketAddress>();
      final Map<InetSocketAddress, Integer> numbers = new HashMap<InetSocketAddress, Integer>();
      final Map<Integer, Long> channelUntil = new HashMap<Integer, Long>();

      Allocation(User user, InetSocketAddress client, byte[] id) {
         this.user = user;
         this.client = client;
         this.id = id;
      }
   }

   private final DatagramSocket socket;
   private final int rate;
   /** Lets it talk to addresses in private networks: for tests only, the server's own network is nobody's business. */
   private final boolean anywhere;
   private final SecureRandom random = new SecureRandom();
   private final byte[] secret = new byte[20];
   private final Map<UUID, User> players = new HashMap<UUID, User>();
   private final Map<String, User> names = new HashMap<String, User>();
   private final Map<InetSocketAddress, Allocation> clients = new HashMap<InetSocketAddress, Allocation>();
   private final Map<InetSocketAddress, Allocation> peers = new HashMap<InetSocketAddress, Allocation>();
   private final Map<String, Allocation> ice = new HashMap<String, Allocation>();
   private Set<InetAddress> here = addresses();
   private long looked = System.nanoTime();
   private long swept = System.nanoTime();
   private long bytes;
   private long dropped;

   /** @param rate bytes a second for each player, both ways together */
   public Turn(int port, int rate, boolean anywhere) throws SocketException {
      this.socket = new DatagramSocket(port);
      this.rate = Math.max(32 * 1024, rate);
      this.anywhere = anywhere;
      this.random.nextBytes(this.secret);
      try {
         this.socket.setReceiveBufferSize(1 << 20);
         this.socket.setSendBufferSize(1 << 20);
      } catch (SocketException e) {
         // As large as the system likes, then.
      }

      Thread t = new Thread(new Runnable() {
         @Override
         public void run() {
            Turn.this.listen();
         }
      }, "osslink-turn");
      t.setDaemon(true);
      t.start();
   }

   public int port() {
      return this.socket.getLocalPort();
   }

   public void close() {
      this.socket.close();
   }

   /** Name and password for a player. {@code seen}: the address by which they reach this server; others are told to go there. */
   public synchronized String[] admit(UUID player, InetAddress seen) {
      User u = this.players.get(player);
      if (u == null || !u.seen.equals(seen)) {
         this.revoke(player);
         u = new User(player, this.word(9), this.word(18), seen);
         u.budget = this.rate * 2.0;
         this.players.put(player, u);
         this.names.put(u.name, u);
      }

      return new String[]{u.name, u.password};
   }

   /** The player left: what they had open ends. */
   public synchronized void revoke(UUID player) {
      User u = this.players.remove(player);
      if (u == null) {
         return;
      }

      this.names.remove(u.name);
      for (Allocation a : this.clients.values().toArray(new Allocation[0])) {
         if (a.user == u) {
            this.end(a);
         }
      }
   }

   /** Open connections, bytes carried, packets dropped because somebody sent too much. */
   public synchronized long[] counts() {
      return new long[]{this.clients.size(), this.bytes, this.dropped};
   }

   private String word(int n) {
      byte[] b = new byte[n];
      this.random.nextBytes(b);
      return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b);
   }

   private void listen() {
      byte[] buffer = new byte[65536];
      while (!this.socket.isClosed()) {
         DatagramPacket p = new DatagramPacket(buffer, buffer.length);
         try {
            this.socket.receive(p);
         } catch (IOException e) {
            // Windows tells of a receiver that is gone this way.
            continue;
         }

         try {
            synchronized (this) {
               this.packet((InetSocketAddress)p.getSocketAddress(), Arrays.copyOf(buffer, p.getLength()));
               this.sweep();
            }
         } catch (RuntimeException e) {
            // Nonsense from anybody must not end this for everybody.
         }
      }
   }

   // ------------------------------------------------------------------ what comes in

   private void packet(InetSocketAddress from, byte[] b) {
      if (b.length < 4) {
         return;
      }

      int first = b[0] & 0xFF;
      if (first >= 0x40 && first < 0x50) {
         Allocation a = this.clients.get(from);
         if (a != null) {
            this.channelData(a, b);
         }

         return;
      }

      Stun m = Stun.read(b);
      if (m != null) {
         if (m.method == SEND && m.kind == 1) {
            Allocation a = this.clients.get(from);
            InetSocketAddress to = m.address(0x12);
            byte[] data = m.get(0x13);
            if (a != null && to != null && data != null) {
               this.out(a, to, data);
            }

            return;
         }

         if (m.kind == 0 && (m.method == ALLOCATE || m.method == REFRESH || m.method == PERMIT || m.method == CHANNEL)) {
            this.request(from, m);
            return;
         }

         if (m.kind == 0 && m.method == 1) {
            String[] names = m.ice();
            if (names == null) {
               // Somebody asks for their own address.
               this.send(from, new Stun(0x101, m.id).address(0x20, from).bytes(null));
               return;
            }

            Allocation a = this.ice.get(names[0]);
            if (a != null && this.permitted(a, from.getAddress())) {
               this.learn(from, a);
            }
         }
      }

      Allocation a = this.peers.get(from);
      if (a != null && this.permitted(a, from.getAddress())) {
         this.in(a, from, b);
      }
   }

   private void learn(InetSocketAddress peer, Allocation a) {
      if (this.peers.get(peer) != a && this.peers.size() < 20_000 && a.known < MOST_KNOWN) {
         Allocation had = this.peers.put(peer, a);
         a.known++;
         if (had != null) {
            had.known--;
         }
      }
   }

   private boolean permitted(Allocation a, InetAddress who) {
      Long until = a.permits.get(who);
      return until != null && until - System.nanoTime() > 0;
   }

   /** From one that is served here to somebody. */
   private void out(Allocation a, InetSocketAddress to, byte[] data) {
      // A permission counts for every port of an address, so the port is looked at each time.
      if (!this.permitted(a, to.getAddress()) || !this.outside(a, to) || !this.pays(a.user, data.length)) {
         return;
      }

      Stun m = Stun.read(data);
      String[] names = m != null && m.kind == 0 && m.method == 1 ? m.ice() : null;
      if (names != null && !names[1].equals(a.ice)) {
         if (a.ice != null && this.ice.get(a.ice) == a) {
            this.ice.remove(a.ice);
         }

         a.ice = names[1];
         this.ice.put(a.ice, a);
      }

      if (to.equals(this.relayed(a))) {
         // Both are served here: nothing has to leave the house.
         Allocation b = names != null ? this.ice.get(names[0]) : a.partner;
         InetSocketAddress me = b == null ? null : this.relayed(b);
         if (b != null && b != a && this.clients.get(b.client) == b && this.permitted(b, me.getAddress())) {
            a.partner = b;
            if (b.partner == null || !this.clients.containsKey(b.partner.client)) {
               b.partner = a;
            }

            this.in(b, me, data);
         }

         return;
      }

      if (!this.peers.containsKey(to)) {
         this.learn(to, a);
      }

      this.bytes += data.length;
      this.send(to, data);
   }

   /** From somebody to one that is served here. */
   private void in(Allocation a, InetSocketAddress from, byte[] data) {
      if (!this.pays(a.user, data.length)) {
         return;
      }

      this.bytes += data.length;
      Integer channel = a.numbers.get(from);
      if (channel != null && a.channelUntil.get(channel) - System.nanoTime() > 0) {
         this.send(a.client, ByteBuffer.allocate(4 + data.length).putShort(channel.shortValue()).putShort((short)data.length).put(data).array());
         return;
      }

      byte[] id = new byte[12];
      this.random.nextBytes(id);
      this.send(a.client, new Stun(type(DATA, 1), id).address(0x12, from).put(0x13, data).bytes(null));
   }

   private void channelData(Allocation a, byte[] b) {
      int channel = (b[0] & 0xFF) << 8 | b[1] & 0xFF;
      int n = (b[2] & 0xFF) << 8 | b[3] & 0xFF;
      InetSocketAddress to = a.channels.get(channel);
      if (to != null && n <= b.length - 4 && a.channelUntil.get(channel) - System.nanoTime() > 0) {
         this.out(a, to, Arrays.copyOfRange(b, 4, 4 + n));
      }
   }

   private boolean pays(User u, int size) {
      long now = System.nanoTime();
      u.budget = Math.min(this.rate * 2.0, u.budget + (now - u.at) / 1.0E9 * this.rate);
      u.at = now;
      if (u.budget < size) {
         this.dropped++;
         return false;
      }

      u.budget -= size;
      return true;
   }

   // ------------------------------------------------------------------ requests

   private void request(InetSocketAddress from, Stun m) {
      String name = m.text(0x06);
      String nonce = m.text(0x15);
      if (m.get(0x08) == null || name == null || nonce == null) {
         this.refuse(from, m, 401, null, true);
         return;
      }

      if (!this.fresh(nonce)) {
         this.refuse(from, m, 438, null, true);
         return;
      }

      User u = this.names.get(name);
      if (u == null || !m.signed(u.key)) {
         this.refuse(from, m, 401, null, true);
         return;
      }

      Allocation a = this.clients.get(from);
      if (m.method == ALLOCATE) {
         this.allocate(from, m, u, a);
      } else if (a == null) {
         this.refuse(from, m, 437, u, false);
      } else if (a.user != u) {
         this.refuse(from, m, 441, u, false);
      } else if (m.method == REFRESH) {
         int life = this.life(m);
         if (life == 0) {
            this.end(a);
         } else {
            a.until = System.nanoTime() + life * 1_000_000_000L;
         }

         this.send(from, new Stun(type(REFRESH, 2), m.id).number(0x0D, life).bytes(u.key));
      } else if (m.method == PERMIT) {
         for (InetSocketAddress peer : m.addresses(0x12)) {
            if (!this.permit(a, peer)) {
               this.refuse(from, m, 403, u, false);
               return;
            }
         }

         this.send(from, new Stun(type(PERMIT, 2), m.id).bytes(u.key));
      } else {
         this.bind(from, m, a);
      }
   }

   private void allocate(InetSocketAddress from, Stun m, User u, Allocation a) {
      if (a != null && !Arrays.equals(a.id, m.id)) {
         this.refuse(from, m, 437, u, false);
         return;
      }

      byte[] way = m.get(0x19);
      byte[] family = m.get(0x17);
      if (way == null || way.length < 1 || way[0] != 17) {
         this.refuse(from, m, 442, u, false);
         return;
      }

      if (family != null && (family[0] == 2) != (u.seen.getAddress().length == 16)) {
         this.refuse(from, m, 440, u, false);
         return;
      }

      int life = Math.max(1, this.life(m));
      if (a == null) {
         if (u.open >= MOST_EACH) {
            this.refuse(from, m, 486, u, false);
            return;
         }

         a = new Allocation(u, from, m.id);
         u.open++;
         this.clients.put(from, a);
      }

      a.until = System.nanoTime() + life * 1_000_000_000L;
      this.send(from, new Stun(type(ALLOCATE, 2), m.id).address(0x16, this.relayed(a)).number(0x0D, life).address(0x20, from).bytes(u.key));
   }

   private void bind(InetSocketAddress from, Stun m, Allocation a) {
      byte[] n = m.get(0x0C);
      InetSocketAddress peer = m.address(0x12);
      int channel = n == null || n.length < 2 ? 0 : (n[0] & 0xFF) << 8 | n[1] & 0xFF;
      InetSocketAddress had = a.channels.get(channel);
      Integer other = peer == null ? null : a.numbers.get(peer);
      if (peer == null || channel < 0x4000 || channel > 0x4FFF || had != null && !had.equals(peer) || other != null && other != channel) {
         this.refuse(from, m, 400, a.user, false);
         return;
      }

      if (!this.permit(a, peer)) {
         this.refuse(from, m, 403, a.user, false);
         return;
      }

      a.channels.put(channel, peer);
      a.numbers.put(peer, channel);
      a.channelUntil.put(channel, System.nanoTime() + CHANNEL_NS);
      this.send(from, new Stun(type(CHANNEL, 2), m.id).bytes(a.user.key));
   }

   private boolean permit(Allocation a, InetSocketAddress peer) {
      InetAddress who = peer.getAddress();
      if (!this.outside(a, peer)) {
         return false;
      }

      if (!a.permits.containsKey(who) && a.permits.size() >= MOST_PEERS) {
         return false;
      }

      a.permits.put(who, System.nanoTime() + PERMIT_NS);
      return true;
   }

   /** Whether that is none of the server's own network. What a player says about where they reach us is not to be believed. */
   private boolean outside(Allocation a, InetSocketAddress peer) {
      InetAddress who = peer.getAddress();
      if (this.anywhere) {
         return true;
      }

      // Its own place here: that never leaves this class.
      if (who.equals(a.user.seen)) {
         return peer.getPort() == this.port();
      }

      if (who.isAnyLocalAddress() || who.isLoopbackAddress() || who.isLinkLocalAddress() || who.isSiteLocalAddress() || who.isMulticastAddress()
         || inner(who.getAddress())) {
         return false;
      }

      // This computer has other things that listen; here only we are for them.
      return peer.getPort() == this.port() || !this.here.contains(who);
   }

   /** The addresses of this computer. */
   private static Set<InetAddress> addresses() {
      Set<InetAddress> all = new HashSet<InetAddress>();
      try {
         for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            all.addAll(Collections.list(n.getInetAddresses()));
         }
      } catch (SocketException e) {
         // Those that are known, then.
      } catch (NullPointerException e) {
         // A computer without any (Java 8).
      }

      return all;
   }

   /** Private addresses that Java has no question for: carrier networks, IPv6's own, broadcast. */
   private static boolean inner(byte[] a) {
      int x = a[0] & 0xFF;
      return a.length == 16 ? (x & 0xFE) == 0xFC : x == 100 && (a[1] & 0xC0) == 64 || x == 0 || x >= 224;
   }

   private InetSocketAddress relayed(Allocation a) {
      return new InetSocketAddress(a.user.seen, this.port());
   }

   private int life(Stun m) {
      byte[] b = m.get(0x0D);
      return b == null || b.length < 4 ? LIFE : (int)Math.min(LIFE, ByteBuffer.wrap(b).getInt() & 0xFFFFFFFFL);
   }

   private void refuse(InetSocketAddress to, Stun m, int code, User u, boolean ask) {
      Stun s = new Stun(type(m.method, 3), m.id).put(0x09, new byte[]{0, 0, (byte)(code / 100), (byte)(code % 100)});
      if (ask) {
         s.put(0x14, REALM.getBytes(StandardCharsets.UTF_8)).put(0x15, this.nonce(hour()).getBytes(StandardCharsets.UTF_8));
      }

      this.send(to, s.bytes(u == null ? null : u.key));
   }

   private static long hour() {
      return System.nanoTime() / 3_600_000_000_000L;
   }

   private String nonce(long hour) {
      byte[] h = Stun.hmac(this.secret, ByteBuffer.allocate(8).putLong(hour).array(), 8);
      return String.format("%016x", ByteBuffer.wrap(h).getLong());
   }

   private boolean fresh(String nonce) {
      return nonce.equals(this.nonce(hour())) || nonce.equals(this.nonce(hour() - 1));
   }

   // ------------------------------------------------------------------ what ends

   private void end(Allocation a) {
      if (this.clients.get(a.client) != a) {
         return;
      }

      this.clients.remove(a.client);
      a.user.open--;
      if (a.ice != null && this.ice.get(a.ice) == a) {
         this.ice.remove(a.ice);
      }

      for (Iterator<Allocation> i = this.peers.values().iterator(); i.hasNext(); ) {
         if (i.next() == a) {
            i.remove();
         }
      }
   }

   private void sweep() {
      long now = System.nanoTime();
      if (now - this.swept < 5_000_000_000L) {
         return;
      }

      this.swept = now;
      if (now - this.looked > 60_000_000_000L) {
         this.looked = now;
         this.here = addresses();
      }

      for (Allocation a : this.clients.values().toArray(new Allocation[0])) {
         if (a.until - now < 0) {
            this.end(a);
            continue;
         }

         for (Iterator<Long> i = a.permits.values().iterator(); i.hasNext(); ) {
            if (i.next() - now < 0) {
               i.remove();
            }
         }

         for (Iterator<Map.Entry<Integer, Long>> i = a.channelUntil.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<Integer, Long> e = i.next();
            if (e.getValue() - now < 0) {
               a.numbers.remove(a.channels.remove(e.getKey()));
               i.remove();
            }
         }
      }
   }

   private void send(InetSocketAddress to, byte[] b) {
      try {
         this.socket.send(new DatagramPacket(b, b.length, to));
      } catch (IOException e) {
         // As if it got lost on its way.
      } catch (IllegalArgumentException e) {
         // Port 0 or the like.
      }
   }

   /** @param kind 0 request, 1 indication, 2 answer, 3 error */
   private static int type(int method, int kind) {
      return method & 0xF | (method & 0x70) << 1 | (method & 0xF80) << 2 | (kind & 1) << 4 | (kind & 2) << 7;
   }

   // ------------------------------------------------------------------ STUN messages

   static final class Stun {
      final int type;
      final int method;
      final int kind;
      final byte[] id;
      private byte[] raw;
      private final java.util.List<byte[]> values = new java.util.ArrayList<byte[]>();
      private final java.util.List<Integer> kinds = new java.util.ArrayList<Integer>();
      private int signedAt = -1;

      Stun(int type, byte[] id) {
         this.type = type;
         this.method = type & 0xF | (type & 0xE0) >> 1 | (type & 0x3E00) >> 2;
         this.kind = (type & 0x10) >> 4 | (type & 0x100) >> 7;
         this.id = id;
      }

      /** Null if it is none. */
      static Stun read(byte[] b) {
         if (b.length < 20 || (b[0] & 0xC0) != 0) {
            return null;
         }

         ByteBuffer w = ByteBuffer.wrap(b);
         int type = w.getShort();
         int length = w.getShort() & 0xFFFF;
         if (w.getInt() != MAGIC || length != b.length - 20 || length % 4 != 0) {
            return null;
         }

         byte[] id = new byte[12];
         w.get(id);
         Stun m = new Stun(type, id);
         m.raw = b;
         while (w.remaining() >= 4) {
            int at = w.position();
            int kind = w.getShort() & 0xFFFF;
            int n = w.getShort() & 0xFFFF;
            if (n > w.remaining()) {
               return null;
            }

            byte[] v = new byte[n];
            w.get(v);
            w.position(Math.min(b.length, w.position() + (4 - n % 4) % 4));
            // What stands behind the signature is not signed.
            if (m.signedAt < 0) {
               m.kinds.add(kind);
               m.values.add(v);
               if (kind == 0x08) {
                  m.signedAt = at;
               }
            }
         }

         return m;
      }

      byte[] get(int kind) {
         int i = this.kinds.indexOf(kind);
         return i < 0 ? null : this.values.get(i);
      }

      String text(int kind) {
         byte[] b = this.get(kind);
         return b == null ? null : new String(b, StandardCharsets.UTF_8);
      }

      /** The names of both sides in a check of ICE, the receiver's first; or null. */
      String[] ice() {
         String s = this.text(0x06);
         int at = s == null ? -1 : s.indexOf(':');
         return at <= 0 || at == s.length() - 1 ? null : new String[]{s.substring(0, at), s.substring(at + 1)};
      }

      InetSocketAddress address(int kind) {
         byte[] b = this.get(kind);
         return b == null ? null : this.plain(b);
      }

      java.util.List<InetSocketAddress> addresses(int kind) {
         java.util.List<InetSocketAddress> out = new java.util.ArrayList<InetSocketAddress>();
         for (int i = 0; i < this.kinds.size(); i++) {
            InetSocketAddress a = this.kinds.get(i) == kind ? this.plain(this.values.get(i)) : null;
            if (a != null) {
               out.add(a);
            }
         }

         return out;
      }

      private InetSocketAddress plain(byte[] b) {
         if (b.length != 8 && b.length != 20 || (b[1] == 1) != (b.length == 8)) {
            return null;
         }

         byte[] mask = this.mask();
         byte[] ip = new byte[b.length - 4];
         for (int i = 0; i < ip.length; i++) {
            ip[i] = (byte)(b[4 + i] ^ mask[i]);
         }

         int port = ((b[2] ^ mask[0]) & 0xFF) << 8 | (b[3] ^ mask[1]) & 0xFF;
         try {
            return new InetSocketAddress(InetAddress.getByAddress(ip), port);
         } catch (IOException e) {
            return null;
         }
      }

      private byte[] mask() {
         return ByteBuffer.allocate(16).putInt(MAGIC).put(this.id).array();
      }

      Stun address(int kind, InetSocketAddress a) {
         byte[] ip = a.getAddress().getAddress();
         byte[] mask = this.mask();
         byte[] b = new byte[4 + ip.length];
         b[1] = (byte)(ip.length == 4 ? 1 : 2);
         b[2] = (byte)(a.getPort() >> 8 ^ mask[0]);
         b[3] = (byte)(a.getPort() ^ mask[1]);
         for (int i = 0; i < ip.length; i++) {
            b[4 + i] = (byte)(ip[i] ^ mask[i]);
         }

         return this.put(kind, b);
      }

      Stun number(int kind, int n) {
         return this.put(kind, ByteBuffer.allocate(4).putInt(n).array());
      }

      Stun put(int kind, byte[] value) {
         this.kinds.add(kind);
         this.values.add(value);
         return this;
      }

      boolean signed(byte[] key) {
         byte[] theirs = this.get(0x08);
         if (theirs == null || theirs.length != 20) {
            return false;
         }

         // Signed as if the message ended with the signature.
         byte[] part = Arrays.copyOf(this.raw, this.signedAt);
         ByteBuffer.wrap(part).putShort(2, (short)(this.signedAt - 20 + 24));
         return MessageDigest.isEqual(theirs, hmac(key, part, part.length));
      }

      /** @param key signs it; null: unsigned */
      byte[] bytes(byte[] key) {
         int n = 0;
         for (byte[] v : this.values) {
            n += 4 + (v.length + 3 & ~3);
         }

         ByteBuffer b = ByteBuffer.allocate(20 + n + (key == null ? 0 : 24));
         b.putShort((short)this.type).putShort((short)(b.capacity() - 20)).putInt(MAGIC).put(this.id);
         for (int i = 0; i < this.values.size(); i++) {
            byte[] v = this.values.get(i);
            b.putShort(this.kinds.get(i).shortValue()).putShort((short)v.length).put(v);
            b.position(b.position() + (4 - v.length % 4) % 4);
         }

         if (key != null) {
            byte[] h = hmac(key, b.array(), b.position());
            b.putShort((short)0x08).putShort((short)20).put(h);
         }

         return b.array();
      }

      static byte[] hmac(byte[] key, byte[] data, int length) {
         try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            mac.update(data, 0, length);
            return mac.doFinal();
         } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
         }
      }
   }
}
