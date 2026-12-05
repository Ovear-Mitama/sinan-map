package sinanmap.client.map.data;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

import com.mojang.serialization.Codec;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Mth;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.storage.LevelResource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sinanmap.common.SinanConstants;
import sinanmap.common.map.LayerSelector;
import sinanmap.common.storage.ChunkRecord;

public final class WorldSaveChunks {

	private static final int SECTOR_BYTES = 4096;

	private static final int MAX_CHUNK_BYTES = 16 * 1024 * 1024;

	private static final BlockState AIR = Blocks.AIR.defaultBlockState();

	interface ColumnShape {

		boolean isLayered(BlockState state);

		boolean isWater(BlockState state);

		default boolean shouldIgnore(BlockState state) {
			return false;
		}

		default int caveScanDepth() {
			return LayerSelector.CAVE_SCAN_DEPTH;
		}
	}

	interface ColumnColor extends ColumnShape {

		int rgb(BlockState state, int worldX, int worldY, int worldZ);

		int layered(int bedRgb, BlockState layerState, int worldX, int worldY, int worldZ, int depth);

		int coveredRgb(BlockState bedState, int worldX, int worldY, int worldZ);
	}

	private static final Logger LOGGER = LoggerFactory.getLogger(SinanConstants.MOD_ID);

	private static final int DIAGNOSTIC_LIMIT = 12;
	private static int diagnostics;

	private static void diagnose(int chunkX, int chunkZ, String message) {
		if (diagnostics >= DIAGNOSTIC_LIMIT) {
			return;
		}
		diagnostics++;
		LOGGER.info("世界存档读取 | 区块({}, {}) {}", chunkX, chunkZ, message);
	}

	private static final int SUMMARY_ATTEMPTS = 200;

	private static int attempts;
	private static int hits;
	private static boolean pathReported;
	private static long skyLightSum;
	private static long skyLightColumns;

	private WorldSaveChunks() {
	}

	public static boolean hasRegion(Minecraft minecraft, int chunkX, int chunkZ) {
		Path region = regionFile(minecraft, chunkX, chunkZ);
		return region != null && regionExists(region);
	}

	public static boolean hasRegion(Minecraft minecraft, String dimension, int chunkX, int chunkZ) {
		Path region = regionFile(minecraft, dimension, chunkX, chunkZ);
		return region != null && regionExists(region);
	}

	public static boolean hasRegionDirectory(Minecraft minecraft, String dimension) {
		return regionDirectory(minecraft, dimension) != null;
	}

	record ChunkRead(CompoundTag tag, boolean retryLater, boolean lightMissing) {
	}

	static ChunkRead readTag(Path region, int chunkX, int chunkZ) {
		CompoundTag chunk = readChunkNbt(region, chunkX, chunkZ);
		if (chunk == null) {
			diagnose(chunkX, chunkZ, "区域文件里没有这个区块，或解析失败");
			return new ChunkRead(null, false, false);
		}
		if (!isGenerated(chunk)) {
			diagnose(chunkX, chunkZ, "区块还没生成完 | Status=" + chunk.getStringOr("Status", "?"));
			return new ChunkRead(null, true, false);
		}
		return new ChunkRead(chunk, false, !reachesLight(chunk));
	}

	private static boolean reachesLight(CompoundTag chunk) {
		ChunkStatus resolved = resolveStatus(chunk.getStringOr("Status", ""));
		return resolved != null && resolved.getIndex() >= ChunkStatus.LIGHT.getIndex();
	}

	static ChunkRecord makeRecord(int layer, CompoundTag chunk, int chunkX, int chunkZ, ColumnColor colors,
			boolean lightMissing, boolean ceiling) {
		if (chunk == null) {
			return null;
		}
		if (LayerSelector.isCave(layer)) {
			return makeCaveRecord(scanCaveColumns(chunk, chunkX, chunkZ, layer, colors), chunkX, chunkZ, colors);
		}
		noteAttempt();
		ChunkRecord record = toRecord(chunk, chunkX, chunkZ, colors, lightMissing, ceiling);
		if (record == null) {
			diagnose(chunkX, chunkZ, "整块没有非空气方块");
			return null;
		}
		hits++;
		for (int index = 0; index < ChunkRecord.COLUMNS; index++) {
			skyLightSum += record.skyLight(index);
		}
		skyLightColumns += ChunkRecord.COLUMNS;
		if (hits <= 3) {
			diagnose(chunkX, chunkZ, "读到一份");
		}
		return record;
	}

	static ChunkRecord makeCaveRecord(CaveColumn[] columns, int chunkX, int chunkZ, ColumnColor colors) {
		noteAttempt();
		ChunkRecord record = colorCaveColumns(columns, colors);
		hits++;
		if (hits <= 3) {
			diagnose(chunkX, chunkZ, "读到一份");
		}
		return record;
	}

	public static String biomeIdAt(Minecraft minecraft, int blockX, int blockY, int blockZ) {
		ClientLevel level = minecraft.level;
		if (level == null) {
			return null;
		}
		return biomeIdAt(minecraft, level.dimension().identifier().toString(), blockX, blockY, blockZ);
	}

	public static String biomeIdAt(Minecraft minecraft, String dimension, int blockX, int blockY, int blockZ) {
		Holder<Biome> biome = biomeAt(minecraft, minecraft.level, dimension, blockX, blockY, blockZ);
		return biome == null ? null
				: biome.unwrapKey().map(holder -> holder.identifier().toString()).orElse(null);
	}

	static Holder<Biome> biomeAt(Minecraft minecraft, ClientLevel level, String dimension,
			int blockX, int blockY, int blockZ) {
		ensureBiomeDimension(dimension);
		PalettedContainerRO<Holder<Biome>> section = biomeSection(minecraft, level, dimension,
				blockX >> 4, blockZ >> 4, blockY >> 4);
		if (section == null) {
			return null;
		}
		return section.get((blockX & 15) >> 2, (blockY & 15) >> 2, (blockZ & 15) >> 2);
	}

	private static void ensureBiomeDimension(String dimension) {
		if (dimension.equals(biomeDimension)) {
			return;
		}
		biomeDimension = dimension;
		BIOME_SECTIONS.clear();
		lastBiomeKey = Long.MIN_VALUE;
		lastBiomeSection = null;
	}

	private static PalettedContainerRO<Holder<Biome>> biomeSection(Minecraft minecraft, ClientLevel level,
			String dimension, int chunkX, int chunkZ, int sectionY) {
		long key = biomeSectionKey(chunkX, chunkZ, sectionY);
		if (key == lastBiomeKey && lastBiomeSection != null) {
			return lastBiomeSection;
		}
		PalettedContainerRO<Holder<Biome>> section = BIOME_SECTIONS.get(key);
		if (section == null) {
			section = readBiomeSection(minecraft, level, dimension, chunkX, chunkZ, sectionY);
			if (section == null) {
				return null;
			}
			BIOME_SECTIONS.put(key, section);
		}
		lastBiomeKey = key;
		lastBiomeSection = section;
		return section;
	}

	private static long biomeSectionKey(int chunkX, int chunkZ, int sectionY) {
		return (long) (chunkX & 0xFFFFF) << 40 | (long) (chunkZ & 0xFFFFF) << 20 | sectionY & 0xFFFFF;
	}

	static void rememberBiomeSections(CompoundTag chunk, int chunkX, int chunkZ, ClientLevel level, String dimension) {
		if (level == null) {
			return;
		}
		ensureBiomeDimension(dimension);
		Codec<PalettedContainerRO<Holder<Biome>>> codec = biomeCodec(level);
		if (codec == null) {
			return;
		}
		ListTag sections = chunk.getListOrEmpty("sections");
		for (int i = 0; i < sections.size(); i++) {
			CompoundTag section = sections.getCompoundOrEmpty(i);
			int sectionY = section.getByteOr("Y", (byte) 0);
			section.getCompound("biomes")
					.flatMap(tag -> codec.parse(NbtOps.INSTANCE, tag).result())
					.ifPresent(container -> BIOME_SECTIONS.put(
							biomeSectionKey(chunkX, chunkZ, sectionY), container));
		}
	}

	private static long lastBiomeKey = Long.MIN_VALUE;
	private static PalettedContainerRO<Holder<Biome>> lastBiomeSection;
	private static String biomeDimension;

	private static PalettedContainerRO<Holder<Biome>> readBiomeSection(
			Minecraft minecraft, ClientLevel level, String dimension, int chunkX, int chunkZ, int sectionY) {
		Path region = regionFile(minecraft, dimension, chunkX, chunkZ);
		if (region == null) {
			return null;
		}
		CompoundTag chunk = readChunkNbt(region, chunkX, chunkZ);
		if (chunk == null) {
			return null;
		}
		Codec<PalettedContainerRO<Holder<Biome>>> codec = biomeCodec(level);
		if (codec == null) {
			return null;
		}
		ListTag sections = chunk.getListOrEmpty("sections");
		for (int i = 0; i < sections.size(); i++) {
			CompoundTag section = sections.getCompoundOrEmpty(i);
			if (section.getByteOr("Y", (byte) 0) != sectionY) {
				continue;
			}
			return section.getCompound("biomes")
					.flatMap(tag -> codec.parse(NbtOps.INSTANCE, tag).result())
					.orElse(null);
		}
		return null;
	}

	public static final int NO_HEIGHT = Integer.MIN_VALUE;
	private static final int HEIGHT_CACHE_LIMIT = 12;
	private static final Map<Long, int[]> HEIGHT_CACHE = new LinkedHashMap<>(16, 0.75F, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<Long, int[]> eldest) {
			return size() > HEIGHT_CACHE_LIMIT;
		}
	};

	public static int surfaceHeightAt(Minecraft minecraft, int blockX, int blockZ) {
		ClientLevel level = minecraft.level;
		if (level == null) {
			return NO_HEIGHT;
		}
		return surfaceHeightAt(minecraft, level.dimension().identifier().toString(), blockX, blockZ);
	}

	public static int surfaceHeightAt(Minecraft minecraft, String dimension, int blockX, int blockZ) {
		int[] heights = heightsOf(minecraft, dimension, blockX >> 4, blockZ >> 4);
		if (heights == null) {
			return NO_HEIGHT;
		}
		return heights[(blockX & 15) + (blockZ & 15) * 16];
	}

	private static int[] heightsOf(Minecraft minecraft, String dimension, int chunkX, int chunkZ) {
		ClientLevel level = minecraft.level;
		if (level == null) {
			return null;
		}
		ensureHeightDimension(dimension);
		long key = (long) chunkX << 32 | chunkZ & 0xFFFFFFFFL;
		int[] cached = HEIGHT_CACHE.get(key);
		if (cached != null) {
			return cached;
		}
		Path region = regionFile(minecraft, dimension, chunkX, chunkZ);
		CompoundTag chunk = region == null ? null : readChunkNbt(region, chunkX, chunkZ);
		long[] raw = chunk == null ? null
				: chunk.getCompoundOrEmpty("Heightmaps").getLongArray("MOTION_BLOCKING").orElse(null);
		int[] heights = new int[256];
		boolean read = false;
		if (raw != null) {
			try {
				SimpleBitStorage storage = new SimpleBitStorage(Mth.ceillog2(level.getHeight() + 1), 256, raw);
				int minY = level.getMinY();
				for (int i = 0; i < heights.length; i++) {
					heights[i] = storage.get(i) + minY;
				}
				read = true;
			} catch (RuntimeException e) {
				read = false;
			}
		}
		if (!read) {
			Arrays.fill(heights, NO_HEIGHT);
		}
		HEIGHT_CACHE.put(key, heights);
		return heights;
	}

	private static void ensureHeightDimension(String dimension) {
		if (dimension.equals(heightDimension)) {
			return;
		}
		heightDimension = dimension;
		HEIGHT_CACHE.clear();
	}

	private static String heightDimension;

	@SuppressWarnings("deprecation")
	public static Boolean standableAt(Minecraft minecraft, int blockX, int blockY, int blockZ) {
		ClientLevel level = minecraft.level;
		if (level == null) {
			return null;
		}
		if (level.getChunkSource().getChunk(blockX >> 4, blockZ >> 4, ChunkStatus.FULL, false) != null) {
			BlockPos pos = new BlockPos(blockX, blockY, blockZ);
			return !level.getBlockState(pos).blocksMotion()
					&& !level.getBlockState(pos.above()).blocksMotion();
		}
		if ((blockY & 15) == 15) {
			return null;
		}
		Path region = regionFile(minecraft, blockX >> 4, blockZ >> 4);
		CompoundTag chunk = region == null ? null : readChunkNbt(region, blockX >> 4, blockZ >> 4);
		if (chunk == null) {
			return null;
		}
		ListTag sections = chunk.getListOrEmpty("sections");
		int sectionY = blockY >> 4;
		for (int i = 0; i < sections.size(); i++) {
			CompoundTag section = sections.getCompoundOrEmpty(i);
			if (section.getByteOr("Y", (byte) 0) != sectionY) {
				continue;
			}
			SectionBlocks blocks = SectionBlocks.parse(section);
			return !blocks.state(blockX & 15, blockY & 15, blockZ & 15).blocksMotion()
					&& !blocks.state(blockX & 15, (blockY & 15) + 1, blockZ & 15).blocksMotion();
		}
		return null;
	}

	private static Codec<PalettedContainerRO<Holder<Biome>>> biomeCodec(ClientLevel level) {
		RegistryAccess registries = level.registryAccess();
		if (registries == null) {
			return null;
		}
		if (biomeCodec == null || biomeCodecRegistries != registries) {
			biomeCodecRegistries = registries;
			biomeCodec = PalettedContainerFactory.create(registries).biomeContainerCodec();
		}
		return biomeCodec;
	}

	private static Codec<PalettedContainerRO<Holder<Biome>>> biomeCodec;
	private static RegistryAccess biomeCodecRegistries;

	private static final int BIOME_SECTION_LIMIT = 2048;
	private static final Map<Long, PalettedContainerRO<Holder<Biome>>> BIOME_SECTIONS =
			new LinkedHashMap<>(128, 0.75F, true) {
				@Override
				protected boolean removeEldestEntry(Map.Entry<Long, PalettedContainerRO<Holder<Biome>>> eldest) {
					return size() > BIOME_SECTION_LIMIT;
				}
			};

	static void reportPath(Path region) {
		if (pathReported) {
			return;
		}
		pathReported = true;
		LOGGER.info(region == null
				? "世界存档读取 | 拿不到存档路径（连接远程服务器时读不到，远处只能维持未探明）"
				: "世界存档读取 | 存档目录 " + region.getParent());
	}

	private static void noteAttempt() {
		if (++attempts == SUMMARY_ATTEMPTS) {
			LOGGER.info("世界存档读取 | 前 {} 次尝试命中 {} 个区块 | 平均天空光 {}",
					attempts, hits,
					skyLightColumns == 0 ? "-" : "%.1f".formatted(skyLightSum / (double) skyLightColumns));
		}
	}

	static Path regionDirectory(Minecraft minecraft) {
		ClientLevel level = minecraft.level;
		if (level == null) {
			return null;
		}
		return regionDirectory(minecraft, level.dimension().identifier().toString());
	}

	static Path regionDirectory(Minecraft minecraft, String dimension) {
		ClientLevel level = minecraft.level;
		long now = System.nanoTime();
		if (level != null && level != regionDirLevel) {
			BIOME_SECTIONS.clear();
			lastBiomeKey = Long.MIN_VALUE;
			lastBiomeSection = null;
			biomeDimension = null;
			REGION_DIRS.clear();
			REGION_DIR_CHECKED.clear();
		}
		regionDirLevel = level;
		Path cached = REGION_DIRS.get(dimension);
		if (cached != null) {
			return cached;
		}
		Long checkedAt = REGION_DIR_CHECKED.get(dimension);
		if (checkedAt != null && now - checkedAt < REGION_DIR_RETRY_NANOS) {
			return null;
		}
		Path root = worldRoot(minecraft);
		Path region = null;
		if (root != null) {
			Path candidate = root.resolve("dimensions").resolve(dimension.replace(':', '/')).resolve("region");
			region = Files.isDirectory(candidate) ? candidate : null;
		}
		REGION_DIRS.put(dimension, region);
		REGION_DIR_CHECKED.put(dimension, now);
		return region;
	}

	private static final Map<String, Path> REGION_DIRS = new HashMap<>(4);
	private static final Map<String, Long> REGION_DIR_CHECKED = new HashMap<>(4);

	private static ClientLevel regionDirLevel;

	private static final long REGION_DIR_RETRY_NANOS = 2_000_000_000L;

	static Path regionFileIn(Path regionDir, int chunkX, int chunkZ) {
		return regionDir.resolve("r." + (chunkX >> 5) + "." + (chunkZ >> 5) + ".mca");
	}

	private static Path regionFile(Minecraft minecraft, int chunkX, int chunkZ) {
		Path regionDir = regionDirectory(minecraft);
		return regionDir == null ? null : regionFileIn(regionDir, chunkX, chunkZ);
	}

	static Path regionFile(Minecraft minecraft, String dimension, int chunkX, int chunkZ) {
		Path regionDir = regionDirectory(minecraft, dimension);
		return regionDir == null ? null : regionFileIn(regionDir, chunkX, chunkZ);
	}

	private static MinecraftServer cachedServer;
	private static Path cachedRoot;

	private static Path worldRoot(Minecraft minecraft) {
		MinecraftServer server = minecraft.getSingleplayerServer();
		if (server != cachedServer) {
			cachedServer = server;
			cachedRoot = null;
			regionDirLevel = null;
			REGION_DIRS.clear();
			REGION_DIR_CHECKED.clear();
			pathReported = false;
			attempts = 0;
			hits = 0;
			diagnostics = 0;
			skyLightSum = 0L;
			skyLightColumns = 0L;
			BIOME_SECTIONS.clear();
			lastBiomeKey = Long.MIN_VALUE;
			lastBiomeSection = null;
			biomeDimension = null;
			HEIGHT_CACHE.clear();
			heightDimension = null;
			if (server != null) {
				try {
					cachedRoot = server.getWorldPath(LevelResource.ROOT);
				} catch (RuntimeException e) {
					cachedRoot = null;
				}
			}
		}
		return cachedRoot;
	}

	private static final int PRESENCE_LIMIT = 4096;

	private static final long PRESENCE_TTL_NANOS = 8_000_000_000L;

	private static final long PRESENT = Long.MAX_VALUE;

	private static final Map<Path, Long> REGION_PRESENCE = new LinkedHashMap<>(64, 0.75F, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<Path, Long> eldest) {
			return size() > PRESENCE_LIMIT;
		}
	};

	static boolean regionExists(Path region) {
		synchronized (REGION_PRESENCE) {
			long now = System.nanoTime();
			Long cached = REGION_PRESENCE.get(region);
			if (cached != null && (cached == PRESENT || now < cached)) {
				return cached == PRESENT;
			}
			boolean exists = Files.isRegularFile(region);
			REGION_PRESENCE.put(region, exists ? PRESENT : now + PRESENCE_TTL_NANOS);
			return exists;
		}
	}


	private static boolean isGenerated(CompoundTag chunk) {
		String status = chunk.getStringOr("Status", "");
		if (status.isEmpty()) {
			return false;
		}
		ChunkStatus resolved = resolveStatus(status);
		return resolved != null && resolved.getIndex() >= ChunkStatus.FEATURES.getIndex();
	}

	private static ChunkStatus resolveStatus(String status) {
		ChunkStatus resolved = byName(status);
		if (resolved != null) {
			return resolved;
		}
		int colon = status.indexOf(':');
		return colon < 0 ? null : byName(status.substring(colon + 1));
	}

	private static ChunkStatus byName(String name) {
		try {
			return ChunkStatus.byName(name);
		} catch (RuntimeException e) {
			return null;
		}
	}

	private static final Map<Path, FileChannel> OPEN_CHANNELS =
			new LinkedHashMap<>(32, 0.75F, true) {
				@Override
				protected boolean removeEldestEntry(Map.Entry<Path, FileChannel> eldest) {
					if (size() > MAX_OPEN_CHANNELS) {
						closeQuietly(eldest.getValue());
						return true;
					}
					return false;
				}
			};

	private static final int MAX_OPEN_CHANNELS = 32;

	private static FileChannel channelFor(Path file) throws IOException {
		synchronized (OPEN_CHANNELS) {
			FileChannel cached = OPEN_CHANNELS.get(file);
			if (cached != null && cached.isOpen()) {
				return cached;
			}
			FileChannel opened = FileChannel.open(file, StandardOpenOption.READ);
			OPEN_CHANNELS.put(file, opened);
			return opened;
		}
	}

	private static void closeQuietly(FileChannel channel) {
		try {
			channel.close();
		} catch (IOException ignored) {
		}
	}

	private static CompoundTag readChunkNbt(Path file, int chunkX, int chunkZ) {
		if (!regionExists(file)) {
			return null;
		}
		int index = (chunkX & 31) + (chunkZ & 31) * 32;
		try {
			FileChannel channel = channelFor(file);
			ByteBuffer location = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN);
			if (readFully(channel, location, index * 4L)) {
				return null;
			}
			location.flip();
			int packed = location.getInt();
			int offset = (packed >>> 8) * SECTOR_BYTES;
			if (offset <= 0) {
				return null;
			}
			ByteBuffer entry = ByteBuffer.allocate(5).order(ByteOrder.BIG_ENDIAN);
			if (readFully(channel, entry, offset)) {
				return null;
			}
			entry.flip();
			int length = entry.getInt();
			int compression = entry.get() & 0xFF;
			if (length <= 1 || length > MAX_CHUNK_BYTES) {
				return null;
			}
			ByteBuffer payload = ByteBuffer.allocate(length - 1);
			if (readFully(channel, payload, offset + 5L)) {
				return null;
			}
			byte[] raw = payload.array();
			byte[] data = switch (compression) {
				case 1 -> inflate(raw, true);
				case 2 -> inflate(raw, false);
				case 3 -> raw;
				default -> null;
			};
			if (data == null) {
				return null;
			}
			return NbtIo.read(new DataInputStream(new ByteArrayInputStream(data)));
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	private static boolean readFully(FileChannel channel, ByteBuffer buffer, long position) throws IOException {
		while (buffer.hasRemaining()) {
			int count = channel.read(buffer, position);
			if (count < 0) {
				return true;
			}
			position += count;
		}
		return false;
	}

	private static byte[] inflate(byte[] raw, boolean gzip) throws IOException {
		try (InputStream in = gzip
				? new GZIPInputStream(new ByteArrayInputStream(raw))
				: new InflaterInputStream(new ByteArrayInputStream(raw))) {
			return in.readAllBytes();
		}
	}

	record CaveColumn(int worldX, int worldZ, int floorY, BlockState floorState,
			int bedY, BlockState bedState, int skyLight, int blockLight,
			boolean noData, boolean layered, boolean flatSheet, boolean baseFound) {
	}

	static CaveColumn[] scanCaveColumns(CompoundTag chunk, int chunkX, int chunkZ, int layerY,
			ColumnShape shape) {
		int scanDepth = shape.caveScanDepth();
		LayerWindow window = new LayerWindow(chunk, layerY, scanDepth);
		CaveColumn[] columns = new CaveColumn[ChunkRecord.COLUMNS];
		int top = layerY + LayerSelector.CAVE_TOLERANCE;
		int bottom = layerY - LayerSelector.CAVE_TOLERANCE;

		for (int index = 0; index < ChunkRecord.COLUMNS; index++) {
			int x = index % 16;
			int z = index / 16;
			int airY = Integer.MIN_VALUE;
			int floor = Integer.MIN_VALUE;
			for (int y = top; y >= bottom; ) {
				BlockState uniform = window.uniformAt(y);
				int sectionTop = Math.min(y, ((y >> 4) << 4) + 15);
				int sectionBottom = Math.max(bottom, (y >> 4) << 4);
				if (uniform == null) {
					for (int cell = sectionTop; cell >= sectionBottom; cell--) {
						if (window.state(x, cell, z).isAir()) {
							airY = cell;
							break;
						}
					}
				} else if (uniform.isAir()) {
					airY = sectionTop;
				}
				if (airY != Integer.MIN_VALUE) {
					break;
				}
				y = sectionBottom - 1;
			}
			if (airY != Integer.MIN_VALUE) {
				int scanBottom = airY - scanDepth;
				for (int y = airY - 1; y >= scanBottom; ) {
					BlockState uniform = window.uniformAt(y);
					int sectionBottom = Math.max(scanBottom, (y >> 4) << 4);
					if (uniform == null) {
						for (int cell = y; cell >= sectionBottom; cell--) {
							BlockState belowState = window.state(x, cell, z);
							if (!belowState.isAir() && !shape.shouldIgnore(belowState)) {
								floor = cell;
								break;
							}
						}
					} else if (!uniform.isAir() && !shape.shouldIgnore(uniform)) {
						floor = y;
					}
					if (floor != Integer.MIN_VALUE) {
						break;
					}
					y = sectionBottom - 1;
				}
			}
			if (airY == Integer.MIN_VALUE || floor == Integer.MIN_VALUE) {
				columns[index] = new CaveColumn(0, 0, 0, AIR, 0, AIR, 0, 0, true, false, false, false);
				continue;
			}

			int worldX = chunkX * 16 + x;
			int worldZ = chunkZ * 16 + z;
			BlockState state = window.state(x, floor, z);
			boolean layered = shape.isLayered(state);
			boolean flatSheet = layered && shape.isWater(state);
			int bedY = 0;
			BlockState bedState = AIR;
			boolean baseFound = false;
			if (layered) {
				for (int y = floor - 1; y >= window.bottom(); ) {
					int sectionBottom = Math.max(window.bottom(), (y >> 4) << 4);
					BlockState uniform = window.uniformAt(y);
					if (uniform != null && uniform.isAir()) {
						y = sectionBottom - 1;
						continue;
					}
					for (int cell = y; cell >= sectionBottom; cell--) {
						BlockState under = window.state(x, cell, z);
						if (under.isAir() || shape.isLayered(under)) {
							continue;
						}
						bedY = cell;
						bedState = under;
						baseFound = true;
						break;
					}
					if (baseFound) {
						break;
					}
					y = sectionBottom - 1;
				}
			}
			columns[index] = new CaveColumn(worldX, worldZ, floor, state, bedY, bedState,
					window.skyLight(x, floor + 1, z), window.blockLight(x, floor + 1, z),
					false, layered, flatSheet, baseFound);
		}
		return columns;
	}

	static ChunkRecord colorCaveColumns(CaveColumn[] columns, ColumnColor colors) {
		ChunkRecord record = new ChunkRecord();
		for (int index = 0; index < ChunkRecord.COLUMNS; index++) {
			CaveColumn column = columns[index];
			if (column.noData()) {
				record.setNoData(index);
				record.setFlatSheet(index, false);
				record.setEmissive(index, false);
				continue;
			}
			int rgb;
			int displayY = column.floorY();
			if (column.layered() && column.baseFound()) {
				int bedRgb = column.flatSheet()
						? colors.coveredRgb(column.bedState(), column.worldX(), column.bedY(), column.worldZ())
						: colors.rgb(column.bedState(), column.worldX(), column.bedY(), column.worldZ());
				rgb = colors.layered(bedRgb, column.floorState(), column.worldX(), column.floorY(),
						column.worldZ(), column.floorY() - column.bedY());
				if (column.flatSheet()) {
					displayY = column.bedY();
				}
			} else {
				rgb = colors.rgb(column.floorState(), column.worldX(), column.floorY(), column.worldZ());
			}
			record.setColumn(index, rgb, displayY, column.skyLight(), column.blockLight());
			record.setFlatSheet(index, column.flatSheet());
			record.setEmissive(index, !column.layered() && column.floorState().getLightEmission() > 0);
			record.setGlowNormalized(index, !column.layered() && column.floorState().is(Blocks.LAVA));
		}
		return record;
	}

	private static final class LayerWindow {

		private final int minY;
		private final int maxY;

		private final SectionBlocks[] sections;
		private final int firstSection;

		LayerWindow(CompoundTag chunk, int layerY, int scanDepth) {
			minY = layerY - LayerSelector.CAVE_TOLERANCE - scanDepth;
			maxY = layerY + LayerSelector.CAVE_TOLERANCE;
			firstSection = minY >> 4;
			int lastSection = maxY >> 4;
			SectionBlocks[] found = new SectionBlocks[lastSection - firstSection + 1];
			ListTag list = chunk.getListOrEmpty("sections");
			for (int i = 0; i < list.size(); i++) {
				CompoundTag section = list.getCompoundOrEmpty(i);
				int index = section.getByte("Y").orElse((byte) 0);
				if (index < firstSection || index > lastSection) {
					continue;
				}
				found[index - firstSection] = SectionBlocks.parse(section);
			}
			sections = found;
		}

		int bottom() {
			return minY;
		}

		BlockState state(int x, int y, int z) {
			if (y < minY || y > maxY) {
				return AIR;
			}
			SectionBlocks section = sectionAt(y);
			return section == null ? AIR : section.state(x, y, z);
		}

		int skyLight(int x, int y, int z) {
			SectionBlocks section = sectionAt(y);
			return section == null ? 0 : section.skyLight(x, y, z);
		}

		int blockLight(int x, int y, int z) {
			SectionBlocks section = sectionAt(y);
			return section == null ? 0 : section.blockLight(x, y, z);
		}

		BlockState uniformAt(int y) {
			SectionBlocks section = sectionAt(y);
			return section == null ? AIR : section.uniform();
		}

		private SectionBlocks sectionAt(int y) {
			int index = (y >> 4) - firstSection;
			return index < 0 || index >= sections.length ? null : sections[index];
		}
	}

	private record SectionBlocks(BlockState[] palette, SimpleBitStorage data,
			byte[] skyLight, byte[] blockLight, BlockState uniform) {

		static SectionBlocks parse(CompoundTag section) {
			CompoundTag states = section.getCompoundOrEmpty("block_states");
			ListTag paletteTag = states.getListOrEmpty("palette");
			BlockState[] palette = new BlockState[paletteTag.size()];
			for (int i = 0; i < palette.length; i++) {
				palette[i] = NbtUtils.readBlockState(BuiltInRegistries.BLOCK, paletteTag.getCompoundOrEmpty(i));
			}
			long[] packed = states.getLongArray("data").orElse(null);
			SimpleBitStorage data = packed == null ? null
					: new SimpleBitStorage(Math.max(4, Mth.ceillog2(palette.length)), 4096, packed);
			BlockState uniform = palette.length == 1 && data == null
					? (palette[0] == null ? AIR : palette[0])
					: null;
			return new SectionBlocks(palette, data,
					section.getByteArray("SkyLight").orElse(null),
					section.getByteArray("BlockLight").orElse(null), uniform);
		}

		BlockState state(int x, int y, int z) {
			int paletteIndex = data == null ? 0 : data.get((y & 15) << 8 | (z << 4) | x);
			if (paletteIndex < 0 || paletteIndex >= palette.length) {
				return AIR;
			}
			BlockState state = palette[paletteIndex];
			return state == null ? AIR : state;
		}

		int skyLight(int x, int y, int z) {
			return skyLight == null ? 0 : nibble(skyLight, (y & 15) << 8 | (z << 4) | x);
		}

		int blockLight(int x, int y, int z) {
			return nibble(blockLight, (y & 15) << 8 | (z << 4) | x);
		}
	}

	private static ChunkRecord toRecord(CompoundTag chunk, int chunkX, int chunkZ, ColumnColor colors,
			boolean lightMissing, boolean ceiling) {
		ChunkRecord record = new ChunkRecord();
		ListTag sections = chunk.getListOrEmpty("sections");
		int[] topY = new int[ChunkRecord.COLUMNS];
		java.util.Arrays.fill(topY, Integer.MIN_VALUE);
		int[] topSky = new int[ChunkRecord.COLUMNS];
		int[] topBlock = new int[ChunkRecord.COLUMNS];
		boolean[] ceilingPassed = ceiling ? new boolean[ChunkRecord.COLUMNS] : null;
		BlockState[] overlay = new BlockState[ChunkRecord.COLUMNS];
		int[] overlayY = new int[ChunkRecord.COLUMNS];
		boolean[] emissive = new boolean[ChunkRecord.COLUMNS];
		boolean[] lavaTop = new boolean[ChunkRecord.COLUMNS];
		int[] bedY = new int[ChunkRecord.COLUMNS];
		java.util.Arrays.fill(bedY, Integer.MIN_VALUE);
		int[] bedRgb = new int[ChunkRecord.COLUMNS];

		int remaining = ChunkRecord.COLUMNS;
		byte[] upperSkyLight = null;
		byte[] upperBlockLight = null;
		sections:
		for (int i = sections.size() - 1; i >= 0; i--) {
			CompoundTag section = sections.getCompoundOrEmpty(i);
			int sectionY = section.getByte("Y").orElse((byte) 0) * 16;
			byte[] skyAbove = upperSkyLight;
			byte[] blockAbove = upperBlockLight;
			byte[] skyLight = lightMissing ? null : section.getByteArray("SkyLight").orElse(null);
			byte[] blockLight = lightMissing ? null : section.getByteArray("BlockLight").orElse(null);
			upperSkyLight = skyLight;
			upperBlockLight = blockLight;
			CompoundTag states = section.getCompoundOrEmpty("block_states");
			if (states.isEmpty()) {
				continue;
			}
			ListTag palette = states.getListOrEmpty("palette");
			if (palette.isEmpty()) {
				continue;
			}
			long[] packed = states.getLongArray("data").orElse(null);
			SimpleBitStorage storage = packed == null ? null
					: new SimpleBitStorage(Math.max(4, Mth.ceillog2(palette.size())), 4096, packed);
			BlockState[] resolved = new BlockState[palette.size()];

			for (int y = 15; y >= 0; y--) {
				int worldY = sectionY + y;
				for (int z = 0; z < 16; z++) {
					for (int x = 0; x < 16; x++) {
						int index = z * 16 + x;
						if (bedY[index] != Integer.MIN_VALUE) {
							continue;
						}
						int paletteIndex = storage == null ? 0 : storage.get((y << 8) | (z << 4) | x);
						if (paletteIndex >= palette.size()) {
							continue;
						}
						BlockState state = resolved[paletteIndex];
						if (state == null) {
							state = NbtUtils.readBlockState(BuiltInRegistries.BLOCK, palette.getCompoundOrEmpty(paletteIndex));
							resolved[paletteIndex] = state;
						}
						if (state.isAir()) {
							if (ceilingPassed != null) {
								ceilingPassed[index] = true;
							}
							continue;
						}
						if (colors.shouldIgnore(state)) {
							continue;
						}
						if (ceilingPassed != null && !ceilingPassed[index]) {
							continue;
						}
						if (topY[index] == Integer.MIN_VALUE) {
							topY[index] = worldY;
							emissive[index] = state.getLightEmission() > 0;
							lavaTop[index] = state.is(Blocks.LAVA);
							int above = ((y + 1) << 8) | (z << 4) | x;
							byte[] sky = skyLight;
							byte[] block = blockLight;
							if (y == 15) {
								above = (z << 4) | x;
								sky = skyAbove;
								block = blockAbove;
							}
							topSky[index] = sky == null ? 15 : nibble(sky, above);
							topBlock[index] = nibble(block, above);
						}
						if (colors.isLayered(state)) {
							if (overlay[index] == null) {
								overlay[index] = state;
								overlayY[index] = worldY;
							}
							continue;
						}
						bedY[index] = worldY;
						bedRgb[index] = overlay[index] != null && colors.isWater(overlay[index])
								? colors.coveredRgb(state, chunkX * 16 + x, worldY, chunkZ * 16 + z)
								: colors.rgb(state, chunkX * 16 + x, worldY, chunkZ * 16 + z);
						if (--remaining == 0) {
							break sections;
						}
					}
				}
			}
		}

		boolean any = false;
		boolean skyAllZero = true;
		for (int index = 0; index < ChunkRecord.COLUMNS; index++) {
			if (topY[index] != Integer.MIN_VALUE && topSky[index] > 0) {
				skyAllZero = false;
			}
		}
		for (int index = 0; index < ChunkRecord.COLUMNS; index++) {
			if (topY[index] == Integer.MIN_VALUE) {
				record.setNoData(index);
				continue;
			}
			any = true;
			int rgb;
			int columnHeight;
			if (overlay[index] == null) {
				rgb = bedRgb[index];
				columnHeight = bedY[index];
			} else if (bedY[index] != Integer.MIN_VALUE) {
				rgb = colors.layered(bedRgb[index], overlay[index],
						chunkX * 16 + index % 16, overlayY[index], chunkZ * 16 + index / 16,
						topY[index] - bedY[index]);
				columnHeight = colors.isWater(overlay[index]) ? bedY[index] : topY[index];
			} else {
				rgb = colors.rgb(overlay[index],
						chunkX * 16 + index % 16, topY[index], chunkZ * 16 + index / 16);
				columnHeight = topY[index];
			}
			record.setColumn(index, rgb, columnHeight, skyAllZero ? 15 : topSky[index], topBlock[index]);
			record.setFlatSheet(index, overlay[index] != null && colors.isWater(overlay[index]));
			record.setEmissive(index, overlay[index] == null && emissive[index]);
			record.setGlowNormalized(index, overlay[index] == null && lavaTop[index]);
		}
		return any ? record : null;
	}

	private static int nibble(byte[] data, int index) {
		if (data == null || index / 2 >= data.length) {
			return 0;
		}
		int value = data[index / 2] & 0xFF;
		return (index & 1) == 0 ? value & 0x0F : value >> 4;
	}
}
