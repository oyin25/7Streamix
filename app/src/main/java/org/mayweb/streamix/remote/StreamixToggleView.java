package org.mayweb.streamix.remote;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

/**
 * Streamix-owned toggle used by Remote TV instead of the platform Switch.
 */
public class StreamixToggleView extends FrameLayout {

    public interface OnCheckedChangeListener {
        void onCheckedChanged(StreamixToggleView view, boolean checked);
    }

    private final View knob;
    private boolean checked = false;
    private OnCheckedChangeListener listener;

    public StreamixToggleView(Context context) {
        this(context, null);
    }

    public StreamixToggleView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public StreamixToggleView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);

        setClickable(true);
        setFocusable(true);
        setFocusableInTouchMode(false);
        setClipChildren(false);
        setClipToPadding(false);

        knob = new View(context);
        LayoutParams knobParams = new LayoutParams(dp(22), dp(22), Gravity.CENTER_VERTICAL | Gravity.START);
        knobParams.leftMargin = dp(3);
        addView(knob, knobParams);

        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!isEnabled()) {
                    return;
                }
                setChecked(!checked);
            }
        });

        setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                applyVisual(true);
            }
        });

        post(new Runnable() {
            @Override
            public void run() {
                applyVisual(false);
            }
        });
    }

    public void setOnCheckedChangeListener(OnCheckedChangeListener listener) {
        this.listener = listener;
    }

    public boolean isChecked() {
        return checked;
    }

    public void setChecked(boolean value) {
        if (checked == value) {
            applyVisual(true);
            return;
        }
        checked = value;
        applyVisual(true);
        if (listener != null) {
            listener.onCheckedChanged(this, checked);
        }
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        setAlpha(enabled ? 1f : 0.40f);
        applyVisual(true);
    }

    private void applyVisual(boolean animate) {
        int trackColor;
        if (!isEnabled()) {
            trackColor = Color.rgb(40, 40, 47);
        } else if (checked) {
            trackColor = Color.rgb(213, 234, 50);
        } else {
            trackColor = Color.rgb(48, 48, 56);
        }

        GradientDrawable track = new GradientDrawable();
        track.setShape(GradientDrawable.RECTANGLE);
        track.setCornerRadius(dp(999));
        track.setColor(trackColor);
        if (isFocused()) {
            track.setStroke(dp(2), Color.WHITE);
        } else {
            track.setStroke(dp(1), checked ? Color.rgb(213, 234, 50) : Color.rgb(67, 67, 76));
        }
        setBackground(track);

        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(checked ? Color.rgb(17, 17, 22) : Color.WHITE);
        knob.setBackground(dot);

        int target = checked ? Math.max(0, getWidth() - dp(25)) : dp(3);
        if (getWidth() <= 0) {
            target = checked ? dp(25) : dp(3);
        }

        if (animate) {
            knob.animate().translationX(target - dp(3)).setDuration(140L).start();
        } else {
            knob.setTranslationX(target - dp(3));
        }
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
