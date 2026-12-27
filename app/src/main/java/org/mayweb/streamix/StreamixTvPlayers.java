package org.mayweb.streamix;

import android.app.UiModeManager;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.util.Log;

import androidx.media3.common.C;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;

/**
 * One place to build TV-safe ExoPlayer instances (same protection as PlayerActivity).
 */
public final class StreamixTvPlayers {

    private static final String TAG = "StreamixTvPlayers";

    private StreamixTvPlayers() {
    }

    public static ExoPlayer.Builder builder(Context context) {
        boolean tv = isTv(context);

        DefaultRenderersFactory factory =
                new DefaultRenderersFactory(context)
                        .setEnableDecoderFallback(true);

        if (tv) {
            factory.setMediaCodecSelector(createTvSafeMediaCodecSelector());
        }

        ExoPlayer.Builder builder = new ExoPlayer.Builder(context, factory);

        // Surface.setFrameRate() only exists on API 30+. Never call it on TV or older devices.
        if (tv || Build.VERSION.SDK_INT < 30) {
            builder.setVideoChangeFrameRateStrategy(
                    C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF);
        }

        return builder;
    }

    public static boolean isTv(Context context) {
        UiModeManager manager =
                (UiModeManager) context.getSystemService(Context.UI_MODE_SERVICE);

        return manager != null
                && manager.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;
    }

    private static MediaCodecSelector createTvSafeMediaCodecSelector() {

        return new MediaCodecSelector() {
            @Override
            public java.util.List<
                    androidx.media3.exoplayer.mediacodec.MediaCodecInfo>
            getDecoderInfos(
                    String requestedMimeType,
                    boolean requiresSecureDecoder,
                    boolean requiresTunnelingDecoder) {

                ArrayList<
                        androidx.media3.exoplayer.mediacodec.MediaCodecInfo>
                        result =
                        new ArrayList<
                                androidx.media3.exoplayer.mediacodec.MediaCodecInfo>();

                if (
                        requestedMimeType == null
                                ||
                        requestedMimeType.isEmpty()
                ) {

                    return result;
                }

                android.media.MediaCodecInfo[] codecInfos;

                try {

                    codecInfos =
                            new android.media.MediaCodecList(
                                    android.media.MediaCodecList.ALL_CODECS
                            )
                                    .getCodecInfos();

                } catch (Throwable error) {

                    Log.e(
                            TAG,
                            "Unable to query TV MediaCodec list",
                            error
                    );

                    return result;
                }

                for (
                        android.media.MediaCodecInfo platformCodec :
                        codecInfos
                ) {

                    if (platformCodec == null) {
                        continue;
                    }

                    try {

                        if (platformCodec.isEncoder()) {
                            continue;
                        }

                        String codecName =
                                platformCodec.getName();

                        if (
                                !requiresSecureDecoder
                                        &&
                                codecName != null
                                        &&
                                codecName.toLowerCase(
                                        Locale.US
                                )
                                        .endsWith(
                                                ".secure"
                                        )
                        ) {

                            continue;
                        }

                        String[] supportedTypes =
                                platformCodec.getSupportedTypes();

                        if (supportedTypes == null) {
                            continue;
                        }

                        for (
                                String codecMimeType :
                                supportedTypes
                        ) {

                            if (
                                    codecMimeType == null
                                            ||
                                    !codecMimeType.equalsIgnoreCase(
                                            requestedMimeType
                                    )
                            ) {

                                continue;
                            }

                            android.media.MediaCodecInfo.CodecCapabilities
                                    capabilities;

                            try {

                                capabilities =
                                        platformCodec
                                                .getCapabilitiesForType(
                                                        codecMimeType
                                                );

                            } catch (Throwable ignored) {

                                continue;
                            }

                            boolean secureSupported =
                                    supportsFeatureSafely(
                                            capabilities,
                                            android.media.MediaCodecInfo
                                                    .CodecCapabilities
                                                    .FEATURE_SecurePlayback
                                    );

                            if (
                                    requiresSecureDecoder
                                            &&
                                    !secureSupported
                            ) {

                                continue;
                            }

                            boolean tunnelingSupported =
                                    supportsFeatureSafely(
                                            capabilities,
                                            android.media.MediaCodecInfo
                                                    .CodecCapabilities
                                                    .FEATURE_TunneledPlayback
                                    );

                            if (
                                    requiresTunnelingDecoder
                                            &&
                                    !tunnelingSupported
                            ) {

                                continue;
                            }

                            boolean softwareOnly =
                                    looksLikeSoftwareCodec(
                                            codecName
                                    );

                            androidx.media3.exoplayer.mediacodec.MediaCodecInfo
                                    info =
                                    androidx.media3.exoplayer.mediacodec
                                            .MediaCodecInfo
                                            .newInstance(
                                                    codecName,
                                                    requestedMimeType,
                                                    codecMimeType,
                                                    capabilities,
                                                    !softwareOnly,
                                                    softwareOnly,
                                                    looksLikeVendorCodec(
                                                            codecName
                                                    ),
                                                    false,
                                                    requiresSecureDecoder
                                            );

                            result.add(
                                    info
                            );

                            break;
                        }

                    } catch (Throwable codecError) {

                        Log.w(
                                TAG,
                                "Ignoring broken TV codec ",
                                codecError
                        );
                    }
                }

                return Collections.unmodifiableList(
                        result
                );
            }
        };
    }

    private static boolean supportsFeatureSafely(
            android.media.MediaCodecInfo.CodecCapabilities capabilities,
            String feature) {

        if (
                capabilities == null
                        ||
                feature == null
        ) {

            return false;
        }

        try {

            return capabilities
                    .isFeatureSupported(
                            feature
                    );

        } catch (Throwable ignored) {

            return false;
        }
    }

    private static boolean looksLikeSoftwareCodec(
            String codecName) {

        if (codecName == null) {
            return false;
        }

        String name =
                codecName.toLowerCase(
                        Locale.US
                );

        return name.startsWith("omx.google.")
                ||
        name.startsWith("c2.android.")
                ||
        name.startsWith("c2.google.")
                ||
        name.startsWith("omx.ffmpeg.")
                ||
        name.startsWith("omx.pv.")
                ||
        (
                name.startsWith("omx.sec.")
                        &&
                name.contains(".sw.")
        );
    }

    private static boolean looksLikeVendorCodec(
            String codecName) {

        if (codecName == null) {
            return true;
        }

        String name =
                codecName.toLowerCase(
                        Locale.US
                );

        return !(
                name.startsWith("omx.google.")
                        ||
                name.startsWith("c2.android.")
                        ||
                name.startsWith("c2.google.")
        );
    }
}
