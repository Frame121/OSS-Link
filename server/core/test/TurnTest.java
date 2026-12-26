import dev.osslink.core.Turn;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Run by build.sh: the server between two devices, spoken to as a browser would. "serve": stays, for test/turn-browser.mjs. */
public final class TurnTest {
   static int bad;
   static final int MAGIC = 0x2112A442;

   static void check(String what, boolean ok) {
      System.out.println((ok ? "ok    " : "FAIL  ") + what);
      if (!ok) bad++;
   }

   static byte[] attr(int kind, byte[] v) {
      return ByteBuffer.allocate(4 + (v.length + 3 & ~3)).putShort((short)kind).putShort((short)v.length).put(v).array();
   }

   static byte[] join(byte[]... p) {
      int n = 0;
      for (byte[] x : p) n += x.length;
      ByteBuffer b = ByteBuffer.allocate(n);
      for (byte[] x : p) b.put(x);
      return b.array();
   }

   static byte[] stun(int type, byte[] id, byte[] key, byte[]... attrs) throws Exception {
      byte[] all = join(attrs);
      int n = all.length + (key == null ? 0 : 24);
      byte[] m = ByteBuffer.allocate(20 + n).putShort((short)type).putShort((short)n).putInt(MAGIC).put(id).put(all).array();
      if (key != null) {
         Mac mac = Mac.getInstance("HmacSHA1");
         mac.init(new SecretKeySpec(key, "HmacSHA1"));
         mac.update(m, 0, 20 + all.length);
         ByteBuffer.wrap(m, 20 + all.length, 24).putShort((short)8).putShort((short)20).put(mac.doFinal());
      }
      return m;
   }

   static byte[] xor(InetSocketAddress a) {
      byte[] ip = a.getAddress().getAddress(), mask = ByteBuffer.allocate(4).putInt(MAGIC).array();
      byte[] b = {0, 1, (byte)(a.getPort() >> 8 ^ mask[0]), (byte)(a.getPort() ^ mask[1]), 0, 0, 0, 0};
      for (int i = 0; i < 4; i++) b[4 + i] = (byte)(ip[i] ^ mask[i]);
      return b;
   }

   static byte[] find(byte[] m, int kind) {
      for (int at = 20; m != null && at + 4 <= m.length; ) {
         int k = (m[at] & 255) << 8 | m[at + 1] & 255, n = (m[at + 2] & 255) << 8 | m[at + 3] & 255;
         if (k == kind) return Arrays.copyOfRange(m, at + 4, at + 4 + n);
         at += 4 + (n + 3 & ~3);
      }
      return null;
   }

   static int type(byte[] m) { return m == null ? -1 : (m[0] & 255) << 8 | m[1] & 255; }

   static int code(byte[] m) { byte[] e = find(m, 9); return e == null ? 0 : e[2] * 100 + e[3]; }

   static final class Client {
      final DatagramSocket s = new DatagramSocket(0, InetAddress.getLoopbackAddress());
      final InetSocketAddress server;
      final Random random = new Random();
      String name, password, nonce = "";

      Client(int port) throws Exception {
         this.server = new InetSocketAddress(InetAddress.getLoopbackAddress(), port);
         this.s.setSoTimeout(400);
      }

      void send(byte[] b) throws Exception { this.s.send(new DatagramPacket(b, b.length, this.server)); }

      byte[] next() throws Exception {
         DatagramPacket p = new DatagramPacket(new byte[2000], 2000);
         try { this.s.receive(p); } catch (SocketTimeoutException e) { return null; }
         return Arrays.copyOf(p.getData(), p.getLength());
      }

      byte[] id() { byte[] id = new byte[12]; this.random.nextBytes(id); return id; }

      byte[] ask(int method, byte[]... attrs) throws Exception {
         for (int i = 0; ; i++) {
            byte[] key = MessageDigest.getInstance("MD5").digest((this.name + ":osslink:" + this.password).getBytes(StandardCharsets.UTF_8));
            byte[] who = this.nonce.isEmpty() ? new byte[0] : join(attr(6, this.name.getBytes()), attr(0x14, "osslink".getBytes()), attr(0x15, this.nonce.getBytes()));
            this.send(stun(method, id(), this.nonce.isEmpty() ? null : key, join(attrs), who));
            byte[] got = this.next();
            if (i > 0 || code(got) != 401 && code(got) != 438) return got;
            this.nonce = new String(find(got, 0x15));
         }
      }
   }

   public static void main(String[] a) throws Exception {
      if (a.length > 0 && a[0].equals("serve")) {
         InetAddress me = InetAddress.getByName(a[1]);
         Turn t = new Turn(0, 4 << 20, true);
         String[] one = t.admit(UUID.randomUUID(), me), two = t.admit(UUID.randomUUID(), me);
         System.out.println("{\"port\":" + t.port() + ",\"one\":[\"" + one[0] + "\",\"" + one[1] + "\"],\"two\":[\"" + two[0] + "\",\"" + two[1] + "\"]}");
         System.in.read();
         long[] c = t.counts();
         System.out.println("open " + c[0] + ", bytes " + c[1] + ", dropped " + c[2]);
         return;
      }

      InetAddress loop = InetAddress.getLoopbackAddress();
      byte[] udp = attr(0x19, new byte[]{17, 0, 0, 0});
      Turn t = new Turn(0, 64 * 1024, true);
      UUID player = UUID.randomUUID();
      String[] in = t.admit(player, loop);
      Client c = new Client(t.port());
      c.name = in[0];
      c.password = "wrong";
      check("a wrong password is refused", code(c.ask(3, udp)) == 401);
      c.password = in[1];
      byte[] got = c.ask(3, udp);
      check("a player gets a place", type(got) == 0x103);
      check("at the server's own address and port", Arrays.equals(find(got, 0x16), xor(c.server)));
      check("the same name for the same player", Arrays.equals(in, t.admit(player, loop)));

      DatagramSocket peer = new DatagramSocket(0, loop);
      peer.setSoTimeout(400);
      InetSocketAddress at = new InetSocketAddress(loop, peer.getLocalPort());
      byte[] hello = "hello".getBytes();
      DatagramPacket p = new DatagramPacket(new byte[2000], 2000);
      peer.send(new DatagramPacket(hello, hello.length, c.server));
      check("nobody unknown gets in", c.next() == null);
      c.send(stun(0x16, c.id(), null, attr(0x12, xor(at)), attr(0x13, hello)));
      boolean out = true;
      try { peer.receive(p); } catch (SocketTimeoutException e) { out = false; }
      check("nothing goes out to somebody not asked for", !out);
      check("somebody is let in", type(c.ask(8, attr(0x12, xor(at)))) == 0x108);
      c.send(stun(0x16, c.id(), null, attr(0x12, xor(at)), attr(0x13, hello)));
      peer.receive(p);
      check("it goes out", new String(p.getData(), 0, p.getLength()).equals("hello") && p.getPort() == t.port());
      peer.send(new DatagramPacket(hello, hello.length, c.server));
      got = c.next();
      check("and the answer comes in", type(got) == 0x17 && Arrays.equals(find(got, 0x13), hello) && Arrays.equals(find(got, 0x12), xor(at)));
      check("a short way", type(c.ask(9, attr(0x0C, new byte[]{0x40, 1, 0, 0}), attr(0x12, xor(at)))) == 0x109);
      c.send(join(new byte[]{0x40, 1, 0, 5}, hello, new byte[3]));
      peer.receive(p);
      check("carries too", new String(p.getData(), 0, p.getLength()).equals("hello"));
      peer.send(new DatagramPacket(hello, hello.length, c.server));
      got = c.next();
      check("both ways", got != null && got[0] == 0x40 && new String(got, 4, 5).equals("hello"));

      byte[] big = new byte[1000];
      int through = 0;
      for (int i = 0; i < 400; i++) c.send(join(new byte[]{0x40, 1, 3, (byte)0xE8}, big));
      try { while (true) { peer.receive(p); through++; } } catch (SocketTimeoutException e) { }
      check("not more than allowed (" + through + " of 400)", through > 60 && through < 260 && t.counts()[2] > 0);

      for (int i = 0; i < 300; i++) { byte[] x = new byte[new Random(i).nextInt(200)]; new Random(i).nextBytes(x); if (i % 2 == 0 && x.length > 20) ByteBuffer.wrap(x).putShort((short)(i % 32)).putShort((short)(x.length - 20)).putInt(MAGIC); c.send(x); }
      Client d = new Client(t.port());
      byte[] mine = null;
      d.send(stun(1, d.id(), null));
      mine = d.next();
      check("nonsense does not stop it", type(mine) == 0x101 && Arrays.equals(find(mine, 0x20), xor(new InetSocketAddress(loop, d.s.getLocalPort()))));

      t.revoke(player);
      check("who left has nothing open", t.counts()[0] == 0 && code(c.ask(3, udp)) == 401);
      int places = 0;
      String[] other = t.admit(UUID.randomUUID(), loop);
      for (int i = 0; i < 10; i++) { Client e = new Client(t.port()); e.name = other[0]; e.password = other[1]; if (type(e.ask(3, udp)) == 0x103) places++; }
      check("eight places each", places == 8);
      t.close();

      Turn real = new Turn(0, 256 * 1024, false);
      String[] w = real.admit(UUID.randomUUID(), InetAddress.getByName("203.0.113.5"));
      Client e = new Client(real.port());
      e.name = w[0];
      e.password = w[1];
      got = e.ask(3, udp);
      check("a public address is told", Arrays.equals(find(got, 0x16), xor(new InetSocketAddress(InetAddress.getByName("203.0.113.5"), real.port()))));
      for (String ip : new String[]{"127.0.0.1", "10.0.0.8", "192.168.1.1", "172.16.0.1", "169.254.169.254", "100.64.0.1", "0.0.0.0", "224.0.0.1", "255.255.255.255"})
         check("not into the server's own network: " + ip, code(e.ask(8, attr(0x12, xor(new InetSocketAddress(ip, 80))))) == 403);
      check("nor to other things on this server", code(e.ask(8, attr(0x12, xor(new InetSocketAddress("203.0.113.5", 80))))) == 403);
      check("but to others outside", type(e.ask(8, attr(0x12, xor(new InetSocketAddress("198.51.100.7", 4000))))) == 0x108);
      real.close();

      // A player who lies about how they reach the server.
      DatagramSocket secret = new DatagramSocket(0, loop);
      secret.setSoTimeout(400);
      InetSocketAddress hidden = new InetSocketAddress(loop, secret.getLocalPort());
      Turn sly = new Turn(0, 256 * 1024, false);
      w = sly.admit(UUID.randomUUID(), loop);
      e = new Client(sly.port());
      e.name = w[0];
      e.password = w[1];
      e.ask(3, udp);
      check("the server itself may be asked for", type(e.ask(8, attr(0x12, xor(new InetSocketAddress(loop, sly.port()))))) == 0x108);
      e.send(stun(0x16, e.id(), null, attr(0x12, xor(hidden)), attr(0x13, hello)));
      out = true;
      try { secret.receive(p); } catch (SocketTimeoutException x) { out = false; }
      check("but nothing reaches what else listens on this computer", !out);
      sly.close();

      // One who wants all the room there is.
      Turn full = new Turn(0, 4 << 20, true);
      w = full.admit(UUID.randomUUID(), loop);
      e = new Client(full.port());
      e.name = w[0];
      e.password = w[1];
      e.ask(3, udp);
      e.ask(8, attr(0x12, xor(new InetSocketAddress(loop, 9))));
      for (int i = 0; i < 2000; i++) e.send(stun(0x16, e.id(), null, attr(0x12, xor(new InetSocketAddress(loop, 20000 + i))), attr(0x13, new byte[1])));
      e.ask(8, attr(0x12, xor(new InetSocketAddress(loop, 9))));
      java.lang.reflect.Field known = Turn.class.getDeclaredField("peers");
      known.setAccessible(true);
      int size = ((Map<?, ?>)known.get(full)).size();
      check("nobody takes all the room (" + size + ")", size > 0 && size <= 256);
      full.close();
      System.out.println(bad == 0 ? "turn: all ok" : "turn: " + bad + " FAILED");
      System.exit(bad == 0 ? 0 : 1);
   }
}
