package dev.osslink.core;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** What goes over the channel; described in PROTOCOL.md. */
public final class Frames {
   /** Also a legal channel name on servers before 1.13 (at most 20 letters). */
   public static final String CHANNEL = "osslink:main";
   public static final int VERSION = 1;
   /** Old servers pass on at most 32766 bytes at once. */
   public static final int MAX_FRAME = 32000;
   public static final int MAX_NOTE = 2048;

   // From a phone.
   public static final byte HELLO = 1;
   public static final byte TO = 2;
   public static final byte BYE = 3;
   public static final byte NEAR = 4;
   public static final byte NOTE = 5;
   public static final byte CALLS = 6;
   // To a phone.
   public static final byte WELCOME = 1;
   public static final byte FROM = 2;
   public static final byte GONE = 3;
   public static final byte MOVED = 4;
   public static final byte REFUSED = 5;
   public static final byte NOTED = 6;
   public static final byte NOBODY = 7;
   public static final byte CALLS_BY = 8;

   // Why somebody is refused.
   public static final byte OTHER_VERSION = 1;
   public static final byte NOT_ALLOWED = 2;
   public static final byte ID_TAKEN = 3;

   private Frames() {
   }

   static byte[] welcome(int rate) {
      return ByteBuffer.allocate(10).put(WELCOME).put((byte)VERSION).putInt(MAX_FRAME).putInt(rate).array();
   }

   static byte[] refused(byte why) {
      return new byte[]{REFUSED, why, (byte)VERSION};
   }

   /** Where calls can be carried, and with what name and password; port 0: nowhere here. */
   static byte[] callsBy(int port, byte[] address, String name, String password) {
      byte[] n = name.getBytes(StandardCharsets.UTF_8);
      byte[] p = password.getBytes(StandardCharsets.UTF_8);
      return ByteBuffer.allocate(6 + address.length + n.length + p.length).put(CALLS_BY).putShort((short)port).put((byte)address.length).put(address)
         .put((byte)n.length).put(n).put((byte)p.length).put(p).array();
   }

   /** @param server the address by which the phone reaches the server */
   public static byte[] calls(byte[] server) {
      return ByteBuffer.allocate(1 + server.length).put(CALLS).put(server).array();
   }

   static byte[] nobody(UUID near) {
      return about(NOBODY, near, 0).array();
   }

   static byte[] gone(UUID who) {
      return about(GONE, who, 0).array();
   }

   static byte[] moved(UUID asked, byte[] note) {
      return about(MOVED, asked, note.length).put(note).array();
   }

   /** The same bytes as came in, with the sender in the place of the receiver. */
   static byte[] from(byte kind, UUID sender, byte[] to) {
      byte[] b = to.clone();
      ByteBuffer.wrap(b).put(kind).putLong(sender.getMostSignificantBits()).putLong(sender.getLeastSignificantBits());
      return b;
   }

   private static ByteBuffer about(byte kind, UUID who, int more) {
      return ByteBuffer.allocate(17 + more).put(kind).putLong(who.getMostSignificantBits()).putLong(who.getLeastSignificantBits());
   }

   public static byte[] hello(UUID phone, String note) {
      byte[] n = note == null ? new byte[0] : note.getBytes(StandardCharsets.UTF_8);
      return ByteBuffer.allocate(18 + n.length).put(HELLO).put((byte)VERSION).putLong(phone.getMostSignificantBits())
         .putLong(phone.getLeastSignificantBits()).put(n).array();
   }

   public static byte[] near(UUID name) {
      return about(NEAR, name, 0).array();
   }

   public static byte[] note(UUID near, byte[] text) {
      return about(NOTE, near, text.length).put(text).array();
   }

   public static byte[] to(UUID phone, byte[] sealed) {
      return about(TO, phone, sealed.length).put(sealed).array();
   }
}
