package sinanmap.common.map;

import java.util.LinkedHashMap;
import java.util.Map;

public final class ChunkColorCache {

	public static final int COLUMNS = 256;

	private final int maxEntries;
	private final Map<Long, int[]> entries;

	public ChunkColorCache(int maxEntries) {
		if (maxEntries <= 0) {
			throw new IllegalArgumentException("容量必须为正");
		}
		this.maxEntries = maxEntries;
		this.entries = new LinkedHashMap<>(Math.min(maxEntries, 256), 0.75F, true) {
			@Override
			protected boolean removeEldestEntry(Map.Entry<Long, int[]> eldest) {
				return size() > ChunkColorCache.this.maxEntries;
			}
		};
	}

	public static long key(int chunkX, int chunkZ, int layer) {
		long layerBits = layer == LayerSelector.SURFACE ? 0xFFFFL : (layer + 4096) & 0xFFFFL;
		return ((long) (chunkX & 0x3FFFFF) << 38)
				| ((long) (chunkZ & 0x3FFFFF) << 16)
				| layerBits;
	}

	public int[] get(int chunkX, int chunkZ, int layer) {
		return entries.get(key(chunkX, chunkZ, layer));
	}

	public void put(int chunkX, int chunkZ, int layer, int[] colors) {
		if (colors.length != COLUMNS) {
			throw new IllegalArgumentException("颜色数组长度必须是 " + COLUMNS + "，当前为 " + colors.length);
		}
		entries.put(key(chunkX, chunkZ, layer), colors);
	}

	public int size() {
		return entries.size();
	}

	public void clear() {
		entries.clear();
	}
}
