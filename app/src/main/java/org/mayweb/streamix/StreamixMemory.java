package org.mayweb.streamix;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Debug;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.bumptech.glide.Glide;
import com.bumptech.glide.MemoryCategory;

/**
 * Small central place for memory diagnostics and image-cache policy.
 *
 * - summary()/shortSummary(): heap numbers for logs and the Debug report.
 * - applyImageCachePolicy(): halves Glide's in-memory cache on small-heap
 *   devices (typical Android TV boxes).
 * - releaseImageMemory(): drops cached bitmaps (used when full-screen
 *   playback starts, since the image cache is useless there).
 * - trim(): forwards onTrimMemory() to Glide.
 */
public final class StreamixMemory {

    private static final String TAG = "StreamixMemory";
    private static final long MB = 1024L * 1024L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private StreamixMemory() {
    }

    public static long heapMaxMb() {
        return Runtime.getRuntime().maxMemory() / MB;
    }

    public static boolean isLowRamDevice(Context context) {
        try {
            ActivityManager am = (ActivityManager) context.getApplicationContext()
                    .getSystemService(Context.ACTIVITY_SERVICE);
            return am != null && am.isLowRamDevice();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static String shortSummary() {
        Runtime rt = Runtime.getRuntime();
        long used = (rt.totalMemory() - rt.freeMemory()) / MB;
        return used + " / " + (rt.maxMemory() / MB) + " MB";
    }

    public static String summary(Context context) {
        Runtime rt = Runtime.getRuntime();
        long used = (rt.totalMemory() - rt.freeMemory()) / MB;
        long max = rt.maxMemory() / MB;
        long nativeMb = Debug.getNativeHeapAllocatedSize() / MB;

        String extra = "";
        try {
            ActivityManager am = (ActivityManager) context.getApplicationContext()
                    .getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                extra = ", class " + am.getMemoryClass() + " MB"
                        + ", large " + am.getLargeMemoryClass() + " MB"
                        + ", lowRam=" + am.isLowRamDevice();
            }
        } catch (Throwable ignored) {
        }

        return "Heap used " + used + " MB / max " + max + " MB"
                + ", native " + nativeMb + " MB" + extra;
    }

    public static void log(Context context, String where) {
        Log.i(TAG, where + ": " + summary(context));
    }

    /** Safe to call repeatedly; only lowers the cache on small-heap devices. */
    public static void applyImageCachePolicy(Context context) {
        try {
            Context app = context.getApplicationContext();
            boolean lowRam = false;
            ActivityManager am = (ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                lowRam = am.isLowRamDevice();
            }
            if (lowRam || heapMaxMb() <= 256L) {
                Glide.get(app).setMemoryCategory(MemoryCategory.LOW);
                Log.i(TAG, "Glide memory category LOW (" + shortSummary() + ")");
            }
        } catch (Throwable error) {
            Log.w(TAG, "applyImageCachePolicy failed", error);
        }
    }

    /** Clears Glide's in-memory bitmap cache. Works from any thread. */
    public static void releaseImageMemory(Context context) {
        final Context app = context.getApplicationContext();
        Runnable task = new Runnable() {
            @Override
            public void run() {
                try {
                    Glide.get(app).clearMemory();
                } catch (Throwable error) {
                    Log.w(TAG, "releaseImageMemory failed", error);
                }
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            MAIN.post(task);
        }
    }

    /** Forward Activity.onTrimMemory(level) here. */
    public static void trim(Context context, int level) {
        try {
            Glide.get(context.getApplicationContext()).trimMemory(level);
        } catch (Throwable error) {
            Log.w(TAG, "trim failed", error);
        }
    }
}
