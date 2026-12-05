package sinanmap.common;

import sinanmap.common.coord.CoordinateSpaces;

public final class SinanCore {

	private SinanCore() {
	}

	public static String banner(String platform) {
		return "%s（%s）已加载 | 平台=%s | 区域边长=%d 方块".formatted(
				SinanConstants.MOD_NAME,
				SinanConstants.MOD_NAME_CN,
				platform,
				CoordinateSpaces.regionSpanBlocks());
	}
}
