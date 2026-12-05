package sinanmap.common.storage;

public final class WorldKeys {

	private static final int MAX_LENGTH = 64;

	public static final String FALLBACK = "unknown";

	private WorldKeys() {
	}

	public static String multiplayer(String address) {
		return "mp_" + sanitize(address);
	}

	public static String singleplayer(String saveFolder) {
		return "sp_" + sanitize(saveFolder);
	}

	static String sanitize(String raw) {
		if (raw == null) {
			return FALLBACK;
		}
		String cleaned = raw.trim().replaceAll("[\\\\/:*?\"<>|]", "_").replaceAll("[. ]+$", "");
		if (cleaned.isEmpty()) {
			return FALLBACK;
		}
		return cleaned.length() > MAX_LENGTH ? cleaned.substring(0, MAX_LENGTH) : cleaned;
	}
}
