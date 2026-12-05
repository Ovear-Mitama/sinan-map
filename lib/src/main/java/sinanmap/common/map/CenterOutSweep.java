package sinanmap.common.map;

public final class CenterOutSweep {

	private final int columns;
	private final int rows;
	private final int centerX;
	private final int centerY;
	private final int maxRing;

	private int ring;
	private int cursor;
	private int ringLength;

	public CenterOutSweep(int columns, int rows) {
		this(columns, rows, columns / 2, rows / 2);
	}

	public CenterOutSweep(int columns, int rows, int centerX, int centerY) {
		if (columns <= 0 || rows <= 0) {
			throw new IllegalArgumentException("格子数必须为正，当前为 " + columns + "x" + rows);
		}
		this.columns = columns;
		this.rows = rows;
		this.centerX = centerX;
		this.centerY = centerY;
		this.maxRing = Math.max(Math.max(Math.abs(centerX), Math.abs(columns - 1 - centerX)),
				Math.max(Math.abs(centerY), Math.abs(rows - 1 - centerY)));
	}

	public boolean hasNext() {
		return ring <= maxRing;
	}

	public int x() {
		return centerX + offsetX();
	}

	public int y() {
		return centerY + offsetY();
	}

	public boolean inRange() {
		int x = x();
		int y = y();
		return x >= 0 && x < columns && y >= 0 && y < rows;
	}

	public void advance() {
		cursor++;
		if (cursor >= ringLength) {
			ring++;
			cursor = 0;
			ringLength = Math.max(1, 8 * ring);
		}
	}

	public void reset() {
		ring = 0;
		cursor = 0;
		ringLength = 1;
	}

	private int offsetX() {
		if (ring == 0) {
			return 0;
		}
		if (cursor < 2 * ring + 1) {
			return -ring + cursor;
		}
		if (cursor < 4 * ring + 1) {
			return ring;
		}
		if (cursor < 6 * ring + 1) {
			return ring - 1 - (cursor - (4 * ring + 1));
		}
		return -ring;
	}

	private int offsetY() {
		if (ring == 0) {
			return 0;
		}
		if (cursor < 2 * ring + 1) {
			return -ring;
		}
		if (cursor < 4 * ring + 1) {
			return -ring + 1 + (cursor - (2 * ring + 1));
		}
		if (cursor < 6 * ring + 1) {
			return ring;
		}
		return ring - (cursor - (6 * ring + 1)) - 1;
	}
}
