package org.mayweb.streamix;

/** Width rules are pure Java so density and text-size cases can be tested separately. */
public final class StreamixSpaceLayout {
  private StreamixSpaceLayout() {}

  public static boolean stackQuickActions(float availableDp, float fontScale) {
    return availableDp < 280 || fontScale > 1.35f;
  }

  public static boolean stackTvColumns(float availableDp, float fontScale) {
    return availableDp < 760 || fontScale > 1.5f;
  }

  public static int contentWidth(int availablePx, float density, boolean tv) {
    return Math.max(1, Math.min(availablePx, Math.round((tv ? 1140 : 820) * density)));
  }
}
