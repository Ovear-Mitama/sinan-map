package sinanmap.client.map.data;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sinanmap.common.SinanConstants;
import sinanmap.common.storage.WorldKeys;

public final class ServerWorldIndex {

	private static final Logger LOGGER = LoggerFactory.getLogger(SinanConstants.MOD_ID);

	private static final String ID_FILE = "world_id.txt";

	private static volatile String worldId;

	private static String cachedAddress;
	private static Path cachedRoot;

	private ServerWorldIndex() {
	}

	public static void setWorldId(String id) {
		worldId = id;
		cachedAddress = null;
		cachedRoot = null;
	}

	public static Path root(Path base, String address) {
		if (address.equals(cachedAddress) && cachedRoot != null) {
			return cachedRoot;
		}
		Path byAddress = base.resolve(WorldKeys.multiplayer(address));
		Path resolved = byAddress;
		String id = worldId;
		if (id != null && !id.isBlank()) {
			Path byId = findByWorldId(base, id);
			if (byId != null) {
				resolved = byId;
			} else {
				writeId(byAddress, id);
			}
		}
		cachedAddress = address;
		cachedRoot = resolved;
		return resolved;
	}

	private static Path findByWorldId(Path base, String id) {
		if (!Files.isDirectory(base)) {
			return null;
		}
		try (Stream<Path> children = Files.list(base)) {
			for (Path child : children.toList()) {
				if (!Files.isDirectory(child)) {
					continue;
				}
				String recorded = readId(child);
				if (id.equals(recorded)) {
					return child;
				}
			}
		} catch (IOException e) {
			LOGGER.warn("扫不出服务器数据目录，这一局按地址分 | {}", base, e);
		}
		return null;
	}

	private static String readId(Path dir) {
		Path file = dir.resolve(ID_FILE);
		try {
			return Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8).strip() : null;
		} catch (IOException e) {
			return null;
		}
	}

	private static void writeId(Path dir, String id) {
		try {
			Files.createDirectories(dir);
			Files.writeString(dir.resolve(ID_FILE), id, StandardCharsets.UTF_8);
		} catch (IOException e) {
			LOGGER.warn("世界标识写不进去，换地址后这份数据可能对不上 | {}", dir, e);
		}
	}
}
