package org.mayweb.streamix;

import org.mayweb.streamix.SplashActivity;
import android.animation.*;
import android.app.*;
import android.content.*;
import android.content.Intent;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.content.pm.ActivityInfo;
import android.media.*;
import android.net.*;
import android.net.Uri;
import android.os.*;
import android.os.Bundle;
import android.text.*;
import android.text.style.*;
import android.util.*;
import android.view.*;
import android.view.View;
import android.view.View.*;
import android.view.animation.*;
import android.webkit.*;
import android.widget.*;
import androidx.annotation.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentStatePagerAdapter;
import androidx.media3.ui.*;
import androidx.viewpager.widget.PagerAdapter;
import androidx.viewpager.widget.ViewPager;
import androidx.viewpager.widget.ViewPager.OnAdapterChangeListener;
import androidx.viewpager.widget.ViewPager.OnPageChangeListener;
import com.budiyev.android.codescanner.*;
import com.google.android.material.*;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.bottomnavigation.BottomNavigationView.OnNavigationItemSelectedListener;
import com.google.firebase.FirebaseApp;
import com.shobhitpuri.custombuttons.*;
import java.io.*;
import java.io.InputStream;
import java.text.*;
import java.util.*;
import java.util.regex.*;
import org.json.*;
import androidx.core.content.ContextCompat;
import android.widget.ImageView;
import android.widget.TextView;
import com.bumptech.glide.Glide;
import com.streamix.widget.PillBottomNavView;
import androidx.annotation.NonNull;

import org.mayweb.streamix.torrent.TorrServerManager;
import org.mayweb.streamix.settings.SettingsActivity;
import org.mayweb.streamix.settings.StreamixSettings;
import org.mayweb.streamix.addon.ui.AddonOnboardingActivity;
import org.mayweb.streamix.playback.StreamixMediaRouter;
import org.mayweb.streamix.remote.StreamixRemoteManager;
import org.mayweb.streamix.remote.StreamixRemoteMedia;
import org.mayweb.streamix.remote.StreamixRemoteProtocol;
import org.mayweb.streamix.remote.RemoteTvActivity;

public class MainActivity extends AppCompatActivity {

    private PopupWindow streamixMenuPopup;
    private Dialog premiumDialog;
    private Dialog exitDialog;
    private Bundle pendingDownloadRequest;
    private boolean launchedFromNotification = false;
    private boolean profileSecurityGatePending = false;

    private static final int REQUEST_PROFILE_ACTIVITY = 7412;
    private static final String ACTION_STREAMIX_NOTIFICATION_OPEN =
        "STREAMIX_NOTIFICATION_OPEN";

    private MainBinding binding;
    private boolean ignoreNavCallback = false;
    private FragFragmentAdapter frag;
    private PillBottomNavView mobilePillNav;
    private boolean lastLargeScreenUi = false;
    private Intent intent = new Intent();

    private final StreamixRemoteManager.TvEventListener remoteTvListener =
        new StreamixRemoteManager.TvEventListener() {
            @Override
            public void onRemotePairingCode(String code, String controllerName) {
                StreamixRemoteManager.showPairingCodeDialog(
                    MainActivity.this,
                    code,
                    controllerName
                );
            }

            @Override
            public void onRemoteCommand(String command) {
                handleRemoteTvCommand(command);
            }

            @Override
            public void onRemotePlay(StreamixRemoteMedia media) {
                if (media == null) return;
                if (media.isLocalDownload()) {
                    StreamixRemoteManager.openLocalDownloadPlayback(MainActivity.this, media);
                    return;
                }
                StreamixMediaRouter.playLocal(
                    MainActivity.this,
                    buildRemoteRouterRequest(media)
                );
            }

            @Override
            public void onRemoteHostStateChanged(boolean running, String message) {
                // Discovery state is intentionally silent on the TV Home screen.
            }
        };

    /**
     * How many tab fragments ViewPager keeps alive next to the visible one.
     *
     * A limit of 5 kept Home (hero trailer), Movies, Series, Search and
     * Downloads ALL alive at once, each with full-screen TV layouts and
     * backdrops. That is what caused intermittent OutOfMemoryError in
     * MainActivity on Android TV. TVs / low-RAM devices keep only the
     * neighbouring tab; other devices keep the old behaviour.
     */
    private int pagerOffscreenLimit() {
        boolean constrained =
            StreamixRemoteManager.isTvDevice(this)
            || StreamixMemory.isLowRamDevice(this);
        return constrained ? 1 : 5;
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        if (!isTvDevice()) {
            org.mayweb.streamix.remote.TvAppUpdate.check(this, false);
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Refresh the Android TV "Play Next" row with the latest progress.
        StreamixWatchNext.syncAsync(this);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        StreamixMemory.trim(this, level);
    }

    @Override
    protected void onCreate(Bundle _savedInstanceState) {
        super.onCreate(_savedInstanceState);
        StreamixMemory.applyImageCachePolicy(this);

        if (requiresProtectedProfileUnlock()) {
            profileSecurityGatePending = true;

            FrameLayout securityPlaceholder = new FrameLayout(this);
            securityPlaceholder.setBackgroundColor(Color.BLACK);
            setContentView(securityPlaceholder);

            Intent securityIntent = new Intent(this, ChooseProfileActivity.class);
            securityIntent.putExtra(ChooseProfileActivity.EXTRA_RETURN_RESULT_ONLY, true);
            securityIntent.putExtra(
                "auto_unlock_profile_id",
                StreamixSession.getSelectedProfileId(this)
            );

            startActivityForResult(securityIntent, REQUEST_PROFILE_ACTIVITY);
            return;
        }

        launchedFromNotification =
            isNotificationOpenIntent(getIntent());
        applyMainActivityOrientation();
        binding = MainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        lastLargeScreenUi = isLargeScreenUi();

        final boolean incomingProfilePortal =
            getIntent() != null
            && getIntent().getBooleanExtra(
                ChooseProfileActivity.EXTRA_PROFILE_PORTAL_HANDOFF,
                false
            );

        initialize(_savedInstanceState);
        FirebaseApp.initializeApp(this);

        if (incomingProfilePortal) {
            /*
             * Prioritize the identity transition. The old startup immediately
             * created all five ViewPager fragments and could make the avatar
             * landing hitch while Home/Movie/Series started their first loads.
             *
             * Bind the real destination immediately, start the portal landing,
             * then build the heavier catalog UI after the landing is underway.
             */
            updateHomeUserAvatar();
            playIncomingProfilePortalHandoff();

            new Handler(Looper.getMainLooper()).postDelayed(
                new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        if (
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1
                            && isDestroyed()
                        ) {
                            return;
                        }
                        finishMainStartup();
                    }
                },
                460L
            );
        } else {
            finishMainStartup();
        }
    }

    /**
     * The top bar uses fitsSystemWindows so it clears the status bar. With the
     * keyboard open that attribute also applies the keyboard height as bottom
     * padding, which stretched the bar (and its dark gradient background) over
     * the whole page, so the search screen went dark when the input was
     * focused. Apply only the status-bar / cutout insets instead.
     *
     * The bar is found from the view tree (a fitsSystemWindows view with
     * wrap_content height near the root), so this does not depend on a view id.
     */
    private void fixTopBarKeyboardInsets() {
        View content = findViewById(android.R.id.content);

        if (content instanceof android.view.ViewGroup) {
            applyTopOnlyInsets((android.view.ViewGroup) content, 0);
        }
    }

    private void applyTopOnlyInsets(android.view.ViewGroup group, int depth) {
        if (depth > 3) return;

        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);

            if (child instanceof androidx.viewpager.widget.ViewPager) {
                continue;
            }

            android.view.ViewGroup.LayoutParams params = child.getLayoutParams();

            boolean isTopBar = child.getFitsSystemWindows()
                    && params != null
                    && params.height != android.view.ViewGroup.LayoutParams.MATCH_PARENT;

            if (isTopBar) {
                androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(
                        child,
                        new androidx.core.view.OnApplyWindowInsetsListener() {
                            @Override
                            public androidx.core.view.WindowInsetsCompat onApplyWindowInsets(
                                    View v,
                                    androidx.core.view.WindowInsetsCompat insets) {

                                androidx.core.graphics.Insets bars = insets.getInsets(
                                        androidx.core.view.WindowInsetsCompat.Type.systemBars()
                                                | androidx.core.view.WindowInsetsCompat.Type.displayCutout()
                                );

                                v.setPadding(bars.left, bars.top, bars.right, 0);
                                return insets;
                            }
                        }
                );

                androidx.core.view.ViewCompat.requestApplyInsets(child);
            }

            if (child instanceof android.view.ViewGroup) {
                applyTopOnlyInsets((android.view.ViewGroup) child, depth + 1);
            }
        }
    }

    private void finishMainStartup() {
        /*
         * Keep expensive/background startup out of the critical first frames of
         * the profile portal. Normal launches still execute this immediately.
         */
        if (StreamixSettings.isRunServerInBackground(this)) {
            TorrServerManager.ensureRunning(this);
        }

        initializeLogic();
        fixTopBarKeyboardInsets();

        /*
         * Brand-new user with no add-ons: show the one-tap "Set up your sources"
         * page once. It never opens on top of a notification deep link or the
         * offline downloads shortcut.
         */
        if (!launchedFromNotification && !isOfflineDownloadsIntent(getIntent())) {
            // Country -> sports add-on suggestion -> add-on setup (see StreamixFirstRun).
            StreamixFirstRun.run(this);
        }
    }

    private void initialize(Bundle _savedInstanceState) {

        /*
         * IMPORTANT:
         * Do not create or attach the ViewPager adapter here.
         *
         * The old code attached a 2-page adapter here, then initializeLogic()
         * replaced it with a new 5-page adapter. That caused HomeFragmentActivity
         * to be created twice during the same MainActivity startup.
         */

        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isFinishing()) {
                    return;
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1 && isDestroyed()) {
                    return;
                }
                /*
                 * Do not put the subscription prompt over a movie/TV page that
                 * the viewer just opened from a push notification.
                 */
                if (launchedFromNotification) {
                    return;
                }

                /*
                 * The Downloads tab is an offline-capable destination. If the
                 * profile screen sent the viewer here because the WAN/session is
                 * unavailable, never cover their local library with the Premium
                 * upsell dialog.
                 */
                if (isOfflineDownloadsIntent(getIntent())) {
                    return;
                }

                if (
                    StreamixSession.isLoggedIn(MainActivity.this)
                    && (
                        StreamixSession.isPro(MainActivity.this)
                        || StreamixSession.isSelectedProfileKids(MainActivity.this)
                    )
                ) {
                    return;
                }

                showPremiumUpgradeDialog();
            }
        }, 900L);

        binding.viewpager1.addOnPageChangeListener(new ViewPager.OnPageChangeListener() {
            @Override
            public void onPageScrolled(int _position, float _positionOffset, int _positionOffsetPixels) {
            }

            @Override
            public void onPageSelected(int _position) {
                syncPillToPagerPage(_position, true);
            }

            @Override
            public void onPageScrollStateChanged(int _scrollState) {
            }
        });

        binding.iconMenu.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View _view) {
                showStreamixMenu(_view);
            }
        });

        binding.iconSearch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View _view) {
                binding.viewpager1.setCurrentItem(3, true);
            }
        });

        binding.profileAvatar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View _view) {
                openMainProfileAvatar(_view);
            }
        });
    }

    private void initializeLogic() {

        /*
         * Build the menu first, then attach ONE ViewPager adapter.
         * This is the fix for the Home screen appearing to open twice.
         */
        _BottomNavi();
        applyProfileBranding();

        frag = new FragFragmentAdapter(
            getApplicationContext(),
            getSupportFragmentManager()
        );

        frag.setTabCount(5);
        binding.viewpager1.setAdapter(frag);
        binding.viewpager1.setOffscreenPageLimit(pagerOffscreenLimit());
        binding.viewpager1.setCurrentItem(0, false);

        /*
         * Do not call notifyDataSetChanged() here.
         * The adapter was just attached and has nothing to refresh.
         */

        setupTvSidebar();
        setTvSidebarSelection(0);

        StreamixFcmManager.ensureNotificationChannel(this);

        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {

                requestPermissions(
                    new String[]{android.Manifest.permission.POST_NOTIFICATIONS},
                    2525
                );
            }
        }

        updateHomeUserAvatar();
        _nativeColor("n", "BLACK");

        /*
         * App-start registration for existing authenticated sessions.
         * StreamixFcmManager repairs a missing selected profile if necessary.
         */
        StreamixFcmManager.registerCurrentToken(this);

        // Handle requests coming from DetailsActivity.
        handleIncomingNavigation(getIntent());
    }

    @Override
    protected void onActivityResult(int _requestCode, int _resultCode, Intent _data) {
        super.onActivityResult(_requestCode, _resultCode, _data);

        if (_requestCode == REQUEST_PROFILE_ACTIVITY) {
            if (
                _resultCode == Activity.RESULT_OK
                && _data != null
                && _data.getBooleanExtra(
                    ChooseProfileActivity.EXTRA_PROFILE_CHANGED,
                    false
                )
            ) {
                if (profileSecurityGatePending) {
                    profileSecurityGatePending = false;
                    recreate();
                    return;
                }

                /*
                 * A normal profile switch returns through ProfileActivity. Do not
                 * recreate the whole MainActivity here: that destroys the real avatar
                 * destination and makes the portal feel like two separate screens.
                 * Rebuild the profile-aware fragments in-place instead.
                 */
                final boolean portalHandoff =
                    _data.getBooleanExtra(
                        ChooseProfileActivity.EXTRA_PROFILE_PORTAL_HANDOFF,
                        false
                    );

                if (portalHandoff) {
                    Intent currentIntent = getIntent();

                    if (currentIntent != null) {
                        currentIntent.putExtra(
                            ChooseProfileActivity.EXTRA_PROFILE_PORTAL_HANDOFF,
                            true
                        );
                        currentIntent.putExtra(
                            ChooseProfileActivity.EXTRA_PROFILE_PORTAL_START_SIZE,
                            _data.getIntExtra(
                                ChooseProfileActivity.EXTRA_PROFILE_PORTAL_START_SIZE,
                                0
                            )
                        );
                    }

                    /*
                     * Start the visual landing first. The dark portal overlay hides the
                     * short catalog rebuild, which removes the small pause seen when the
                     * whole Activity was recreated.
                     */
                    updateHomeUserAvatar();
                    playIncomingProfilePortalHandoff();

                    new Handler(Looper.getMainLooper()).postDelayed(
                        new Runnable() {
                            @Override
                            public void run() {
                                if (isFinishing()) return;
                                if (
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1
                                    && isDestroyed()
                                ) {
                                    return;
                                }
                                refreshMainForProfileSwitch();
                            }
                        },
                        70L
                    );
                    return;
                }

                refreshMainForProfileSwitch();
                return;
            }

            if (profileSecurityGatePending) {
                profileSecurityGatePending = false;
                finish();
                return;
            }
        }

        switch (_requestCode) {
            default:
                break;
        }
    }

    public class FragFragmentAdapter extends FragmentStatePagerAdapter {
        Context context;
        int tabCount;

        public FragFragmentAdapter(Context context, FragmentManager manager) {
            super(manager);
            this.context = context;
        }

        public void setTabCount(int tabCount) {
            this.tabCount = tabCount;
        }

        @Override
        public int getCount() {
            return tabCount;
        }

        @Override
        public CharSequence getPageTitle(int _position) {
            return "";
        }

        @Override
        public Fragment getItem(int _position) {
            if (_position == 0) {
                return new HomeFragmentActivity();
            }
            if (_position == 1) {
                return new MovieFragmentActivity();
            }
            if (_position == 2) {
                return new SeriesFragmentActivity();
            }
            if (_position == 3) {
                return new SearchFragmentActivity();
            }
            if (_position == 4) {
                return new DownloadFragmentActivity();
            }
            return new Fragment();
        }
    }

    @Override
    public void onResume() {
        super.onResume();

        StreamixRemoteManager.registerTvListener(
            this,
            remoteTvListener
        );

        updateHomeUserAvatar();
        applyProfileBranding();

        /*
         * Refresh the current account from /auth/me. This is what makes
         * cancellation/expiry update PRO -> FREE without logout/login.
         */
        /*
         * Re-register for push notifications if the last registration is old,
         * failed, or belongs to another profile (throttled to once per 15 min).
         */
        StreamixFcmManager.registerIfStale(this);

        refreshLiveEntitlement();

        if (
            binding != null
            && binding.viewpager1 != null
        ) {
            int currentPage =
                binding.viewpager1.getCurrentItem();

            syncPillToPagerPage(
                currentPage,
                false
            );
        }
    }

    @Override
    protected void onPause() {
        StreamixRemoteManager.unregisterTvListener(remoteTvListener);
        super.onPause();
    }

    private void applyProfileBranding() {
        ImageView logo = findViewById(R.id.imageview5);
        if (logo == null) {
            return;
        }

        boolean kidsMode =
            StreamixSession.isSelectedProfileKids(this);

        if (!kidsMode || isLargeScreenUi()) {
            logo.setImageResource(R.drawable.streamix);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                logo.setImageTintList(
                    ColorStateList.valueOf(
                        ContextCompat.getColor(this, R.color.streamix)
                    )
                );
            }
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            logo.setImageTintList(null);
        }

        Drawable source =
            ContextCompat.getDrawable(this, R.drawable.streamix);

        if (source == null) {
            return;
        }

        Bitmap kidsLogo = createKidsGradientLogo(source);
        if (kidsLogo != null) {
            logo.setImageDrawable(
                new BitmapDrawable(getResources(), kidsLogo)
            );
            logo.setContentDescription("Streamix Kids");
        }
    }

    private Bitmap createKidsGradientLogo(Drawable source) {
        if (source == null) {
            return null;
        }

        final int width = dpToPx(222);
        final int height = dpToPx(68);

        Bitmap bitmap =
            Bitmap.createBitmap(
                width,
                height,
                Bitmap.Config.ARGB_8888
            );

        Canvas canvas = new Canvas(bitmap);

        /*
         * IMPORTANT: the gradient and the alpha mask must be rendered into the
         * SAME saveLayer. The previous implementation painted the gradient onto
         * the destination first and only then opened a transparent layer for
         * DST_IN, so the mask had nothing to cut and the full gradient rectangle
         * remained visible.
         */
        int save = canvas.saveLayer(0f, 0f, width, height, null);

        Paint gradientPaint =
            new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        gradientPaint.setShader(
            new LinearGradient(
                0f,
                0f,
                (float) width,
                0f,
                new int[] {
                    Color.parseColor("#61E7F2"),
                    Color.parseColor("#806DFF"),
                    Color.parseColor("#FF6FB5"),
                    Color.parseColor("#FFD166")
                },
                null,
                Shader.TileMode.CLAMP
            )
        );

        canvas.drawRect(0f, 0f, width, height, gradientPaint);

        Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        maskPaint.setXfermode(
            new PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        );

        /*
         * Render the original Streamix drawable only as an alpha mask. This
         * preserves the wordmark's transparent background while replacing its
         * visible pixels with the Kids gradient.
         */
        Bitmap mask = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas maskCanvas = new Canvas(mask);
        source.setBounds(0, 0, width, height);
        source.draw(maskCanvas);
        canvas.drawBitmap(mask, 0f, 0f, maskPaint);

        maskPaint.setXfermode(null);
        canvas.restoreToCount(save);

        mask.recycle();
        return bitmap;
    }

    public void _BottomNavi() {

        final FrameLayout navContainer =
            findViewById(R.id.bottom_nav_container);

        final View extraActionButton =
            findViewById(R.id.extra_action_button);

        /* Android TV uses TvSideNav instead of the pill bar. */
        if (navContainer == null || isTvDevice()) {
            mobilePillNav = null;
            return;
        }

        final boolean tvMode = isLargeScreenUi();

        navContainer.removeAllViews();

        mobilePillNav =
            new PillBottomNavView(this);

        FrameLayout.LayoutParams navParams =
            new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            );

        mobilePillNav.setLayoutParams(navParams);

        /*
         * Same component on both form factors:
         *
         * Mobile  -> horizontal bottom pill.
         * TV      -> vertical sidebar pill with DPAD focus.
         */
if (tvMode) {

    mobilePillNav.setOrientation(
        PillBottomNavView.ORIENTATION_VERTICAL
    );

    mobilePillNav.setLabelMode(
        PillBottomNavView.LABEL_NEVER
    );

    mobilePillNav.setSelectOnFocus(true);
    mobilePillNav.setNotifySelectionListenerOnFocus(true);
    mobilePillNav.setDragSelectionEnabled(false);

    mobilePillNav.setVerticalItemHeightDp(44f);
    mobilePillNav.setVerticalItemGapDp(6f);
    mobilePillNav.setIconSizeDp(20f);
    mobilePillNav.setLabelTextSizeSp(11f);
    mobilePillNav.setItemPaddingDp(10f, 4f);
    mobilePillNav.setIconLabelGapDp(0f);

    mobilePillNav.setBarCornerRadiusDp(18f);
    mobilePillNav.setPillCornerRadiusDp(14f);

} else {

            mobilePillNav.setOrientation(
                PillBottomNavView.ORIENTATION_HORIZONTAL
            );

            mobilePillNav.setLabelMode(
                PillBottomNavView.LABEL_SELECTED_ONLY
            );

            mobilePillNav.setSelectOnFocus(false);
            mobilePillNav.setDragSelectionEnabled(true);

            mobilePillNav.setIconSizeDp(20f);
            mobilePillNav.setLabelTextSizeSp(13f);
            mobilePillNav.setItemPaddingDp(14f, 6f);
            mobilePillNav.setIconLabelGapDp(6f);

            mobilePillNav.setBarCornerRadiusDp(999f);
            mobilePillNav.setPillCornerRadiusDp(999f);
        }

        final boolean kidsMode =
            StreamixSession.isSelectedProfileKids(this);

        if (kidsMode) {
            /*
             * Kids mode keeps Streamix premium/dark, but replaces the adult
             * lime selection with a richer cyan → violet → pink → gold pill.
             * The bar itself stays dark so posters remain the visual focus.
             */
            mobilePillNav.setColors(
                tvMode ? Color.parseColor("#B30A0B18") : Color.parseColor("#ED111326"),
                Color.parseColor("#7C6CFF"),
                Color.parseColor("#C9CBE0"),
                Color.parseColor("#111322"),
                Color.parseColor("#D7D8E7"),
                Color.parseColor("#111322")
            );

            mobilePillNav.setBarGradient(
                Color.parseColor("#F0141730"),
                Color.parseColor("#F0191536"),
                Color.parseColor("#F00E2033")
            );

            mobilePillNav.setPillGradient(
                Color.parseColor("#FF61E7F2"),
                Color.parseColor("#FF806DFF"),
                Color.parseColor("#FFFF6FB5"),
                Color.parseColor("#FFFFD166")
            );

            mobilePillNav.setBarStroke(1f, Color.parseColor("#24FFFFFF"));
            mobilePillNav.setPillStroke(1f, Color.parseColor("#70FFFFFF"));
            mobilePillNav.setAnimationDurations(430, 220);
            mobilePillNav.setWormPower(3.6f, 2.15f);
            mobilePillNav.setRippleColor(Color.parseColor("#44FFFFFF"));

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                mobilePillNav.setElevation(dpToPx(tvMode ? 6 : 10));
            }
        } else {
            mobilePillNav.clearGradients();
            mobilePillNav.setColors(
                tvMode ? Color.parseColor("#22000000") : Color.parseColor("#171717"),
                ContextCompat.getColor(this, R.color.streamix),
                Color.parseColor("#B8B8B8"),
                Color.parseColor("#050505"),
                Color.parseColor("#B8B8B8"),
                Color.parseColor("#050505")
            );
            mobilePillNav.setBarStroke(0f, Color.TRANSPARENT);
            mobilePillNav.setPillStroke(0f, Color.TRANSPARENT);
        }

        ArrayList<PillBottomNavView.NavItem> navItems =
            new ArrayList<PillBottomNavView.NavItem>();

        if (tvMode) {

            /*
             * Preserve the familiar TV sidebar ordering.
             * The NavItem tag stores the real ViewPager page.
             */
            navItems.add(
                new PillBottomNavView.NavItem(
                    R.drawable.icon_home_round,
                    "Home",
                    Integer.valueOf(0)
                )
            );

            navItems.add(
                new PillBottomNavView.NavItem(
                    R.drawable.ic_tv_search,
                    "Search",
                    Integer.valueOf(3)
                )
            );

            navItems.add(
                new PillBottomNavView.NavItem(
                    R.drawable.icon_movie_round,
                    "Movies",
                    Integer.valueOf(1)
                )
            );

            navItems.add(
                new PillBottomNavView.NavItem(
                    R.drawable.icon_live_tv_round,
                    "Series",
                    Integer.valueOf(2)
                )
            );

            navItems.add(
                new PillBottomNavView.NavItem(
                    R.drawable.icon_download_round,
                    "Downloads",
                    Integer.valueOf(4)
                )
            );

        } else {

            navItems.add(
                new PillBottomNavView.NavItem(
                    R.drawable.icon_home_round,
                    "Home",
                    Integer.valueOf(0)
                )
            );

            navItems.add(
                new PillBottomNavView.NavItem(
                    R.drawable.icon_movie_round,
                    "Movies",
                    Integer.valueOf(1)
                )
            );

            navItems.add(
                new PillBottomNavView.NavItem(
                    R.drawable.icon_live_tv_round,
                    "Series",
                    Integer.valueOf(2)
                )
            );

            navItems.add(
                new PillBottomNavView.NavItem(
                    R.drawable.ic_tv_search,
                    "Search",
                    Integer.valueOf(3)
                )
            );

            navItems.add(
                new PillBottomNavView.NavItem(
                    R.drawable.icon_download_round,
                    "Downloads",
                    Integer.valueOf(4)
                )
            );
        }

        mobilePillNav.setItems(navItems);

        mobilePillNav.setOnNavItemSelectedListener(
            new PillBottomNavView.OnNavItemSelectedListener() {
                @Override
                public void onItemSelected(
                    PillBottomNavView.NavItem item,
                    int position
                ) {

                    int page =
                        navPositionToPagerPage(
                            position
                        );

                    if (
                        binding != null
                        && binding.viewpager1 != null
                        && page >= 0
                        && page < 5
                        && binding.viewpager1.getCurrentItem() != page
                    ) {
                        binding.viewpager1.setCurrentItem(
                            page,
                            true
                        );
                    }
                }
            }
        );

        navContainer.addView(
            mobilePillNav
        );

        syncPillToPagerPage(
            binding.viewpager1 != null
                ? binding.viewpager1.getCurrentItem()
                : 0,
            false
        );

        /*
         * Phone/tablet quick action: open Reels with one tap.
         * The normal Streamix menu is still available from iconMenu/profile,
         * and a Reels row is also injected into the drawer itself.
         */
        if (
            StreamixSession.isSelectedProfileKids(this)
            && extraActionButton != null
        ) {
            extraActionButton.setVisibility(View.GONE);
        } else if (
            !tvMode
            && extraActionButton != null
        ) {

            GradientDrawable actionBackground =
                new GradientDrawable();

            actionBackground.setShape(
                GradientDrawable.OVAL
            );

            actionBackground.setColor(
                Color.parseColor("#171717")
            );

            actionBackground.setStroke(
                dpToPx(1),
                Color.parseColor("#3B421B")
            );

            extraActionButton.setBackground(
                actionBackground
            );

            extraActionButton.setContentDescription(
                "Open Reels"
            );

            applyReelsQuickActionVisual(
                extraActionButton
            );

            if (
                Build.VERSION.SDK_INT
                >= Build.VERSION_CODES.LOLLIPOP
            ) {
                extraActionButton.setElevation(
                    dpToPx(10)
                );
            }

            extraActionButton.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openReelsActivity();
                    }
                }
            );

            /* Long-press keeps the old shortcut to the Streamix drawer. */
            extraActionButton.setOnLongClickListener(
                new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        showStreamixMenu(v);
                        return true;
                    }
                }
            );
        }
    }

    private int navPositionToPagerPage(
        int navPosition
    ) {

        if (!isLargeScreenUi()) {
            return navPosition;
        }

        switch (navPosition) {
            case 0:
                return 0; // Home
            case 1:
                return 3; // Search
            case 2:
                return 1; // Movies
            case 3:
                return 2; // Series
            case 4:
                return 4; // Downloads
            default:
                return 0;
        }
    }

    private int pagerPageToNavPosition(
        int page
    ) {

        if (!isLargeScreenUi()) {
            return page;
        }

        switch (page) {
            case 0:
                return 0; // Home
            case 1:
                return 2; // Movies
            case 2:
                return 3; // Series
            case 3:
                return 1; // Search
            case 4:
                return 4; // Downloads
            default:
                return 0;
        }
    }

    private void syncPillToPagerPage(
        int page,
        boolean animate
    ) {

        if (tvSideNav != null) {
            tvSideNav.select(page);
            binding.viewpager1.setPadding(0, page > 3 ? dpToPx(64) : 0, 0, 0);
            return;
        }

        if (mobilePillNav == null) {
            return;
        }

        int navPosition =
            pagerPageToNavPosition(page);

        mobilePillNav.setSelectedIndex(
            navPosition,
            animate
        );
    }

    public void _nativeColor(final String _s, final String _n) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            Window window = getWindow();
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.setNavigationBarColor(Color.BLACK);
        }
    }

    public void _moreblock() {
    }

    private TvSideNav tvSideNav;

    private void installTvSideNav() {
        FrameLayout host = findViewById(R.id.tvSidebar);
        if (host == null) {
            return;
        }

        tvSideNav = new TvSideNav(this);
        addTvPage(R.drawable.icon_home_round, "Home", 0);
        addTvPage(R.drawable.ic_tv_search, "Search", 3);
        addTvPage(R.drawable.icon_movie_round, "Movies", 1);
        addTvPage(R.drawable.main_ic_sidebar_series, "Series", 2);
        tvSideNav.add(R.drawable.ic_profile_bookmark, "Watchlist", TvSideNav.NO_PAGE,
            new Runnable() { @Override public void run() { openWatchlistSeeAll(); } });
        addTvPage(R.drawable.icon_download_round, "Downloads", 4);
        if (!StreamixSession.isSelectedProfileKids(this)) {
            tvSideNav.add(R.drawable.ic_live_generic_sport, "Sport", TvSideNav.NO_PAGE,
                new Runnable() { @Override public void run() { openLiveTv(); } });
        }
        tvSideNav.add(R.drawable.main_ic_sidebar_settings, "Settings", TvSideNav.NO_PAGE,
            new Runnable() { @Override public void run() {
                startActivity(new Intent(MainActivity.this, org.mayweb.streamix.settings.SettingsActivity.class));
            } });
        tvSideNav.addAvatar(binding.profileAvatar);

        // Float the bar over the artwork; no side column, no blend strip.
        host.setVisibility(View.GONE);
        View blend = findViewById(R.id.tvSidebarContentBlend);
        if (blend != null) blend.setVisibility(View.GONE);
        FrameLayout.LayoutParams bar = new FrameLayout.LayoutParams(-2, Math.round(28 * TvCatalogView.unit(this)));
        bar.setMargins(Math.round(48 * TvCatalogView.unit(this)), Math.round(26 * TvCatalogView.unit(this)), 0, 0);
        ((FrameLayout) findViewById(android.R.id.content)).addView(tvSideNav, bar);
    }

    private void addTvPage(int icon, String label, final int page) {
        tvSideNav.add(icon, label, page, new Runnable() {
            @Override public void run() {
                binding.viewpager1.setCurrentItem(page, false);
                tvSideNav.select(page);
            }
        });
    }

    private void setupTvSidebar() {

        if (isTvDevice()) {
            installTvSideNav();
            return;
        }

        if (!isLargeScreenUi()) {
            return;
        }

        final View tvSettings =
            findViewById(R.id.tvNavSettings);

        addTvSidebarFocusFeedback(
            tvSettings
        );

        addTvSidebarFocusFeedback(
            binding.profileAvatar
        );

        /*
         * Sport shortcut. TV has no drawer, so this is the way to reach the
         * Sport page. It is a plain button (not a pill item) so it only opens
         * on OK, never just because focus passed over it. Hidden for kids.
         */
        final View tvSport =
            findViewById(R.id.tvNavSport);

        final boolean sportVisible =
            tvSport != null
            && !StreamixSession.isSelectedProfileKids(this);

        if (tvSport != null) {

            tvSport.setVisibility(
                sportVisible
                    ? View.VISIBLE
                    : View.GONE
            );

            if (sportVisible) {

                addTvSidebarFocusFeedback(
                    tvSport
                );

                tvSport.setOnClickListener(
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            openLiveTv();
                        }
                    }
                );
            }
        }

        /* First button under the pill nav. */
        final View belowNav =
            sportVisible
                ? tvSport
                : tvSettings;

        if (tvSettings != null) {

            tvSettings.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openTvProfileOrLogin();
                    }
                }
            );
        }

        /*
         * The vertical PillBottomNavView owns Home/Search/Movies/Series/
         * Downloads. These key bridges make the bottom of that generated list
         * connect cleanly to the separate Settings row.
         */
        if (
            mobilePillNav != null
            && mobilePillNav.getItemCount() > 0
        ) {

            final int lastIndex =
                mobilePillNav.getItemCount() - 1;

            final View lastNavItem =
                mobilePillNav.getItemView(
                    lastIndex
                );

            if (
                lastNavItem != null
                && tvSettings != null
            ) {

                lastNavItem.setOnKeyListener(
                    new View.OnKeyListener() {
                        @Override
                        public boolean onKey(
                            View v,
                            int keyCode,
                            KeyEvent event
                        ) {

                            if (
                                event.getAction()
                                    == KeyEvent.ACTION_DOWN
                                && keyCode
                                    == KeyEvent.KEYCODE_DPAD_DOWN
                            ) {
                                belowNav.requestFocus();
                                return true;
                            }

                            return false;
                        }
                    }
                );

                tvSettings.setOnKeyListener(
                    new View.OnKeyListener() {
                        @Override
                        public boolean onKey(
                            View v,
                            int keyCode,
                            KeyEvent event
                        ) {

                            if (
                                event.getAction()
                                    == KeyEvent.ACTION_DOWN
                                && keyCode
                                    == KeyEvent.KEYCODE_DPAD_UP
                            ) {
                                if (sportVisible) {
                                    tvSport.requestFocus();
                                } else {
                                    mobilePillNav.requestItemFocus(
                                        lastIndex
                                    );
                                }
                                return true;
                            }

                            return false;
                        }
                    }
                );

                if (sportVisible) {

                    tvSport.setOnKeyListener(
                        new View.OnKeyListener() {
                            @Override
                            public boolean onKey(
                                View v,
                                int keyCode,
                                KeyEvent event
                            ) {

                                if (
                                    event.getAction()
                                        != KeyEvent.ACTION_DOWN
                                ) {
                                    return false;
                                }

                                if (
                                    keyCode
                                        == KeyEvent.KEYCODE_DPAD_UP
                                ) {
                                    mobilePillNav.requestItemFocus(
                                        lastIndex
                                    );
                                    return true;
                                }

                                if (
                                    keyCode
                                        == KeyEvent.KEYCODE_DPAD_DOWN
                                ) {
                                    tvSettings.requestFocus();
                                    return true;
                                }

                                return false;
                            }
                        }
                    );
                }
            }
        }

        syncPillToPagerPage(
            binding.viewpager1 != null
                ? binding.viewpager1.getCurrentItem()
                : 0,
            false
        );
    }

    private boolean isTvDevice() {

        UiModeManager uiModeManager =
            (UiModeManager)
            getSystemService(
                Context.UI_MODE_SERVICE
            );

        return uiModeManager != null
            && uiModeManager.getCurrentModeType()
            == Configuration.UI_MODE_TYPE_TELEVISION;
    }

    private boolean isLargeScreenUi() {

        if (isTvDevice()) {
            return true;
        }

        /*
         * Samsung DeX is still a phone from Android's UI-mode point of view.
         * Detect Samsung's desktop configuration separately so DeX can keep
         * using Streamix's large/sidebar UI without turning an ordinary phone
         * in landscape into a TV layout.
         */
        if (isSamsungDexMode()) {
            return true;
        }

        try {
            Configuration configuration =
                getResources().getConfiguration();

            if (configuration == null) {
                return false;
            }

            /*
             * IMPORTANT:
             * screenWidthDp alone is not enough. A normal phone can become
             * wider than 840dp after rotation/display scaling. Requiring a
             * tablet-class smallest width prevents that false TV-mode switch.
             */
            return configuration.smallestScreenWidthDp >= 600
                && configuration.screenWidthDp >= 840;

        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean isSamsungDexMode() {
        try {
            Configuration configuration =
                getResources().getConfiguration();

            if (configuration == null) {
                return false;
            }

            java.lang.reflect.Field desktopModeField =
                configuration.getClass().getField(
                    "semDesktopModeEnabled"
                );

            int desktopMode =
                desktopModeField.getInt(configuration);

            /*
             * Samsung currently uses 1 for SEM_DESKTOP_MODE_ENABLED.
             * Reflection is wrapped in try/catch so non-Samsung Android
             * devices simply fall through to normal phone/tablet detection.
             */
            return desktopMode == 1;

        } catch (Throwable ignored) {
            return false;
        }
    }

    private void openMainProfileAvatar(
        View anchor
    ) {

        if (isLargeScreenUi()) {
            openTvProfileOrLogin();
            return;
        }

        if (StreamixSession.isLoggedIn(this)) {
            showStreamixMenu(anchor);
        } else {
            Intent intent =
                new Intent(
                    this,
                    LoginActivity.class
                );

            startActivity(intent);
        }
    }

    private void openTvProfileOrLogin() {

        if (StreamixSession.isLoggedIn(this)) {

            Intent intent =
                new Intent(
                    this,
                    ProfileActivity.class
                );

            startActivityForResult(
                intent,
                REQUEST_PROFILE_ACTIVITY
            );

        } else {

            Intent intent =
                new Intent(
                    this,
                    LoginActivity.class
                );

            startActivity(intent);
        }
    }

    private void setTvSidebarSelection(
        int page
    ) {

        if (!isLargeScreenUi()) {
            return;
        }

        syncPillToPagerPage(
            page,
            false
        );
    }

    private void addTvSidebarFocusFeedback(
        final View view
    ) {

        if (
            view == null
            || !isLargeScreenUi()
        ) {
            return;
        }

        final View contentTarget;

        if (
            view instanceof ViewGroup
            && ((ViewGroup) view).getChildCount() > 0
        ) {
            contentTarget =
                ((ViewGroup) view)
                    .getChildAt(0);
        } else {
            contentTarget = null;
        }

        view.setOnFocusChangeListener(
            new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(
                    View v,
                    boolean hasFocus
                ) {

                    v.refreshDrawableState();

                    if (contentTarget == null) {
                        return;
                    }

                    contentTarget
                        .animate()
                        .cancel();

                    if (hasFocus) {

                        contentTarget
                            .animate()
                            .translationX(
                                dpToPx(5)
                            )
                            .alpha(1f)
                            .setDuration(180L)
                            .setInterpolator(
                                new DecelerateInterpolator()
                            )
                            .start();

                    } else {

                        contentTarget
                            .animate()
                            .translationX(0f)
                            .alpha(0.78f)
                            .setDuration(160L)
                            .setInterpolator(
                                new DecelerateInterpolator()
                            )
                            .start();
                    }
                }
            }
        );
    }

    private String getActiveAvatarUrl() {

        if (!StreamixSession.isLoggedIn(this)) {
            return "";
        }

        if (StreamixSession.hasSelectedProfile(this)) {

            String profileAvatar =
                StreamixSession.getSelectedProfileAvatar(this);

            if (
                profileAvatar != null
                && !profileAvatar.trim().isEmpty()
                && !"null".equalsIgnoreCase(profileAvatar.trim())
            ) {
                return profileAvatar.trim();
            }

            return "";
        }

        String accountAvatar =
            StreamixSession.getAvatarUrl(this);

        return accountAvatar != null
            ? accountAvatar.trim()
            : "";
    }

    private void openReelsActivity() {
        if (StreamixSession.isSelectedProfileKids(this)) {
            Toast.makeText(this, "Reels are unavailable in Kids Mode", Toast.LENGTH_SHORT).show();
            return;
        }

        if (streamixMenuPopup != null) {
            try {
                streamixMenuPopup.dismiss();
            } catch (Exception ignored) {
            }
        }

        Intent reelsIntent =
            new Intent(
                MainActivity.this,
                ReelsActivity.class
            );

        startActivity(reelsIntent);
    }

    private void installReelsDrawerEntry(View menuView) {
        if (menuView == null) {
            return;
        }

        if (StreamixSession.isSelectedProfileKids(this)) {
            View existingKidsReels = menuView.findViewById(R.id.menuReels);
            if (existingKidsReels != null) {
                existingKidsReels.setVisibility(View.GONE);
            }
            return;
        }

        /*
         * If you later place menuReels directly in popup_streamix_menu.xml,
         * this method detects it and only binds the click listener.
         */
        View existing =
            menuView.findViewById(
                R.id.menuReels
            );

        if (existing != null) {
            existing.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openReelsActivity();
                    }
                }
            );
            return;
        }

        ViewGroup list =
            (ViewGroup) menuView.findViewById(
                R.id.linear2
            );

        if (list == null) {
            return;
        }

        View reelsRow =
            getLayoutInflater().inflate(
                R.layout.item_drawer_reels,
                list,
                false
            );

        View liveTv =
            menuView.findViewById(
                R.id.menuLiveTv
            );

        int insertIndex =
            liveTv != null
                ? list.indexOfChild(liveTv) + 1
                : list.getChildCount();

        insertIndex =
            Math.max(
                0,
                Math.min(
                    insertIndex,
                    list.getChildCount()
                )
            );

        list.addView(
            reelsRow,
            insertIndex
        );

        reelsRow.setOnClickListener(
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openReelsActivity();
                }
            }
        );
    }

    private void applyReelsQuickActionVisual(View button) {
        if (button == null) {
            return;
        }

        ImageView image =
            findFirstImageView(
                button
            );

        if (image != null) {
            image.setImageResource(
                R.drawable.ic_reels_nav
            );
            image.setColorFilter(
                ContextCompat.getColor(
                    this,
                    R.color.streamix
                )
            );
        } else if (button instanceof ImageView) {
            ImageView direct =
                (ImageView) button;
            direct.setImageResource(
                R.drawable.ic_reels_nav
            );
            direct.setColorFilter(
                ContextCompat.getColor(
                    this,
                    R.color.streamix
                )
            );
        }

        TextView label =
            findFirstTextView(
                button
            );

        if (label != null) {
            label.setText("Reels");
        } else if (button instanceof TextView) {
            ((TextView) button).setText("Reels");
        }
    }

    private ImageView findFirstImageView(View root) {
        if (root instanceof ImageView) {
            return (ImageView) root;
        }

        if (!(root instanceof ViewGroup)) {
            return null;
        }

        ViewGroup group =
            (ViewGroup) root;

        for (int i = 0; i < group.getChildCount(); i++) {
            ImageView found =
                findFirstImageView(
                    group.getChildAt(i)
                );

            if (found != null) {
                return found;
            }
        }

        return null;
    }

    private TextView findFirstTextView(View root) {
        if (root instanceof TextView) {
            return (TextView) root;
        }

        if (!(root instanceof ViewGroup)) {
            return null;
        }

        ViewGroup group =
            (ViewGroup) root;

        for (int i = 0; i < group.getChildCount(); i++) {
            TextView found =
                findFirstTextView(
                    group.getChildAt(i)
                );

            if (found != null) {
                return found;
            }
        }

        return null;
    }

    private boolean requiresProtectedProfileUnlock() {
        if (!StreamixSession.isLoggedIn(this)) {
            return false;
        }

        int profileId = StreamixSession.getSelectedProfileId(this);
        return profileId > 0
            && StreamixSession.isSelectedProfilePinProtected(this)
            && !StreamixProfileAccess.hasActiveToken(profileId);
    }

    private void applyCountryDrawerRows(View menuView) {
        if (menuView == null) {
            return;
        }

        final String code = StreamixRegion.getCode(this);
        final String name = StreamixRegion.nameFor(code);
        boolean global = StreamixRegion.GLOBAL.equals(code);

        // Row 1 used to be a fixed "Nigeria Movies" shortcut. It now follows
        // the viewer's country.
        View countryRow = menuView.findViewById(R.id.menuNigeriaMovies);

        if (countryRow != null) {
            if (global) {
                countryRow.setVisibility(View.GONE);
            } else {
                countryRow.setVisibility(View.VISIBLE);
                setDrawerRowLabel(countryRow, StreamixRegion.flagFor(code) + "  " + name + " Movies");
                countryRow.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openCountrySeeAll(name + " Movies", code, "movie");
                    }
                });
            }
        }

        // Row 4 becomes the way to change country.
        View changeRow = menuView.findViewById(R.id.menuUsMovies);

        if (changeRow != null) {
            setDrawerRowLabel(changeRow, "\uD83C\uDF0D  Country: " + name + "  \u00B7  Change");
            changeRow.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    CountryPickerDialog.show(
                        MainActivity.this,
                        false,
                        new CountryPickerDialog.Listener() {
                            @Override
                            public void onDone(boolean changed) {
                                // Rebuild Home so every row, rail and YouTube shelf
                                // follows the new country.
                                if (changed) recreate();
                            }
                        });
                }
            });
        }
    }

    /** Sets a drawer row's text and hides its old flag icon, whichever way the row is built. */
    private void setDrawerRowLabel(View row, String label) {
        if (row instanceof TextView) {
            TextView text = (TextView) row;
            text.setText(label);
            text.setCompoundDrawablesWithIntrinsicBounds(0, 0, 0, 0);
            return;
        }

        TextView text = findFirstTextView(row);

        if (text != null) {
            text.setText(label);
        }

        ImageView icon = findFirstImageView(row);

        if (icon != null) {
            icon.setVisibility(View.GONE);
        }
    }

    /**
     * The drawer row that opens the sports page used to read "Live TV".
     * It is relabelled here (the row's XML is not touched) so people can tell
     * at a glance that it is the Sport page.
     */
    private void applySportDrawerEntry(View menuView) {
        if (menuView == null) {
            return;
        }

        View row = menuView.findViewById(R.id.menuLiveTv);

        if (row == null) {
            return;
        }

        TextView label = findFirstTextView(row);

        if (label != null) {
            label.setText("Sport");
        }

        ImageView icon = findFirstImageView(row);

        if (icon != null) {
            icon.setImageResource(R.drawable.ic_live_generic_sport);
        }

        row.setContentDescription("Sport");
    }

    private void applyKidsDrawerPolicy(View menuView) {
        if (menuView == null || !StreamixSession.isSelectedProfileKids(this)) {
            return;
        }

        int[] hiddenIds = new int[] {
            R.id.menuCommunity,
            R.id.menuLiveTv,
            R.id.menuRemoteTv,
            R.id.menuGenreHorror,
            R.id.menuGenreRomance,
            R.id.menuGenreThriller
        };

        for (int id : hiddenIds) {
            View view = menuView.findViewById(id);
            if (view != null) {
                view.setVisibility(View.GONE);
            }
        }
    }

    private void showStreamixMenu(View anchor) {

        View menuView = getLayoutInflater().inflate(
            R.layout.popup_streamix_menu,
            null
        );

        bindDrawerUser(menuView);
        installReelsDrawerEntry(menuView);
        applySportDrawerEntry(menuView);
        applyKidsDrawerPolicy(menuView);

        final View overlayRoot = menuView.findViewById(R.id.menuOverlayRoot);
        final View drawerPanel = menuView.findViewById(R.id.menuDrawerPanel);

        streamixMenuPopup = new PopupWindow(
            menuView,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            true
        );

        streamixMenuPopup.setOutsideTouchable(true);
        streamixMenuPopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        streamixMenuPopup.setClippingEnabled(false);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            streamixMenuPopup.setElevation(dpToPx(10));
        }

        View menuClose = menuView.findViewById(R.id.menuClose);

        menuClose.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeStreamixMenu(drawerPanel, overlayRoot);
            }
        });

        overlayRoot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeStreamixMenu(drawerPanel, overlayRoot);
            }
        });

        drawerPanel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // Prevent outside tap closing when tapping inside drawer.
            }
        });

        menuView.findViewById(R.id.menuNigeriaMovies).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openCountrySeeAll("Nigeria Movies", "NG", "movie");
            }
        });

        menuView.findViewById(R.id.menuKoreanTv).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openCountrySeeAll("Korean TV Shows", "KR", "tv");
            }
        });

        menuView.findViewById(R.id.menuIndianMovies).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openCountrySeeAll("Indian Movies", "IN", "movie");
            }
        });

        menuView.findViewById(R.id.menuUsMovies).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openCountrySeeAll("US Movies", "US", "movie");
            }
        });

        applyCountryDrawerRows(menuView);

        /*
         * Countries / Genres are now collapsible tree groups instead of a
         * flat list. Countries starts expanded (it was always-visible
         * before this change); Genres starts collapsed since it's new.
         */
        setupExpandableMenuGroup(
            menuView.findViewById(R.id.menuCountriesHeader),
            (TextView) menuView.findViewById(R.id.menuCountriesChevron),
            menuView.findViewById(R.id.menuCountriesList),
            true
        );

        setupExpandableMenuGroup(
            menuView.findViewById(R.id.menuGenresHeader),
            (TextView) menuView.findViewById(R.id.menuGenresChevron),
            menuView.findViewById(R.id.menuGenresList),
            false
        );

        menuView.findViewById(R.id.menuGenreAction).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openGenreSeeAll("Action", "movie_action");
            }
        });

        menuView.findViewById(R.id.menuGenreHorror).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openGenreSeeAll("Horror", "movie_horror");
            }
        });

        menuView.findViewById(R.id.menuGenreComedy).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openGenreSeeAll("Comedy", "movie_comedy");
            }
        });

        menuView.findViewById(R.id.menuGenreRomance).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openGenreSeeAll("Romance", "movie_romance");
            }
        });

        menuView.findViewById(R.id.menuGenreThriller).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openGenreSeeAll("Thriller", "movie_thriller");
            }
        });

        menuView.findViewById(R.id.menuGenreSciFi).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openGenreSeeAll("Sci-Fi & Fantasy", "movie_scifi_fantasy");
            }
        });

        menuView.findViewById(R.id.menuGenreAnimation).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openGenreSeeAll("Animation", "movie_animation");
            }
        });

        menuView.findViewById(R.id.menuGenreDocumentary).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openGenreSeeAll("Documentary", "movie_documentary");
            }
        });

        View menuWatchlist = menuView.findViewById(R.id.menuWatchlist);

        if (menuWatchlist != null) {
            menuWatchlist.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openWatchlistSeeAll();
                }
            });
        }

        View menuLiveTv = menuView.findViewById(R.id.menuLiveTv);

        if (menuLiveTv != null) {
            menuLiveTv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openLiveTv();
                }
            });
        }

        View menuCommunity = menuView.findViewById(R.id.menuCommunity);

        if (menuCommunity != null) {
            menuCommunity.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openCommunity();
                }
            });
        }
        
        View menuRemoteTv =
            menuView.findViewById(
                R.id.menuRemoteTv
            );

        if (menuRemoteTv != null) {
            menuRemoteTv.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openRemoteTvWithPremiumCheck();
                    }
                }
            );
        }

        View menuSettings = menuView.findViewById(R.id.menuSettings);

if (menuSettings != null) {
	menuSettings.setOnClickListener(new View.OnClickListener() {
		@Override
		public void onClick(View v) {
			openSettings();
		}
	});
}

        streamixMenuPopup.showAtLocation(
            binding.getRoot(),
            Gravity.NO_GRAVITY,
            0,
            0
        );

        overlayRoot.setAlpha(0f);

        drawerPanel.post(new Runnable() {
            @Override
            public void run() {
                drawerPanel.setTranslationX(drawerPanel.getWidth());

                overlayRoot.animate()
                    .alpha(1f)
                    .setDuration(180L)
                    .start();

                drawerPanel.animate()
                    .translationX(0f)
                    .setDuration(260L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
            }
        });
    }

    private void closeStreamixMenu(final View drawerPanel, final View overlayRoot) {

        if (drawerPanel == null || overlayRoot == null) {
            if (streamixMenuPopup != null) {
                streamixMenuPopup.dismiss();
            }
            return;
        }

        overlayRoot.animate()
            .alpha(0f)
            .setDuration(180L)
            .start();

        drawerPanel.animate()
            .translationX(drawerPanel.getWidth())
            .setDuration(220L)
            .setInterpolator(new DecelerateInterpolator())
            .withEndAction(new Runnable() {
                @Override
                public void run() {
                    if (streamixMenuPopup != null) {
                        streamixMenuPopup.dismiss();
                    }
                }
            })
            .start();
    }

    private int dpToPx(int dp) {
        return (int) (
            dp * getResources().getDisplayMetrics().density + 0.5f
        );
    }

    private void openCountrySeeAll(String title, String countryCode, String mediaType) {

        if (streamixMenuPopup != null) {
            streamixMenuPopup.dismiss();
        }

        Intent intent = new Intent(this, SeeAllActivity.class);
        intent.putExtra("category_title", title);
        intent.putExtra("category_key", "country_filter");
        intent.putExtra("country_code", countryCode);
        intent.putExtra("country_name", title);
        intent.putExtra("country_media_type", mediaType);
        startActivity(intent);
    }

    private void openGenreSeeAll(String title, String genreKey) {

        if (streamixMenuPopup != null) {
            streamixMenuPopup.dismiss();
        }

        Intent intent = new Intent(this, SeeAllActivity.class);
        intent.putExtra("category_title", title);
        intent.putExtra("category_key", "genre_filter");
        intent.putExtra("genre_key", genreKey);
        intent.putExtra("genre_name", title);
        startActivity(intent);
        // NOTE: SeeAllActivity needs to know how to handle
        // category_key == "genre_filter" — wire up genre-based fetching
        // there the same way "country_filter" is handled today.
    }

    /**
     * Turns a header row + chevron + child list into a collapsible
     * "tree" group: tapping the header toggles the child list's
     * visibility and rotates the chevron to reflect the new state.
     */
    private void setupExpandableMenuGroup(
        final View header,
        final TextView chevron,
        final View list,
        boolean startExpanded
    ) {
        list.setVisibility(startExpanded ? View.VISIBLE : View.GONE);
        chevron.setRotation(startExpanded ? 90f : 0f);

        header.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean expanding = list.getVisibility() != View.VISIBLE;

                list.setVisibility(expanding ? View.VISIBLE : View.GONE);

                chevron.animate()
                    .rotation(expanding ? 90f : 0f)
                    .setDuration(180L)
                    .start();
            }
        });
    }

    private void showPremiumUpgradeDialog() {

        if (isFinishing()) {
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1 && isDestroyed()) {
            return;
        }

        if (premiumDialog != null && premiumDialog.isShowing()) {
            return;
        }

        premiumDialog = new Dialog(this);
        premiumDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        premiumDialog.setContentView(R.layout.dialog_premium_upgrade);
        premiumDialog.setCancelable(true);

        Window window = premiumDialog.getWindow();

        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT
            );

            WindowManager.LayoutParams params = window.getAttributes();
            params.dimAmount = 0.55f;
            window.setAttributes(params);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }

        final View card = premiumDialog.findViewById(R.id.premiumDialogCard);
        TextView close = premiumDialog.findViewById(R.id.premiumClose);
        TextView upgrade = premiumDialog.findViewById(R.id.btnUpgradePremium);
        TextView telegram = premiumDialog.findViewById(R.id.btnJoinTelegram);

        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closePremiumDialog(card);
            }
        });

        upgrade.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPremiumPaymentPage();
            }
        });

        telegram.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openDeveloperDonation();
            }
        });

        premiumDialog.show();
        upgrade.requestFocus();

        card.setScaleX(0.88f);
        card.setScaleY(0.88f);
        card.setAlpha(0f);

        card.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(260L)
            .setInterpolator(new DecelerateInterpolator())
            .start();
    }

    private void closePremiumDialog(final View card) {

        if (premiumDialog == null || !premiumDialog.isShowing()) {
            return;
        }

        if (card == null) {
            premiumDialog.dismiss();
            return;
        }

        card.animate()
            .scaleX(0.92f)
            .scaleY(0.92f)
            .alpha(0f)
            .setDuration(180L)
            .withEndAction(new Runnable() {
                @Override
                public void run() {
                    if (premiumDialog != null && premiumDialog.isShowing()) {
                        premiumDialog.dismiss();
                    }
                }
            })
            .start();
    }

    private void openDeveloperDonation() {

        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setData(Uri.parse("https://t.me/streamixchat"));
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(
                this,
                "Unable to open Telegram",
                Toast.LENGTH_SHORT
            ).show();
        }
    }

    private void loadUserAvatar(ImageView imageView, String avatarUrl, int fallbackDrawable) {

        if (imageView == null) {
            return;
        }

        try {
            Glide.with(this).clear(imageView);
        } catch (Exception ignored) {
        }

        if (!StreamixSession.isLoggedIn(this)) {
            imageView.setImageResource(fallbackDrawable);
            return;
        }

        if (
            avatarUrl == null
            || avatarUrl.trim().isEmpty()
            || avatarUrl.equals("null")
        ) {
            imageView.setImageResource(fallbackDrawable);
            return;
        }

        try {
            Glide.with(this)
                .load(avatarUrl)
                .placeholder(fallbackDrawable)
                .error(fallbackDrawable)
                .circleCrop()
                .into(imageView);
        } catch (Exception e) {
            imageView.setImageResource(fallbackDrawable);
        }
    }

    private void updateHomeUserAvatar() {

        if (
            binding == null
            || binding.profileAvatar == null
        ) {
            return;
        }

        int accountFallback =
            isLargeScreenUi()
            ? R.drawable.tv_ic_profile
            : R.drawable.icon_person_3_round;

        StreamixProfileAvatar.bindActiveAvatar(
            this,
            binding.profileAvatar,
            accountFallback
        );

        String description;

        if (!StreamixSession.isLoggedIn(this)) {
            description = "Sign in to Streamix";

        } else if (StreamixSession.hasSelectedProfile(this)) {

            String profileName =
                StreamixSession.getSelectedProfileName(this);

            if (
                profileName == null
                || profileName.trim().isEmpty()
            ) {
                profileName = "Profile";
            }

            description =
                "Open "
                + profileName.trim()
                + " profile";

        } else {
            description = "Open profile";
        }

        binding.profileAvatar.setContentDescription(description);
    }

    private void playIncomingProfilePortalHandoff() {

        final Intent launchIntent = getIntent();

        if (
            launchIntent == null
            || !launchIntent.getBooleanExtra(
                ChooseProfileActivity.EXTRA_PROFILE_PORTAL_HANDOFF,
                false
            )
        ) {
            return;
        }

        /*
         * Consume immediately so an Activity recreation cannot replay the portal.
         */
        final int requestedStartSize =
            launchIntent.getIntExtra(
                ChooseProfileActivity.EXTRA_PROFILE_PORTAL_START_SIZE,
                0
            );

        launchIntent.removeExtra(ChooseProfileActivity.EXTRA_PROFILE_PORTAL_HANDOFF);
        launchIntent.removeExtra(ChooseProfileActivity.EXTRA_PROFILE_PORTAL_START_SIZE);

        if (binding == null || binding.profileAvatar == null) {
            ChooseProfileActivity.consumeProfilePortalHandoffBitmap();
            return;
        }

        final ImageView destination = binding.profileAvatar;

        destination.animate().cancel();
        destination.setAlpha(0f);
        destination.setScaleX(0.92f);
        destination.setScaleY(0.92f);

        destination.post(
            new Runnable() {
                @Override
                public void run() {

                    if (
                        isFinishing()
                        || (
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1
                            && isDestroyed()
                        )
                    ) {
                        destination.setAlpha(1f);
                        destination.setScaleX(1f);
                        destination.setScaleY(1f);
                        ChooseProfileActivity.consumeProfilePortalHandoffBitmap();
                        return;
                    }

                    final View root = findViewById(android.R.id.content);

                    if (
                        !(root instanceof ViewGroup)
                        || root.getWidth() <= 0
                        || root.getHeight() <= 0
                        || destination.getWidth() <= 0
                        || destination.getHeight() <= 0
                    ) {
                        destination.setAlpha(1f);
                        destination.setScaleX(1f);
                        destination.setScaleY(1f);
                        ChooseProfileActivity.consumeProfilePortalHandoffBitmap();
                        return;
                    }

                    final ViewGroup rootGroup = (ViewGroup) root;
                    final int[] rootLocation = new int[2];
                    final int[] destinationLocation = new int[2];

                    root.getLocationOnScreen(rootLocation);
                    destination.getLocationOnScreen(destinationLocation);

                    int destinationMax =
                        Math.max(destination.getWidth(), destination.getHeight());

                    final int startSize =
                        Math.max(
                            destinationMax,
                            requestedStartSize > 0
                                ? requestedStartSize
                                : destinationMax * 3
                        );

                    final FrameLayout overlay = new FrameLayout(MainActivity.this);
                    overlay.setClickable(true);
                    overlay.setFocusable(true);
                    overlay.setClipChildren(false);
                    overlay.setClipToPadding(false);

                    final View scrim = new View(MainActivity.this);
                    scrim.setBackgroundColor(Color.BLACK);
                    scrim.setAlpha(1f);
                    overlay.addView(
                        scrim,
                        new FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                    );

                    final ImageView movingAvatar = new ImageView(MainActivity.this);
                    movingAvatar.setScaleType(ImageView.ScaleType.FIT_XY);
                    movingAvatar.setPivotX(0f);
                    movingAvatar.setPivotY(0f);
                    movingAvatar.setElevation(dpToPx(isLargeScreenUi() ? 28 : 20));

                    Bitmap handoffBitmap =
                        ChooseProfileActivity.consumeProfilePortalHandoffBitmap();

                    if (handoffBitmap != null && !handoffBitmap.isRecycled()) {
                        movingAvatar.setImageBitmap(handoffBitmap);
                    } else {
                        int fallback =
                            isLargeScreenUi()
                            ? R.drawable.tv_ic_profile
                            : R.drawable.icon_person_3_round;

                        StreamixProfileAvatar.bindActiveAvatar(
                            MainActivity.this,
                            movingAvatar,
                            fallback
                        );
                    }

                    FrameLayout.LayoutParams avatarParams =
                        new FrameLayout.LayoutParams(startSize, startSize);

                    overlay.addView(movingAvatar, avatarParams);

                    float startX = (root.getWidth() - startSize) / 2f;
                    float startY = (root.getHeight() - startSize) / 2f;

                    movingAvatar.setX(startX);
                    movingAvatar.setY(startY);

                    rootGroup.addView(
                        overlay,
                        new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    );

                    final float destinationX =
                        destinationLocation[0] - rootLocation[0];

                    final float destinationY =
                        destinationLocation[1] - rootLocation[1];

                    final float destinationScaleX =
                        destination.getWidth() / (float) startSize;

                    final float destinationScaleY =
                        destination.getHeight() / (float) startSize;

                    destination
                        .animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setStartDelay(250L)
                        .setDuration(170L)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();

                    AnimatorSet portalLanding = new AnimatorSet();
                    portalLanding.playTogether(
                        ObjectAnimator.ofFloat(
                            movingAvatar,
                            View.X,
                            startX,
                            destinationX
                        ),
                        ObjectAnimator.ofFloat(
                            movingAvatar,
                            View.Y,
                            startY,
                            destinationY
                        ),
                        ObjectAnimator.ofFloat(
                            movingAvatar,
                            View.SCALE_X,
                            1f,
                            destinationScaleX
                        ),
                        ObjectAnimator.ofFloat(
                            movingAvatar,
                            View.SCALE_Y,
                            1f,
                            destinationScaleY
                        ),
                        ObjectAnimator.ofFloat(
                            scrim,
                            View.ALPHA,
                            1f,
                            0f
                        )
                    );

                    portalLanding.setDuration(isLargeScreenUi() ? 470L : 420L);
                    portalLanding.setInterpolator(new DecelerateInterpolator(1.45f));
                    portalLanding.addListener(
                        new AnimatorListenerAdapter() {
                            @Override
                            public void onAnimationEnd(Animator animation) {
                                destination.setAlpha(1f);
                                destination.setScaleX(1f);
                                destination.setScaleY(1f);

                                try {
                                    ViewGroup parent = (ViewGroup) overlay.getParent();
                                    if (parent != null) {
                                        parent.removeView(overlay);
                                    }
                                } catch (Throwable ignored) {
                                }
                            }

                            @Override
                            public void onAnimationCancel(Animator animation) {
                                onAnimationEnd(animation);
                            }
                        }
                    );

                    portalLanding.start();
                }
            }
        );
    }

    private String getUserDisplayName() {

        if (!StreamixSession.isLoggedIn(this)) {
            return "Login";
        }

        String name = StreamixSession.getName(this);
        String email = StreamixSession.getEmail(this);

        if (name != null) {
            name = name.trim();
        }

        if (
            name != null
            && !name.isEmpty()
            && !name.equals("null")
            && !name.equalsIgnoreCase("Streamix User")
        ) {

            String[] parts = name.split("\\s+");

            if (
                parts.length > 0
                && !parts[0].trim().isEmpty()
            ) {
                return parts[0].trim();
            }

            return name;
        }

        if (
            email != null
            && !email.trim().isEmpty()
            && email.contains("@")
        ) {
            return email.substring(0, email.indexOf("@"));
        }

        return "Login";
    }

    private void bindDrawerUser(View menuView) {

        if (menuView == null) {
            return;
        }

        ImageView menuAvatar = menuView.findViewById(R.id.menuAvatar);
        TextView menuUserName = menuView.findViewById(R.id.menuUserName);
        TextView menuProBadge = menuView.findViewById(R.id.menuProBadge);

        String displayName = StreamixProfileAvatar.getActiveDisplayName(this);

        if (menuUserName != null) {
            menuUserName.setText(displayName);
        }

        if (menuProBadge != null) {

            if (StreamixSession.isSelectedProfileKids(this)) {
                menuProBadge.setVisibility(View.VISIBLE);
                menuProBadge.setText("KIDS");
            } else if (
                StreamixSession.isLoggedIn(this)
                && StreamixSession.isPro(this)
            ) {
                menuProBadge.setVisibility(View.VISIBLE);
                menuProBadge.setText("PRO");
            } else {
                menuProBadge.setVisibility(View.GONE);
            }
        }

        StreamixProfileAvatar.bindActiveAvatar(
            this,
            menuAvatar,
            R.drawable.icon_person_3_round
        );

        View.OnClickListener profileClick =
            new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openProfileFromDrawer();
                }
            };

        if (menuAvatar != null) {
            menuAvatar.setClickable(true);
            menuAvatar.setOnClickListener(profileClick);
        }

        if (menuUserName != null) {
            menuUserName.setClickable(true);
            menuUserName.setOnClickListener(profileClick);
        }

        if (menuProBadge != null) {
            menuProBadge.setClickable(true);
            menuProBadge.setOnClickListener(profileClick);
        }
    }

    private void openWatchlistSeeAll() {

        if (streamixMenuPopup != null) {
            streamixMenuPopup.dismiss();
        }

        if (!StreamixSession.isLoggedIn(this)) {
            Intent intent = new Intent(this, LoginActivity.class);
            startActivity(intent);
            return;
        }

        Intent intent = new Intent(this, SeeAllActivity.class);
        intent.putExtra("category_title", "My Watchlist");
        intent.putExtra("category_key", "watchlist");
        intent.putExtra("source", "watchlist");
        startActivity(intent);
    }

    private void openLiveTv() {

        if (StreamixSession.isSelectedProfileKids(this)) {
            Toast.makeText(this, "Sport is unavailable in Kids Mode", Toast.LENGTH_SHORT).show();
            return;
        }

        if (streamixMenuPopup != null) {
            streamixMenuPopup.dismiss();
        }

        Intent intent = new Intent(this, LiveTvActivity.class);
        startActivity(intent);
    }

    private void openCommunity() {

        if (StreamixSession.isSelectedProfileKids(this)) {
            Toast.makeText(this, "Community is unavailable in Kids Mode", Toast.LENGTH_SHORT).show();
            return;
        }

        if (streamixMenuPopup != null) {
            streamixMenuPopup.dismiss();
        }

        if (!StreamixSession.isLoggedIn(this)) {
            Intent intent = new Intent(this, LoginActivity.class);
            startActivity(intent);
            return;
        }

        Intent intent = new Intent(this, CommunityActivity.class);
        startActivity(intent);
    }
    
    private void refreshLiveEntitlement() {

        if (!StreamixSession.isLoggedIn(this)) {
            StreamixRemoteManager.onEntitlementChanged(this);
            return;
        }

        StreamixEntitlementManager.refresh(
            this,
            true,
            new StreamixEntitlementManager.Callback() {
                @Override
                public void onResult(
                    boolean premium,
                    boolean verified,
                    String message
                ) {
                    if (isFinishing()) {
                        return;
                    }

                    if (
                        Build.VERSION.SDK_INT
                        >= Build.VERSION_CODES.JELLY_BEAN_MR1
                        && isDestroyed()
                    ) {
                        return;
                    }

                    updateHomeUserAvatar();

                    if (verified) {
                        StreamixRemoteManager.onEntitlementChanged(
                            MainActivity.this
                        );
                    } else if (!StreamixSession.isPro(MainActivity.this)) {
                        StreamixRemoteManager.onEntitlementChanged(
                            MainActivity.this
                        );
                    }
                }
            }
        );
    }


    private void openRemoteTvWithPremiumCheck() {

        if (StreamixSession.isSelectedProfileKids(this)) {
            Toast.makeText(this, "Remote TV is unavailable in Kids Mode", Toast.LENGTH_SHORT).show();
            return;
        }

        if (streamixMenuPopup != null) {
            try {
                streamixMenuPopup.dismiss();
            } catch (Exception ignored) {
            }

            streamixMenuPopup = null;
        }

        if (!StreamixSession.isLoggedIn(this)) {
            startActivity(
                new Intent(
                    this,
                    LoginActivity.class
                )
            );
            return;
        }

        /*
         * Cached-first Remote TV UX:
         *
         * Do not wait for /auth/me here and do not show the old
         * "Checking Premium access..." toast.
         *
         * RemoteTvActivity immediately uses StreamixSession.isPro(), then
         * refreshes entitlement silently in the background. If that refresh
         * downgrades the account, its glass lock overlay takes over.
         */
        startActivity(
            new Intent(
                MainActivity.this,
                RemoteTvActivity.class
            )
        );
    }


    private void openSettings() {
	if (streamixMenuPopup != null) {
		streamixMenuPopup.dismiss();
	}


		

	Intent intent = new Intent(this, SettingsActivity.class);
	startActivity(intent);
}

    private void openProfileFromDrawer() {

        if (streamixMenuPopup != null) {
            streamixMenuPopup.dismiss();
        }

        if (!StreamixSession.isLoggedIn(this)) {
            Intent intent = new Intent(this, LoginActivity.class);
            startActivity(intent);
            return;
        }

        Intent intent = new Intent(
            this,
            ProfileActivity.class
        );

        startActivityForResult(
            intent,
            REQUEST_PROFILE_ACTIVITY
        );
    }

    private boolean isOfflineDownloadsIntent(
        Intent sourceIntent
    ) {
        return sourceIntent != null
            && sourceIntent.getBooleanExtra(
                "open_download_fragment",
                false
            );
    }

    private void handleIncomingNavigation(Intent sourceIntent) {

        if (sourceIntent == null) {
            return;
        }

        /*
         * Background/process-dead FCM notifications use the backend
         * click_action STREAMIX_NOTIFICATION_OPEN. Firebase places the data
         * fields into this launch Intent when the viewer taps the system
         * notification. Handle that before the existing download navigation.
         */
        if (handleNotificationNavigation(sourceIntent)) {
            return;
        }

        boolean openDownload =
            sourceIntent.getBooleanExtra(
                "open_download_fragment",
                false
            );

        if (!openDownload) {
            return;
        }

        if (
            premiumDialog != null
            && premiumDialog.isShowing()
        ) {
            try {
                premiumDialog.dismiss();
            } catch (Exception ignored) {
            }
        }

        Bundle extras = sourceIntent.getExtras();

        if (extras != null) {
            pendingDownloadRequest = new Bundle(extras);
            pendingDownloadRequest.remove("open_download_fragment");
        } else {
            pendingDownloadRequest = new Bundle();
        }

        if (
            binding != null
            && binding.viewpager1 != null
        ) {
            binding.viewpager1.setCurrentItem(4, false);
            syncPillToPagerPage(4, false);
        }
    }

    private boolean handleNotificationNavigation(
        Intent sourceIntent
    ) {
        if (!isNotificationOpenIntent(sourceIntent)) {
            return false;
        }

        launchedFromNotification = true;

        String deepLink =
            getNotificationStringExtra(
                sourceIntent,
                "deep_link"
            );

        String mediaType =
            normalizeNotificationMediaType(
                getNotificationStringExtra(
                    sourceIntent,
                    "media_type"
                )
            );

        int tmdbId =
            getNotificationIntExtra(
                sourceIntent,
                "tmdb_id"
            );

        String style =
            getNotificationStringExtra(
                sourceIntent,
                "style"
            );

        String imageMode =
            getNotificationStringExtra(
                sourceIntent,
                "image_mode"
            );

        String campaignId =
            getNotificationStringExtra(
                sourceIntent,
                "campaign_id"
            );

        Uri deepLinkUri = null;

        if (
            deepLink != null
            && !deepLink.trim().isEmpty()
        ) {
            try {
                deepLinkUri = Uri.parse(
                    deepLink.trim()
                );

                if (
                    "streamix".equalsIgnoreCase(
                        deepLinkUri.getScheme()
                    )
                ) {
                    String host =
                        deepLinkUri.getHost();

                    if (
                        "movie".equalsIgnoreCase(host)
                        || "tv".equalsIgnoreCase(host)
                    ) {
                        mediaType =
                            "tv".equalsIgnoreCase(host)
                            ? "tv"
                            : "movie";

                        if (tmdbId <= 0) {
                            java.util.List<String> segments =
                                deepLinkUri.getPathSegments();

                            if (
                                segments != null
                                && !segments.isEmpty()
                            ) {
                                tmdbId =
                                    parseNotificationPositiveInt(
                                        segments.get(0)
                                    );
                            }
                        }
                    }
                }

            } catch (Throwable ignored) {
                deepLinkUri = null;
            }
        }

        Log.i(
            "StreamixFCM",
            "[OPEN] Notification tapped"
            + " campaign="
            + safeNotificationLogValue(campaignId)
            + " style="
            + safeNotificationLogValue(style)
            + " imageMode="
            + safeNotificationLogValue(imageMode)
            + " mediaType="
            + mediaType
            + " tmdbId="
            + tmdbId
        );

        if (tmdbId > 0) {
            Intent detailIntent =
                new Intent(
                    MainActivity.this,
                    DetailsActivity.class
                );

            detailIntent.putExtra(
                "media_id",
                tmdbId
            );
            detailIntent.putExtra(
                "tmdb_id",
                tmdbId
            );
            detailIntent.putExtra(
                "media_type",
                mediaType
            );

            String title =
                getNotificationStringExtra(
                    sourceIntent,
                    "title"
                );

            if (
                title != null
                && !title.trim().isEmpty()
            ) {
                detailIntent.putExtra(
                    "title",
                    title.trim()
                );
            }

            detailIntent.putExtra(
                "notification_type",
                getNotificationStringExtra(
                    sourceIntent,
                    "type"
                )
            );
            detailIntent.putExtra(
                "notification_style",
                style
            );
            detailIntent.putExtra(
                "notification_image_mode",
                imageMode
            );
            detailIntent.putExtra(
                "notification_artwork_type",
                getNotificationStringExtra(
                    sourceIntent,
                    "artwork_type"
                )
            );
            detailIntent.putExtra(
                "notification_campaign_id",
                campaignId
            );

            if (deepLinkUri != null) {
                detailIntent.setData(
                    deepLinkUri
                );
            }

            clearNotificationNavigationIntent(
                sourceIntent
            );

            startActivity(
                detailIntent
            );

            return true;
        }

        /*
         * Announcements and multi-title campaigns may intentionally have no
         * single TMDB destination. In that case the notification still opens
         * Streamix Home, but we consume the FCM action so it is not replayed
         * after an Activity recreation.
         */
        clearNotificationNavigationIntent(
            sourceIntent
        );

        return true;
    }

    private boolean isNotificationOpenIntent(
        Intent sourceIntent
    ) {
        return sourceIntent != null
            && ACTION_STREAMIX_NOTIFICATION_OPEN.equals(
                sourceIntent.getAction()
            );
    }

    private String getNotificationStringExtra(
        Intent sourceIntent,
        String key
    ) {
        if (
            sourceIntent == null
            || key == null
        ) {
            return "";
        }

        try {
            Bundle extras =
                sourceIntent.getExtras();

            if (extras == null) {
                return "";
            }

            Object value =
                extras.get(key);

            return value != null
                ? String.valueOf(value).trim()
                : "";

        } catch (Throwable ignored) {
            return "";
        }
    }

    private int getNotificationIntExtra(
        Intent sourceIntent,
        String key
    ) {
        return parseNotificationPositiveInt(
            getNotificationStringExtra(
                sourceIntent,
                key
            )
        );
    }

    private int parseNotificationPositiveInt(
        String value
    ) {
        try {
            int parsed =
                Integer.parseInt(
                    value != null
                    ? value.trim()
                    : ""
                );

            return parsed > 0 ? parsed : 0;

        } catch (Throwable ignored) {
            return 0;
        }
    }

    private String normalizeNotificationMediaType(
        String value
    ) {
        return "tv".equalsIgnoreCase(
            value != null
            ? value.trim()
            : ""
        )
        ? "tv"
        : "movie";
    }

    private String safeNotificationLogValue(
        String value
    ) {
        if (
            value == null
            || value.trim().isEmpty()
        ) {
            return "none";
        }

        String clean = value.trim();

        return clean.length() <= 32
            ? clean
            : clean.substring(0, 32);
    }

    private void clearNotificationNavigationIntent(
        Intent sourceIntent
    ) {
        if (sourceIntent == null) {
            return;
        }

        sourceIntent.setAction(null);
        sourceIntent.setData(null);

        String[] keys = new String[] {
            "deep_link",
            "type",
            "style",
            "image_mode",
            "artwork_type",
            "media_type",
            "tmdb_id",
            "campaign_id",
            "image_url",
            "poster_url",
            "poster_urls",
            "media_items"
        };

        for (String key : keys) {
            sourceIntent.removeExtra(key);
        }
    }

    public Bundle consumePendingDownloadRequest() {

        Bundle request = pendingDownloadRequest;
        pendingDownloadRequest = null;

        Intent currentIntent = getIntent();

        if (currentIntent != null) {
            currentIntent.removeExtra("open_download_fragment");
        }

        return request;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingNavigation(intent);
    }

    private void openPremiumPaymentPage() {

        if (!StreamixSession.isLoggedIn(this)) {

            Intent loginIntent = new Intent(
                MainActivity.this,
                LoginActivity.class
            );

            startActivity(loginIntent);
            return;
        }

        final StreamixAccountApiClient paymentApi =
            new StreamixAccountApiClient(MainActivity.this);

        paymentApi.getSubscriptionPlans(
            new StreamixAccountApiClient.Callback<JSONObject>() {

                @Override
                public void onSuccess(JSONObject result) {

                    try {

                        JSONArray plans = null;

                        plans = result.optJSONArray("plans");

                        if (plans == null) {
                            plans = result.optJSONArray("data");
                        }

                        JSONObject dataObject = result.optJSONObject("data");

                        if (
                            plans == null
                            && dataObject != null
                        ) {

                            plans = dataObject.optJSONArray("plans");

                            if (plans == null) {
                                plans = dataObject.optJSONArray("items");
                            }
                        }

                        if (
                            plans == null
                            || plans.length() == 0
                        ) {

                            Toast.makeText(
                                MainActivity.this,
                                "No subscription plan is available yet.",
                                Toast.LENGTH_SHORT
                            ).show();

                            paymentApi.shutdown();
                            return;
                        }

                        JSONObject selectedPlan = null;

                        for (int i = 0; i < plans.length(); i++) {

                            JSONObject plan = plans.optJSONObject(i);

                            if (plan == null) {
                                continue;
                            }

                            int id = plan.optInt("id", 0);

                            if (id <= 0) {
                                continue;
                            }

                            boolean enabled =
                                plan.has("enabled")
                                ? plan.optBoolean("enabled", true)
                                : plan.has("is_active")
                                ? plan.optBoolean("is_active", true)
                                : true;

                            if (!enabled) {
                                continue;
                            }

                            selectedPlan = plan;
                            break;
                        }

                        if (selectedPlan == null) {

                            Toast.makeText(
                                MainActivity.this,
                                "No active subscription plan is available.",
                                Toast.LENGTH_SHORT
                            ).show();

                            paymentApi.shutdown();
                            return;
                        }

                        final int planId = selectedPlan.optInt("id", 0);

                        String planName =
                            selectedPlan.optString(
                                "name",
                                "Streamix Premium"
                            );

                        String currency =
                            selectedPlan.optString(
                                "currency",
                                ""
                            );

                        String price =
                            selectedPlan.optString(
                                "price",
                                selectedPlan.optString("amount", "")
                            );

                        Intent intent = new Intent(
                            MainActivity.this,
                            PaymentActivity.class
                        );

                        intent.putExtra(
                            PaymentActivity.EXTRA_PAYMENT_PURPOSE,
                            PaymentActivity.PURPOSE_SUBSCRIPTION
                        );

                        intent.putExtra(
                            PaymentActivity.EXTRA_PLAN_ID,
                            planId
                        );

                        intent.putExtra(
                            PaymentActivity.EXTRA_DISPLAY_TITLE,
                            planName
                        );

                        intent.putExtra(
                            PaymentActivity.EXTRA_DISPLAY_SUBTITLE,
                            "Watch on mobile and TV while helping keep Streamix active."
                        );

                        if (
                            price != null
                            && !price.trim().isEmpty()
                        ) {

                            String amountText =
                                (
                                    currency != null
                                    && !currency.trim().isEmpty()
                                )
                                ? currency.trim() + " " + price.trim()
                                : price.trim();

                            intent.putExtra(
                                PaymentActivity.EXTRA_AMOUNT_TEXT,
                                amountText
                            );
                        }

                        startActivityForResult(
                            intent,
                            7401
                        );

                        if (
                            premiumDialog != null
                            && premiumDialog.isShowing()
                        ) {
                            premiumDialog.dismiss();
                        }

                        paymentApi.shutdown();

                    } catch (Exception e) {

                        paymentApi.shutdown();

                        Toast.makeText(
                            MainActivity.this,
                            "Unable to load subscription plan.",
                            Toast.LENGTH_SHORT
                        ).show();
                    }
                }

                @Override
                public void onError(String error) {

                    paymentApi.shutdown();

                    Toast.makeText(
                        MainActivity.this,
                        error != null
                        ? error
                        : "Unable to load subscription plans.",
                        Toast.LENGTH_SHORT
                    ).show();
                }
            }
        );
    }

    private void refreshMainForProfileSwitch() {

        if (
            isFinishing()
            || binding == null
        ) {
            return;
        }

        if (streamixMenuPopup != null) {
            try {
                streamixMenuPopup.dismiss();
            } catch (Exception ignored) {
            }
            streamixMenuPopup = null;
        }

        updateHomeUserAvatar();

        try {
            FragmentManager manager = getSupportFragmentManager();

            java.util.List<Fragment> existing =
                new java.util.ArrayList<Fragment>(
                    manager.getFragments()
                );

            if (!existing.isEmpty()) {

                androidx.fragment.app.FragmentTransaction transaction =
                    manager.beginTransaction();

                for (Fragment fragment : existing) {
                    if (fragment != null) {
                        transaction.remove(fragment);
                    }
                }

                transaction.commitNowAllowingStateLoss();
            }

        } catch (Exception ignored) {
        }

        frag = new FragFragmentAdapter(
            getApplicationContext(),
            getSupportFragmentManager()
        );

        frag.setTabCount(5);
        binding.viewpager1.setAdapter(frag);
        binding.viewpager1.setOffscreenPageLimit(pagerOffscreenLimit());
        binding.viewpager1.setCurrentItem(0, false);

        syncPillToPagerPage(0, false);
        updateHomeUserAvatar();

        /*
         * Backend FCM ownership is profile-aware, so update the registration
         * whenever the viewer changes Streamix profile.
         */
        StreamixFcmManager.registerCurrentToken(this);
    }


    @Override
    public void onBackPressed() {

        /*
         * Back first closes transient Streamix UI. Only when MainActivity is
         * actually exposed do we ask the viewer whether the app should close.
         * This keeps the behavior identical on touch devices and Android TV.
         */
        if (
            streamixMenuPopup != null
            && streamixMenuPopup.isShowing()
        ) {
            try {
                streamixMenuPopup.dismiss();
            } catch (Exception ignored) {
            }
            streamixMenuPopup = null;
            return;
        }

        if (
            premiumDialog != null
            && premiumDialog.isShowing()
        ) {
            try {
                premiumDialog.dismiss();
            } catch (Exception ignored) {
            }
            return;
        }

        showExitConfirmationDialog();
    }

    private void showExitConfirmationDialog() {

        if (isFinishing()) {
            return;
        }

        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1
            && isDestroyed()
        ) {
            return;
        }

        if (
            exitDialog != null
            && exitDialog.isShowing()
        ) {
            return;
        }

        final boolean tvMode = isTvDevice();

        exitDialog = new Dialog(this);
        exitDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        exitDialog.setCancelable(true);
        exitDialog.setCanceledOnTouchOutside(!tvMode);

        FrameLayout scene = new FrameLayout(this);
        scene.setPadding(
            dpToPx(tvMode ? 24 : 18),
            dpToPx(tvMode ? 24 : 18),
            dpToPx(tvMode ? 24 : 18),
            dpToPx(tvMode ? 24 : 18)
        );

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(
            dpToPx(tvMode ? 30 : 24),
            dpToPx(tvMode ? 28 : 24),
            dpToPx(tvMode ? 30 : 24),
            dpToPx(tvMode ? 24 : 22)
        );

        GradientDrawable cardBackground = new GradientDrawable();
        cardBackground.setShape(GradientDrawable.RECTANGLE);
        cardBackground.setColor(Color.parseColor("#F20B0D10"));
        cardBackground.setCornerRadius(dpToPx(tvMode ? 22 : 20));
        cardBackground.setStroke(
            dpToPx(1),
            Color.parseColor("#34383F")
        );
        card.setBackground(cardBackground);

        TextView eyebrow = new TextView(this);
        eyebrow.setText("STREAMIX");
        eyebrow.setTextColor(ContextCompat.getColor(this, R.color.streamix));
        eyebrow.setTextSize(tvMode ? 12f : 11f);
        eyebrow.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        eyebrow.setLetterSpacing(0.12f);
        card.addView(
            eyebrow,
            new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        );

        TextView title = new TextView(this);
        title.setText("Leave Streamix?");
        title.setTextColor(Color.WHITE);
        title.setTextSize(tvMode ? 25f : 22f);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        titleParams.topMargin = dpToPx(8);
        card.addView(title, titleParams);

        TextView message = new TextView(this);
        message.setText("Your downloads and watch progress stay saved. You can return anytime.");
        message.setTextColor(Color.parseColor("#AEB2B8"));
        message.setTextSize(tvMode ? 15f : 14f);
        message.setLineSpacing(0f, 1.08f);
        LinearLayout.LayoutParams messageParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        messageParams.topMargin = dpToPx(8);
        card.addView(message, messageParams);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        actionsParams.topMargin = dpToPx(tvMode ? 26 : 22);
        card.addView(actions, actionsParams);

        final TextView stayButton = createExitDialogButton(
            "Stay",
            false,
            tvMode
        );

        final TextView leaveButton = createExitDialogButton(
            "Exit Streamix",
            true,
            tvMode
        );

        LinearLayout.LayoutParams actionButtonParams = new LinearLayout.LayoutParams(
            0,
            dpToPx(tvMode ? 52 : 48),
            1f
        );

        LinearLayout.LayoutParams leaveParams = new LinearLayout.LayoutParams(
            0,
            dpToPx(tvMode ? 52 : 48),
            1f
        );
        leaveParams.leftMargin = dpToPx(10);

        actions.addView(stayButton, actionButtonParams);
        actions.addView(leaveButton, leaveParams);

        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(
            tvMode ? dpToPx(520) : FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        );
        scene.addView(card, cardParams);

        exitDialog.setContentView(scene);

        Window window = exitDialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT
            );

            WindowManager.LayoutParams params = window.getAttributes();
            params.dimAmount = 0.72f;
            window.setAttributes(params);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }

        stayButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (exitDialog != null && exitDialog.isShowing()) {
                    exitDialog.dismiss();
                }
            }
        });

        leaveButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    if (exitDialog != null && exitDialog.isShowing()) {
                        exitDialog.dismiss();
                    }
                } catch (Exception ignored) {
                }

                finishAffinity();
            }
        });

        exitDialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialog) {
                exitDialog = null;
            }
        });

        exitDialog.show();

        card.setAlpha(0f);
        card.setScaleX(0.94f);
        card.setScaleY(0.94f);
        card.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(190L)
            .setInterpolator(new DecelerateInterpolator())
            .start();

        if (tvMode) {
            stayButton.post(new Runnable() {
                @Override
                public void run() {
                    stayButton.requestFocus();
                }
            });
        }
    }

    private TextView createExitDialogButton(
        String text,
        final boolean primary,
        boolean tvMode
    ) {

        final TextView button = new TextView(this);
        button.setText(text);
        button.setGravity(Gravity.CENTER);
        button.setTextSize(tvMode ? 15f : 14f);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(primary ? Color.BLACK : Color.WHITE);
        button.setClickable(true);
        button.setFocusable(true);
        button.setFocusableInTouchMode(false);
        button.setBackground(createExitActionBackground(primary, false));

        button.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                button.setBackground(
                    createExitActionBackground(primary, hasFocus)
                );

                button.animate()
                    .scaleX(hasFocus ? 1.035f : 1f)
                    .scaleY(hasFocus ? 1.035f : 1f)
                    .setDuration(120L)
                    .start();
            }
        });

        return button;
    }

    private GradientDrawable createExitActionBackground(
        boolean primary,
        boolean focused
    ) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setCornerRadius(dpToPx(13));

        if (primary) {
            drawable.setColor(
                focused
                ? Color.parseColor("#E7F85D")
                : ContextCompat.getColor(this, R.color.streamix)
            );
            drawable.setStroke(
                dpToPx(focused ? 2 : 1),
                focused
                ? Color.WHITE
                : Color.parseColor("#70FFFFFF")
            );
        } else {
            drawable.setColor(
                focused
                ? Color.parseColor("#272B31")
                : Color.parseColor("#171A1F")
            );
            drawable.setStroke(
                dpToPx(focused ? 2 : 1),
                focused
                ? ContextCompat.getColor(this, R.color.streamix)
                : Color.parseColor("#3A3E45")
            );
        }

        return drawable;
    }

    private void handleRemoteTvCommand(String command) {
        if (command == null) {
            return;
        }

        if (StreamixRemoteProtocol.COMMAND_HOME.equals(command)) {
            if (binding != null && binding.viewpager1 != null) {
                binding.viewpager1.setCurrentItem(0, true);
            }
            return;
        }

        if (StreamixRemoteProtocol.COMMAND_BACK.equals(command)) {
            onBackPressed();
            return;
        }

        StreamixRemoteManager.dispatchNavigationKey(this, command);
    }

    private StreamixMediaRouter.Request buildRemoteRouterRequest(
        StreamixRemoteMedia media
    ) {
        StreamixMediaRouter.Request request =
            new StreamixMediaRouter.Request();

        request.tmdbId = media.tmdbId;
        request.mediaType = media.mediaType;
        request.title = media.title;
        request.showTitle = media.showTitle;
        request.posterUrl = media.posterUrl;
        request.backdropUrl = media.backdropUrl;
        request.releaseDate = media.releaseDate;
        request.releaseYear = media.releaseYear;
        request.seasonNumber = media.seasonNumber;
        request.episodeNumber = media.episodeNumber;
        request.episodeTmdbId = media.episodeTmdbId;
        request.episodeTitle = media.episodeTitle;
        request.stillUrl = media.stillUrl;
        request.resumeSeconds = media.resumeSeconds;
        request.imdbId = media.imdbId;
        return request;
    }

    @Override
    protected void onDestroy() {

        StreamixRemoteManager.unregisterTvListener(remoteTvListener);

        if (exitDialog != null && exitDialog.isShowing()) {
            try {
                exitDialog.dismiss();
            } catch (Exception ignored) {
            }
        }

        exitDialog = null;

        if (premiumDialog != null && premiumDialog.isShowing()) {
            try {
                premiumDialog.dismiss();
            } catch (Exception ignored) {
            }
        }

        premiumDialog = null;

        if (streamixMenuPopup != null) {
            try {
                streamixMenuPopup.dismiss();
            } catch (Exception ignored) {
            }
        }

        streamixMenuPopup = null;

        super.onDestroy();
    }
    
    private void applyMainActivityOrientation() {
        try {
            int target;

            if (isTvDevice()) {
                target = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
            } else if (isLargeScreenUi()) {
                target = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
            } else {
                target = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
            }

            if (getRequestedOrientation() != target) {
                setRequestedOrientation(target);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        boolean largeNow = isLargeScreenUi();

        if (largeNow != lastLargeScreenUi) {
            lastLargeScreenUi = largeNow;
            recreate();
        }
    }
}
