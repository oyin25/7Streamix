package org.mayweb.streamix;

/**
 * Artwork -> colour system for the profile chooser ("dome" layout).
 *
 * <p>Pure Java on purpose (no android.* imports) so the maths can be unit-tested on the JVM.
 *
 * <p>The whole screen is driven by ONE animated colour, the "sky": the very dark tone the hero art
 * fades into. Every other surface is derived from it by fixed HSV ratios, so the dome, the Add tile
 * and the navigation bar always stay in the same colour family and animate together for free.
 *
 * <pre>
 *   sky     S x1.00   V x1.00   hero fade, page background
 *   top     S x0.53   V x1.85   dome colour at the arc
 *   bottom  S x0.71   V x3.40   dome colour at the screen bottom (+ navigation bar)
 *   tile    S x0.60   V x4.35   flat tonal fill of the Add / Edit tiles
 * </pre>
 *
 * The ratios were measured from the reference screenshots (two different artworks, both fit within
 * +-0.03 saturation and +-0.02 value).
 */
final class StreamixProfilePalette {

  private StreamixProfilePalette() {}

  /** Minimal pixel access so the sampler works on a Bitmap in the app and an image in tests. */
  interface PixelSource {
    int width();

    int height();

    /** @return ARGB pixel at (x, y) */
    int pixel(int x, int y);
  }

  /** Dominant "mood" of an artwork. */
  static final class Tone {
    final float hue; // 0..360
    final float saturation; // 0..1, saturation of the dominant hue family
    final float brightness; // 0..1, mean brightness of the usable pixels
    final boolean neutral; // true for black/white or desaturated artwork

    Tone(float hue, float saturation, float brightness, boolean neutral) {
      this.hue = hue;
      this.saturation = saturation;
      this.brightness = brightness;
      this.neutral = neutral;
    }
  }

  /** Calm cool near-black used before artwork exists and for colourless artwork. */
  static final int DEFAULT_SKY = hsvToRgb(235f, 0.12f, 0.105f);

  private static final int HUE_BINS = 36; // 10 degrees each

  /**
   * Picks the dominant hue family of an artwork with a hue histogram.
   *
   * <p>Why not an average hue: the mean of red skin tones and blue background is a meaningless
   * magenta/brown. Why these weights:
   *
   * <ul>
   *   <li>vivid, mid-brightness pixels count most; crushed blacks and blown whites are ignored;
   *   <li>pixels higher in the frame count more, because backgrounds sit above subjects;
   *   <li>skin / wood / sand hues (0-50 and 345-360 degrees, unless very saturated) are
   *       down-weighted, because they are almost always the subject, not the mood;
   *   <li>neighbouring bins are merged (+-20 degrees) so cyan + blue vote together.
   * </ul>
   */
  static Tone sampleArtwork(PixelSource src) {
    if (src == null || src.width() <= 0 || src.height() <= 0) {
      return new Tone(235f, 0.12f, 0.2f, true);
    }

    final int width = src.width();
    final int height = src.height();
    final int stepX = Math.max(1, width / 44);
    final int stepY = Math.max(1, height / 44);

    final double[] weight = new double[HUE_BINS];
    final double[] satSum = new double[HUE_BINS];
    final float[] hsv = new float[3];

    int samples = 0;
    int chromatic = 0;
    double brightnessSum = 0d;
    int brightnessCount = 0;

    for (int y = 0; y < height; y += stepY) {
      for (int x = 0; x < width; x += stepX) {
        final int argb = src.pixel(x, y);
        if (((argb >>> 24) & 0xFF) < 180) {
          continue;
        }
        samples++;

        rgbToHsv((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF, hsv);
        final float hue = hsv[0];
        final float sat = hsv[1];
        final float val = hsv[2];

        // Crushed blacks are noise; blown highlights only count as noise when they are also pale
        // (a flat, fully saturated yellow poster has V = 1.0 and is real colour, not a highlight).
        if (val < 0.12f || (val > 0.96f && sat < 0.25f)) {
          continue;
        }
        brightnessSum += val;
        brightnessCount++;

        if (sat < 0.14f) {
          continue;
        }
        chromatic++;

        double w = sat * (1d - Math.abs(val - 0.55d));
        w *= 1d - 0.45d * ((double) y / height);
        if ((hue < 50f || hue >= 345f) && sat < 0.75f) {
          w *= 0.38d;
        }

        final int bin = ((int) (hue / 10f)) % HUE_BINS;
        weight[bin] += w;
        satSum[bin] += sat * w;
      }
    }

    if (samples == 0 || chromatic == 0 || (float) chromatic / samples < 0.06f) {
      return new Tone(235f, 0.12f, brightnessCount > 0 ? (float) (brightnessSum / brightnessCount) : 0.2f, true);
    }

    int peak = 0;
    double best = -1d;
    for (int i = 0; i < HUE_BINS; i++) {
      final double merged =
          weight[i]
              + 0.80d * (weight[wrap(i - 1)] + weight[wrap(i + 1)])
              + 0.45d * (weight[wrap(i - 2)] + weight[wrap(i + 2)]);
      if (merged > best) {
        best = merged;
        peak = i;
      }
    }

    // Refine: circular mean of the bins around the peak (smooth, continuous hue).
    double hx = 0d;
    double hy = 0d;
    double wSum = 0d;
    double sSum = 0d;
    for (int d = -2; d <= 2; d++) {
      final int k = wrap(peak + d);
      final double angle = Math.toRadians(k * 10d + 5d);
      hx += Math.cos(angle) * weight[k];
      hy += Math.sin(angle) * weight[k];
      wSum += weight[k];
      sSum += satSum[k];
    }

    float hue = (float) Math.toDegrees(Math.atan2(hy, hx));
    if (hue < 0f) {
      hue += 360f;
    }
    final float sat = wSum > 0d ? (float) (sSum / wSum) : 0.3f;
    final float bright = brightnessCount > 0 ? (float) (brightnessSum / brightnessCount) : 0.5f;
    return new Tone(hue, sat, bright, false);
  }

  /** The darkest tone: what the artwork fades into. Everything else derives from this. */
  static int skyColor(Tone tone) {
    if (tone == null || tone.neutral) {
      return DEFAULT_SKY;
    }
    final float sat = clamp(0.15f + 0.90f * tone.saturation, 0.08f, 0.70f);
    final float val = clamp(0.085f + 0.06f * tone.brightness, 0.10f, 0.135f);
    return hsvToRgb(tone.hue, sat, val);
  }

  /** Dome colour right below the arc. */
  static int domeTop(int sky) {
    return scale(sky, 0.53f, 1.85f);
  }

  /** Dome colour at the bottom of the screen; also used for the navigation bar. */
  static int domeBottom(int sky) {
    return scale(sky, 0.71f, 3.40f);
  }

  /** Flat tonal fill for the Add / Edit tiles. */
  static int actionTile(int sky) {
    return scale(sky, 0.60f, 4.35f);
  }

  // ---------------------------------------------------------------------------------------------
  // colour helpers
  // ---------------------------------------------------------------------------------------------

  private static int scale(int rgb, float satMul, float valMul) {
    final float[] hsv = new float[3];
    rgbToHsv((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, hsv);
    return hsvToRgb(hsv[0], clamp(hsv[1] * satMul, 0f, 1f), clamp(hsv[2] * valMul, 0f, 1f));
  }

  static void rgbToHsv(int r, int g, int b, float[] out) {
    final float rf = r / 255f;
    final float gf = g / 255f;
    final float bf = b / 255f;
    final float max = Math.max(rf, Math.max(gf, bf));
    final float min = Math.min(rf, Math.min(gf, bf));
    final float delta = max - min;

    float h;
    if (delta <= 0f) {
      h = 0f;
    } else if (max == rf) {
      h = ((gf - bf) / delta) % 6f;
    } else if (max == gf) {
      h = (bf - rf) / delta + 2f;
    } else {
      h = (rf - gf) / delta + 4f;
    }
    h *= 60f;
    if (h < 0f) {
      h += 360f;
    }
    out[0] = h;
    out[1] = max <= 0f ? 0f : delta / max;
    out[2] = max;
  }

  /** @return opaque 0xFFRRGGBB */
  static int hsvToRgb(float hue, float sat, float val) {
    final float h = ((hue % 360f) + 360f) % 360f;
    final float c = val * sat;
    final float x = c * (1f - Math.abs((h / 60f) % 2f - 1f));
    final float m = val - c;
    float r;
    float g;
    float b;
    if (h < 60f) {
      r = c;
      g = x;
      b = 0f;
    } else if (h < 120f) {
      r = x;
      g = c;
      b = 0f;
    } else if (h < 180f) {
      r = 0f;
      g = c;
      b = x;
    } else if (h < 240f) {
      r = 0f;
      g = x;
      b = c;
    } else if (h < 300f) {
      r = x;
      g = 0f;
      b = c;
    } else {
      r = c;
      g = 0f;
      b = x;
    }
    final int ri = Math.round((r + m) * 255f);
    final int gi = Math.round((g + m) * 255f);
    final int bi = Math.round((b + m) * 255f);
    return 0xFF000000 | (ri << 16) | (gi << 8) | bi;
  }

  private static int wrap(int bin) {
    return ((bin % HUE_BINS) + HUE_BINS) % HUE_BINS;
  }

  static float clamp(float v, float lo, float hi) {
    return Math.max(lo, Math.min(hi, v));
  }
}
