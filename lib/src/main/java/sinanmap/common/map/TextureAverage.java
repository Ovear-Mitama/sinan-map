package sinanmap.common.map;

public final class TextureAverage {

	public static final int MIN_ALPHA = 128;

	public static final int FALLBACK = 0x7F7F7F;

	public static final double MUTE_BLEND = 0.94;

	public static final double MUTE_BRIGHTNESS = 1.04;

	public static final int BRIGHT_PERCENTILE = 80;

	public static final double EMISSIVE_GAIN = 1.15;

	public static final double FLOWER_SATURATION = 1.4;

	private TextureAverage() {
	}

	public static int saturate(int rgb, double factor) {
		int lum = luminance(rgb);
		int r = Math.clamp((int) (lum + (((rgb >> 16) & 0xFF) - lum) * factor), 0, 255);
		int g = Math.clamp((int) (lum + (((rgb >> 8) & 0xFF) - lum) * factor), 0, 255);
		int b = Math.clamp((int) (lum + ((rgb & 0xFF) - lum) * factor), 0, 255);
		return r << 16 | g << 8 | b;
	}

	public static int average(int[] argb) {
		long red = 0L;
		long green = 0L;
		long blue = 0L;
		long count = 0L;
		for (int pixel : argb) {
			if ((pixel >>> 24) < MIN_ALPHA) {
				continue;
			}
			red += (pixel >> 16) & 0xFF;
			green += (pixel >> 8) & 0xFF;
			blue += pixel & 0xFF;
			count++;
		}
		if (count == 0L) {
			return FALLBACK;
		}
		return mute((int) (red / count), (int) (green / count), (int) (blue / count));
	}

	public static int averageBrightest(int[] argb) {
		int[] histogram = new int[256];
		long total = 0L;
		for (int pixel : argb) {
			if ((pixel >>> 24) < MIN_ALPHA) {
				continue;
			}
			histogram[luminance(pixel)]++;
			total++;
		}
		if (total == 0L) {
			return FALLBACK;
		}

		long target = Math.max(1L, (total * BRIGHT_PERCENTILE + 99L) / 100L);
		long seen = 0L;
		int threshold = 0;
		for (int level = 0; level < histogram.length; level++) {
			seen += histogram[level];
			if (seen >= target) {
				threshold = level;
				break;
			}
		}

		long red = 0L;
		long green = 0L;
		long blue = 0L;
		long count = 0L;
		for (int pixel : argb) {
			if ((pixel >>> 24) < MIN_ALPHA || luminance(pixel) < threshold) {
				continue;
			}
			red += (pixel >> 16) & 0xFF;
			green += (pixel >> 8) & 0xFF;
			blue += pixel & 0xFF;
			count++;
		}
		if (count == 0L) {
			return FALLBACK;
		}
		return scale((int) (red / count), (int) (green / count), (int) (blue / count), EMISSIVE_GAIN);
	}

	private static int scale(int r, int g, int b, double factor) {
		return Math.clamp((int) (r * factor), 0, 255) << 16
				| Math.clamp((int) (g * factor), 0, 255) << 8
				| Math.clamp((int) (b * factor), 0, 255);
	}

	public static int luminance(int rgb) {
		return (int) Math.round(0.299 * ((rgb >> 16) & 0xFF)
				+ 0.587 * ((rgb >> 8) & 0xFF)
				+ 0.114 * (rgb & 0xFF));
	}

	static int mute(int r, int g, int b) {
		int lum = luminance(r << 16 | g << 8 | b);
		int mr = (int) ((lum + (r - lum) * MUTE_BLEND) * MUTE_BRIGHTNESS);
		int mg = (int) ((lum + (g - lum) * MUTE_BLEND) * MUTE_BRIGHTNESS);
		int mb = (int) ((lum + (b - lum) * MUTE_BLEND) * MUTE_BRIGHTNESS);
		return Math.clamp(mr, 0, 255) << 16 | Math.clamp(mg, 0, 255) << 8 | Math.clamp(mb, 0, 255);
	}
}
