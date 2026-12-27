package org.mayweb.streamix;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.mayweb.streamix.addon.AddonQuickInstall;
import org.mayweb.streamix.addon.ui.AddonOnboardingActivity;
import org.mayweb.streamix.live.SportSource;

/**
 * First-run sequence, called once from MainActivity:
 *
 *   1. choose your country (also asked once of existing users after an update)
 *   2. suggest a sports add-on (optional, once)
 *   3. the existing "Set up your sources" page
 *
 * Everything is shown as dialogs built in code, so no manifest changes.
 */
public final class StreamixFirstRun {

    public static final String SPORT_CONFIGURE_URL = "https://sports.highfly.to/configure";

    private static final int CARD = Color.rgb(17, 17, 22);
    private static final int CARD_ALT = Color.rgb(31, 31, 38);
    private static final int TEXT = Color.rgb(244, 244, 246);
    private static final int MUTED = Color.rgb(170, 170, 180);
    private static final int ACCENT = Color.rgb(213, 234, 50);
    private static final int ON_ACCENT = Color.rgb(20, 20, 20);

    private StreamixFirstRun() {
    }

    public static void run(final Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        boolean country = !StreamixRegion.hasChosen(activity);
        boolean movies = AddonOnboardingActivity.shouldShowFirstRun(activity);
        boolean live = !StreamixSession.isSelectedProfileKids(activity)
                && !StreamixRegion.sportPrompted(activity)
                && SportSource.discover(activity).isEmpty();
        if (country || movies || live) {
            AddonOnboardingActivity.openFirstRun(activity, country, movies, live);
        }
    }

    /** Accepts https or stremio:// links to a manifest.json; returns "" otherwise. */
    public static String readManifestFromClipboard(Context context) {
        try {
            ClipboardManager manager = (ClipboardManager)
                    context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (manager == null || !manager.hasPrimaryClip()) return "";

            ClipData clip = manager.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return "";

            CharSequence raw = clip.getItemAt(0).coerceToText(context);
            return ManifestLink.normalize(raw == null ? "" : raw.toString());
        } catch (Throwable ignored) {
            return "";
        }
    }
}
