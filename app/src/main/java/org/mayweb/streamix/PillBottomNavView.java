package com.streamix.widget;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * PillBottomNavView
 * =================
 *
 * One reusable navigation widget that can work as:
 *
 * 1) HORIZONTAL
 *    Phone/tablet bottom navigation.
 *    The selected destination expands and the single accent pill moves left/right.
 *
 * 2) VERTICAL
 *    Android TV / desktop / tablet sidebar navigation.
 *    Rows stack vertically and the same single accent pill moves up/down.
 *
 * The component intentionally keeps the original Streamix API compatible:
 *
 *   setItems(...)
 *   setColors(...)
 *   setColorsRes(...)
 *   setOnNavItemSelectedListener(...)
 *   setSelectedIndex(...)
 *
 * New orientation/library APIs are additive, so existing mobile code can continue
 * to compile unchanged.
 *
 * Recommended:
 *
 *   // Mobile
 *   nav.setOrientation(PillBottomNavView.ORIENTATION_HORIZONTAL);
 *
 *   // TV
 *   nav.setOrientation(PillBottomNavView.ORIENTATION_VERTICAL);
 *   nav.setLabelMode(PillBottomNavView.LABEL_ALWAYS);
 *   nav.setSelectOnFocus(true);
 *
 * Future AAR/Maven note:
 * ----------------------
 * The public setters in this class are intentionally designed so they can map
 * directly to custom XML attributes later (orientation, labelMode, colors,
 * sizes, animation, haptics, focus behaviour, etc.) without changing the
 * runtime model of the component.
 */
public class PillBottomNavView extends FrameLayout {

    // -------------------------------------------------------------------------
    // Public orientation constants
    // -------------------------------------------------------------------------

    public static final int ORIENTATION_HORIZONTAL = 0;
    public static final int ORIENTATION_VERTICAL = 1;

    // -------------------------------------------------------------------------
    // Public label modes
    // -------------------------------------------------------------------------

    /** Only the currently selected destination shows its label. */
    public static final int LABEL_SELECTED_ONLY = 0;

    /** Every destination shows its label. Recommended for TV sidebars. */
    public static final int LABEL_ALWAYS = 1;

    /** Icons only. */
    public static final int LABEL_NEVER = 2;

    // -------------------------------------------------------------------------
    // Default visual tokens
    // -------------------------------------------------------------------------

    private int barBackgroundColor = Color.parseColor("#121212");
    private int accentColor = Color.parseColor("#D5EA32");
    private int inactiveIconColor = Color.parseColor("#9A9A9A");
    private int activeIconColor = Color.parseColor("#121212");
    private int inactiveTextColor = Color.parseColor("#B9B9B9");
    private int activeTextColor = Color.parseColor("#121212");
    private int rippleColor = Color.parseColor("#33FFFFFF");

    private int barStrokeColor = Color.TRANSPARENT;
    private int pillStrokeColor = Color.TRANSPARENT;

    /* Optional premium gradients. Null keeps the original flat-color behavior. */
    private int[] barGradientColors = null;
    private int[] pillGradientColors = null;
    private GradientDrawable.Orientation barGradientOrientation =
            GradientDrawable.Orientation.LEFT_RIGHT;
    private GradientDrawable.Orientation pillGradientOrientation =
            GradientDrawable.Orientation.LEFT_RIGHT;

    private float barStrokeWidthDp = 0f;
    private float pillStrokeWidthDp = 0f;

    private float barCornerRadiusDp = 999f;
    private float pillCornerRadiusDp = 999f;

    private int tapAnimationDurationMs = 400;
    private int dragAnimationDurationMs = 210;

    private float tapWormPower = 3.2f;
    private float dragWormPower = 2.0f;

    private float iconSizeDp = 20f;

    private float itemPaddingHorizontalDp = 14f;
    private float itemPaddingHorizontalMinDp = 7f;
    private float itemPaddingVerticalDp = 6f;

    private float iconLabelGapDp = 6f;
    private float labelTextSizeSp = 13f;

    private float barPaddingDp = 4f;

    // Horizontal responsive sizing.
    private float horizontalInactiveSlotMaxDp = 56f;

    // Vertical/TV sizing.
    private float verticalItemHeightDp = 48f;
    private float verticalItemGapDp = 4f;

    // -------------------------------------------------------------------------
    // Behaviour
    // -------------------------------------------------------------------------

    private int orientationMode = ORIENTATION_HORIZONTAL;
    private int labelMode = LABEL_SELECTED_ONLY;

    private boolean labelModeExplicitlySet = false;

    private boolean selectOnFocus = false;
    private boolean selectOnFocusExplicitlySet = false;

    private boolean dragSelectionEnabled = true;
    private boolean hapticsEnabled = true;
    private boolean rippleEnabled = true;

    /**
     * If true, moving TV focus onto another row also calls the normal selection
     * listener. This is what makes a ViewPager/page change live with DPAD focus.
     */
    private boolean notifySelectionListenerOnFocus = true;

    // -------------------------------------------------------------------------
    // Callbacks
    // -------------------------------------------------------------------------

    public interface OnNavItemSelectedListener {
        void onItemSelected(NavItem item, int position);
    }

    public interface OnNavItemFocusListener {
        void onItemFocusChanged(NavItem item, int position, boolean hasFocus);
    }

    // -------------------------------------------------------------------------
    // Item model
    // -------------------------------------------------------------------------

    public static class NavItem {

        public final int iconRes;
        public final String label;
        public final Object tag;
        public final String contentDescription;

        public NavItem(int iconRes, String label) {
            this(iconRes, label, null, label);
        }

        public NavItem(int iconRes, String label, Object tag) {
            this(iconRes, label, tag, label);
        }

        public NavItem(
                int iconRes,
                String label,
                Object tag,
                String contentDescription
        ) {
            this.iconRes = iconRes;
            this.label = label == null ? "" : label;
            this.tag = tag;
            this.contentDescription =
                    contentDescription == null || contentDescription.trim().isEmpty()
                            ? this.label
                            : contentDescription;
        }
    }

    private static class ItemHolder {

        LinearLayout container;
        ImageView icon;
        TextView label;

        int iconOnlyWidth;
        int fullWidth;
        int naturalFullWidth;

        int currentIconColor;
        int currentTextColor;

        ValueAnimator sizeAnimator;
        ValueAnimator iconColorAnimator;
        ValueAnimator textColorAnimator;
    }

    // -------------------------------------------------------------------------
    // Internal views/state
    // -------------------------------------------------------------------------

    private LinearLayout itemsRow;
    private View activePill;

    private GradientDrawable barDrawable;
    private GradientDrawable pillDrawable;

    private ValueAnimator pillAnimator;

    private final List<ItemHolder> holders = new ArrayList<>();
    private List<NavItem> items = new ArrayList<>();

    private int selectedIndex = 0;
    private int pressedIndex = -1;
    private int indexAtGestureStart = 0;

    private OnNavItemSelectedListener listener;
    private OnNavItemFocusListener focusListener;

    // -------------------------------------------------------------------------
    // Constructors
    // -------------------------------------------------------------------------

    public PillBottomNavView(Context context) {
        super(context);
        init();
    }

    public PillBottomNavView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public PillBottomNavView(
            Context context,
            AttributeSet attrs,
            int defStyleAttr
    ) {
        super(context, attrs, defStyleAttr);
        init();
    }

    // -------------------------------------------------------------------------
    // Initialisation
    // -------------------------------------------------------------------------

    private void init() {

        setClipChildren(false);
        setClipToPadding(false);

        setClickable(true);
        setFocusable(true);

        applyInternalPadding();

        rebuildBarDrawable();
        rebuildPillDrawable();

        activePill = new View(getContext());
        activePill.setBackground(pillDrawable);
        addView(activePill, createInitialPillLayoutParams());

        itemsRow = new LinearLayout(getContext());
        itemsRow.setClipChildren(false);
        itemsRow.setClipToPadding(false);

        addView(
                itemsRow,
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                )
        );

        applyOrientationToInternalViews();
    }

    // -------------------------------------------------------------------------
    // Orientation
    // -------------------------------------------------------------------------

    /**
     * Switches the component between a bottom-navigation layout and a sidebar.
     */
    public void setOrientation(int orientation) {

        if (
                orientation != ORIENTATION_HORIZONTAL
                && orientation != ORIENTATION_VERTICAL
        ) {
            throw new IllegalArgumentException(
                    "orientation must be ORIENTATION_HORIZONTAL or ORIENTATION_VERTICAL"
            );
        }

        if (orientationMode == orientation) {
            return;
        }

        cancelAllAnimations();

        orientationMode = orientation;

        /*
         * Give each orientation a useful default, but do not override an option
         * that the app/library consumer explicitly selected.
         */
        if (!labelModeExplicitlySet) {
            labelMode =
                    orientationMode == ORIENTATION_VERTICAL
                            ? LABEL_ALWAYS
                            : LABEL_SELECTED_ONLY;
        }

        if (!selectOnFocusExplicitlySet) {
            selectOnFocus =
                    orientationMode == ORIENTATION_VERTICAL;
        }

        applyOrientationToInternalViews();

        if (!items.isEmpty()) {
            buildViews();
        } else {
            resetPillLayoutParams();
        }
    }

    public void setVerticalMode(boolean vertical) {
        setOrientation(
                vertical
                        ? ORIENTATION_VERTICAL
                        : ORIENTATION_HORIZONTAL
        );
    }

    public int getOrientationMode() {
        return orientationMode;
    }

    public boolean isVerticalMode() {
        return orientationMode == ORIENTATION_VERTICAL;
    }

    private void applyOrientationToInternalViews() {

        if (itemsRow == null) {
            return;
        }

        if (orientationMode == ORIENTATION_VERTICAL) {
            itemsRow.setOrientation(LinearLayout.VERTICAL);
            itemsRow.setGravity(Gravity.TOP);
        } else {
            itemsRow.setOrientation(LinearLayout.HORIZONTAL);
            itemsRow.setGravity(Gravity.CENTER_VERTICAL);
        }

        resetPillLayoutParams();
    }

    // -------------------------------------------------------------------------
    // Label mode
    // -------------------------------------------------------------------------

    public void setLabelMode(int mode) {

        if (
                mode != LABEL_SELECTED_ONLY
                && mode != LABEL_ALWAYS
                && mode != LABEL_NEVER
        ) {
            throw new IllegalArgumentException(
                    "Unknown label mode"
            );
        }

        labelModeExplicitlySet = true;

        if (labelMode == mode) {
            return;
        }

        labelMode = mode;

        if (!items.isEmpty()) {
            buildViews();
        }
    }

    public int getLabelMode() {
        return labelMode;
    }

    // -------------------------------------------------------------------------
    // Focus/TV behaviour
    // -------------------------------------------------------------------------

    public void setSelectOnFocus(boolean enabled) {
        selectOnFocusExplicitlySet = true;
        selectOnFocus = enabled;
        refreshItemInteractionMode();
    }

    public boolean isSelectOnFocus() {
        return selectOnFocus;
    }

    public void setNotifySelectionListenerOnFocus(boolean enabled) {
        notifySelectionListenerOnFocus = enabled;
    }

    public boolean isNotifySelectionListenerOnFocus() {
        return notifySelectionListenerOnFocus;
    }

    public void setOnNavItemFocusListener(OnNavItemFocusListener l) {
        focusListener = l;
    }

    /**
     * Requests DPAD/keyboard focus for one item. Useful when entering a TV rail.
     */
    public boolean requestItemFocus(int index) {

        if (
                index < 0
                || index >= holders.size()
        ) {
            return false;
        }

        return holders.get(index).container.requestFocus();
    }

    /**
     * Returns the generated row view for advanced hosts (TV focus routing, tests,
     * accessibility, custom animations). Do not remove it from this widget.
     */
    public View getItemView(int index) {

        if (
                index < 0
                || index >= holders.size()
        ) {
            return null;
        }

        return holders.get(index).container;
    }

    // -------------------------------------------------------------------------
    // Touch/haptic behaviour
    // -------------------------------------------------------------------------

    public void setDragSelectionEnabled(boolean enabled) {
        dragSelectionEnabled = enabled;
    }

    public boolean isDragSelectionEnabled() {
        return dragSelectionEnabled;
    }

    public void setHapticsEnabled(boolean enabled) {
        hapticsEnabled = enabled;
    }

    public boolean isHapticsEnabled() {
        return hapticsEnabled;
    }

    public void setRippleEnabled(boolean enabled) {

        if (rippleEnabled == enabled) {
            return;
        }

        rippleEnabled = enabled;

        if (!items.isEmpty()) {
            buildViews();
        }
    }

    public boolean isRippleEnabled() {
        return rippleEnabled;
    }

    // -------------------------------------------------------------------------
    // Colors
    // -------------------------------------------------------------------------

    /**
     * Original API. Kept source-compatible with the existing Streamix project.
     */
    public void setColors(
            int barBg,
            int accent,
            int inactiveIcon,
            int activeIcon,
            int activeText
    ) {
        barBackgroundColor = barBg;
        accentColor = accent;
        inactiveIconColor = inactiveIcon;
        activeIconColor = activeIcon;
        activeTextColor = activeText;

        /*
         * Sensible backwards-compatible default for the newly exposed inactive
         * text color.
         */
        inactiveTextColor = inactiveIcon;

        rebuildBarDrawable();
        rebuildPillDrawable();

        applyAllInstant();
    }

    /**
     * Expanded palette API for the standalone-library version.
     */
    public void setColors(
            int barBg,
            int accent,
            int inactiveIcon,
            int activeIcon,
            int inactiveText,
            int activeText
    ) {
        barBackgroundColor = barBg;
        accentColor = accent;
        inactiveIconColor = inactiveIcon;
        activeIconColor = activeIcon;
        inactiveTextColor = inactiveText;
        activeTextColor = activeText;

        rebuildBarDrawable();
        rebuildPillDrawable();

        applyAllInstant();
    }

    public void setColorsRes(
            Context ctx,
            int barBgRes,
            int accentRes,
            int inactiveIconRes,
            int activeIconRes,
            int activeTextRes
    ) {
        setColors(
                ContextCompat.getColor(ctx, barBgRes),
                ContextCompat.getColor(ctx, accentRes),
                ContextCompat.getColor(ctx, inactiveIconRes),
                ContextCompat.getColor(ctx, activeIconRes),
                ContextCompat.getColor(ctx, activeTextRes)
        );
    }

    public void setColorsRes(
            Context ctx,
            int barBgRes,
            int accentRes,
            int inactiveIconRes,
            int activeIconRes,
            int inactiveTextRes,
            int activeTextRes
    ) {
        setColors(
                ContextCompat.getColor(ctx, barBgRes),
                ContextCompat.getColor(ctx, accentRes),
                ContextCompat.getColor(ctx, inactiveIconRes),
                ContextCompat.getColor(ctx, activeIconRes),
                ContextCompat.getColor(ctx, inactiveTextRes),
                ContextCompat.getColor(ctx, activeTextRes)
        );
    }

    public void setInactiveTextColor(int color) {
        inactiveTextColor = color;
        applyAllInstant();
    }

    public void setRippleColor(int color) {
        rippleColor = color;

        if (!items.isEmpty()) {
            buildViews();
        }
    }

    // -------------------------------------------------------------------------
    // Shape/stroke control
    // -------------------------------------------------------------------------

    public void setBarCornerRadiusDp(float radiusDp) {
        barCornerRadiusDp = Math.max(0f, radiusDp);
        rebuildBarDrawable();
    }

    public void setPillCornerRadiusDp(float radiusDp) {
        pillCornerRadiusDp = Math.max(0f, radiusDp);
        rebuildPillDrawable();
    }

    public void setBarStroke(float widthDp, int color) {
        barStrokeWidthDp = Math.max(0f, widthDp);
        barStrokeColor = color;
        rebuildBarDrawable();
    }

    public void setPillStroke(float widthDp, int color) {
        pillStrokeWidthDp = Math.max(0f, widthDp);
        pillStrokeColor = color;
        rebuildPillDrawable();
    }

    /**
     * Applies a left-to-right gradient to the navigation bar. Supplying fewer
     * than two colors restores the normal flat bar color.
     */
    public void setBarGradient(int... colors) {
        barGradientColors = sanitizeGradientColors(colors);
        rebuildBarDrawable();
    }

    /**
     * Applies a left-to-right gradient to the moving selected pill. Supplying
     * fewer than two colors restores the normal flat accent color.
     */
    public void setPillGradient(int... colors) {
        pillGradientColors = sanitizeGradientColors(colors);
        rebuildPillDrawable();
    }

    public void clearGradients() {
        barGradientColors = null;
        pillGradientColors = null;
        rebuildBarDrawable();
        rebuildPillDrawable();
    }

    public void setBarGradientOrientation(GradientDrawable.Orientation orientation) {
        if (orientation == null) return;
        barGradientOrientation = orientation;
        rebuildBarDrawable();
    }

    public void setPillGradientOrientation(GradientDrawable.Orientation orientation) {
        if (orientation == null) return;
        pillGradientOrientation = orientation;
        rebuildPillDrawable();
    }

    private int[] sanitizeGradientColors(int[] colors) {
        if (colors == null || colors.length < 2) {
            return null;
        }
        int[] copy = new int[colors.length];
        System.arraycopy(colors, 0, copy, 0, colors.length);
        return copy;
    }

    // -------------------------------------------------------------------------
    // Size control
    // -------------------------------------------------------------------------

    public void setBarPaddingDp(float paddingDp) {
        barPaddingDp = Math.max(0f, paddingDp);
        applyInternalPadding();
        requestLayout();
        post(this::refreshLayoutNow);
    }

    public void setIconSizeDp(float sizeDp) {
        iconSizeDp = Math.max(1f, sizeDp);
        rebuildItemsForConfigChange();
    }

    public void setLabelTextSizeSp(float sizeSp) {
        labelTextSizeSp = Math.max(1f, sizeSp);
        rebuildItemsForConfigChange();
    }

    public void setItemPaddingDp(
            float horizontalDp,
            float verticalDp
    ) {
        itemPaddingHorizontalDp = Math.max(0f, horizontalDp);
        itemPaddingVerticalDp = Math.max(0f, verticalDp);
        rebuildItemsForConfigChange();
    }

    public void setMinimumHorizontalItemPaddingDp(float minimumDp) {
        itemPaddingHorizontalMinDp = Math.max(0f, minimumDp);
        rebuildItemsForConfigChange();
    }

    public void setIconLabelGapDp(float gapDp) {
        iconLabelGapDp = Math.max(0f, gapDp);
        rebuildItemsForConfigChange();
    }

    public void setHorizontalInactiveSlotMaxDp(float maxDp) {
        horizontalInactiveSlotMaxDp = Math.max(1f, maxDp);

        if (orientationMode == ORIENTATION_HORIZONTAL) {
            post(this::refreshLayoutNow);
        }
    }

    public void setVerticalItemHeightDp(float heightDp) {
        verticalItemHeightDp = Math.max(1f, heightDp);

        if (orientationMode == ORIENTATION_VERTICAL) {
            rebuildItemsForConfigChange();
        }
    }

    public void setVerticalItemGapDp(float gapDp) {
        verticalItemGapDp = Math.max(0f, gapDp);

        if (orientationMode == ORIENTATION_VERTICAL) {
            rebuildItemsForConfigChange();
        }
    }

    // -------------------------------------------------------------------------
    // Animation control
    // -------------------------------------------------------------------------

    public void setAnimationDurations(
            int tapDurationMs,
            int dragDurationMs
    ) {
        tapAnimationDurationMs = Math.max(0, tapDurationMs);
        dragAnimationDurationMs = Math.max(0, dragDurationMs);
    }

    public void setWormPower(
            float tapPower,
            float dragPower
    ) {
        tapWormPower = Math.max(1f, tapPower);
        dragWormPower = Math.max(1f, dragPower);
    }

    // -------------------------------------------------------------------------
    // Items
    // -------------------------------------------------------------------------

    public void setItems(List<NavItem> newItems) {

        if (newItems == null) {
            items = new ArrayList<>();
        } else {
            items = new ArrayList<>(newItems);
        }

        if (selectedIndex >= items.size()) {
            selectedIndex =
                    items.isEmpty()
                            ? 0
                            : items.size() - 1;
        }

        buildViews();
    }

    public List<NavItem> getItems() {
        return Collections.unmodifiableList(items);
    }

    public int getItemCount() {
        return items.size();
    }

    public NavItem getSelectedItem() {

        if (
                items.isEmpty()
                || selectedIndex < 0
                || selectedIndex >= items.size()
        ) {
            return null;
        }

        return items.get(selectedIndex);
    }

    public int getSelectedIndex() {
        return selectedIndex;
    }

    public void setOnNavItemSelectedListener(OnNavItemSelectedListener l) {
        listener = l;
    }

    // -------------------------------------------------------------------------
    // Building generated item views
    // -------------------------------------------------------------------------

    private void buildViews() {

        cancelAllAnimations();

        itemsRow.removeAllViews();
        holders.clear();

        pressedIndex = -1;

        for (int i = 0; i < items.size(); i++) {

            final int itemIndex = i;

            NavItem item = items.get(i);
            ItemHolder h = new ItemHolder();

            LinearLayout container = new LinearLayout(getContext());

            /*
             * Even in a vertical sidebar, each destination is a horizontal
             * icon+label row. Only the OUTER list direction changes.
             */
            container.setOrientation(LinearLayout.HORIZONTAL);
            container.setGravity(Gravity.CENTER_VERTICAL);

            int padH = dp(itemPaddingHorizontalDp);
            int padV = dp(itemPaddingVerticalDp);

            container.setPadding(
                    padH,
                    padV,
                    padH,
                    padV
            );

            container.setContentDescription(item.contentDescription);

            if (
                    rippleEnabled
                    && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
            ) {
                container.setForeground(makeRippleMask());
            }

            ImageView icon = new ImageView(getContext());

            icon.setLayoutParams(
                    new LinearLayout.LayoutParams(
                            dp(iconSizeDp),
                            dp(iconSizeDp)
                    )
            );

            icon.setImageResource(item.iconRes);

            ImageViewCompat.setImageTintList(
                    icon,
                    ColorStateList.valueOf(inactiveIconColor)
            );

            icon.setFocusable(false);
            icon.setClickable(false);

            TextView label = new TextView(getContext());

            label.setText(item.label);
            label.setTextSize(
                    TypedValue.COMPLEX_UNIT_SP,
                    labelTextSizeSp
            );

            label.setTypeface(
                    label.getTypeface(),
                    Typeface.BOLD
            );

            label.setTextColor(inactiveTextColor);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);

            label.setFocusable(false);
            label.setClickable(false);

            LinearLayout.LayoutParams labelLp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                    );

            labelLp.setMarginStart(dp(iconLabelGapDp));
            label.setLayoutParams(labelLp);

            container.addView(icon);
            container.addView(label);

            if (orientationMode == ORIENTATION_VERTICAL) {

                LinearLayout.LayoutParams lp =
                        new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                dp(verticalItemHeightDp)
                        );

                if (i < items.size() - 1) {
                    lp.bottomMargin = dp(verticalItemGapDp);
                }

                itemsRow.addView(container, lp);

            } else {

                itemsRow.addView(
                        container,
                        new LinearLayout.LayoutParams(
                                dp(iconSizeDp) + (padH * 2),
                                LinearLayout.LayoutParams.MATCH_PARENT
                        )
                );
            }

            int iconOnly =
                    dp(iconSizeDp)
                    + (padH * 2);

            float labelWidth =
                    label.getPaint().measureText(item.label);

            int full =
                    iconOnly
                    + dp(iconLabelGapDp)
                    + Math.round(labelWidth);

            h.container = container;
            h.icon = icon;
            h.label = label;

            h.iconOnlyWidth = iconOnly;
            h.fullWidth = full;
            h.naturalFullWidth = full;

            h.currentIconColor = inactiveIconColor;
            h.currentTextColor = inactiveTextColor;

            holders.add(h);

            configureItemInteraction(h, itemIndex);

            applyLabelVisibilityInstant(
                    h,
                    itemIndex == selectedIndex
            );
        }

        post(() -> {

            refreshItemInteractionMode();

            if (orientationMode == ORIENTATION_HORIZONTAL) {
                updateResponsiveWidths(getWidth());
            }

            applyAllInstant();
        });
    }

    private void configureItemInteraction(
            final ItemHolder holder,
            final int index
    ) {

        final View container = holder.container;

        if (orientationMode == ORIENTATION_VERTICAL) {

            container.setClickable(true);
            container.setFocusable(true);
            container.setFocusableInTouchMode(false);

            container.setOnClickListener(v -> {

                int old = selectedIndex;

                setSelectedIndexInternal(
                        index,
                        true,
                        tapAnimationDurationMs,
                        tapWormPower,
                        HapticFeedbackConstants.VIRTUAL_KEY
                );

                if (
                        listener != null
                        && old != selectedIndex
                        && selectedIndex >= 0
                        && selectedIndex < items.size()
                ) {
                    listener.onItemSelected(
                            items.get(selectedIndex),
                            selectedIndex
                    );
                }
            });

            container.setOnFocusChangeListener((v, hasFocus) -> {

                if (
                        focusListener != null
                        && index >= 0
                        && index < items.size()
                ) {
                    focusListener.onItemFocusChanged(
                            items.get(index),
                            index,
                            hasFocus
                    );
                }

                if (
                        hasFocus
                        && selectOnFocus
                ) {

                    int old = selectedIndex;

                    setSelectedIndexInternal(
                            index,
                            true,
                            tapAnimationDurationMs,
                            tapWormPower,
                            HapticFeedbackConstants.CLOCK_TICK
                    );

                    if (
                            notifySelectionListenerOnFocus
                            && listener != null
                            && old != selectedIndex
                            && selectedIndex >= 0
                            && selectedIndex < items.size()
                    ) {
                        listener.onItemSelected(
                                items.get(selectedIndex),
                                selectedIndex
                        );
                    }
                }
            });

        } else {

            /*
             * Horizontal mode keeps the original parent-owned drag gesture.
             */
            container.setClickable(false);
            container.setFocusable(false);
            container.setOnClickListener(null);
            container.setOnFocusChangeListener(null);
        }
    }

    private void refreshItemInteractionMode() {

        for (int i = 0; i < holders.size(); i++) {
            configureItemInteraction(
                    holders.get(i),
                    i
            );
        }
    }

    // -------------------------------------------------------------------------
    // Responsive horizontal sizing
    // -------------------------------------------------------------------------

    @Override
    protected void onSizeChanged(
            int w,
            int h,
            int oldw,
            int oldh
    ) {
        super.onSizeChanged(w, h, oldw, oldh);

        if (
                !holders.isEmpty()
                && (
                        w != oldw
                        || h != oldh
                )
        ) {
            if (orientationMode == ORIENTATION_HORIZONTAL) {
                updateResponsiveWidths(w);
            }

            applyAllInstant();
        }
    }

    private void updateResponsiveWidths(int totalWidth) {

        if (
                orientationMode != ORIENTATION_HORIZONTAL
                || totalWidth <= 0
                || holders.isEmpty()
        ) {
            return;
        }

        final int count = holders.size();

        final int contentWidth = Math.max(
                0,
                totalWidth
                        - getPaddingLeft()
                        - getPaddingRight()
        );

        if (contentWidth <= 0) {
            return;
        }

        final int iconSize = dp(iconSizeDp);
        final int gap = dp(iconLabelGapDp);
        final int padV = dp(itemPaddingVerticalDp);

        /*
         * LABEL_ALWAYS is intentionally handled as equal-width slots.
         * This makes it predictable for library users who choose to show every
         * label in a horizontal bar.
         */
        if (labelMode == LABEL_ALWAYS) {

            int slotWidth =
                    Math.max(
                            1,
                            contentWidth / count
                    );

            int padH = Math.max(
                    dp(4),
                    Math.min(
                            dp(itemPaddingHorizontalDp),
                            Math.max(
                                    0,
                                    (slotWidth - iconSize) / 4
                            )
                    )
            );

            int maxLabelWidth = Math.max(
                    0,
                    slotWidth
                            - iconSize
                            - (padH * 2)
                            - gap
            );

            for (ItemHolder h : holders) {

                h.iconOnlyWidth = slotWidth;
                h.fullWidth = slotWidth;

                h.container.setPadding(
                        padH,
                        padV,
                        padH,
                        padV
                );

                h.label.setMaxWidth(maxLabelWidth);
            }

            return;
        }

        /*
         * LABEL_NEVER also uses equal icon slots.
         */
        if (labelMode == LABEL_NEVER) {

            int slotWidth =
                    Math.max(
                            1,
                            contentWidth / count
                    );

            int padH = Math.max(
                    0,
                    Math.min(
                            dp(itemPaddingHorizontalDp),
                            Math.max(
                                    0,
                                    (slotWidth - iconSize) / 2
                            )
                    )
            );

            for (ItemHolder h : holders) {

                h.iconOnlyWidth = slotWidth;
                h.fullWidth = slotWidth;

                h.container.setPadding(
                        padH,
                        padV,
                        padH,
                        padV
                );
            }

            return;
        }

        int longestNaturalSelectedWidth = 0;

        for (ItemHolder h : holders) {
            longestNaturalSelectedWidth =
                    Math.max(
                            longestNaturalSelectedWidth,
                            h.naturalFullWidth
                    );
        }

        if (count == 1) {

            ItemHolder only = holders.get(0);

            only.iconOnlyWidth = contentWidth;
            only.fullWidth = contentWidth;

            int padH = Math.max(
                    dp(4),
                    Math.min(
                            dp(itemPaddingHorizontalDp),
                            Math.max(
                                    0,
                                    (contentWidth - iconSize) / 2
                            )
                    )
            );

            only.container.setPadding(
                    padH,
                    padV,
                    padH,
                    padV
            );

            only.label.setMaxWidth(
                    Math.max(
                            0,
                            contentWidth
                                    - iconSize
                                    - (padH * 2)
                                    - gap
                    )
            );

            return;
        }

        final int minInactive =
                iconSize
                + (
                        dp(itemPaddingHorizontalMinDp)
                        * 2
                );

        final int maxInactive =
                Math.max(
                        minInactive,
                        dp(horizontalInactiveSlotMaxDp)
                );

        int inactiveWidth =
                (
                        contentWidth
                        - longestNaturalSelectedWidth
                )
                / (count - 1);

        inactiveWidth =
                Math.max(
                        minInactive,
                        Math.min(
                                maxInactive,
                                inactiveWidth
                        )
                );

        int selectedWidth =
                contentWidth
                - (
                        inactiveWidth
                        * (count - 1)
                );

        if (selectedWidth < minInactive) {

            inactiveWidth =
                    Math.max(
                            1,
                            contentWidth / count
                    );

            selectedWidth =
                    contentWidth
                    - (
                            inactiveWidth
                            * (count - 1)
                    );
        }

        final int padH = Math.max(
                dp(4),
                Math.min(
                        dp(itemPaddingHorizontalDp),
                        Math.max(
                                0,
                                (inactiveWidth - iconSize) / 2
                        )
                )
        );

        final int maxLabelWidth = Math.max(
                0,
                selectedWidth
                        - iconSize
                        - (padH * 2)
                        - gap
        );

        for (ItemHolder h : holders) {

            h.iconOnlyWidth = inactiveWidth;
            h.fullWidth = selectedWidth;

            h.container.setPadding(
                    padH,
                    padV,
                    padH,
                    padV
            );

            h.label.setMaxWidth(maxLabelWidth);
        }
    }

    // -------------------------------------------------------------------------
    // Touch handling
    // -------------------------------------------------------------------------

    /**
     * Horizontal mode owns the complete gesture stream itself.
     *
     * PillBottomNavView contains a full-size itemsRow above the moving pill.
     * Although the generated horizontal item views are intentionally not
     * clickable, some Android/ViewGroup combinations can still route the
     * ACTION_DOWN through that child hierarchy before this parent gets a chance
     * to process it. Intercepting the horizontal gesture here guarantees taps
     * and drag-to-scrub always reach onTouchEvent().
     *
     * Vertical mode is different: its individual rows are real focusable/
     * clickable TV destinations, so their events must NOT be intercepted.
     */
    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {

        if (
                isEnabled()
                && orientationMode == ORIENTATION_HORIZONTAL
                && dragSelectionEnabled
        ) {
            return true;
        }

        return super.onInterceptTouchEvent(event);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {

        /*
         * Vertical/TV mode normally uses the focusable child rows. Touchscreen
         * TVs/tablets can still tap those rows directly.
         */
        if (
                orientationMode == ORIENTATION_VERTICAL
                || !dragSelectionEnabled
        ) {
            return super.onTouchEvent(event);
        }

        switch (event.getActionMasked()) {

            case MotionEvent.ACTION_DOWN:

                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }

                indexAtGestureStart = selectedIndex;
                handleDragTo(event.getX());
                return true;

            case MotionEvent.ACTION_MOVE:

                handleDragTo(event.getX());
                return true;

            case MotionEvent.ACTION_UP: {

                handleDragTo(event.getX());

                releasePressedState();

                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }

                performClick();

                if (
                        listener != null
                        && selectedIndex != indexAtGestureStart
                        && !items.isEmpty()
                ) {
                    listener.onItemSelected(
                            items.get(selectedIndex),
                            selectedIndex
                    );
                }

                return true;
            }

            case MotionEvent.ACTION_CANCEL:

                releasePressedState();

                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }

                return true;

            default:

                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    private void handleDragTo(float rawX) {

        int idx = findIndexAtX(rawX);

        if (idx < 0) {
            return;
        }

        if (pressedIndex != idx) {

            if (
                    pressedIndex >= 0
                    && pressedIndex < holders.size()
            ) {
                holders.get(pressedIndex)
                        .container
                        .setPressed(false);
            }

            holders.get(idx)
                    .container
                    .setPressed(true);

            pressedIndex = idx;
        }

        if (idx != selectedIndex) {

            setSelectedIndexInternal(
                    idx,
                    true,
                    dragAnimationDurationMs,
                    dragWormPower,
                    HapticFeedbackConstants.CLOCK_TICK
            );
        }
    }

    private int findIndexAtX(float rawX) {

        if (holders.isEmpty()) {
            return -1;
        }

        float x =
                rawX
                - getPaddingLeft();

        for (int i = 0; i < holders.size(); i++) {

            View c =
                    holders.get(i)
                            .container;

            if (
                    x >= c.getLeft()
                    && x < c.getRight()
            ) {
                return i;
            }
        }

        return x < holders.get(0).container.getLeft()
                ? 0
                : holders.size() - 1;
    }

    private void releasePressedState() {

        if (
                pressedIndex >= 0
                && pressedIndex < holders.size()
        ) {
            holders.get(pressedIndex)
                    .container
                    .setPressed(false);
        }

        pressedIndex = -1;
    }

    // -------------------------------------------------------------------------
    // Selection
    // -------------------------------------------------------------------------

    public void setSelectedIndex(
            int index,
            boolean animate
    ) {
        setSelectedIndexInternal(
                index,
                animate,
                tapAnimationDurationMs,
                tapWormPower,
                HapticFeedbackConstants.VIRTUAL_KEY
        );
    }

    private void setSelectedIndexInternal(
            int newIndex,
            boolean animate,
            int durationMs,
            float wormPower,
            int haptic
    ) {

        if (
                newIndex < 0
                || newIndex >= holders.size()
        ) {
            return;
        }

        if (
                animate
                && newIndex == selectedIndex
        ) {
            return;
        }

        int oldIndex = selectedIndex;
        selectedIndex = newIndex;

        if (!animate) {
            applyAllInstant();
            return;
        }

        if (hapticsEnabled) {
            holders.get(newIndex)
                    .container
                    .performHapticFeedback(haptic);
        }

        if (orientationMode == ORIENTATION_HORIZONTAL) {

            if (
                    oldIndex >= 0
                    && oldIndex < holders.size()
            ) {
                animateHorizontalContainer(
                        holders.get(oldIndex),
                        false,
                        durationMs
                );
            }

            animateHorizontalContainer(
                    holders.get(newIndex),
                    true,
                    durationMs
            );

        } else {

            /*
             * TV sidebar rows keep a constant geometry. Only colors/text state
             * animate; the shared pill itself supplies the movement.
             */
            if (
                    oldIndex >= 0
                    && oldIndex < holders.size()
            ) {
                animateItemVisualState(
                        holders.get(oldIndex),
                        false,
                        durationMs
                );
            }

            animateItemVisualState(
                    holders.get(newIndex),
                    true,
                    durationMs
            );
        }

        animatePill(
                newIndex,
                durationMs,
                wormPower
        );
    }

    // -------------------------------------------------------------------------
    // Instant state
    // -------------------------------------------------------------------------

    private void applyAllInstant() {

        if (holders.isEmpty()) {

            resetPillLayoutParams();
            return;
        }

        if (
                selectedIndex < 0
                || selectedIndex >= holders.size()
        ) {
            selectedIndex = 0;
        }

        for (int i = 0; i < holders.size(); i++) {

            applyItemInstant(
                    holders.get(i),
                    i == selectedIndex
            );
        }

        if (orientationMode == ORIENTATION_VERTICAL) {

            ItemHolder selected =
                    holders.get(selectedIndex);

            int top =
                    selected.container.getTop();

            int height =
                    selected.container.getHeight();

            if (height <= 0) {
                height = dp(verticalItemHeightDp);
            }

            setPillVerticalBounds(
                    top,
                    height
            );

        } else {

            int left =
                    cumulativeRestLeft(
                            selectedIndex,
                            selectedIndex
                    );

            int width =
                    holders.get(selectedIndex)
                            .fullWidth;

            setPillHorizontalBounds(
                    left,
                    width
            );
        }
    }

    private void applyItemInstant(
            ItemHolder h,
            boolean selected
    ) {

        if (orientationMode == ORIENTATION_HORIZONTAL) {

            ViewGroup.LayoutParams lp =
                    h.container.getLayoutParams();

            if (labelMode == LABEL_SELECTED_ONLY) {
                lp.width =
                        selected
                                ? h.fullWidth
                                : h.iconOnlyWidth;
            } else {
                lp.width = h.fullWidth;
            }

            h.container.setLayoutParams(lp);
        }

        applyLabelVisibilityInstant(
                h,
                selected
        );

        int iconColor =
                selected
                        ? activeIconColor
                        : inactiveIconColor;

        ImageViewCompat.setImageTintList(
                h.icon,
                ColorStateList.valueOf(iconColor)
        );

        h.currentIconColor = iconColor;

        int textColor =
                selected
                        ? activeTextColor
                        : inactiveTextColor;

        h.label.setTextColor(textColor);
        h.currentTextColor = textColor;
    }

    private void applyLabelVisibilityInstant(
            ItemHolder h,
            boolean selected
    ) {

        if (labelMode == LABEL_NEVER) {

            h.label.setAlpha(0f);
            h.label.setVisibility(GONE);
            return;
        }

        if (labelMode == LABEL_ALWAYS) {

            h.label.setAlpha(1f);
            h.label.setVisibility(VISIBLE);
            return;
        }

        if (selected) {
            h.label.setVisibility(VISIBLE);
            h.label.setAlpha(1f);
        } else {
            h.label.setAlpha(0f);
            h.label.setVisibility(GONE);
        }
    }

    // -------------------------------------------------------------------------
    // Horizontal selected-row sizing animation
    // -------------------------------------------------------------------------

    private void animateHorizontalContainer(
            final ItemHolder h,
            final boolean selected,
            int durationMs
    ) {

        if (labelMode != LABEL_SELECTED_ONLY) {

            animateItemVisualState(
                    h,
                    selected,
                    durationMs
            );

            return;
        }

        if (h.sizeAnimator != null) {
            h.sizeAnimator.cancel();
        }

        final int startWidth =
                h.container
                        .getLayoutParams()
                        .width;

        final int endWidth =
                selected
                        ? h.fullWidth
                        : h.iconOnlyWidth;

        if (selected) {
            h.label.setVisibility(VISIBLE);
        }

        h.sizeAnimator =
                ValueAnimator.ofInt(
                        startWidth,
                        endWidth
                );

        h.sizeAnimator.setDuration(durationMs);
        h.sizeAnimator.setInterpolator(
                new DecelerateInterpolator()
        );

        h.sizeAnimator.addUpdateListener(a -> {

            ViewGroup.LayoutParams lp =
                    h.container.getLayoutParams();

            lp.width =
                    (int) a.getAnimatedValue();

            h.container.setLayoutParams(lp);
        });

        h.sizeAnimator.start();

        animateItemVisualState(
                h,
                selected,
                durationMs
        );
    }

    // -------------------------------------------------------------------------
    // Icon/text animation shared by both orientations
    // -------------------------------------------------------------------------

    private void animateItemVisualState(
            final ItemHolder h,
            final boolean selected,
            int durationMs
    ) {

        if (h.iconColorAnimator != null) {
            h.iconColorAnimator.cancel();
        }

        if (h.textColorAnimator != null) {
            h.textColorAnimator.cancel();
        }

        final int endIconColor =
                selected
                        ? activeIconColor
                        : inactiveIconColor;

        final int endTextColor =
                selected
                        ? activeTextColor
                        : inactiveTextColor;

        h.iconColorAnimator =
                ValueAnimator.ofObject(
                        new ArgbEvaluator(),
                        h.currentIconColor,
                        endIconColor
                );

        h.iconColorAnimator.setDuration(durationMs);

        h.iconColorAnimator.addUpdateListener(a -> {

            int color =
                    (int) a.getAnimatedValue();

            ImageViewCompat.setImageTintList(
                    h.icon,
                    ColorStateList.valueOf(color)
            );

            h.currentIconColor = color;
        });

        h.iconColorAnimator.start();

        h.textColorAnimator =
                ValueAnimator.ofObject(
                        new ArgbEvaluator(),
                        h.currentTextColor,
                        endTextColor
                );

        h.textColorAnimator.setDuration(durationMs);

        h.textColorAnimator.addUpdateListener(a -> {

            int color =
                    (int) a.getAnimatedValue();

            h.label.setTextColor(color);
            h.currentTextColor = color;
        });

        h.textColorAnimator.start();

        if (labelMode == LABEL_SELECTED_ONLY) {

            h.label.animate().cancel();

            if (selected) {

                h.label.setVisibility(VISIBLE);
                h.label.setAlpha(0f);

                h.label.animate()
                        .alpha(1f)
                        .setStartDelay(durationMs / 3L)
                        .setDuration(
                                Math.max(
                                        120,
                                        durationMs / 2
                                )
                        )
                        .setListener(null)
                        .start();

            } else {

                h.label.animate()
                        .alpha(0f)
                        .setDuration(
                                Math.max(
                                        100,
                                        durationMs / 3
                                )
                        )
                        .setListener(
                                new AnimatorListenerAdapter() {
                                    @Override
                                    public void onAnimationEnd(
                                            Animator animation
                                    ) {
                                        if (
                                                holders.indexOf(h)
                                                != selectedIndex
                                                && labelMode == LABEL_SELECTED_ONLY
                                        ) {
                                            h.label.setVisibility(GONE);
                                        }
                                    }
                                }
                        )
                        .start();
            }

        } else {

            applyLabelVisibilityInstant(
                    h,
                    selected
            );
        }
    }

    // -------------------------------------------------------------------------
    // Shared pill animation
    // -------------------------------------------------------------------------

    private void animatePill(
            final int newIndex,
            int durationMs,
            final float wormPower
    ) {

        if (
                newIndex < 0
                || newIndex >= holders.size()
        ) {
            return;
        }

        if (pillAnimator != null) {
            pillAnimator.cancel();
        }

        if (orientationMode == ORIENTATION_VERTICAL) {

            animatePillVertical(
                    newIndex,
                    durationMs,
                    wormPower
            );

        } else {

            animatePillHorizontal(
                    newIndex,
                    durationMs,
                    wormPower
            );
        }
    }

    private void animatePillHorizontal(
            final int newIndex,
            int durationMs,
            final float wormPower
    ) {

        final int startLeft =
                Math.round(
                        activePill.getTranslationX()
                );

        final int startWidth =
                activePill
                        .getLayoutParams()
                        .width;

        final int startRight =
                startLeft
                + startWidth;

        final int endLeft =
                cumulativeRestLeft(
                        newIndex,
                        newIndex
                );

        final int endRight =
                endLeft
                + holders.get(newIndex)
                        .fullWidth;

        final boolean movingForward =
                (endLeft + endRight)
                >
                (startLeft + startRight);

        pillAnimator =
                ValueAnimator.ofFloat(
                        0f,
                        1f
                );

        pillAnimator.setDuration(durationMs);

        pillAnimator.addUpdateListener(a -> {

            float f =
                    (float) a.getAnimatedValue();

            float leadF =
                    easeOut(
                            f,
                            wormPower
                    );

            float trailF =
                    easeIn(
                            f,
                            wormPower
                    );

            int left;
            int right;

            if (movingForward) {

                left =
                        Math.round(
                                lerp(
                                        startLeft,
                                        endLeft,
                                        trailF
                                )
                        );

                right =
                        Math.round(
                                lerp(
                                        startRight,
                                        endRight,
                                        leadF
                                )
                        );

            } else {

                left =
                        Math.round(
                                lerp(
                                        startLeft,
                                        endLeft,
                                        leadF
                                )
                        );

                right =
                        Math.round(
                                lerp(
                                        startRight,
                                        endRight,
                                        trailF
                                )
                        );
            }

            setPillHorizontalBounds(
                    left,
                    Math.max(
                            0,
                            right - left
                    )
            );
        });

        pillAnimator.start();
    }

    private void animatePillVertical(
            final int newIndex,
            int durationMs,
            final float wormPower
    ) {

        ItemHolder destination =
                holders.get(newIndex);

        final int startTop =
                Math.round(
                        activePill.getTranslationY()
                );

        final int startHeight =
                activePill
                        .getLayoutParams()
                        .height;

        final int startBottom =
                startTop
                + Math.max(
                        0,
                        startHeight
                );

        final int endTop =
                destination.container.getTop();

        int measuredHeight =
                destination.container.getHeight();

        if (measuredHeight <= 0) {
            measuredHeight =
                    dp(verticalItemHeightDp);
        }

        final int endBottom =
                endTop
                + measuredHeight;

        final boolean movingForward =
                (endTop + endBottom)
                >
                (startTop + startBottom);

        pillAnimator =
                ValueAnimator.ofFloat(
                        0f,
                        1f
                );

        pillAnimator.setDuration(durationMs);

        pillAnimator.addUpdateListener(a -> {

            float f =
                    (float) a.getAnimatedValue();

            float leadF =
                    easeOut(
                            f,
                            wormPower
                    );

            float trailF =
                    easeIn(
                            f,
                            wormPower
                    );

            int top;
            int bottom;

            if (movingForward) {

                top =
                        Math.round(
                                lerp(
                                        startTop,
                                        endTop,
                                        trailF
                                )
                        );

                bottom =
                        Math.round(
                                lerp(
                                        startBottom,
                                        endBottom,
                                        leadF
                                )
                        );

            } else {

                top =
                        Math.round(
                                lerp(
                                        startTop,
                                        endTop,
                                        leadF
                                )
                        );

                bottom =
                        Math.round(
                                lerp(
                                        startBottom,
                                        endBottom,
                                        trailF
                                )
                        );
            }

            setPillVerticalBounds(
                    top,
                    Math.max(
                            0,
                            bottom - top
                    )
            );
        });

        pillAnimator.start();
    }

    // -------------------------------------------------------------------------
    // Pill bounds
    // -------------------------------------------------------------------------

    private void setPillHorizontalBounds(
            int left,
            int width
    ) {

        ViewGroup.LayoutParams raw =
                activePill.getLayoutParams();

        FrameLayout.LayoutParams lp;

        if (raw instanceof FrameLayout.LayoutParams) {
            lp = (FrameLayout.LayoutParams) raw;
        } else {
            lp = new FrameLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.MATCH_PARENT
            );
        }

        lp.width = width;
        lp.height = ViewGroup.LayoutParams.MATCH_PARENT;

        activePill.setLayoutParams(lp);

        activePill.setTranslationX(left);
        activePill.setTranslationY(0f);
    }

    private void setPillVerticalBounds(
            int top,
            int height
    ) {

        ViewGroup.LayoutParams raw =
                activePill.getLayoutParams();

        FrameLayout.LayoutParams lp;

        if (raw instanceof FrameLayout.LayoutParams) {
            lp = (FrameLayout.LayoutParams) raw;
        } else {
            lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    0
            );
        }

        lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
        lp.height = height;

        activePill.setLayoutParams(lp);

        activePill.setTranslationX(0f);
        activePill.setTranslationY(top);
    }

    private void resetPillLayoutParams() {

        if (activePill == null) {
            return;
        }

        activePill.setLayoutParams(
                createInitialPillLayoutParams()
        );

        activePill.setTranslationX(0f);
        activePill.setTranslationY(0f);
    }

    private FrameLayout.LayoutParams createInitialPillLayoutParams() {

        if (orientationMode == ORIENTATION_VERTICAL) {

            return new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    0
            );
        }

        return new FrameLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.MATCH_PARENT
        );
    }

    // -------------------------------------------------------------------------
    // Geometry helpers
    // -------------------------------------------------------------------------

    private int cumulativeRestLeft(
            int index,
            int selectedForCalc
    ) {

        int left = 0;

        for (int k = 0; k < index; k++) {

            if (labelMode == LABEL_SELECTED_ONLY) {

                left +=
                        k == selectedForCalc
                                ? holders.get(k).fullWidth
                                : holders.get(k).iconOnlyWidth;

            } else {

                left +=
                        holders.get(k)
                                .fullWidth;
            }
        }

        return left;
    }

    // -------------------------------------------------------------------------
    // Drawables
    // -------------------------------------------------------------------------

    private GradientDrawable makeShape(
            int color,
            float radiusDp,
            float strokeWidthDp,
            int strokeColor
    ) {

        GradientDrawable d =
                new GradientDrawable();

        d.setShape(
                GradientDrawable.RECTANGLE
        );

        d.setCornerRadius(
                dp(radiusDp)
        );

        d.setColor(color);

        if (strokeWidthDp > 0f) {
            d.setStroke(
                    dp(strokeWidthDp),
                    strokeColor
            );
        }

        return d;
    }

    private GradientDrawable makeGradientShape(
            int[] colors,
            GradientDrawable.Orientation orientation,
            float radiusDp,
            float strokeWidthDp,
            int strokeColor
    ) {

        GradientDrawable d =
                new GradientDrawable(
                        orientation != null
                                ? orientation
                                : GradientDrawable.Orientation.LEFT_RIGHT,
                        colors
                );

        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(radiusDp));

        if (strokeWidthDp > 0f) {
            d.setStroke(dp(strokeWidthDp), strokeColor);
        }

        return d;
    }

    private void rebuildBarDrawable() {

        barDrawable =
                barGradientColors != null
                        ? makeGradientShape(
                                barGradientColors,
                                barGradientOrientation,
                                barCornerRadiusDp,
                                barStrokeWidthDp,
                                barStrokeColor
                        )
                        : makeShape(
                                barBackgroundColor,
                                barCornerRadiusDp,
                                barStrokeWidthDp,
                                barStrokeColor
                        );

        setBackground(barDrawable);
    }

    private void rebuildPillDrawable() {

        pillDrawable =
                pillGradientColors != null
                        ? makeGradientShape(
                                pillGradientColors,
                                pillGradientOrientation,
                                pillCornerRadiusDp,
                                pillStrokeWidthDp,
                                pillStrokeColor
                        )
                        : makeShape(
                                accentColor,
                                pillCornerRadiusDp,
                                pillStrokeWidthDp,
                                pillStrokeColor
                        );

        if (activePill != null) {
            activePill.setBackground(
                    pillDrawable
            );
        }
    }

    private Drawable makeRippleMask() {

        GradientDrawable mask =
                makeShape(
                        Color.WHITE,
                        pillCornerRadiusDp,
                        0f,
                        Color.TRANSPARENT
                );

        return new RippleDrawable(
                ColorStateList.valueOf(
                        rippleColor
                ),
                null,
                mask
        );
    }

    // -------------------------------------------------------------------------
    // Config refresh
    // -------------------------------------------------------------------------

    private void applyInternalPadding() {

        int pad = dp(barPaddingDp);

        setPadding(
                pad,
                pad,
                pad,
                pad
        );
    }

    private void rebuildItemsForConfigChange() {

        if (!items.isEmpty()) {
            buildViews();
        } else {
            requestLayout();
        }
    }

    private void refreshLayoutNow() {

        if (holders.isEmpty()) {
            return;
        }

        if (orientationMode == ORIENTATION_HORIZONTAL) {
            updateResponsiveWidths(getWidth());
        }

        applyAllInstant();
    }

    // -------------------------------------------------------------------------
    // Animation cleanup
    // -------------------------------------------------------------------------

    private void cancelAllAnimations() {

        if (pillAnimator != null) {
            pillAnimator.cancel();
            pillAnimator = null;
        }

        for (ItemHolder h : holders) {

            if (h.sizeAnimator != null) {
                h.sizeAnimator.cancel();
            }

            if (h.iconColorAnimator != null) {
                h.iconColorAnimator.cancel();
            }

            if (h.textColorAnimator != null) {
                h.textColorAnimator.cancel();
            }

            h.label.animate().cancel();
        }
    }

    // -------------------------------------------------------------------------
    // Math
    // -------------------------------------------------------------------------

    private static float easeOut(
            float f,
            float power
    ) {
        return 1f
                - (float) Math.pow(
                        1f - f,
                        power
                );
    }

    private static float easeIn(
            float f,
            float power
    ) {
        return (float) Math.pow(
                f,
                power
        );
    }

    private static float lerp(
            float a,
            float b,
            float f
    ) {
        return a
                + (
                        b - a
                )
                * f;
    }

    private int dp(float value) {

        return Math.round(
                TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP,
                        value,
                        getResources()
                                .getDisplayMetrics()
                )
        );
    }
}
