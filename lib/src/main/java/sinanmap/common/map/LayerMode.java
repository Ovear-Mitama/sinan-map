package sinanmap.common.map;

public enum LayerMode {

	AUTO("自动"),

	SURFACE("地表"),

	CAVE("洞穴");

	private final String displayName;

	LayerMode(String displayName) {
		this.displayName = displayName;
	}

	public String displayName() {
		return displayName;
	}
}
