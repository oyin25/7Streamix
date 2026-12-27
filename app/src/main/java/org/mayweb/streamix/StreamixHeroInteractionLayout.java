package org.mayweb.streamix;

import android.content.Context;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.coordinatorlayout.widget.CoordinatorLayout;

/**
 * Home root that observes interaction without consuming it.
 *
 * This is intentionally a CoordinatorLayout subclass, so the existing Home
 * layout behavior stays exactly the same. It only lets the hero trailer know
 * that the user touched/navigated so video can fade back to artwork.
 */
public class StreamixHeroInteractionLayout extends CoordinatorLayout {

    public interface InteractionListener {
        void onUserInteraction();
    }

    private InteractionListener interactionListener;
    private long lastMoveDispatchMs = 0L;

    public StreamixHeroInteractionLayout(@NonNull Context context) {
        super(context);
    }

    public StreamixHeroInteractionLayout(
            @NonNull Context context,
            @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public StreamixHeroInteractionLayout(
            @NonNull Context context,
            @Nullable AttributeSet attrs,
            int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public void setInteractionListener(
            @Nullable InteractionListener listener) {
        interactionListener = listener;
    }

    private void dispatchInteraction() {
        if (interactionListener != null) {
            interactionListener.onUserInteraction();
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (event != null) {
            int action = event.getActionMasked();

            if (action == MotionEvent.ACTION_DOWN) {
                dispatchInteraction();
            } else if (action == MotionEvent.ACTION_MOVE) {
                // Avoid posting hundreds of idle-timer resets per second.
                long now = android.os.SystemClock.uptimeMillis();
                if (now - lastMoveDispatchMs >= 220L) {
                    lastMoveDispatchMs = now;
                    dispatchInteraction();
                }
            }
        }

        return super.dispatchTouchEvent(event);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (
                event != null
                        && event.getAction() == KeyEvent.ACTION_DOWN
                        && event.getRepeatCount() == 0
        ) {
            dispatchInteraction();
        }

        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (event != null) {
            dispatchInteraction();
        }
        return super.dispatchGenericMotionEvent(event);
    }
}
