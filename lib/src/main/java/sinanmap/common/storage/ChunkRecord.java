package sinanmap.common.storage;

import java.util.Arrays;

import sinanmap.common.map.SurfaceShading;

public final class ChunkRecord {

	public static final int COLUMNS = 256;

	public static final int CHUNK_SIZE = 16;

	public static final int BYTES = COLUMNS * 8;

	public static final int FLAG_FLAT_SHEET = 1;

	public static final int FLAG_EMISSIVE = 2;

	public static final int FLAG_NO_DATA = 4;

	public static final int FLAG_GLOW_NORMALIZED = 8;

	public static final double NIGHT_DARKENING = 1.4;

	private static final long RGB_MASK = 0xFFFFFFL;
	private static final int HEIGHT_SHIFT = 24;
	private static final long HEIGHT_MASK = 0xFFFFL;
	private static final int SKY_SHIFT = 40;
	private static final int BLOCK_SHIFT = 44;
	private static final long NIBBLE_MASK = 0xFL;
	private static final int FLAGS_SHIFT = 48;
	private static final long FLAGS_MASK = 0xFFL;

	private final long[] columns = new long[COLUMNS];

	private static final double[] factors = new double[COLUMNS];

	private static final double[] reliefs = new double[COLUMNS];

	private static final int[] lightRaw = new int[COLUMNS];
	private static final int[] lightSmooth = new int[COLUMNS];

	public void setColumn(int index, int columnRgb, int columnHeight, int columnSkyLight, int columnBlockLight) {
		pack(index, columnRgb, columnHeight,
				Math.clamp(columnSkyLight, 0, 15), Math.clamp(columnBlockLight, 0, 15),
				flags(index) & ~FLAG_NO_DATA);
	}

	private void pack(int index, int rgb, int height, int skyLight, int blockLight, int flags) {
		columns[index] = (rgb & RGB_MASK)
				| (((long) (height & HEIGHT_MASK)) << HEIGHT_SHIFT)
				| (((long) (skyLight & NIBBLE_MASK)) << SKY_SHIFT)
				| (((long) (blockLight & NIBBLE_MASK)) << BLOCK_SHIFT)
				| (((long) (flags & FLAGS_MASK)) << FLAGS_SHIFT);
	}

	private void setFlag(int index, int flag, boolean set) {
		long bits = ((long) flag) << FLAGS_SHIFT;
		columns[index] = set ? (columns[index] | bits) : (columns[index] & ~bits);
	}

	private int flags(int index) {
		return (int) ((columns[index] >>> FLAGS_SHIFT) & FLAGS_MASK);
	}

	public void setFlatSheet(int index, boolean flatSheet) {
		setFlag(index, FLAG_FLAT_SHEET, flatSheet);
	}

	public boolean isFlatSheet(int index) {
		return (flags(index) & FLAG_FLAT_SHEET) != 0;
	}

	public void setEmissive(int index, boolean emissive) {
		setFlag(index, FLAG_EMISSIVE, emissive);
	}

	public boolean isEmissive(int index) {
		return (flags(index) & FLAG_EMISSIVE) != 0;
	}

	public void setGlowNormalized(int index, boolean normalized) {
		setFlag(index, FLAG_GLOW_NORMALIZED, normalized);
	}

	public boolean isGlowNormalized(int index) {
		return (flags(index) & FLAG_GLOW_NORMALIZED) != 0;
	}

	public void setNoData(int index) {
		pack(index, 0, 0, 0, 0, flags(index) | FLAG_NO_DATA);
	}

	public boolean isNoData(int index) {
		return (flags(index) & FLAG_NO_DATA) != 0;
	}

	public int rgb(int index) {
		return (int) (columns[index] & RGB_MASK);
	}

	public int height(int index) {
		return (short) ((columns[index] >>> HEIGHT_SHIFT) & HEIGHT_MASK);
	}

	public int skyLight(int index) {
		return (int) ((columns[index] >>> SKY_SHIFT) & NIBBLE_MASK);
	}

	public int blockLight(int index) {
		return (int) ((columns[index] >>> BLOCK_SHIFT) & NIBBLE_MASK);
	}

	public int[] toColors(int referenceY, int skyDarken) {
		return toColors(referenceY, skyDarken, new int[COLUMNS]);
	}

	public int[] toColors(int referenceY, int skyDarken, int[] out) {
		return toColors(referenceY, skyDarken, out, false);
	}

	public int[] toColors(int referenceY, int skyDarken, int[] out, boolean ceiling) {
		return toColors(referenceY, skyDarken, out, ceiling, Integer.MIN_VALUE);
	}

	public static final int BLOCK_LIGHT_BAND = Integer.MAX_VALUE - 1;

	private static final int CAVE_AMBIENT_LIGHT = 3;

	public int[] toColors(int referenceY, int skyDarken, int[] out, boolean ceiling, int caveBandTop) {
		int dimmed = (int) Math.round(skyDarken * NIGHT_DARKENING);
		int size = CHUNK_SIZE;
		for (int i = 0; i < COLUMNS; i++) {
			long column = columns[i];
			int block = (int) ((column >>> BLOCK_SHIFT) & NIBBLE_MASK);
			if (caveBandTop == BLOCK_LIGHT_BAND) {
				lightRaw[i] = Math.max(block, CAVE_AMBIENT_LIGHT);
			} else {
				int sky = (int) ((column >>> SKY_SHIFT) & NIBBLE_MASK);
				lightRaw[i] = Math.max(0, Math.max(block, sky - dimmed));
			}
		}
		SurfaceShading.smoothLight(lightRaw, lightSmooth, size);

		for (int z = 0; z < size; z++) {
			for (int x = 0; x < size; x++) {
				int index = z * size + x;
				int columnHeight = height(index);
				int west = x == 0 ? columnHeight : height(index - 1);
				int north = z == 0 ? columnHeight : height(index - size);
				factors[index] = caveBandTop == BLOCK_LIGHT_BAND || ceiling
						? SurfaceShading.totalFactorCeiling(columnHeight, lightSmooth[index], west, north)
						: SurfaceShading.totalFactor(columnHeight, referenceY,
								lightSmooth[index], west, north, isFlatSheet(index));
				reliefs[index] = SurfaceShading.reliefFactor(columnHeight, referenceY, west, north);
			}
		}
		for (int z = 1; z < size; z++) {
			factors[z * size] = factors[z * size + 1];
			reliefs[z * size] = reliefs[z * size + 1];
		}
		for (int x = 0; x < size; x++) {
			factors[x] = factors[x + size];
			reliefs[x] = reliefs[x + size];
		}

		for (int i = 0; i < COLUMNS; i++) {
			if (isNoData(i)) {
				out[i] = 0;
				continue;
			}
			out[i] = isEmissive(i)
					? (isGlowNormalized(i)
							? SurfaceShading.shade(rgb(i), glowRelief(reliefs[i]))
							: SurfaceShading.shade(brighten(rgb(i)), reliefs[i]))
					: SurfaceShading.shade(rgb(i), factors[i]);
		}
		return out;
	}

	private static final int GLOW_MIN_TOTAL = 480;

	private static double glowRelief(double relief) {
		double span = SurfaceShading.EMISSIVE_RELIEF_MAX - SurfaceShading.EMISSIVE_RELIEF_MIN;
		double t = span > 0 ? (relief - SurfaceShading.EMISSIVE_RELIEF_MIN) / span : 0.5;
		return 0.96 + Math.clamp(t, 0.0, 1.0) * 0.08;
	}

	private static int brighten(int rgb) {
		int red = (rgb >> 16) & 0xFF;
		int green = (rgb >> 8) & 0xFF;
		int blue = rgb & 0xFF;
		int total = red + green + blue;
		if (total >= GLOW_MIN_TOTAL || total <= 0) {
			return rgb;
		}
		double factor = GLOW_MIN_TOTAL / (double) total;
		int value = Math.max(red, Math.max(green, blue));
		if (value > 0) {
			factor = Math.min(factor, 255.0 / value);
		}
		return Math.clamp((int) (red * factor), 0, 255) << 16
				| Math.clamp((int) (green * factor), 0, 255) << 8
				| Math.clamp((int) (blue * factor), 0, 255);
	}

	public boolean sameContent(ChunkRecord other) {
		return Arrays.equals(columns, other.columns);
	}

	public void encode(byte[] out, int offset) {
		for (int i = 0; i < COLUMNS; i++) {
			long column = columns[i];
			int at = offset + i * 8;
			out[at] = (byte) (column >> 16);
			out[at + 1] = (byte) (column >> 8);
			out[at + 2] = (byte) column;
			out[at + 3] = (byte) (column >> 32);
			out[at + 4] = (byte) (column >> 24);
			out[at + 5] = (byte) ((column >>> SKY_SHIFT) & NIBBLE_MASK);
			out[at + 6] = (byte) ((column >>> BLOCK_SHIFT) & NIBBLE_MASK);
			out[at + 7] = (byte) ((column >>> FLAGS_SHIFT) & FLAGS_MASK);
		}
	}

	public static ChunkRecord decode(byte[] in, int offset) {
		ChunkRecord record = new ChunkRecord();
		for (int i = 0; i < COLUMNS; i++) {
			int at = offset + i * 8;
			record.columns[i] = ((long) (in[at] & 0xFF) << 16)
					| ((long) (in[at + 1] & 0xFF) << 8)
					| (in[at + 2] & 0xFFL)
					| ((long) (in[at + 3] & 0xFF) << 32)
					| ((long) (in[at + 4] & 0xFF) << 24)
					| ((long) (in[at + 5] & 0x0F) << SKY_SHIFT)
					| ((long) (in[at + 6] & 0x0F) << BLOCK_SHIFT)
					| ((long) (in[at + 7] & 0xFF) << FLAGS_SHIFT);
		}
		return record;
	}
}
