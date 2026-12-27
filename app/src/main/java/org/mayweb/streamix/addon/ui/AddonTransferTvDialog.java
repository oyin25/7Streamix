package org.mayweb.streamix.addon.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.Configuration;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import org.mayweb.streamix.R;
import org.mayweb.streamix.addon.transfer.AddonTransferSession;

/** TV-only QR panel for receiving streaming add-ons from Streamix mobile. */
public final class AddonTransferTvDialog {

    private static final int BG = Color.rgb(17, 17, 21);
    private static final int PANEL = Color.rgb(24, 24, 29);
    private static final int BORDER = Color.rgb(44, 44, 52);
    private static final int TEXT = Color.rgb(247, 247, 249);
    private static final int MUTED = Color.rgb(151, 151, 160);
    private static final int ACCENT = Color.rgb(213, 234, 50);
    private static final int SUCCESS = Color.rgb(76, 205, 126);
    private static final int ERROR = Color.rgb(238, 94, 102);

    private AddonTransferTvDialog() {
    }

    public interface Listener {
        void onTransferComplete(int added, int updated, int failed);
        void onCancelled();
    }

    public static boolean isTvDevice(Context context) {
        if (context == null) return false;

        int type = context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_TYPE_MASK;
        if (type == Configuration.UI_MODE_TYPE_TELEVISION) {
            return true;
        }

        try {
            PackageManager pm = context.getPackageManager();
            return pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
                    || pm.hasSystemFeature(PackageManager.FEATURE_TELEVISION);
        } catch (Exception ignored) {
            return false;
        }
    }

    public static Dialog show(Activity activity, Listener listener) {
        return show(activity, false, listener);
    }

    /**
     * @param playbackPrompt true when shown because Play found no add-ons. In
     *                       that mode the title is literally "No streaming add-ons"
     *                       and the QR sits directly below the explanation.
     */
    public static Dialog show(
            final Activity activity,
            final boolean playbackPrompt,
            final Listener listener
    ) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return null;
        }

        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(false);

        final int qrSize = dp(activity, isTvDevice(activity) ? 290 : 230);

        final LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(activity, 24), dp(activity, 22), dp(activity, 24), dp(activity, 22));
        root.setBackground(rounded(activity, BG, 22, BORDER));

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(activity);
        icon.setImageResource(R.drawable.ic_settings_addons);
        icon.setColorFilter(ACCENT);
        header.addView(icon, new LinearLayout.LayoutParams(dp(activity, 25), dp(activity, 25)));

        LinearLayout titleBox = new LinearLayout(activity);
        titleBox.setOrientation(LinearLayout.VERTICAL);

        TextView title = text(
                activity,
                playbackPrompt ? "No streaming add-ons" : "Connect your phone",
                isTvDevice(activity) ? 21 : 19,
                TEXT,
                true
        );
        TextView subtitle = text(
                activity,
                playbackPrompt
                        ? "Scan below to copy your phone's playback providers to this TV."
                        : "Transfer streaming add-ons to this TV",
                12.5f,
                MUTED,
                false
        );
        titleBox.addView(title);
        titleBox.addView(subtitle);

        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        );
        titleParams.leftMargin = dp(activity, 12);
        header.addView(titleBox, titleParams);

        ImageView close = new ImageView(activity);
        close.setImageResource(R.drawable.ic_settings_back);
        close.setColorFilter(TEXT);
        close.setPadding(dp(activity, 7), dp(activity, 7), dp(activity, 7), dp(activity, 7));
        close.setFocusable(true);
        close.setClickable(true);
        close.setContentDescription("Close");
        header.addView(close, new LinearLayout.LayoutParams(dp(activity, 42), dp(activity, 42)));
        root.addView(header);

        final LinearLayout qrPanel = new LinearLayout(activity);
        qrPanel.setOrientation(LinearLayout.VERTICAL);
        qrPanel.setGravity(Gravity.CENTER);
        qrPanel.setPadding(dp(activity, 18), dp(activity, 18), dp(activity, 18), dp(activity, 18));
        qrPanel.setBackground(rounded(activity, PANEL, 16, BORDER));

        LinearLayout.LayoutParams panelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        panelParams.topMargin = dp(activity, 18);
        root.addView(qrPanel, panelParams);

        final FrameLayout qrFrame = new FrameLayout(activity);
        qrFrame.setBackground(rounded(activity, Color.WHITE, 14, Color.WHITE));

        final ImageView qrImage = new ImageView(activity);
        qrImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrFrame.addView(qrImage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        final ProgressBar qrLoading = new ProgressBar(activity);
        qrFrame.addView(qrLoading, new FrameLayout.LayoutParams(
                dp(activity, 48), dp(activity, 48), Gravity.CENTER
        ));
        qrPanel.addView(qrFrame, new LinearLayout.LayoutParams(qrSize, qrSize));

        final TextView status = text(
                activity,
                "Starting secure local transfer…",
                14,
                TEXT,
                true
        );
        status.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        statusParams.topMargin = dp(activity, 14);
        qrPanel.addView(status, statusParams);

        final TextView detail = text(
                activity,
                "Keep the phone and TV on the same Wi-Fi or LAN.",
                12,
                MUTED,
                false
        );
        detail.setGravity(Gravity.CENTER);
        detail.setLineSpacing(0f, 1.12f);
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        detailParams.topMargin = dp(activity, 6);
        qrPanel.addView(detail, detailParams);

        TextView steps = text(
                activity,
                "On your phone: Streamix → Settings → Streaming Add-ons → Transfer add-ons to TV, then scan this code.",
                12.5f,
                MUTED,
                false
        );
        steps.setLineSpacing(0f, 1.15f);
        LinearLayout.LayoutParams stepsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        stepsParams.topMargin = dp(activity, 15);
        root.addView(steps, stepsParams);

        final AddonTransferSession.Receiver[] receiverHolder =
                new AddonTransferSession.Receiver[]{null};
        final boolean[] completed = new boolean[]{false};

        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                dialog.dismiss();
            }
        });

        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface ignored) {
                if (receiverHolder[0] != null) {
                    receiverHolder[0].close();
                    receiverHolder[0] = null;
                }
                if (!completed[0] && listener != null) {
                    listener.onCancelled();
                }
            }
        });

        dialog.setContentView(root);
        dialog.show();

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.CENTER);

            WindowManager.LayoutParams params = window.getAttributes();
            int screenWidth = activity.getResources().getDisplayMetrics().widthPixels;
            params.width = isTvDevice(activity)
                    ? Math.min(dp(activity, 610), Math.round(screenWidth * 0.72f))
                    : Math.min(dp(activity, 420), Math.round(screenWidth * 0.94f));
            params.height = WindowManager.LayoutParams.WRAP_CONTENT;
            params.dimAmount = 0.68f;
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setAttributes(params);
        }

        receiverHolder[0] = AddonTransferSession.startReceiver(
                activity,
                new AddonTransferSession.ReceiverListener() {
                    @Override
                    public void onReady(
                            AddonTransferSession.Receiver receiver,
                            String qrPayload,
                            String localAddress,
                            int port
                    ) {
                        if (!dialog.isShowing() || activity.isFinishing() || activity.isDestroyed()) {
                            receiver.close();
                            return;
                        }

                        Bitmap qr = createQr(qrPayload, qrSize - dp(activity, 18));
                        if (qr == null) {
                            status.setText("Unable to create transfer QR");
                            status.setTextColor(ERROR);
                            detail.setText("Close this dialog and try again.");
                            return;
                        }

                        qrImage.setImageBitmap(qr);
                        qrLoading.setVisibility(View.GONE);
                        status.setText("Waiting for your phone…");
                        status.setTextColor(TEXT);
                        detail.setText(
                                "Local transfer • " + localAddress + ":" + port
                                        + "\nThe QR expires automatically after 5 minutes."
                        );
                    }

                    @Override
                    public void onTransferComplete(int added, int updated, int failed) {
                        if (!dialog.isShowing() || activity.isFinishing() || activity.isDestroyed()) {
                            return;
                        }

                        completed[0] = true;
                        qrLoading.setVisibility(View.GONE);
                        status.setTextColor(SUCCESS);
                        status.setText("Streaming add-ons received");

                        int ready = added + updated;
                        String summary = ready + (ready == 1 ? " provider ready" : " providers ready");
                        if (failed > 0) {
                            summary += " • " + failed + " could not be verified";
                        }
                        detail.setText(summary + "\nStreamix can continue playback now.");

                        final int finalAdded = added;
                        final int finalUpdated = updated;
                        final int finalFailed = failed;

                        root.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                if (dialog.isShowing()) dialog.dismiss();

                                if (listener != null) {
                                    listener.onTransferComplete(
                                            finalAdded,
                                            finalUpdated,
                                            finalFailed
                                    );
                                }
                            }
                        }, 700L);
                    }

                    @Override
                    public void onError(String message) {
                        if (!dialog.isShowing() || activity.isFinishing() || activity.isDestroyed()) {
                            return;
                        }

                        qrLoading.setVisibility(View.GONE);
                        status.setTextColor(ERROR);
                        status.setText("Unable to receive add-ons");
                        detail.setText(
                                message != null && !message.trim().isEmpty()
                                        ? message.trim()
                                        : "Check that the phone and TV are on the same local network."
                        );
                    }
                }
        );

        return dialog;
    }

    private static Bitmap createQr(String value, int size) {
        if (value == null || value.trim().isEmpty() || size <= 0) return null;
        try {
            BitMatrix matrix = new QRCodeWriter().encode(
                    value.trim(), BarcodeFormat.QR_CODE, size, size
            );
            Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    bitmap.setPixel(x, y, matrix.get(x, y) ? Color.BLACK : Color.WHITE);
                }
            }
            return bitmap;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static TextView text(
            Context context,
            String value,
            float size,
            int color,
            boolean bold
    ) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private static GradientDrawable rounded(
            Context context,
            int fill,
            int radiusDp,
            int stroke
    ) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(context, radiusDp));
        drawable.setStroke(dp(context, 1), stroke);
        return drawable;
    }

    private static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
