package sinanmap.common.net;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record HelloC2S(int protocol, boolean sharePosition) implements CustomPacketPayload {

	public static final CustomPacketPayload.Type<HelloC2S> TYPE =
			new CustomPacketPayload.Type<>(SinanNet.id("hello"));

	public static final StreamCodec<RegistryFriendlyByteBuf, HelloC2S> STREAM_CODEC = StreamCodec.of(
			(buf, value) -> {
				buf.writeVarInt(value.protocol());
				buf.writeBoolean(value.sharePosition());
			},
			buf -> new HelloC2S(buf.readVarInt(), buf.readBoolean()));

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
