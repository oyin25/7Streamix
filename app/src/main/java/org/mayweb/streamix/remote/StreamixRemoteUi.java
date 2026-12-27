package org.mayweb.streamix.remote;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.TextView;
import android.widget.Toast;

import org.mayweb.streamix.R;

/**
 * Small Streamix-styled transient UI helpers used by Remote TV.
 *
 * The visual is fully custom; Remote TV does not use Android's stock
 * AlertDialog or stock Toast appearance.
 */
public final class StreamixRemoteUi {

    private StreamixRemoteUi() {
    }

    public static void showMessage(Context context, String message) {
        if (context == null || message == null || message.trim().isEmpty()) {
            return;
        }

        Context app = context.getApplicationContext();

        TextView text = new TextView(app);
        text.setText(message.trim());
        text.setTextColor(Color.WHITE);
        text.setTextSize(13f);
        text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        text.setGravity(Gravity.CENTER);
        text.setBackgroundResource(R.drawable.bg_remote_message_pill);
        text.setMaxLines(3);

        Toast toast = new Toast(app);
        toast.setDuration(Toast.LENGTH_SHORT);
        toast.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, dp(app, 74));
        toast.setView(text);
        toast.show();
    }

    private static int dp(Context context, float value) {
        return Math.round(
                value * context.getResources().getDisplayMetrics().density
        );
    }
}
