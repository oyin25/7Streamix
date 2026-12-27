package org.mayweb.streamix;

/** Pure sizing rules, shared by the adapter and layout verification. */
public final class StreamixProfileLayout {
  private StreamixProfileLayout() {}

  public static int mobileColumns(int availablePx, float density, float fontScale, int itemCount) {
    float widthDp = availablePx / Math.max(0.5f, density);
    int minimumCell = fontScale > 1.35f ? 164 : 136;
    int count = Math.max(1, itemCount);
    int columns = Math.max(1, Math.min(count, Math.min(6, (int) (widthDp / minimumCell))));
    // Balance rows without increasing the number of rows that the width requires.
    int rows = (count + columns - 1) / columns;
    columns = (count + rows - 1) / rows;
    return columns;
  }

  public static int mobileRailWidth(int availablePx, int columns, float density) {
    return Math.max(1, Math.min(availablePx, Math.round(188 * density) * columns));
  }

  public static int tvCellWidth(int availablePx, int itemCount, float density) {
    int maximum = Math.round(168 * density);
    return Math.max(1, Math.min(maximum, availablePx / Math.max(1, itemCount)));
  }

  public static int avatarSize(int cellPx, float density, boolean tv) {
    int gutter = Math.round((tv ? 20 : 24) * density);
    int maximum = Math.round((tv ? 148 : 164) * density);
    return Math.max(1, Math.min(maximum, cellPx - gutter));
  }
}
