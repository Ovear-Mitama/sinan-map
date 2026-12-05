package sinanmap.common.net;

import net.minecraft.resources.Identifier;

import sinanmap.common.SinanConstants;

public final class SinanNet {

	public static final int PROTOCOL_VERSION = 2;

	private SinanNet() {
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(SinanConstants.MOD_ID, path);
	}
}
