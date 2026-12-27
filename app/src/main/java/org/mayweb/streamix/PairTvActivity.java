package org.mayweb.streamix;

import android.Manifest;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;

import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;

import android.hardware.camera2.params.StreamConfigurationMap;

import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;

import android.text.TextUtils;

import android.util.Size;

import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import org.json.JSONObject;
import org.mayweb.streamix.addon.transfer.AddonTransferSession;

import java.util.ArrayList;
import java.util.List;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class PairTvActivity extends AppCompatActivity
        implements TextureView.SurfaceTextureListener {

    /**
     * Existing account-pairing navigation contract.
     *
     * LoginActivity uses this extra after authentication to resume the exact
     * TV pairing token that originally opened Streamix.
     */
    public static final String EXTRA_PAIRING_TOKEN =
            "streamix_pairing_token";


    public static final String EXTRA_MODE =
            "streamix_pair_mode";

    public static final String MODE_ADDON_TRANSFER =
            "addon_transfer";

    public static final String MODE_STREAMIX_SHARE =
            "streamix_share";

    public static final String EXTRA_SHARE_QR_PAYLOAD =
            "streamix_share_qr_payload";

    public static final String EXTRA_ADDON_COUNT =
            "streamix_addon_count";

    /** Optional: send only these manifest URLs instead of every add-on. */
    public static final String EXTRA_ADDON_URLS =
            "streamix_addon_urls";

    private static final int CAMERA_PERMISSION_REQUEST =
            4401;

    /*
     * QR scanning is deliberately not run for every camera frame.
     * Pairing QR codes are static, so ~2 scans per second is plenty
     * and keeps CPU/memory use low.
     */
    private static final long QR_SCAN_INTERVAL_MS =
            450L;

    private static final int QR_BITMAP_WIDTH =
            720;

    private PairTvBinding binding;

    private StreamixAccountApiClient accountApi;

    // Camera2
    private CameraDevice cameraDevice;
    private CameraCaptureSession captureSession;
    private CaptureRequest.Builder previewRequestBuilder;

    private HandlerThread cameraThread;
    private Handler cameraHandler;

    private final Handler mainHandler =
            new Handler(
                    Looper.getMainLooper()
            );

    private String cameraId =
            "";

    private Size previewSize;

    // QR decode
    private ExecutorService decoderExecutor;

    private final AtomicBoolean decodeBusy =
            new AtomicBoolean(
                    false
            );

    private Runnable qrScanRunnable;

    private volatile boolean previewStreaming =
            false;

    private volatile boolean pairingRequestRunning =
            false;

    private volatile boolean qrApprovalLocked =
            false;

    private boolean addonTransferMode =
            false;

    private boolean streamixShareMode =
            false;

    private int addonTransferCount =
            0;

    private String incomingPairingToken =
            "";


    @Override
    protected void onCreate(
            Bundle savedInstanceState
    ) {
        super.onCreate(
                savedInstanceState
        );

        binding =
                PairTvBinding.inflate(
                        getLayoutInflater()
                );

        setContentView(
                binding.getRoot()
        );

        initializeLogic();
    }



    @Override
    protected void onNewIntent(
            Intent intent
    ) {
        super.onNewIntent(
                intent
        );

        setIntent(
                intent
        );


        if (
                intent == null
                        ||
                addonTransferMode
        ) {
            return;
        }


        final String token =
                safeIntentString(
                        intent.getStringExtra(
                                EXTRA_PAIRING_TOKEN
                        )
                );


        if (token.isEmpty()) {
            return;
        }


        binding.getRoot()
                .post(
                        new Runnable() {
                            @Override
                            public void run() {

                                approveQrToken(
                                        token
                                );
                            }
                        }
                );
    }


    private void initializeLogic() {
        setupSystemBars();

        addonTransferMode =
                MODE_ADDON_TRANSFER.equalsIgnoreCase(
                        getIntent() != null
                                ? getIntent().getStringExtra(EXTRA_MODE)
                                : ""
                );

        streamixShareMode =
                MODE_STREAMIX_SHARE.equalsIgnoreCase(
                        getIntent() != null
                                ? getIntent().getStringExtra(EXTRA_MODE)
                                : ""
                );

        addonTransferCount =
                getIntent() != null
                        ? Math.max(0, getIntent().getIntExtra(EXTRA_ADDON_COUNT, 0))
                        : 0;


        incomingPairingToken =
                getIntent() != null
                        ?
                safeIntentString(
                        getIntent().getStringExtra(
                                EXTRA_PAIRING_TOKEN
                        )
                )
                        :
                "";


        /*
         * Account/TV login pairing still requires Streamix authentication.
         * Add-on transfer is local-LAN only and deliberately does not.
         */
        if (
                !addonTransferMode
                        && !StreamixSession.isLoggedIn(this)
        ) {
            startActivity(
                    new Intent(
                            this,
                            LoginActivity.class
                    )
            );

            finish();
            return;
        }

        if (!addonTransferMode && !streamixShareMode) {
            accountApi =
                    new StreamixAccountApiClient(
                            this
                    );
        }

        decoderExecutor =
                Executors.newSingleThreadExecutor();

        buildQrScanRunnable();

        startCameraThread();

        binding.pairTvPreview
                .setSurfaceTextureListener(
                        this
                );

        binding.pairTvBack
                .setOnClickListener(
                        new View.OnClickListener() {
                            @Override
                            public void onClick(
                                    View view
                            ) {
                                finish();
                            }
                        }
                );

        binding.pairTvConnectButton
                .setOnClickListener(
                        new View.OnClickListener() {
                            @Override
                            public void onClick(
                                    View view
                            ) {
                                approveCodeFromInput();
                            }
                        }
                );

        if (addonTransferMode || streamixShareMode) {
            binding.pairTvCodeInput.setVisibility(View.GONE);
            binding.pairTvConnectButton.setVisibility(View.GONE);

            String countText;
            if (streamixShareMode) {
                countText = "Point at a Streamix Share QR code";
            } else {
                countText = addonTransferCount > 0
                        ? addonTransferCount
                        + (addonTransferCount == 1
                        ? " installed add-on ready to transfer"
                        : " installed add-ons ready to transfer")
                        : "Point at the add-on transfer QR code on your TV";
            }

            binding.pairTvScanStatus.setText(countText);
        }

        if (
                !addonTransferMode
                        && !streamixShareMode
                        &&
                !incomingPairingToken.isEmpty()
        ) {

            /*
             * LoginActivity resumes a pending TV pairing by launching this
             * Activity with EXTRA_PAIRING_TOKEN. Stage 14 must preserve that
             * existing account-pairing behavior even though PairTvActivity is
             * now also reused for add-on transfer.
             */
            binding.getRoot()
                    .post(
                            new Runnable() {
                                @Override
                                public void run() {

                                    String token =
                                            incomingPairingToken;

                                    incomingPairingToken =
                                            "";

                                    approveQrToken(
                                            token
                                    );
                                }
                            }
                    );
        }


        if (!hasCameraPermission()) {
            requestPermissions(
                    new String[]{
                            Manifest.permission.CAMERA
                    },
                    CAMERA_PERMISSION_REQUEST
            );

            return;
        }

        if (
                binding.pairTvPreview.isAvailable()
                        && binding.pairTvPreview
                        .getSurfaceTexture()
                        != null
        ) {
            openCamera(
                    binding.pairTvPreview.getWidth(),
                    binding.pairTvPreview.getHeight()
            );
        }
    }


    // ============================================================
    // MANUAL CODE PAIRING
    // ============================================================

    private void approveCodeFromInput() {
        if (addonTransferMode) {
            return;
        }

        if (pairingRequestRunning) {
            return;
        }

        String code =
                binding.pairTvCodeInput
                        .getText()
                        .toString()
                        .replaceAll(
                                "\\s+",
                                ""
                        );

        if (code.length() != 6) {
            Toast.makeText(
                    this,
                    "Enter the 6-digit code shown on your TV.",
                    Toast.LENGTH_SHORT
            ).show();

            binding.pairTvCodeInput
                    .requestFocus();

            return;
        }

        setPairingLoading(
                true,
                "Connecting TV…"
        );

        accountApi.approveTvPairingByCode(
                code,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(
                            JSONObject result
                    ) {
                        finishPairingSuccess(
                                result
                        );
                    }

                    @Override
                    public void onError(
                            String error
                    ) {
                        setPairingLoading(
                                false,
                                "Point at your TV QR code"
                        );

                        Toast.makeText(
                                PairTvActivity.this,
                                error != null
                                        ? error
                                        : "Unable to connect TV.",
                                Toast.LENGTH_LONG
                        ).show();
                    }
                }
        );
    }


    // ============================================================
    // ADD-ON TRANSFER
    // ============================================================

    private void transferAddonsToTv(final String qrPayload) {
        if (!addonTransferMode || pairingRequestRunning || qrApprovalLocked) {
            return;
        }

        qrApprovalLocked = true;
        pairingRequestRunning = true;
        stopQrScanner();

        if (binding != null) {
            binding.pairTvScanStatus.setText("TV found • Transferring add-ons…");
        }

        String[] onlyUrls = getIntent() != null
                ? getIntent().getStringArrayExtra(EXTRA_ADDON_URLS)
                : null;

        AddonTransferSession.sendFromPhone(
                this,
                qrPayload,
                onlyUrls == null
                        ? null
                        : java.util.Arrays.asList(onlyUrls),
                new AddonTransferSession.SendListener() {
                    @Override
                    public void onSuccess(int added, int updated, int failed) {
                        pairingRequestRunning = false;
                        qrApprovalLocked = true;
                        stopQrScanner();
                        closeCamera();

                        int ready = added + updated;
                        if (binding != null) {
                            binding.pairTvScanStatus.setText("Add-ons transferred");
                        }

                        String message = ready
                                + (ready == 1 ? " provider sent to TV" : " providers sent to TV");
                        if (failed > 0) {
                            message += " • " + failed + " failed verification";
                        }

                        Toast.makeText(
                                PairTvActivity.this,
                                message,
                                Toast.LENGTH_LONG
                        ).show();

                        if (binding != null) {
                            binding.pairTvRoot.postDelayed(
                                    new Runnable() {
                                        @Override
                                        public void run() {
                                            finish();
                                        }
                                    },
                                    800L
                            );
                        } else {
                            finish();
                        }
                    }

                    @Override
                    public void onError(String message) {
                        pairingRequestRunning = false;
                        qrApprovalLocked = false;

                        if (binding != null) {
                            binding.pairTvScanStatus.setText(
                                    "Point at the add-on transfer QR code on your TV"
                            );
                        }

                        Toast.makeText(
                                PairTvActivity.this,
                                message != null && !message.trim().isEmpty()
                                        ? message.trim()
                                        : "Unable to transfer add-ons to this TV.",
                                Toast.LENGTH_LONG
                        ).show();

                        startQrScanner();
                    }
                }
        );
    }


    // ============================================================
    // QR PAIRING
    // ============================================================

    private void approveQrToken(
            final String token
    ) {
        if (addonTransferMode || accountApi == null) {
            return;
        }

        if (
                pairingRequestRunning
                        || qrApprovalLocked
                        || TextUtils.isEmpty(
                        token
                )
        ) {
            return;
        }

        qrApprovalLocked =
                true;

        stopQrScanner();

        setPairingLoading(
                true,
                "QR found • Connecting…"
        );

        accountApi.approveTvPairingByToken(
                token,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(
                            JSONObject result
                    ) {
                        finishPairingSuccess(
                                result
                        );
                    }

                    @Override
                    public void onError(
                            String error
                    ) {
                        qrApprovalLocked =
                                false;

                        setPairingLoading(
                                false,
                                "Point at your TV QR code"
                        );

                        startQrScanner();

                        Toast.makeText(
                                PairTvActivity.this,
                                error != null
                                        ? error
                                        : "Unable to connect this TV.",
                                Toast.LENGTH_LONG
                        ).show();
                    }
                }
        );
    }


    private void finishPairingSuccess(
            JSONObject result
    ) {
        pairingRequestRunning =
                false;

        qrApprovalLocked =
                true;

        stopQrScanner();
        closeCamera();

        if (binding == null) {
            return;
        }

        binding.pairTvScanStatus
                .setText(
                        "TV connected"
                );

        binding.pairTvConnectButton
                .setEnabled(
                        false
                );

        String message =
                result != null
                        ? result.optString(
                        "message",
                        "TV connected successfully."
                )
                        : "TV connected successfully.";

        Toast.makeText(
                this,
                message,
                Toast.LENGTH_SHORT
        ).show();

        binding.pairTvRoot
                .postDelayed(
                        new Runnable() {
                            @Override
                            public void run() {
                                finish();
                            }
                        },
                        700L
                );
    }


    private void setPairingLoading(
            boolean loading,
            String scannerStatus
    ) {
        pairingRequestRunning =
                loading;

        if (binding == null) {
            return;
        }

        binding.pairTvConnectButton
                .setEnabled(
                        !loading
                );

        binding.pairTvConnectButton
                .setAlpha(
                        loading
                                ? 0.55f
                                : 1f
                );

        binding.pairTvConnectButton
                .setText(
                        loading
                                ? "Connecting…"
                                : "Connect"
                );

        binding.pairTvScanStatus
                .setText(
                        scannerStatus
                );
    }


    // ============================================================
    // CAMERA PERMISSION
    // ============================================================

    private boolean hasCameraPermission() {
        return ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.CAMERA
        )
                == PackageManager.PERMISSION_GRANTED;
    }


    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            @NonNull String[] permissions,
            @NonNull int[] grantResults
    ) {
        super.onRequestPermissionsResult(
                requestCode,
                permissions,
                grantResults
        );

        if (
                requestCode
                        != CAMERA_PERMISSION_REQUEST
        ) {
            return;
        }

        if (
                grantResults.length > 0
                        && grantResults[0]
                        == PackageManager.PERMISSION_GRANTED
        ) {
            if (
                    binding != null
                            && binding.pairTvPreview.isAvailable()
            ) {
                openCamera(
                        binding.pairTvPreview.getWidth(),
                        binding.pairTvPreview.getHeight()
                );
            }

        } else if (binding != null) {
            binding.pairTvScanStatus
                    .setText(
                            "Camera permission denied • use TV code below"
                    );
        }
    }


    // ============================================================
    // TEXTURE VIEW
    // ============================================================

    @Override
    public void onSurfaceTextureAvailable(
            SurfaceTexture surface,
            int width,
            int height
    ) {
        if (hasCameraPermission()) {
            openCamera(
                    width,
                    height
            );

        } else if (binding != null) {
            binding.pairTvScanStatus
                    .setText(
                            "Camera permission required"
                    );
        }
    }


    @Override
    public void onSurfaceTextureSizeChanged(
            SurfaceTexture surface,
            int width,
            int height
    ) {
        configureTransform(
                width,
                height
        );
    }


    @Override
    public boolean onSurfaceTextureDestroyed(
            SurfaceTexture surface
    ) {
        stopQrScanner();
        closeCamera();

        return true;
    }


    @Override
    public void onSurfaceTextureUpdated(
            SurfaceTexture surface
    ) {
        /*
         * Preview frame rendered.
         *
         * We intentionally do not decode here because this callback can
         * run at camera frame-rate. The throttled scanner runnable below
         * copies only ~2 frames per second.
         */
    }


    // ============================================================
    // CAMERA THREAD
    // ============================================================

    private void startCameraThread() {
        if (
                cameraThread != null
                        && cameraThread.isAlive()
        ) {
            return;
        }

        cameraThread =
                new HandlerThread(
                        "StreamixPairCamera"
                );

        cameraThread.start();

        cameraHandler =
                new Handler(
                        cameraThread.getLooper()
                );
    }


    private void stopCameraThread() {
        if (cameraThread == null) {
            return;
        }

        try {
            cameraThread.quitSafely();
            cameraThread.join();

        } catch (Exception ignored) {
        }

        cameraThread =
                null;

        cameraHandler =
                null;
    }


    // ============================================================
    // CAMERA2 — PREVIEW ONLY
    // ============================================================

    private void openCamera(
            int viewWidth,
            int viewHeight
    ) {
        if (
                cameraDevice != null
                        || !hasCameraPermission()
                        || binding == null
        ) {
            return;
        }

        if (
                viewWidth <= 0
                        || viewHeight <= 0
        ) {
            viewWidth =
                    getResources()
                            .getDisplayMetrics()
                            .widthPixels;

            viewHeight =
                    getResources()
                            .getDisplayMetrics()
                            .heightPixels;
        }

        startCameraThread();

        try {
            binding.pairTvScanStatus
                    .setText(
                            "Opening camera…"
                    );

            CameraManager manager =
                    (CameraManager)
                            getSystemService(
                                    Context.CAMERA_SERVICE
                            );

            if (manager == null) {
                throw new RuntimeException(
                        "Camera service unavailable"
                );
            }

            if (
                    cameraId == null
                            || cameraId.isEmpty()
            ) {
                selectBackCamera(
                        manager
                );
            }

            if (
                    cameraId == null
                            || cameraId.isEmpty()
            ) {
                throw new RuntimeException(
                        "Rear camera not found"
                );
            }

            CameraCharacteristics characteristics =
                    manager.getCameraCharacteristics(
                            cameraId
                    );

            StreamConfigurationMap map =
                    characteristics.get(
                            CameraCharacteristics
                                    .SCALER_STREAM_CONFIGURATION_MAP
                    );

            if (map == null) {
                throw new RuntimeException(
                        "Camera stream configuration unavailable"
                );
            }

            Size[] sizes =
                    map.getOutputSizes(
                            SurfaceTexture.class
                    );

            previewSize =
                    choosePreviewSize(
                            sizes
                    );

            if (previewSize == null) {
                throw new RuntimeException(
                        "No camera preview size available"
                );
            }

            configureTransform(
                    viewWidth,
                    viewHeight
            );

            manager.openCamera(
                    cameraId,
                    cameraStateCallback,
                    cameraHandler
            );

        } catch (SecurityException e) {
            showCameraError(
                    "Camera permission error",
                    e
            );

        } catch (Exception e) {
            showCameraError(
                    "Unable to open camera",
                    e
            );
        }
    }


    private void selectBackCamera(
            CameraManager manager
    ) throws CameraAccessException {
        String fallback =
                "";

        for (
                String id
                : manager.getCameraIdList()
        ) {
            if (fallback.isEmpty()) {
                fallback =
                        id;
            }

            CameraCharacteristics characteristics =
                    manager.getCameraCharacteristics(
                            id
                    );

            Integer facing =
                    characteristics.get(
                            CameraCharacteristics
                                    .LENS_FACING
                    );

            if (
                    facing != null
                            && facing
                            == CameraCharacteristics
                            .LENS_FACING_BACK
            ) {
                cameraId =
                        id;

                return;
            }
        }

        cameraId =
                fallback;
    }


    private final CameraDevice.StateCallback cameraStateCallback =
            new CameraDevice.StateCallback() {
                @Override
                public void onOpened(
                        @NonNull CameraDevice camera
                ) {
                    cameraDevice =
                            camera;

                    createPreviewSession();
                }


                @Override
                public void onDisconnected(
                        @NonNull CameraDevice camera
                ) {
                    camera.close();

                    if (
                            cameraDevice
                                    == camera
                    ) {
                        cameraDevice =
                                null;
                    }
                }


                @Override
                public void onError(
                        @NonNull CameraDevice camera,
                        final int error
                ) {
                    camera.close();

                    if (
                            cameraDevice
                                    == camera
                    ) {
                        cameraDevice =
                                null;
                    }

                    runOnUiThread(
                            new Runnable() {
                                @Override
                                public void run() {
                                    if (binding != null) {
                                        binding.pairTvScanStatus
                                                .setText(
                                                        "Camera error"
                                                );
                                    }

                                    Toast.makeText(
                                            PairTvActivity.this,
                                            cameraStateErrorName(
                                                    error
                                            ),
                                            Toast.LENGTH_LONG
                                    ).show();
                                }
                            }
                    );
                }
            };


    private String cameraStateErrorName(
            int error
    ) {
        switch (error) {
            case CameraDevice.StateCallback.ERROR_CAMERA_IN_USE:
                return "Camera is already in use.";

            case CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE:
                return "Too many cameras are currently in use.";

            case CameraDevice.StateCallback.ERROR_CAMERA_DISABLED:
                return "Camera is disabled by device policy.";

            case CameraDevice.StateCallback.ERROR_CAMERA_DEVICE:
                return "Camera device encountered an error.";

            case CameraDevice.StateCallback.ERROR_CAMERA_SERVICE:
                return "Android camera service encountered an error.";

            default:
                return "Camera error " + error;
        }
    }


    private Size choosePreviewSize(
            Size[] sizes
    ) {
        if (
                sizes == null
                        || sizes.length == 0
        ) {
            return null;
        }

        /*
         * A plain 1280x720 PRIV/SurfaceTexture preview is ideal for
         * this scanner. If it is absent, choose the closest stream not
         * exceeding 1920x1080.
         */
        Size exact720 =
                null;

        Size best =
                null;

        long targetArea =
                1280L
                        * 720L;

        long bestDifference =
                Long.MAX_VALUE;

        for (
                Size size
                : sizes
        ) {
            if (size == null) {
                continue;
            }

            int width =
                    size.getWidth();

            int height =
                    size.getHeight();

            if (
                    width == 1280
                            && height == 720
            ) {
                exact720 =
                        size;

                break;
            }

            if (
                    width > 1920
                            || height > 1080
            ) {
                continue;
            }

            long area =
                    (long) width
                            * (long) height;

            long difference =
                    Math.abs(
                            area
                                    - targetArea
                    );

            if (difference < bestDifference) {
                bestDifference =
                        difference;

                best =
                        size;
            }
        }

        if (exact720 != null) {
            return exact720;
        }

        if (best != null) {
            return best;
        }

        return sizes[0];
    }


    private void createPreviewSession() {
        if (
                cameraDevice == null
                        || previewSize == null
                        || binding == null
        ) {
            return;
        }

        Surface previewSurface =
                null;

        try {
            SurfaceTexture texture =
                    binding.pairTvPreview
                            .getSurfaceTexture();

            if (texture == null) {
                throw new RuntimeException(
                        "Preview texture unavailable"
                );
            }

            texture.setDefaultBufferSize(
                    previewSize.getWidth(),
                    previewSize.getHeight()
            );

            previewSurface =
                    new Surface(
                            texture
                    );

            previewRequestBuilder =
                    cameraDevice
                            .createCaptureRequest(
                                    CameraDevice
                                            .TEMPLATE_PREVIEW
                            );

            previewRequestBuilder.addTarget(
                    previewSurface
            );

            try {
                previewRequestBuilder.set(
                        CaptureRequest.CONTROL_MODE,
                        CaptureRequest.CONTROL_MODE_AUTO
                );

                previewRequestBuilder.set(
                        CaptureRequest.CONTROL_AF_MODE,
                        CaptureRequest
                                .CONTROL_AF_MODE_CONTINUOUS_PICTURE
                );

            } catch (Exception ignored) {
            }

            final Surface finalPreviewSurface =
                    previewSurface;

            /*
             * IMPORTANT:
             * Only ONE output surface is used now.
             *
             * The previous implementation configured TextureView +
             * YUV ImageReader simultaneously. Some vendor camera HALs
             * reject a stream combination/size they do not support.
             */
            List<Surface> outputs =
                    new ArrayList<>();

            outputs.add(
                    finalPreviewSurface
            );

            cameraDevice.createCaptureSession(
                    outputs,
                    new CameraCaptureSession.StateCallback() {
                        @Override
                        public void onConfigured(
                                @NonNull CameraCaptureSession session
                        ) {
                            if (cameraDevice == null) {
                                return;
                            }

                            captureSession =
                                    session;

                            try {
                                captureSession
                                        .setRepeatingRequest(
                                                previewRequestBuilder
                                                        .build(),
                                                null,
                                                cameraHandler
                                        );

                                previewStreaming =
                                        true;

                                runOnUiThread(
                                        new Runnable() {
                                            @Override
                                            public void run() {
                                                if (binding != null) {
                                                    binding.pairTvScanStatus
                                                            .setText(
                                                                    streamixShareMode
                                                                            ? "Point at a Streamix Share QR code"
                                                                            : (addonTransferMode
                                                                            ? "Point at the add-on transfer QR code on your TV"
                                                                            : "Point at your TV QR code")
                                                            );
                                                }

                                                startQrScanner();
                                            }
                                        }
                                );

                            } catch (Exception e) {
                                showCameraError(
                                        "Unable to start camera preview",
                                        e
                                );
                            }
                        }


                        @Override
                        public void onConfigureFailed(
                                @NonNull CameraCaptureSession session
                        ) {
                            previewStreaming =
                                    false;

                            runOnUiThread(
                                    new Runnable() {
                                        @Override
                                        public void run() {
                                            if (binding != null) {
                                                binding.pairTvScanStatus
                                                        .setText(
                                                                "Camera preview failed"
                                                        );
                                            }

                                            Toast.makeText(
                                                    PairTvActivity.this,
                                                    "Camera rejected the preview configuration.",
                                                    Toast.LENGTH_LONG
                                            ).show();
                                        }
                                    }
                            );
                        }
                    },
                    cameraHandler
            );

        } catch (Exception e) {
            previewStreaming =
                    false;

            if (previewSurface != null) {
                try {
                    previewSurface.release();
                } catch (Exception ignored) {
                }
            }

            showCameraError(
                    "Unable to create camera preview",
                    e
            );
        }
    }


    // ============================================================
    // PREVIEW TRANSFORM
    // ============================================================

  private void configureTransform(
        int viewWidth,
        int viewHeight
) {
    if (
            binding == null
                    || previewSize == null
                    || viewWidth <= 0
                    || viewHeight <= 0
    ) {
        return;
    }

    int rotation =
            getWindowManager()
                    .getDefaultDisplay()
                    .getRotation();

    Matrix matrix = new Matrix();

    float centerX =
            viewWidth / 2f;

    float centerY =
            viewHeight / 2f;

    /*
     * Camera preview is normally landscape (for example 1280x720),
     * while this activity is being displayed in portrait.
     *
     * Treat the camera dimensions as rotated when calculating
     * the visible aspect ratio.
     */
    float previewWidth;
    float previewHeight;

    if (
            rotation == Surface.ROTATION_0
                    || rotation == Surface.ROTATION_180
    ) {
        previewWidth =
                previewSize.getHeight();

        previewHeight =
                previewSize.getWidth();

    } else {
        previewWidth =
                previewSize.getWidth();

        previewHeight =
                previewSize.getHeight();
    }

    float viewAspect =
            (float) viewWidth
                    / (float) viewHeight;

    float previewAspect =
            previewWidth
                    / previewHeight;

    float scaleX =
            1f;

    float scaleY =
            1f;

    /*
     * Center-crop instead of stretching.
     *
     * This preserves the real camera aspect ratio.
     */
    if (previewAspect > viewAspect) {

        scaleX =
                previewAspect
                        / viewAspect;

    } else {

        scaleY =
                viewAspect
                        / previewAspect;
    }

    matrix.setScale(
            scaleX,
            scaleY,
            centerX,
            centerY
    );

    if (
            rotation
                    == Surface.ROTATION_180
    ) {
        matrix.postRotate(
                180f,
                centerX,
                centerY
        );
    }

    binding.pairTvPreview
            .setTransform(
                    matrix
            );
}


    // ============================================================
    // TEXTUREVIEW BITMAP -> ZXING
    // ============================================================

    private void buildQrScanRunnable() {
        qrScanRunnable =
                new Runnable() {
                    @Override
                    public void run() {
                        if (
                                binding == null
                                        || !previewStreaming
                                        || pairingRequestRunning
                                        || qrApprovalLocked
                        ) {
                            scheduleNextQrScan();
                            return;
                        }

                        if (
                                decoderExecutor == null
                                        || decoderExecutor.isShutdown()
                                        || !decodeBusy.compareAndSet(
                                        false,
                                        true
                                )
                        ) {
                            scheduleNextQrScan();
                            return;
                        }

                        Bitmap bitmap =
                                capturePreviewBitmap();

                        if (bitmap == null) {
                            decodeBusy.set(
                                    false
                            );

                            scheduleNextQrScan();
                            return;
                        }

                        final Bitmap frame =
                                bitmap;

                        decoderExecutor.execute(
                                new Runnable() {
                                    @Override
                                    public void run() {
                                        try {
                                            String raw =
                                                    decodeQrBitmap(
                                                            frame
                                                    );

                                            if (streamixShareMode) {
                                                final String sharePayload =
                                                        StreamixShareLan.parseQrPayload(raw) != null
                                                                ? raw
                                                                : "";

                                                if (!sharePayload.isEmpty()) {
                                                    runOnUiThread(new Runnable() {
                                                        @Override
                                                        public void run() {
                                                            qrApprovalLocked = true;
                                                            stopQrScanner();
                                                            closeCamera();
                                                            Intent result = new Intent();
                                                            result.putExtra(EXTRA_SHARE_QR_PAYLOAD, sharePayload);
                                                            setResult(RESULT_OK, result);
                                                            finish();
                                                        }
                                                    });
                                                }
                                            } else if (addonTransferMode) {
                                                final String transferPayload =
                                                        AddonTransferSession.isAddonTransferQr(raw)
                                                                ? raw
                                                                : "";

                                                if (!transferPayload.isEmpty()) {
                                                    runOnUiThread(
                                                            new Runnable() {
                                                                @Override
                                                                public void run() {
                                                                    transferAddonsToTv(transferPayload);
                                                                }
                                                            }
                                                    );
                                                }
                                            } else {
                                                final String token =
                                                        extractPairingToken(
                                                                raw
                                                        );

                                                if (!token.isEmpty()) {
                                                    runOnUiThread(
                                                            new Runnable() {
                                                                @Override
                                                                public void run() {
                                                                    approveQrToken(
                                                                            token
                                                                    );
                                                                }
                                                            }
                                                    );
                                                }
                                            }

                                        } finally {
                                            try {
                                                if (!frame.isRecycled()) {
                                                    frame.recycle();
                                                }
                                            } catch (Exception ignored) {
                                            }

                                            decodeBusy.set(
                                                    false
                                            );

                                            runOnUiThread(
                                                    new Runnable() {
                                                        @Override
                                                        public void run() {
                                                            scheduleNextQrScan();
                                                        }
                                                    }
                                            );
                                        }
                                    }
                                }
                        );
                    }
                };
    }


    private Bitmap capturePreviewBitmap() {
        if (
                binding == null
                        || !binding.pairTvPreview.isAvailable()
        ) {
            return null;
        }

        try {
            int viewWidth =
                    binding.pairTvPreview
                            .getWidth();

            int viewHeight =
                    binding.pairTvPreview
                            .getHeight();

            if (
                    viewWidth <= 0
                            || viewHeight <= 0
            ) {
                return null;
            }

            int targetWidth =
                    Math.min(
                            QR_BITMAP_WIDTH,
                            viewWidth
                    );

            int targetHeight =
                    Math.max(
                            1,
                            Math.round(
                                    targetWidth
                                            * (
                                            (float) viewHeight
                                                    / (float) viewWidth
                                    )
                            )
                    );

            return binding.pairTvPreview
                    .getBitmap(
                            targetWidth,
                            targetHeight
                    );

        } catch (Exception e) {
            return null;
        }
    }


    private void startQrScanner() {
        if (
                qrScanRunnable == null
                        || !previewStreaming
                        || qrApprovalLocked
        ) {
            return;
        }

        mainHandler.removeCallbacks(
                qrScanRunnable
        );

        mainHandler.postDelayed(
                qrScanRunnable,
                250L
        );
    }


    private void scheduleNextQrScan() {
        if (
                qrScanRunnable == null
                        || !previewStreaming
                        || qrApprovalLocked
        ) {
            return;
        }

        mainHandler.removeCallbacks(
                qrScanRunnable
        );

        mainHandler.postDelayed(
                qrScanRunnable,
                QR_SCAN_INTERVAL_MS
        );
    }


    private void stopQrScanner() {
        if (qrScanRunnable != null) {
            mainHandler.removeCallbacks(
                    qrScanRunnable
            );
        }

        decodeBusy.set(
                false
        );
    }


    private String decodeQrBitmap(
            Bitmap bitmap
    ) {
        if (
                bitmap == null
                        || bitmap.getWidth() <= 0
                        || bitmap.getHeight() <= 0
        ) {
            return "";
        }

        int width =
                bitmap.getWidth();

        int height =
                bitmap.getHeight();

        int[] pixels =
                new int[
                        width
                                * height
                ];

        try {
            bitmap.getPixels(
                    pixels,
                    0,
                    width,
                    0,
                    0,
                    width,
                    height
            );

            RGBLuminanceSource source =
                    new RGBLuminanceSource(
                            width,
                            height,
                            pixels
                    );

            QRCodeReader reader =
                    new QRCodeReader();

            try {
                BinaryBitmap binaryBitmap =
                        new BinaryBitmap(
                                new HybridBinarizer(
                                        source
                                )
                        );

                Result result =
                        reader.decode(
                                binaryBitmap
                        );

                return result != null
                        && result.getText() != null
                        ? result.getText()
                        : "";

            } catch (Exception ignored) {
                return "";

            } finally {
                reader.reset();
            }

        } catch (Exception ignored) {
            return "";
        }
    }


    // ============================================================
    // STREAMIX QR PAYLOAD
    // ============================================================

    private String extractPairingToken(
            String raw
    ) {
        if (
                raw == null
                        || raw.trim()
                        .isEmpty()
        ) {
            return "";
        }

        String value =
                raw.trim();

        try {
            android.net.Uri uri =
                    android.net.Uri.parse(
                            value
                    );

            if (
                    "streamix".equalsIgnoreCase(
                            uri.getScheme()
                    )
                            && "pair-tv".equalsIgnoreCase(
                            uri.getHost()
                    )
            ) {
                String token =
                        uri.getQueryParameter(
                                "token"
                        );

                return token != null
                        ? token.trim()
                        : "";
            }

        } catch (Exception ignored) {
        }

        /*
         * Accept raw public pairing tokens as a fallback.
         */
        if (
                !value.contains(
                        " "
                )
                        && value.length()
                        >= 16
        ) {
            return value;
        }

        return "";
    }


    private static String safeIntentString(
            String value
    ) {

        return value == null
                ?
        ""
                :
        value.trim();
    }


    // ============================================================
    // CAMERA CLEANUP
    // ============================================================

    private void closeCamera() {
        previewStreaming =
                false;

        stopQrScanner();

        if (captureSession != null) {
            try {
                captureSession.stopRepeating();
            } catch (Exception ignored) {
            }

            try {
                captureSession.close();
            } catch (Exception ignored) {
            }

            captureSession =
                    null;
        }

        if (cameraDevice != null) {
            try {
                cameraDevice.close();
            } catch (Exception ignored) {
            }

            cameraDevice =
                    null;
        }

        previewRequestBuilder =
                null;

        decodeBusy.set(
                false
        );
    }


    private void showCameraError(
            final String prefix,
            final Exception error
    ) {
        runOnUiThread(
                new Runnable() {
                    @Override
                    public void run() {
                        String detail =
                                prefix;

                        if (
                                error != null
                                        && error.getMessage() != null
                                        && !error.getMessage()
                                        .trim()
                                        .isEmpty()
                        ) {
                            detail +=
                                    " • "
                                            + error.getMessage()
                                            .trim();
                        }

                        if (binding != null) {
                            binding.pairTvScanStatus
                                    .setText(
                                            "Camera error"
                                    );
                        }

                        Toast.makeText(
                                PairTvActivity.this,
                                detail,
                                Toast.LENGTH_LONG
                        ).show();
                    }
                }
        );
    }


    // ============================================================
    // WINDOW
    // ============================================================

    private void setupSystemBars() {
        Window window =
                getWindow();

        if (
                Build.VERSION.SDK_INT
                        >= Build.VERSION_CODES.LOLLIPOP
        ) {
            window.addFlags(
                    WindowManager.LayoutParams
                            .FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
            );

            window.setStatusBarColor(
                    Color.TRANSPARENT
            );

            window.setNavigationBarColor(
                    Color.BLACK
            );
        }

        if (
                Build.VERSION.SDK_INT
                        >= Build.VERSION_CODES.R
        ) {
            WindowCompat.setDecorFitsSystemWindows(
                    window,
                    false
            );
        }
    }


    // ============================================================
    // LIFECYCLE
    // ============================================================

    @Override
    protected void onResume() {
        super.onResume();

        startCameraThread();

        if (
                hasCameraPermission()
                        && binding != null
                        && binding.pairTvPreview
                        .isAvailable()
        ) {
            openCamera(
                    binding.pairTvPreview
                            .getWidth(),
                    binding.pairTvPreview
                            .getHeight()
            );
        }
    }


    @Override
    protected void onPause() {
        closeCamera();
        stopCameraThread();

        super.onPause();
    }


    @Override
    protected void onDestroy() {
        closeCamera();
        stopCameraThread();

        mainHandler.removeCallbacksAndMessages(
                null
        );

        if (decoderExecutor != null) {
            decoderExecutor.shutdownNow();

            decoderExecutor =
                    null;
        }

        if (accountApi != null) {
            accountApi.shutdown();

            accountApi =
                    null;
        }

        binding =
                null;

        super.onDestroy();
    }
}
