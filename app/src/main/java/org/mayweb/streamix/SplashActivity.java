package org.mayweb.streamix;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;

import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.FirebaseApp;

import org.mayweb.streamix.settings.StreamixSettings;
import org.mayweb.streamix.torrent.TorrServerManager;

import java.util.Timer;
import java.util.TimerTask;


public class SplashActivity extends AppCompatActivity {

    private static final long SPLASH_FIRST_RUN_MS = 7000L;
    private static final long SPLASH_RETURNING_MS = 1800L;

    private Timer _timer =
            new Timer();

    private SplashBinding binding;

    private TimerTask tim;

    /*
     * Start at most once per SplashActivity instance.
     *
     * We do this from onResume() instead of onCreate() so the Activity has
     * actually entered the user-visible lifecycle before requesting a
     * foreground service.
     */
    private boolean torrServerStartAttempted =
            false;


    // ================================================================
    // CREATE
    // ================================================================

    @Override
    protected void onCreate(
            Bundle _savedInstanceState) {

        super.onCreate(
                _savedInstanceState
        );

        StreamixMemory.applyImageCachePolicy(this);


        binding =
                SplashBinding.inflate(
                        getLayoutInflater()
                );

        setContentView(
                binding.getRoot()
        );


        FirebaseApp.initializeApp(
                this
        );


        initializeLogic();
    }


    // ================================================================
    // RESUME
    // ================================================================

    @Override
    protected void onResume() {

        super.onResume();


        /*
         * Modern Android restricts foreground-service promotion while an app
         * is backgrounded. onResume() is the safer place to warm TorrServer
         * because SplashActivity is now user-visible.
         *
         * Also respect the existing "Run local server in background" setting.
         * When disabled, the local source resolver can still request TorrServer
         * later when playback actually needs it.
         */
        if (
                !torrServerStartAttempted
                        &&
                StreamixSettings.isRunServerInBackground(
                        this
                )
        ) {

            torrServerStartAttempted =
                    true;


            TorrServerManager.ensureRunning(
                    this
            );
        }
    }


    // ================================================================
    // INITIALIZE
    // ================================================================

    private void initializeLogic() {

        _nativeColor(
                "n",
                "n"
        );


        if (
                Build.VERSION.SDK_INT
                        > Build.VERSION_CODES.KITKAT
        ) {

            final Window window =
                    SplashActivity.this
                            .getWindow();


            window.clearFlags(
                    WindowManager.LayoutParams
                            .FLAG_TRANSLUCENT_STATUS
            );


            window.addFlags(
                    WindowManager.LayoutParams
                            .FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
            );


            window.setStatusBarColor(
                    Color.BLACK
            );
        }


        tim =
                new TimerTask() {

                    @Override
                    public void run() {

                        runOnUiThread(
                                new Runnable() {

                                    @Override
                                    public void run() {

                                        openNextScreen();
                                    }
                                }
                        );
                    }
                };


        /*
         * Full intro on the very first launch only. Later launches go straight
         * on after a short brand beat; the intro used to cost 7 s every time.
         */
        final android.content.SharedPreferences launchPrefs =
                getSharedPreferences("streamix_launch", MODE_PRIVATE);

        final boolean introSeen =
                launchPrefs.getBoolean("intro_seen", false);

        launchPrefs.edit().putBoolean("intro_seen", true).apply();

        _timer.schedule(
                tim,
                introSeen ? SPLASH_RETURNING_MS : SPLASH_FIRST_RUN_MS
        );
    }


    // ================================================================
    // DECIDE WHERE USER SHOULD GO
    // ================================================================

    private void openNextScreen() {

        if (isFinishing()) {
            return;
        }


        Intent intent;


        if (
                StreamixSession.isLoggedIn(
                        SplashActivity.this
                )
        ) {

            intent =
                    new Intent(
                            SplashActivity.this,
                            ChooseProfileActivity.class
                    );

        } else {

            intent =
                    new Intent(
                            SplashActivity.this,
                            MainActivity.class
                    );
        }


        startActivity(
                intent
        );


        finish();


        overridePendingTransition(
                0,
                android.R.anim.fade_out
        );
    }


    // ================================================================
    // SYSTEM BAR COLOR
    // ================================================================

    public void _nativeColor(
            final String _s,
            final String _n) {

        if (
                Build.VERSION.SDK_INT
                        >= Build.VERSION_CODES.LOLLIPOP
        ) {

            Window window =
                    getWindow();


            window.addFlags(
                    WindowManager.LayoutParams
                            .FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
            );


            window.setNavigationBarColor(
                    Color.BLACK
            );
        }
    }


    // ================================================================
    // CLEANUP
    // ================================================================

    @Override
    protected void onDestroy() {

        if (tim != null) {

            tim.cancel();

            tim = null;
        }


        if (_timer != null) {

            _timer.cancel();

            _timer.purge();
        }


        /*
         * Do NOT stop TorrServer here.
         *
         * Splash finishing must have no effect on the lifetime of an already
         * running foreground TorrServer service.
         */

        super.onDestroy();
    }
}
