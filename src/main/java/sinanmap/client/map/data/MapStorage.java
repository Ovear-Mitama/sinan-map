package sinanmap.client.map.data;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sinanmap.common.SinanConstants;
import sinanmap.common.map.ChunkColorCache;
import sinanmap.common.map.LayerSelector;
import sinanmap.common.storage.ChunkRecord;
import sinanmap.common.storage.RegionStore;
import sinanmap.common.storage.WorldKeys;

public final class MapStorage implements AutoCloseable {

	private static final Logger LOGGER = LoggerFactory.getLogger(SinanConstants.MOD_ID);

	private static final int ABSENT_LIMIT = 32768;

	private final Path root;

	private final Map<Long, RegionStore> readStores = new LinkedHashMap<>(16, 0.75F, true);

	private final Map<Long, RegionStore> writeStores = new HashMap<>();

	private static final int MAX_READ_REGIONS = 24;

	private final Set<Long> absent = ConcurrentHashMap.newKeySet();

	private final Set<Long> saved = new HashSet<>();

	private final Set<Long> dirtyRegions = ConcurrentHashMap.newKeySet();
	private final ExecutorService writer = Executors.newSingleThreadExecutor(task -> {
		Thread thread = new Thread(task, "sinanmap-map-writer");
		thread.setDaemon(true);
		return thread;
	});

	private final ExecutorService preloader = Executors.newSingleThreadExecutor(task -> {
		Thread thread = new Thread(task, "sinanmap-map-preload");
		thread.setDaemon(true);
		thread.setPriority(Thread.MIN_PRIORITY);
		return thread;
	});

	private volatile boolean writeFailed;
	private boolean readFailureLogged;

	private MapStorage(Path root) {
		this.root = root;
	}

	public static Path currentRoot(Minecraft minecraft) {
		try {
			MinecraftServer server = minecraft.getSingleplayerServer();
			Path base = Minecraft.getInstance().gameDirectory.toPath().resolve(SinanConstants.MOD_ID);
			if (server != null) {
				if (server == cachedServer && cachedRoot != null) {
					return cachedRoot;
				}
				Path save = server.getWorldPath(LevelResource.ROOT);
				Path folder = save.normalize().getFileName();
				if (folder == null) {
					return null;
				}
				Path root = base.resolve(WorldKeys.singleplayer(folder.toString()));
				migrateFromSave(save, root);
				cachedServer = server;
				cachedRoot = root;
				return root;
			}
			ServerData current = minecraft.getCurrentServer();
			if (current != null && current.ip != null) {
				return ServerWorldIndex.root(base, current.ip);
			}
		} catch (RuntimeException e) {
			LOGGER.warn("无法确定地图数据目录，本局地图数据不会保存", e);
		}
		return null;
	}

	private static MinecraftServer cachedServer;
	private static Path cachedRoot;

	private static void migrateFromSave(Path saveDir, Path newRoot) {
		Path legacy = saveDir.resolve(SinanConstants.MOD_ID);
		if (!Files.isDirectory(legacy)) {
			return;
		}
		try {
			Path legacyWaypoints = legacy.resolve("waypoints.txt");
			Path newWaypoints = newRoot.resolve("waypoints.txt");
			if (Files.isRegularFile(legacyWaypoints) && !Files.isRegularFile(newWaypoints)) {
				Files.createDirectories(newRoot);
				Files.move(legacyWaypoints, newWaypoints);
				LOGGER.info("路径点已从存档里搬到游戏目录 | {}", newWaypoints);
			}
			try (Stream<Path> children = Files.list(legacy)) {
				for (Path child : children.toList()) {
					if (Files.isDirectory(child)) {
						deleteRecursively(child);
					}
				}
			}
			LOGGER.info("旧的存档内地图数据已清理（数据现在放在游戏目录下） | {}", legacy);
		} catch (IOException e) {
			LOGGER.warn("把旧的地图数据搬出存档失败 | {}", legacy, e);
		}
	}

	static MapStorage open(Path root, String dimensionKey) {
		Path full = dimensionKey == null || dimensionKey.isEmpty() ? root : root.resolve(dimensionKey);
		purgeStaleVersions(full);
		purgeStaleCaveLayers(full);
		return new MapStorage(full);
	}

	private static void purgeStaleCaveLayers(Path root) {
		Path versionDir = root.resolve("v" + RegionStore.formatVersion());
		if (!Files.isDirectory(versionDir)) {
			return;
		}
		try (Stream<Path> children = Files.list(versionDir)) {
			for (Path child : children.toList()) {
				if (!Files.isDirectory(child)) {
					continue;
				}
				String name = child.getFileName().toString();
				if (!name.startsWith(CAVE_PREFIX)) {
					continue;
				}
				int layer;
				try {
					layer = Integer.parseInt(name.substring(CAVE_PREFIX.length()));
				} catch (NumberFormatException e) {
					continue;
				}
				if (Math.floorMod(layer, LayerSelector.STORAGE_STEP) != 0) {
					deleteRecursively(child);
				}
			}
		} catch (IOException e) {
			LOGGER.warn("清理旧分档的洞穴数据失败，先放着不管", e);
		}
	}

	private static final String CAVE_PREFIX = "cave_";

	private static void purgeStaleVersions(Path root) {
		if (!Files.isDirectory(root)) {
			return;
		}
		String current = "v" + RegionStore.formatVersion();
		try (Stream<Path> children = Files.list(root)) {
			for (Path child : children.toList()) {
				if (!Files.isDirectory(child) || child.getFileName().toString().equals(current)) {
					continue;
				}
				deleteRecursively(child);
			}
		} catch (IOException e) {
			LOGGER.warn("清理旧版本地图数据失败，先放着不管", e);
		}
	}

	private static void deleteRecursively(Path directory) throws IOException {
		try (Stream<Path> paths = Files.walk(directory)) {
			for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
				Files.deleteIfExists(path);
			}
		}
	}

	Path root() {
		return root;
	}

	ChunkRecord load(int chunkX, int chunkZ, int layer) {
		long key = ChunkColorCache.key(chunkX, chunkZ, layer);
		if (absent.contains(key)) {
			return null;
		}
		try {
			ChunkRecord record = readStore(layer, chunkX, chunkZ).read(chunkX, chunkZ);
			if (record == null) {
				rememberAbsent(key);
			}
			return record;
		} catch (IOException | RuntimeException e) {
			onReadFailure(e);
			return null;
		}
	}

	boolean isKnownAbsent(int chunkX, int chunkZ, int layer) {
		long key = ChunkColorCache.key(chunkX, chunkZ, layer);
		if (saved.contains(key)) {
			return false;
		}
		if (absent.contains(key)) {
			return true;
		}
		try {
			if (readStore(layer, chunkX, chunkZ).hasRecord(chunkX, chunkZ)) {
				return false;
			}
		} catch (IOException | RuntimeException e) {
			onReadFailure(e);
			return true;
		}
		rememberAbsent(key);
		return true;
	}

	private void rememberAbsent(long key) {
		if (absent.size() >= ABSENT_LIMIT) {
			absent.clear();
		}
		absent.add(key);
	}

	private RegionStore readStore(int layer, int chunkX, int chunkZ) {
		int regionX = Math.floorDiv(chunkX, RegionStore.REGION_CHUNKS);
		int regionZ = Math.floorDiv(chunkZ, RegionStore.REGION_CHUNKS);
		long key = regionKey(layer, regionX, regionZ);
		synchronized (readStores) {
			RegionStore store = readStores.get(key);
			if (store == null) {
				store = new RegionStore(RegionStore.pathFor(layerDirectory(layer), chunkX, chunkZ), true);
				readStores.put(key, store);
				evictReadStores();
				RegionStore fresh = store;
				try {
					preloader.execute(() -> {
						try {
							fresh.preload();
						} catch (IOException | RuntimeException e) {
						}
					});
				} catch (RejectedExecutionException ignored) {
				}
			}
			if (!dirtyRegions.isEmpty() && dirtyRegions.remove(key)) {
				store.invalidateCache();
			}
			return store;
		}
	}

	private void evictReadStores() {
		while (readStores.size() > MAX_READ_REGIONS) {
			var eldest = readStores.entrySet().iterator();
			RegionStore victim = eldest.next().getValue();
			eldest.remove();
			victim.close();
		}
	}

	private RegionStore writeStore(int layer, int chunkX, int chunkZ) {
		int regionX = Math.floorDiv(chunkX, RegionStore.REGION_CHUNKS);
		int regionZ = Math.floorDiv(chunkZ, RegionStore.REGION_CHUNKS);
		return writeStores.computeIfAbsent(regionKey(layer, regionX, regionZ),
				ignored -> new RegionStore(RegionStore.pathFor(layerDirectory(layer), chunkX, chunkZ)));
	}

	private static long regionKey(int layer, int regionX, int regionZ) {
		long layerBits = LayerSelector.isCave(layer) ? (layer + 4096) & 0xFFFFL : 0xFFFFL;
		return layerBits << 46 | (regionX & 0x7FFFFFL) << 23 | (regionZ & 0x7FFFFFL);
	}

	void save(int chunkX, int chunkZ, int layer, ChunkRecord record) {
		if (writeFailed) {
			return;
		}
		long key = ChunkColorCache.key(chunkX, chunkZ, layer);
		absent.remove(key);
		if (!saved.add(key)) {
			return;
		}
		int regionX = Math.floorDiv(chunkX, RegionStore.REGION_CHUNKS);
		int regionZ = Math.floorDiv(chunkZ, RegionStore.REGION_CHUNKS);
		long regionKey = regionKey(layer, regionX, regionZ);
		dirtyRegions.add(regionKey);
		writer.execute(() -> {
			try {
				writeStore(layer, chunkX, chunkZ).write(chunkX, chunkZ, record);
				dirtyRegions.add(regionKey);
				absent.remove(key);
			} catch (IOException | RuntimeException e) {
				onWriteFailure(e);
			}
		});
	}

	void resave(int chunkX, int chunkZ, int layer, ChunkRecord record) {
		saved.remove(ChunkColorCache.key(chunkX, chunkZ, layer));
		save(chunkX, chunkZ, layer, record);
	}

	void flush() {
		try {
			writer.submit(() -> {
			}).get(10, TimeUnit.SECONDS);
		} catch (Exception e) {
			LOGGER.warn("等待地图写入超时", e);
		}
	}

	@Override
	public void close() {
		flush();
		writeStores.values().forEach(RegionStore::close);
		writeStores.clear();
		writer.shutdown();
		preloader.shutdown();
		try {
			preloader.awaitTermination(2, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		synchronized (readStores) {
			readStores.values().forEach(RegionStore::close);
			readStores.clear();
		}
		absent.clear();
		saved.clear();
		dirtyRegions.clear();
	}

	private Path layerDirectory(int layer) {
		String name = LayerSelector.isCave(layer) ? CAVE_PREFIX + layer : "surface";
		return root.resolve("v" + RegionStore.formatVersion()).resolve(name);
	}

	private void onWriteFailure(Exception cause) {
		if (!writeFailed) {
			writeFailed = true;
			LOGGER.warn("保存地图数据失败，本局不再落盘（地图仍可正常显示）", cause);
		}
	}

	private void onReadFailure(Exception cause) {
		if (!readFailureLogged) {
			readFailureLogged = true;
			LOGGER.warn("读取地图数据失败，这一块先当作没有数据（之后还会重试）", cause);
		}
	}
}
