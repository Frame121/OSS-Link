package dev.osslink.mc1_20_5;

import dev.osslink.core.Frames;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * A frame as Minecraft wants to have it. With OSS Phone in the same game (someone who opens their world to friends),
 * the phone's own class may be the one that is registered: so both take whatever gives bytes.
 */
public record Bytes(byte[] data) implements CustomPacketPayload, Supplier<byte[]> {
   public static final Type<CustomPacketPayload> TYPE = new Type<>(Identifier.tryParse(Frames.CHANNEL));
   public static final StreamCodec<FriendlyByteBuf, CustomPacketPayload> CODEC = new StreamCodec<>() {
      @Override
      public CustomPacketPayload decode(FriendlyByteBuf buf) {
         byte[] b = new byte[buf.readableBytes()];
         buf.readBytes(b);
         return new Bytes(b);
      }

      @Override
      public void encode(FriendlyByteBuf buf, CustomPacketPayload bytes) {
         buf.writeBytes(of(bytes));
      }
   };

   public static byte[] of(CustomPacketPayload p) {
      return (byte[])((Supplier<?>)p).get();
   }

   @Override
   public byte[] get() {
      return this.data;
   }

   @Override
   public Type<CustomPacketPayload> type() {
      return TYPE;
   }
}
