package org.mayweb.streamix.remote;

import android.Manifest;
import android.app.Dialog;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import org.json.JSONObject;
import org.mayweb.streamix.R;
import org.mayweb.streamix.StreamixEntitlementManager;
import org.mayweb.streamix.StreamixSession;

import java.util.LinkedHashMap;
import java.util.Map;

public class RemoteTvActivity extends AppCompatActivity {

    private static final int REQUEST_LOCAL_NETWORK = 8831;
    private static final String PERMISSION_ACCESS_LOCAL_NETWORK =
            "android.permission.ACCESS_LOCAL_NETWORK";

    private TextView selectedTvName;
    private TextView connectionStatus;
    private TextView discoveryHint;
    private LinearLayout deviceList;
    private LinearLayout controlPanel;
    private StreamixToggleView playOnTvSwitch;
    /*
     * remoteDisconnect is an icon + label container in the clean-icons XML.
     * Keep this as View because RemoteTvActivity only needs click/visibility
     * behavior and should not depend on the container being a TextView.
     */
    private View disconnectButton;

    private StreamixRemoteDiscovery discovery;
    private final LinkedHashMap<String, StreamixRemoteDevice> devices =
            new LinkedHashMap<String, StreamixRemoteDevice>();

    private boolean suppressSwitchCallback = false;

    /*
     * Cached-first entitlement UX:
     *
     * StreamixSession.isPro() is the immediate truth inherited from login /
     * the most recent account refresh. Remote TV opens instantly from that
     * state. /auth/me then refreshes silently in the background.
     */
    private boolean premiumVerified = false;
    private boolean premiumCheckInFlight = false;

    private FrameLayout premiumLockOverlay;
    private TextView premiumLockMessage;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.remote_tv);

        getWindow().setStatusBarColor(Color.rgb(7, 7, 10));
        getWindow().setNavigationBarColor(Color.rgb(7, 7, 10));

        bindViews();
        bindActions();

        /*
         * Do not block this page behind a network request.
         * Render immediately from the session state saved at login / last
         * refresh, then update that state silently in the background.
         */
        applyCachedPremiumState(
                true
        );

        refreshPremiumInBackground();
    }

    @Override
    protected void onResume() {
        super.onResume();

        applyCachedPremiumState(
                false
        );

        refreshPremiumInBackground();
    }

    @Override
    protected void onPause() {
        stopDiscovery();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopDiscovery();
        super.onDestroy();
    }

    private void applyCachedPremiumState(
            boolean allowPermissionPrompt) {

        boolean cachedPremium =
                StreamixSession.isLoggedIn(
                        this
                )
                        &&
                StreamixSession.isPro(
                        this
                );

        premiumVerified =
                cachedPremium;

        if (!cachedPremium) {
            stopDiscovery();

            StreamixRemoteManager.setPlayOnTvEnabled(
                    this,
                    false
            );

            showPremiumLockOverlay(
                    StreamixSession.isLoggedIn(this)
                            ?
                    "Remote TV requires an active Streamix Premium plan. "
                            + "Streamix is checking your latest account status in the background."
                            :
                    "Sign in to Streamix with an active Premium plan to use Remote TV."
            );

            return;
        }

        hidePremiumLockOverlay();

        refreshSelectedState();

        if (discovery != null) {
            return;
        }

        if (hasRequiredLocalNetworkPermission()) {
            startDiscovery();
            return;
        }

        if (allowPermissionPrompt) {
            ensurePermissionsAndDiscover();
        }
    }


    private void refreshPremiumInBackground() {
        if (premiumCheckInFlight) {
            return;
        }

        if (
                !StreamixSession.isLoggedIn(
                        this
                )
        ) {
            applyCachedPremiumState(
                    false
            );
            return;
        }

        premiumCheckInFlight =
                true;

        /*
         * This is intentionally asynchronous. There is no blocking
         * "Checking Premium access" state anymore.
         *
         * Android WorkManager is not used here because it may defer execution;
         * this screen needs an immediate background refresh while preserving a
         * zero-wait UI.
         */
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
                        premiumCheckInFlight =
                                false;

                        if (isFinishing()) {
                            return;
                        }

                        if (
                                Build.VERSION.SDK_INT >= 17
                                        &&
                                isDestroyed()
                        ) {
                            return;
                        }

                        if (!verified) {
                            /*
                             * Network/API failure must not suddenly throw a
                             * previously authenticated Premium viewer out.
                             * Keep the last saved StreamixSession state.
                             */
                            applyCachedPremiumState(
                                    false
                            );

                            return;
                        }

                        /*
                         * StreamixAccountApiClient.me() has already updated
                         * StreamixSession by the time this callback runs.
                         */
                        StreamixRemoteManager.onEntitlementChanged(
                                RemoteTvActivity.this
                        );

                        if (!premium) {
                            premiumVerified =
                                    false;

                            stopDiscovery();

                            StreamixRemoteManager.setPlayOnTvEnabled(
                                    RemoteTvActivity.this,
                                    false
                            );

                            showPremiumLockOverlay(
                                    "Your Streamix Premium plan is no longer active. "
                                    + "Remote TV has been locked on this device."
                            );

                            return;
                        }

                        premiumVerified =
                                true;

                        hidePremiumLockOverlay();

                        refreshSelectedState();

                        if (discovery == null) {
                            ensurePermissionsAndDiscover();
                        }
                    }
                }
        );
    }


    private void showPremiumLockOverlay(
            String message) {

        if (premiumLockOverlay == null) {
            buildPremiumLockOverlay();
        }

        if (premiumLockMessage != null) {
            premiumLockMessage.setText(
                    message == null
                            ||
                    message.trim().isEmpty()
                            ?
                    "Remote TV requires an active Streamix Premium plan."
                            :
                    message.trim()
            );
        }

        premiumLockOverlay.setVisibility(
                View.VISIBLE
        );

        premiumLockOverlay.bringToFront();
        premiumLockOverlay.requestFocus();
    }


    private void hidePremiumLockOverlay() {
        if (premiumLockOverlay == null) {
            return;
        }

        premiumLockOverlay.setVisibility(
                View.GONE
        );
    }


    private void buildPremiumLockOverlay() {
        View contentView =
                findViewById(
                        android.R.id.content
                );

        if (
                !(contentView instanceof ViewGroup)
        ) {
            return;
        }

        final ViewGroup content =
                (ViewGroup) contentView;

        premiumLockOverlay =
                new FrameLayout(
                        this
                );

        premiumLockOverlay.setBackgroundColor(
                Color.argb(
                        218,
                        7,
                        7,
                        10
                )
        );

        premiumLockOverlay.setClickable(
                true
        );

        premiumLockOverlay.setFocusable(
                true
        );

        premiumLockOverlay.setFocusableInTouchMode(
                false
        );

        LinearLayout card =
                new LinearLayout(
                        this
                );

        card.setOrientation(
                LinearLayout.VERTICAL
        );

        card.setGravity(
                Gravity.CENTER_HORIZONTAL
        );

        card.setPadding(
                dp(28),
                dp(28),
                dp(28),
                dp(26)
        );

        GradientDrawable cardBackground =
                new GradientDrawable();

        cardBackground.setColor(
                Color.rgb(
                        18,
                        18,
                        23
                )
        );

        cardBackground.setCornerRadius(
                dp(24)
        );

        cardBackground.setStroke(
                dp(1),
                Color.rgb(
                        49,
                        49,
                        58
                )
        );

        card.setBackground(
                cardBackground
        );

        /*
         * Real ImageView icon. No TextView is used as a fake icon.
         * This drawable already exists in the Remote TV icon set.
         */
        ImageView icon =
                new ImageView(
                        this
                );

        icon.setImageResource(
                R.drawable.ic_remote_tv
        );

        icon.setColorFilter(
                Color.rgb(
                        213,
                        234,
                        50
                )
        );

        icon.setScaleType(
                ImageView.ScaleType.CENTER_INSIDE
        );

        card.addView(
                icon,
                new LinearLayout.LayoutParams(
                        dp(56),
                        dp(56)
                )
        );

        TextView badge =
                new TextView(
                        this
                );

        badge.setText(
                "STREAMIX PREMIUM"
        );

        badge.setTextColor(
                Color.rgb(
                        213,
                        234,
                        50
                )
        );

        badge.setTextSize(
                11.5f
        );

        badge.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
        );

        badge.setGravity(
                Gravity.CENTER
        );

        LinearLayout.LayoutParams badgeParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        badgeParams.topMargin =
                dp(14);

        card.addView(
                badge,
                badgeParams
        );

        TextView title =
                new TextView(
                        this
                );

        title.setText(
                "Remote TV is locked"
        );

        title.setTextColor(
                Color.WHITE
        );

        title.setTextSize(
                24f
        );

        title.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
        );

        title.setGravity(
                Gravity.CENTER
        );

        LinearLayout.LayoutParams titleParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        titleParams.topMargin =
                dp(8);

        card.addView(
                title,
                titleParams
        );

        premiumLockMessage =
                new TextView(
                        this
                );

        premiumLockMessage.setTextColor(
                Color.rgb(
                        180,
                        180,
                        190
                )
        );

        premiumLockMessage.setTextSize(
                14f
        );

        premiumLockMessage.setGravity(
                Gravity.CENTER
        );

        premiumLockMessage.setLineSpacing(
                0f,
                1.15f
        );

        LinearLayout.LayoutParams messageParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        messageParams.topMargin =
                dp(12);

        card.addView(
                premiumLockMessage,
                messageParams
        );

        TextView close =
                new TextView(
                        this
                );

        close.setText(
                "Close"
        );

        close.setTextColor(
                Color.rgb(
                        18,
                        18,
                        18
                )
        );

        close.setTextSize(
                14f
        );

        close.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
        );

        close.setGravity(
                Gravity.CENTER
        );

        close.setFocusable(
                true
        );

        close.setClickable(
                true
        );

        GradientDrawable closeBackground =
                new GradientDrawable();

        closeBackground.setColor(
                Color.rgb(
                        213,
                        234,
                        50
                )
        );

        closeBackground.setCornerRadius(
                dp(14)
        );

        close.setBackground(
                closeBackground
        );

        close.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View v
                    ) {
                        finish();
                    }
                }
        );

        LinearLayout.LayoutParams closeParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(52)
                );

        closeParams.topMargin =
                dp(22);

        card.addView(
                close,
                closeParams
        );

        FrameLayout.LayoutParams cardParams =
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER
                );

        cardParams.leftMargin =
                dp(28);

        cardParams.rightMargin =
                dp(28);

        premiumLockOverlay.addView(
                card,
                cardParams
        );

        content.addView(
                premiumLockOverlay,
                new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                )
        );

        premiumLockOverlay.setVisibility(
                View.GONE
        );

        close.requestFocus();
    }


    private void bindViews() {
        selectedTvName = findViewById(R.id.remoteSelectedTvName);
        connectionStatus = findViewById(R.id.remoteConnectionStatus);
        discoveryHint = findViewById(R.id.remoteDiscoveryHint);
        deviceList = findViewById(R.id.remoteDeviceList);
        controlPanel = findViewById(R.id.remoteControlPanel);
        playOnTvSwitch = findViewById(R.id.remotePlayOnTvSwitch);
        disconnectButton = findViewById(R.id.remoteDisconnect);
    }

    private void bindActions() {
        findViewById(R.id.remoteBack).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        findViewById(R.id.remoteScan).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!premiumVerified) {
                    refreshPremiumInBackground();
                    return;
                }

                ensurePermissionsAndDiscover();
            }
        });

        disconnectButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                StreamixRemoteManager.disconnectSelectedTv(RemoteTvActivity.this);
                refreshSelectedState();
                renderDevices();
            }
        });

        playOnTvSwitch.setOnCheckedChangeListener(
                new StreamixToggleView.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(
                            StreamixToggleView view,
                            boolean isChecked) {
                        if (suppressSwitchCallback) {
                            return;
                        }
                        StreamixRemoteManager.setPlayOnTvEnabled(
                                RemoteTvActivity.this,
                                isChecked
                        );
                        refreshSelectedState();
                    }
                }
        );

        bindRemoteButton(R.id.remoteUp, StreamixRemoteProtocol.COMMAND_UP);
        bindRemoteButton(R.id.remoteDown, StreamixRemoteProtocol.COMMAND_DOWN);
        bindRemoteButton(R.id.remoteLeft, StreamixRemoteProtocol.COMMAND_LEFT);
        bindRemoteButton(R.id.remoteRight, StreamixRemoteProtocol.COMMAND_RIGHT);
        bindRemoteButton(R.id.remoteOk, StreamixRemoteProtocol.COMMAND_OK);
        bindRemoteButton(R.id.remoteBackCommand, StreamixRemoteProtocol.COMMAND_BACK);
        bindRemoteButton(R.id.remoteHomeCommand, StreamixRemoteProtocol.COMMAND_HOME);
        bindRemoteButton(R.id.remotePlayPause, StreamixRemoteProtocol.COMMAND_PLAY_PAUSE);
        bindRemoteButton(R.id.remoteRewind, StreamixRemoteProtocol.COMMAND_REWIND);
        bindRemoteButton(R.id.remoteForward, StreamixRemoteProtocol.COMMAND_FORWARD);
        bindRemoteButton(R.id.remotePreviousEpisode, StreamixRemoteProtocol.COMMAND_PREVIOUS_EPISODE);
        bindRemoteButton(R.id.remoteNextEpisode, StreamixRemoteProtocol.COMMAND_NEXT_EPISODE);
    }

    private void bindRemoteButton(int viewId, final String command) {
        View view = findViewById(viewId);
        if (view == null) {
            return;
        }
        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendRemoteCommand(command);
            }
        });
    }

    private void ensurePermissionsAndDiscover() {
        if (!premiumVerified) {
            return;
        }

        if (hasRequiredLocalNetworkPermission()) {
            startDiscovery();
            return;
        }

        if (Build.VERSION.SDK_INT >= 37) {
            requestPermissions(
                    new String[]{PERMISSION_ACCESS_LOCAL_NETWORK},
                    REQUEST_LOCAL_NETWORK
            );
            return;
        }

        if (Build.VERSION.SDK_INT >= 36) {
            requestPermissions(
                    new String[]{"android.permission.NEARBY_WIFI_DEVICES"},
                    REQUEST_LOCAL_NETWORK
            );
            return;
        }

        startDiscovery();
    }

    private boolean hasRequiredLocalNetworkPermission() {
        if (Build.VERSION.SDK_INT >= 37) {
            return ContextCompat.checkSelfPermission(this, PERMISSION_ACCESS_LOCAL_NETWORK)
                    == PackageManager.PERMISSION_GRANTED;
        }
        if (Build.VERSION.SDK_INT >= 36) {
            return ContextCompat.checkSelfPermission(this, "android.permission.NEARBY_WIFI_DEVICES")
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            String[] permissions,
            int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode != REQUEST_LOCAL_NETWORK) {
            return;
        }

        if (hasRequiredLocalNetworkPermission()) {
            startDiscovery();
        } else {
            discoveryHint.setText(
                    "Nearby-device access is required to find Streamix TVs on your local Wi-Fi."
            );
        }
    }

    private void startDiscovery() {
        if (!premiumVerified) {
            stopDiscovery();
            return;
        }

        stopDiscovery();
        devices.clear();
        renderDevices();
        discoveryHint.setText("Searching the local Wi-Fi for Streamix TVs…");

        discovery = new StreamixRemoteDiscovery(
                this,
                new StreamixRemoteDiscovery.Listener() {
                    @Override
                    public void onDeviceFound(StreamixRemoteDevice device) {
                        probeDiscoveredDevice(device);
                    }

                    @Override
                    public void onDeviceLost(String serviceName) {
                        removeService(serviceName);
                    }

                    @Override
                    public void onDiscoveryError(String message) {
                        discoveryHint.setText(message);
                    }
                }
        );
        discovery.start();
    }

    private void stopDiscovery() {
        if (discovery != null) {
            discovery.stop();
            discovery = null;
        }
    }

    private void probeDiscoveredDevice(final StreamixRemoteDevice discovered) {
        if (discovered == null || !discovered.hasEndpoint()) {
            return;
        }

        StreamixRemoteDevice selected = StreamixRemotePairingStore.getSelectedTv(this);
        if (selected != null && !safe(selected.deviceId).isEmpty()) {
            discovered.deviceId = selected.deviceId;
            discovered.token = selected.token;
            discovered.paired = selected.paired;
        }

        StreamixRemoteClient.ping(
                this,
                discovered,
                new StreamixRemoteClient.Callback() {
                    @Override
                    public void onSuccess(JSONObject response) {
                        StreamixRemoteDevice device = discovered.copy();
                        device.deviceId = response.optString("device_id", device.deviceId);
                        device.displayName = response.optString("device_name", device.displayName);

                        StreamixRemoteDevice selectedNow =
                                StreamixRemotePairingStore.getSelectedTv(RemoteTvActivity.this);
                        if (selectedNow != null
                                && !safe(selectedNow.deviceId).isEmpty()
                                && selectedNow.deviceId.equals(device.deviceId)) {
                            device.token = selectedNow.token;
                            device.paired = response.optBoolean("paired", selectedNow.paired);
                            StreamixRemotePairingStore.saveSelectedTv(RemoteTvActivity.this, device);
                        } else {
                            device.paired = false;
                            device.token = "";
                        }

                        devices.put(device.key(), device);
                        discoveryHint.setText("Tap a TV to connect or pair.");
                        renderDevices();
                        refreshSelectedState();
                    }

                    @Override
                    public void onError(String message) {
                        // NSD can briefly resolve a stale address. Ignore it and keep scanning.
                    }
                }
        );
    }

    private void removeService(String serviceName) {
        if (serviceName == null || serviceName.trim().isEmpty()) {
            return;
        }
        String removeKey = null;
        for (Map.Entry<String, StreamixRemoteDevice> entry : devices.entrySet()) {
            StreamixRemoteDevice device = entry.getValue();
            if (device != null && serviceName.equals(device.serviceName)) {
                removeKey = entry.getKey();
                break;
            }
        }
        if (removeKey != null) {
            devices.remove(removeKey);
            renderDevices();
        }
    }

    private void renderDevices() {
        if (deviceList == null) {
            return;
        }
        deviceList.removeAllViews();

        if (devices.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No Streamix TV found yet.");
            empty.setTextColor(Color.rgb(125, 125, 134));
            empty.setTextSize(13f);
            empty.setPadding(dp(4), dp(12), dp(4), dp(12));
            deviceList.addView(empty);
            return;
        }

        final StreamixRemoteDevice selected = StreamixRemotePairingStore.getSelectedTv(this);

        for (final StreamixRemoteDevice device : devices.values()) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(12), dp(12), dp(12));
            row.setBackgroundResource(R.drawable.bg_drawer_menu_item);
            row.setClickable(true);
            row.setFocusable(true);

            LinearLayout copy = new LinearLayout(this);
            copy.setOrientation(LinearLayout.VERTICAL);

            TextView name = new TextView(this);
            name.setText(device.displayName == null || device.displayName.trim().isEmpty()
                    ? "Streamix TV"
                    : device.displayName.trim());
            name.setTextColor(Color.WHITE);
            name.setTextSize(15f);
            name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            copy.addView(name);

            TextView meta = new TextView(this);
            boolean isSelected = selected != null
                    && !safe(selected.deviceId).isEmpty()
                    && selected.deviceId.equals(device.deviceId);
            meta.setText(isSelected
                    ? "Connected • " + device.host
                    : "Available • " + device.host);
            meta.setTextColor(Color.rgb(135, 135, 145));
            meta.setTextSize(11.5f);
            LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            metaParams.topMargin = dp(3);
            copy.addView(meta, metaParams);

            row.addView(copy, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView action = new TextView(this);
            action.setText(isSelected ? "Connected" : "Connect");
            action.setTextColor(Color.rgb(213, 234, 50));
            action.setTextSize(12.5f);
            action.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            row.addView(action);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    connectOrPair(device);
                }
            });

            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            rowParams.bottomMargin = dp(8);
            deviceList.addView(row, rowParams);
        }
    }

    private void connectOrPair(final StreamixRemoteDevice device) {
        if (!premiumVerified) {
            refreshPremiumInBackground();

            StreamixRemoteUi.showMessage(
                    this,
                    "Remote TV requires an active Streamix Premium subscription."
            );
            return;
        }

        StreamixRemoteDevice selected = StreamixRemotePairingStore.getSelectedTv(this);
        if (selected != null
                && selected.hasPairing()
                && !safe(device.deviceId).isEmpty()
                && device.deviceId.equals(selected.deviceId)) {

            device.token = selected.token;
            device.paired = true;
            StreamixRemotePairingStore.saveSelectedTv(this, device);
            StreamixRemoteManager.setPlayOnTvEnabled(this, true);
            refreshSelectedState();
            renderDevices();
            connectionStatus.setText("Connected • Local Wi-Fi • " + device.host);
            StreamixRemoteUi.showMessage(
                    this,
                    "Connected to " + device.displayName
            );
            return;
        }

        connectionStatus.setText("Check your TV for the pairing code…");
        StreamixRemoteClient.beginPair(
                this,
                device,
                new StreamixRemoteClient.Callback() {
                    @Override
                    public void onSuccess(JSONObject response) {
                        showPairCodeInput(device);
                    }

                    @Override
                    public void onError(String message) {
                        connectionStatus.setText(message);
                    }
                }
        );
    }

    private void showPairCodeInput(final StreamixRemoteDevice device) {
        if (isFinishing()) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 17 && isDestroyed()) {
            return;
        }

        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_remote_pair_input);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams params = window.getAttributes();
            params.width = WindowManager.LayoutParams.MATCH_PARENT;
            params.height = WindowManager.LayoutParams.WRAP_CONTENT;
            params.gravity = Gravity.CENTER;
            params.dimAmount = 0.72f;
            window.setAttributes(params);
        }

        final TextView deviceName =
                (TextView) dialog.findViewById(R.id.remotePairDeviceName);
        final EditText input =
                (EditText) dialog.findViewById(R.id.remotePairCodeInput);
        final TextView error =
                (TextView) dialog.findViewById(R.id.remotePairError);
        final TextView cancel =
                (TextView) dialog.findViewById(R.id.remotePairCancel);
        final TextView connect =
                (TextView) dialog.findViewById(R.id.remotePairConnect);

        if (deviceName != null) {
            String name = safe(device.displayName);
            deviceName.setText(name.isEmpty() ? "Streamix TV" : name);
        }

        if (input != null) {
            input.requestFocus();
            input.postDelayed(
                    new Runnable() {
                        @Override
                        public void run() {
                            try {
                                android.view.inputmethod.InputMethodManager imm =
                                        (android.view.inputmethod.InputMethodManager)
                                                getSystemService(INPUT_METHOD_SERVICE);
                                if (imm != null) {
                                    imm.showSoftInput(
                                            input,
                                            android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT
                                    );
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    },
                    180L
            );
        }

        if (cancel != null) {
            cancel.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dialog.dismiss();
                    connectionStatus.setText("Pairing cancelled.");
                }
            });
        }

        if (connect != null) {
            connect.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    String code = input == null || input.getText() == null
                            ? ""
                            : input.getText().toString().trim();

                    if (code.length() != 6) {
                        if (error != null) {
                            error.setText("Enter the complete 6-digit code.");
                            error.setVisibility(View.VISIBLE);
                        }
                        if (input != null) {
                            input.requestFocus();
                        }
                        return;
                    }

                    if (error != null) {
                        error.setVisibility(View.GONE);
                    }

                    connect.setEnabled(false);
                    connect.setAlpha(0.62f);
                    connect.setText("Connecting…");

                    confirmPair(
                            device,
                            code,
                            dialog,
                            connect,
                            error
                    );
                }
            });
        }

        dialog.show();

        window = dialog.getWindow();
        if (window != null) {
            WindowManager.LayoutParams params = window.getAttributes();
            params.width = WindowManager.LayoutParams.MATCH_PARENT;
            params.height = WindowManager.LayoutParams.WRAP_CONTENT;
            params.gravity = Gravity.CENTER;
            params.dimAmount = 0.72f;
            window.setAttributes(params);
        }
    }

    private void confirmPair(
            final StreamixRemoteDevice device,
            String code,
            final Dialog dialog,
            final TextView connectButton,
            final TextView errorText) {

        connectionStatus.setText("Pairing with TV…");
        StreamixRemoteClient.confirmPair(
                this,
                device,
                code,
                new StreamixRemoteClient.Callback() {
                    @Override
                    public void onSuccess(JSONObject response) {
                        String token = response.optString("token", "").trim();
                        String deviceId = response.optString("device_id", device.deviceId).trim();
                        String deviceName = response.optString("device_name", device.displayName).trim();

                        if (token.isEmpty() || deviceId.isEmpty()) {
                            connectionStatus.setText("TV paired but returned an invalid pairing token.");
                            restorePairButton(
                                    connectButton,
                                    errorText,
                                    "The TV returned an invalid pairing response. Try again."
                            );
                            return;
                        }

                        device.token = token;
                        device.deviceId = deviceId;
                        device.displayName = deviceName.isEmpty() ? "Streamix TV" : deviceName;
                        device.paired = true;

                        StreamixRemotePairingStore.saveSelectedTv(RemoteTvActivity.this, device);
                        StreamixRemoteManager.setPlayOnTvEnabled(RemoteTvActivity.this, true);
                        devices.put(device.key(), device);

                        if (dialog != null && dialog.isShowing()) {
                            dialog.dismiss();
                        }

                        refreshSelectedState();
                        renderDevices();
                        StreamixRemoteUi.showMessage(
                                RemoteTvActivity.this,
                                "Connected to " + device.displayName
                        );
                    }

                    @Override
                    public void onError(String message) {
                        String safeMessage = safe(message);
                        if (safeMessage.isEmpty()) {
                            safeMessage = "Unable to pair with this TV. Try again.";
                        }
                        connectionStatus.setText(safeMessage);
                        restorePairButton(
                                connectButton,
                                errorText,
                                safeMessage
                        );
                    }
                }
        );
    }

    private void restorePairButton(
            TextView connectButton,
            TextView errorText,
            String message) {

        if (connectButton != null) {
            connectButton.setEnabled(true);
            connectButton.setAlpha(1f);
            connectButton.setText("Connect");
        }

        if (errorText != null) {
            errorText.setText(message);
            errorText.setVisibility(View.VISIBLE);
        }
    }

    private void refreshSelectedState() {
        StreamixRemoteDevice selected = StreamixRemotePairingStore.getSelectedTv(this);
        boolean connected = selected != null && selected.hasPairing() && selected.hasEndpoint();

        suppressSwitchCallback = true;
        playOnTvSwitch.setEnabled(connected);
        playOnTvSwitch.setChecked(connected && StreamixRemoteManager.isPlayOnTvEnabled(this));
        suppressSwitchCallback = false;

        if (connected) {
            selectedTvName.setText(
                    selected.displayName == null || selected.displayName.trim().isEmpty()
                            ? "Streamix TV"
                            : selected.displayName.trim()
            );
            connectionStatus.setText("Connected • Local Wi-Fi • " + selected.host);
            disconnectButton.setVisibility(View.VISIBLE);
            setControlPanelEnabled(true);
        } else {
            selectedTvName.setText("No TV connected");
            connectionStatus.setText("Open Streamix on your TV, then scan nearby devices.");
            disconnectButton.setVisibility(View.GONE);
            setControlPanelEnabled(false);
        }
    }

    private void setControlPanelEnabled(boolean enabled) {
        if (controlPanel == null) {
            return;
        }
        controlPanel.setEnabled(enabled);
        controlPanel.setAlpha(enabled ? 1f : 0.45f);
        setChildrenEnabled(controlPanel, enabled);
    }

    private void setChildrenEnabled(ViewGroup group, boolean enabled) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            child.setEnabled(enabled);
            if (child instanceof ViewGroup) {
                setChildrenEnabled((ViewGroup) child, enabled);
            }
        }
    }

    private void sendRemoteCommand(final String command) {
        StreamixRemoteManager.sendCommand(
                this,
                command,
                new StreamixRemoteManager.SendCallback() {
                    @Override
                    public void onSuccess() {
                    }

                    @Override
                    public void onError(String message) {
                        connectionStatus.setText(message);
                        StreamixRemoteUi.showMessage(
                                RemoteTvActivity.this,
                                message
                        );
                    }
                }
        );
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
