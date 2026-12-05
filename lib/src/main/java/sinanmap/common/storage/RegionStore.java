package sinanmap.common.storage;

import java.io.Closeable;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

public final class RegionStore implements Closeable {

	public static final int REGION_CHUNKS = 32;

	private static final int ENTRY_BYTES = 8;

	private static final int SLOTS = REGION_CHUNKS * REGION_CHUNKS;

	public static final int SLOT_SIZE = ChunkRecord.BYTES;

	private static final int MAGIC = 0x534E414E;

	private static final int VERSION = 40;

	private static final int TABLE_OFFSET = 16;

	private static final int HEADER_SIZE = TABLE_OFFSET + SLOTS * ENTRY_BYTES;

	private static final long MAX_MEMORY_BYTES = 8L * 1024 * 1024;

	private static final int MAX_PAYLOAD = ChunkRecord.BYTES + 64;

	private final Path path;
	private RandomAccessFile file;

	private byte[] header;

	private boolean headerRead;

	private boolean snapshotStale;

	private byte[] content;

	private final boolean memoryMode;

	private final byte[] raw = new byte[ChunkRecord.BYTES];

	private byte[] compressed = new byte[512];

	private final byte[] payload = new byte[MAX_PAYLOAD];

	private Deflater deflater;
	private Inflater inflater;

	public RegionStore(Path path) {
		this(path, false);
	}

	public RegionStore(Path path, boolean memoryMode) {
		this.path = path;
		this.memoryMode = memoryMode;
	}

	public static Path pathFor(Path directory, int chunkX, int chunkZ) {
		int regionX = Math.floorDiv(chunkX, REGION_CHUNKS);
		int regionZ = Math.floorDiv(chunkZ, REGION_CHUNKS);
		return directory.resolve("r." + regionX + "." + regionZ + ".sinanmap");
	}

	public static int formatVersion() {
		return VERSION;
	}

	static int slotCount() {
		return SLOTS;
	}

	private static int indexOf(int chunkX, int chunkZ) {
		int localX = Math.floorMod(chunkX, REGION_CHUNKS);
		int localZ = Math.floorMod(chunkZ, REGION_CHUNKS);
		return localZ * REGION_CHUNKS + localX;
	}

	private static int tableAt(int index) {
		return TABLE_OFFSET + index * ENTRY_BYTES;
	}

	public synchronized ChunkRecord read(int chunkX, int chunkZ) throws IOException {
		int index = indexOf(chunkX, chunkZ);
		if (loadContent()) {
			snapshotStale = false;
			ChunkRecord fromSnapshot = readFromSnapshot(index);
			if (!snapshotStale) {
				return fromSnapshot;
			}
		}
		return readFromFile(index);
	}

	private ChunkRecord readFromSnapshot(int index) throws IOException {
		int at = tableAt(index);
		int offset = readInt(content, at);
		int length = readInt(content, at + 4);
		if (length <= 0) {
			return null;
		}
		if (offset < HEADER_SIZE || (long) offset + length > content.length) {
			content = null;
			snapshotStale = true;
			return null;
		}
		return inflate(content, offset, length);
	}

	private ChunkRecord readFromFile(int index) throws IOException {
		if (!hasRecord(index)) {
			return null;
		}
		int at = tableAt(index);
		int offset = readInt(header, at);
		int length = readInt(header, at + 4);
		if (length <= 0 || length > payload.length || offset < HEADER_SIZE) {
			throw new IOException("地图区域文件的索引表坏了: " + path);
		}
		RandomAccessFile access = open(true);
		access.seek(offset);
		access.readFully(payload, 0, length);
		return inflate(payload, 0, length);
	}

	public synchronized boolean hasRecord(int chunkX, int chunkZ) throws IOException {
		return hasRecord(indexOf(chunkX, chunkZ));
	}

	private boolean hasRecord(int index) throws IOException {
		if (content != null) {
			return readInt(content, tableAt(index) + 4) > 0;
		}
		return loadHeader() && readInt(header, tableAt(index) + 4) > 0;
	}

	public synchronized void preload() throws IOException {
		loadContent();
	}

	private synchronized boolean loadContent() throws IOException {
		if (content != null) {
			return true;
		}
		if (!memoryMode) {
			return false;
		}
		if (file == null && !Files.isRegularFile(path)) {
			return false;
		}
		RandomAccessFile access = open(true);
		long length = access.length();
		if (length < HEADER_SIZE || length > MAX_MEMORY_BYTES) {
			return false;
		}
		byte[] buffer = new byte[(int) length];
		access.seek(0);
		access.readFully(buffer);
		if (readInt(buffer, 0) != MAGIC || readInt(buffer, 4) != VERSION) {
			return false;
		}
		content = buffer;
		return true;
	}

	private synchronized boolean loadHeader() throws IOException {
		if (headerRead) {
			return header != null;
		}
		if (file == null && !Files.isRegularFile(path)) {
			return false;
		}
		RandomAccessFile access = open(true);
		if (access.length() < HEADER_SIZE) {
			return false;
		}
		byte[] buffer = new byte[HEADER_SIZE];
		access.seek(0);
		access.readFully(buffer);
		if (readInt(buffer, 0) != MAGIC || readInt(buffer, 4) != VERSION) {
			return false;
		}
		header = buffer;
		headerRead = true;
		return true;
	}

	public synchronized void invalidateCache() {
		header = null;
		headerRead = false;
		content = null;
	}

	public synchronized void write(int chunkX, int chunkZ, ChunkRecord record) throws IOException {
		int index = indexOf(chunkX, chunkZ);
		RandomAccessFile access = open(false);

		if (header == null) {
			loadHeader();
		}
		if (header == null) {
			byte[] fresh = new byte[HEADER_SIZE];
			writeInt(fresh, 0, MAGIC);
			writeInt(fresh, 4, VERSION);
			access.setLength(0);
			access.seek(0);
			access.write(fresh);
			header = fresh;
			headerRead = true;
		}

		record.encode(raw, 0);
		int length = deflate(raw);

		int at = tableAt(index);
		int oldLength = readInt(header, at + 4);
		long offset = oldLength >= length ? readInt(header, at) : access.length();
		access.seek(offset);
		access.write(compressed, 0, length);

		writeInt(header, at, (int) offset);
		writeInt(header, at + 4, length);
		access.seek(at);
		access.write(header, at, ENTRY_BYTES);
	}

	private int deflate(byte[] source) {
		if (deflater == null) {
			deflater = new Deflater(Deflater.DEFAULT_COMPRESSION);
		}
		deflater.reset();
		deflater.setInput(source, 0, source.length);
		deflater.finish();
		int total = 0;
		while (!deflater.finished()) {
			if (total == compressed.length) {
				compressed = Arrays.copyOf(compressed, compressed.length * 2);
			}
			int written = deflater.deflate(compressed, total, compressed.length - total);
			if (written == 0) {
				break;
			}
			total += written;
		}
		return total;
	}

	private ChunkRecord inflate(byte[] source, int offset, int length) throws IOException {
		if (inflater == null) {
			inflater = new Inflater();
		}
		inflater.reset();
		inflater.setInput(source, offset, length);
		int total = 0;
		try {
			while (total < raw.length) {
				int written = inflater.inflate(raw, total, raw.length - total);
				if (written == 0) {
					break;
				}
				total += written;
			}
		} catch (DataFormatException e) {
			throw new IOException("地图记录解压失败: " + path, e);
		}
		if (total != raw.length) {
			throw new IOException("地图记录解压不完整（得到 " + total + " / " + raw.length
					+ " 字节）: " + path);
		}
		return ChunkRecord.decode(raw, 0);
	}

	private static void writeInt(byte[] target, int offset, int value) {
		target[offset] = (byte) (value >>> 24);
		target[offset + 1] = (byte) (value >>> 16);
		target[offset + 2] = (byte) (value >>> 8);
		target[offset + 3] = (byte) value;
	}

	private static int readInt(byte[] source, int offset) {
		return ((source[offset] & 0xFF) << 24) | ((source[offset + 1] & 0xFF) << 16)
				| ((source[offset + 2] & 0xFF) << 8) | (source[offset + 3] & 0xFF);
	}

	private synchronized RandomAccessFile open(boolean readOnly) throws IOException {
		if (file != null) {
			return file;
		}
		if (readOnly && !Files.isRegularFile(path)) {
			throw new IOException("区域文件不存在: " + path);
		}
		Path parent = path.getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		file = new RandomAccessFile(path.toFile(), readOnly ? "r" : "rw");
		return file;
	}

	@Override
	public synchronized void close() {
		if (file != null) {
			try {
				file.close();
			} catch (IOException ignored) {
			}
			file = null;
		}
		if (deflater != null) {
			deflater.end();
			deflater = null;
		}
		if (inflater != null) {
			inflater.end();
			inflater = null;
		}
	}
}
