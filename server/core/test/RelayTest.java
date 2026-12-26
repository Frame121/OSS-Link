import dev.osslink.core.Frames;
import dev.osslink.core.Relay;
import java.util.*;

/** Run by build.sh: the relay alone, without a server. */
public final class RelayTest {
   static int bad;

   static void check(String what, boolean ok) {
      System.out.println((ok ? "ok    " : "FAIL  ") + what);
      if (!ok) bad++;
   }

   static void says(String what, List<String> report, String... parts) {
      String all = String.join("\n", report);
      for (String p : parts) check(what + ": " + p, all.contains(p));
      if (bad > 0) System.out.println(all);
   }

   static final class P implements Relay.Line {
      final UUID player, phone;
      final ArrayDeque<byte[]> got = new ArrayDeque<>();

      P(UUID player, UUID phone) { this.player = player; this.phone = phone; }

      public void send(byte[] f) { this.got.add(f); }

      int next() { return this.got.isEmpty() ? 0 : this.got.poll()[0]; }
   }

   static UUID at(byte[] f) { var b = java.nio.ByteBuffer.wrap(f, 1, 16); return new UUID(b.getLong(), b.getLong()); }

   public static void main(String[] a) throws Exception {
      Set<UUID> hidden = new HashSet<>();
      Relay r = new Relay(256 * 1024, (p, o) -> !hidden.contains(o));
      UUID ia = UUID.randomUUID(), ib = UUID.randomUUID();
      P x = new P(ia, ia), y = new P(ib, ib);
      byte[] hi = "hi".getBytes();
      r.receive(x.player, true, Frames.to(ib, hi), x);
      check("nothing before hello", x.got.isEmpty());
      r.receive(x.player, true, Frames.hello(x.phone, null), x);
      check("welcome", x.next() == Frames.WELCOME);
      r.receive(x.player, true, Frames.to(ib, hi), x);
      check("not here yet", x.next() == Frames.GONE);
      r.receive(y.player, true, Frames.hello(y.phone, null), y);
      y.got.clear();
      r.receive(x.player, true, Frames.to(ib, hi), x);
      byte[] f = y.got.poll();
      check("arrives with the sender's id", f != null && f[0] == Frames.FROM && at(f).equals(ia) && new String(f, 17, 2).equals("hi"));
      r.receive(x.player, true, Frames.to(ia, hi), x);
      check("not to oneself", x.next() == Frames.GONE);

      // A server that makes up ids.
      UUID made = UUID.randomUUID(), real = UUID.randomUUID();
      P z = new P(made, real);
      r.receive(z.player, true, Frames.hello(real, "{note}"), z);
      z.got.clear();
      r.receive(x.player, true, Frames.to(made, hi), x);
      f = x.got.poll();
      check("moved, with the note", f[0] == Frames.MOVED && at(f).equals(made) && new String(f, 17, f.length - 17).equals("{note}"));

      // Somebody claims another's id.
      P thief = new P(UUID.randomUUID(), ib);
      r.receive(thief.player, true, Frames.hello(ib, null), thief);
      check("a taken id is refused", thief.next() == Frames.REFUSED);
      UUID ic = UUID.randomUUID();
      r.receive(thief.player, true, Frames.hello(ic, null), thief);
      check("a free one is not", thief.next() == Frames.WELCOME);
      P owner = new P(ic, ic);
      r.receive(owner.player, true, Frames.hello(ic, null), owner);
      check("the owner gets it back", owner.next() == Frames.WELCOME && thief.next() == Frames.REFUSED);

      // Vanished.
      hidden.add(ic);
      r.receive(x.player, true, Frames.to(ic, hi), x);
      check("a vanished player is not here", x.next() == Frames.GONE && owner.got.isEmpty());
      r.receive(owner.player, true, Frames.to(ia, hi), owner);
      x.got.clear();
      r.receive(x.player, true, Frames.to(ic, hi), x);
      check("but can be answered", owner.next() == Frames.FROM && x.got.isEmpty());

      // Limits.
      x.got.clear(); y.got.clear();
      byte[] big = new byte[30000];
      for (int i = 0; i < 100; i++) r.receive(x.player, true, Frames.to(ib, big), x);
      check("too much is dropped (" + y.got.size() + " of 100 came)", y.got.size() >= 33 && y.got.size() <= 40 && x.got.size() == 100 - y.got.size());
      y.got.clear();
      r.receive(y.player, true, Frames.to(ia, new byte[40000]), y);
      check("too long a frame is ignored", y.got.isEmpty());
      for (byte[] junk : new byte[][]{{}, {1}, {1, 1, 5}, {2}, {2, 0, 0}, {9, 9}, null}) r.receive(y.player, true, junk, y);
      r.receive(UUID.randomUUID(), true, new byte[]{1, 7}, y);
      check("junk does no harm, another version is told", y.next() == Frames.REFUSED && y.got.isEmpty());
      P no = new P(UUID.randomUUID(), UUID.randomUUID());
      r.receive(no.player, false, Frames.hello(no.phone, null), no);
      check("without permission", no.next() == Frames.REFUSED);

      // The same player, on a new connection.
      P y2 = new P(ib, ib);
      r.receive(ib, true, Frames.hello(ib, null), y2);
      y2.got.clear(); y.got.clear();
      r.receive(owner.player, true, Frames.to(ib, hi), owner);
      check("a new greeting moves the line", y2.next() == Frames.FROM && y.got.isEmpty());

      // Players close by.
      UUID nx = UUID.randomUUID(), no2 = UUID.randomUUID();
      x.got.clear(); owner.got.clear();
      hidden.clear();
      r.receive(owner.player, true, Frames.note(nx, hi), owner);
      check("no note without a name", owner.got.isEmpty());
      r.receive(owner.player, true, Frames.near(no2), owner);
      r.receive(owner.player, true, Frames.note(nx, hi), owner);
      check("nobody there", owner.next() == Frames.NOBODY);
      r.receive(x.player, true, Frames.near(nx), x);
      r.receive(owner.player, true, Frames.note(nx, hi), owner);
      f = x.got.poll();
      check("a note", f != null && f[0] == Frames.NOTED && at(f).equals(no2) && new String(f, 17, 2).equals("hi"));
      r.receive(thief.player, true, Frames.hello(thief.player, null), thief);
      r.receive(thief.player, true, Frames.near(nx), thief);
      r.receive(owner.player, true, Frames.note(nx, hi), owner);
      check("a name can't be taken from who has it", x.next() == Frames.NOTED);
      r.receive(x.player, true, new byte[]{Frames.NEAR}, x);
      r.receive(owner.player, true, Frames.note(nx, hi), owner);
      check("given up", x.got.isEmpty() && owner.next() == Frames.NOBODY);

      // Leaving.
      x.got.clear();
      int before = r.phones();
      r.left(ib);
      f = x.got.poll();
      check("told when somebody leaves", f != null && f[0] == Frames.GONE && at(f).equals(ib) && r.phones() == before - 1);

      // What /osslink says.
      Relay s = new Relay(256 * 1024, (p, o) -> true);
      says("empty", s.report("1", 0, 0, null), "OSS Link 1: working (", "Phones: 0 connected. 0 of 0 players have", "Can be used now: not yet", "Passed on: 0 messages, 0 KB. Dropped", "Errors: 0");
      P one = new P(UUID.randomUUID(), UUID.randomUUID()), two = new P(UUID.randomUUID(), UUID.randomUUID());
      s.receive(one.player, true, Frames.hello(one.phone, null), one);
      s.receive(UUID.randomUUID(), true, new byte[]{1, 7}, two);
      s.receive(no.player, false, Frames.hello(no.phone, null), no);
      s.receive(thief.player, true, Frames.hello(one.phone, null), thief);
      says("one phone, three turned away", s.report("1", 9, 5, null), "Phones: 1 connected. 5 of 9 players have", "1 of another version", "1 without the permission",
         "1 with the account", "1 asleep", "not yet, it takes two");
      s.receive(no.player, true, Frames.hello(no.phone, null), no);
      s.left(thief.player);
      s.receive(one.player, true, Frames.to(no.phone, new byte[2000]), one);
      List<String> now = s.report("1", 9, 0, null);
      says("two phones", now, "Phones: 2 connected. 3 of 9 players have", "1 of another version", "yes, by 2 phones", "Passed on: 1 messages, 2 KB, the last one 0 s ago");
      check("allowed and gone ones are not listed any more", String.join("\n", now).indexOf("permission") < 0 && String.join("\n", now).indexOf("account") < 0);
      java.io.PrintStream err = System.err;
      System.setErr(new java.io.PrintStream(new java.io.ByteArrayOutputStream()));
      s.receive(two.player, true, Frames.hello(two.phone, null), new Relay.Line() {
         public void send(byte[] b) { throw new IllegalStateException("broken line"); }
      });
      s.receive(one.player, true, Frames.to(two.phone, hi), one);
      System.setErr(err);
      says("errors", s.report("1", 9, 0, null), "running, but with errors", "Errors: 2, the last one 0 s ago: java.lang.IllegalStateException: broken line");
      one.got.clear(); no.got.clear();
      s.left(two.player);
      s.receive(no.player, true, Frames.to(one.phone, hi), no);
      check("others are still served", one.got.size() == 2);
      says("a closed channel", s.report("1", 9, 0, "closed"), "NOT WORKING, closed", "Can be used now: no");
      // Calls, carried by the server.
      byte[] lan = {(byte)203, 0, 113, 5};
      Relay v = new Relay(256 * 1024, (p, o) -> true);
      P m = new P(ia, ia);
      v.receive(m.player, true, Frames.calls(lan), m);
      check("no calls before hello", m.got.isEmpty());
      v.receive(m.player, true, Frames.hello(m.phone, null), m);
      m.got.clear();
      v.receive(m.player, true, Frames.calls(lan), m);
      f = m.got.poll();
      check("calls are not carried unless that is switched on", f[0] == Frames.CALLS_BY && f[1] == 0 && f[2] == 0);
      says("and it says so", v.report("1", 1, 0, null), "Calls: not carried");
      java.net.DatagramSocket free = new java.net.DatagramSocket(0);
      int port = free.getLocalPort();
      Relay w = new Relay(256 * 1024, (p, o) -> true);
      System.setErr(new java.io.PrintStream(new java.io.ByteArrayOutputStream()));
      w.calls(port, 25565, "", 1 << 20);
      System.setErr(err);
      says("a port that is taken", w.report("1", 1, 0, null), "Calls: NOT carried, port " + port);
      free.close();
      v.calls(-1, port, "", 1 << 20);
      v.receive(m.player, true, Frames.calls(lan), m);
      f = m.got.poll();
      check("the game's own number, and the address by which the player came", ((f[1] & 255) << 8 | f[2] & 255) == port && f[3] == 4 && Arrays.equals(Arrays.copyOfRange(f, 4, 8), lan) && f[8] > 8);
      says("carried", v.report("1", 1, 0, null), "Calls: carried on port " + port);
      v.left(m.player);
      v.close();
      System.out.println(bad == 0 ? "ALL OK" : bad + " FAILED");
      if (bad > 0) System.exit(1);
   }
}
