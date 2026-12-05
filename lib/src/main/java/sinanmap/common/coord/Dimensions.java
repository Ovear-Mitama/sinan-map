package sinanmap.common.coord;

public final class Dimensions {

	public static final String OVERWORLD = "minecraft:overworld";

	public static final String NETHER = "minecraft:the_nether";

	public static final String END = "minecraft:the_end";

	private Dimensions() {
	}

	public static String translationKey(String dimension) {
		if (dimension == null) {
			return null;
		}
		return switch (dimension) {
			case OVERWORLD -> "dimension.sinanmap.overworld";
			case NETHER -> "dimension.sinanmap.the_nether";
			case END -> "dimension.sinanmap.the_end";
			default -> null;
		};
	}

	public static double overworldScale(String dimension) {
		return NETHER.equals(dimension) ? 8.0 : 1.0;
	}
}
