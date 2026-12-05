package sinanmap.common.net;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record WorldInfoS2C(int protocol, String worldId) implements CustomPacketPayload {

	public static final CustomPacketPayload.Type<WorldInfoS2C> TYPE =
			new CustomPacketPayload.Type<>(SinanNet.id("world_info"));

	public static final StreamCodec<RegistryFriendlyByteBuf, WorldInfoS2C> STREAM_CODEC = StreamCodec.of(
			(buf, value) -> {
				buf.writeVarInt(value.protocol());
				buf.writeUtf(value.worldId());
			},
			buf -> new WorldInfoS2C(buf.readVarInt(), buf.readUtf()));

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
