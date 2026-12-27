package org.mayweb.streamix;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;

import androidx.core.content.ContextCompat;

import com.bumptech.glide.Glide;

/**
 * One source of truth for the avatar shown outside the profile chooser.
 *
 * Important behavior:
 * - If a sub-profile is selected, the account avatar is NOT used as fallback.
 * - A selected profile with no avatar_url receives its own deterministic
 *   Streamix avatar instead.
 * - Kids gets a dedicated gradient KIDS avatar.
 * - If no sub-profile is selected, the normal account avatar is used.
 */
public final class StreamixProfileAvatar {

    private StreamixProfileAvatar() {
    }

    public static void bindActiveAvatar(
            Context context,
            ImageView imageView,
            int accountFallbackDrawable
    ) {
        if (
                context == null
                        || imageView == null
        ) {
            return;
        }

        try {
            Glide.with(context).clear(
                    imageView
            );
        } catch (Exception ignored) {
        }

        if (!StreamixSession.isLoggedIn(context)) {
            imageView.setImageResource(
                    accountFallbackDrawable
            );
            return;
        }

        if (StreamixSession.hasSelectedProfile(context)) {
            String selectedAvatar =
                    clean(
                            StreamixSession
                                    .getSelectedProfileAvatar(
                                            context
                                    )
                    );

            Drawable selectedFallback =
                    new BitmapDrawable(
                            context.getResources(),
                            createSelectedProfileBitmap(
                                    context,
                                    112
                            )
                    );

            if (!selectedAvatar.isEmpty()) {
                try {
                    Glide.with(context)
                            .load(selectedAvatar)
                            .placeholder(
                                    selectedFallback
                            )
                            .error(
                                    selectedFallback
                            )
                            .circleCrop()
                            .into(
                                    imageView
                            );
                } catch (Exception e) {
                    imageView.setImageDrawable(
                            selectedFallback
                    );
                }

                return;
            }

            /*
             * This is deliberately NOT the account image.
             *
             * Example:
             * account avatar = "G"
             * selected profile = Wife, no avatar_url
             *
             * MainActivity must represent Wife, not fall back to G.
             */
            imageView.setImageDrawable(
                    selectedFallback
            );
            return;
        }

        String accountAvatar =
                clean(
                        StreamixSession
                                .getAvatarUrl(
                                        context
                                )
                );

        if (accountAvatar.isEmpty()) {
            imageView.setImageResource(
                    accountFallbackDrawable
            );
            return;
        }

        try {
            Glide.with(context)
                    .load(accountAvatar)
                    .placeholder(
                            accountFallbackDrawable
                    )
                    .error(
                            accountFallbackDrawable
                    )
                    .circleCrop()
                    .into(
                            imageView
                    );
        } catch (Exception e) {
            imageView.setImageResource(
                    accountFallbackDrawable
            );
        }
    }

    public static String getActiveDisplayName(
            Context context
    ) {
        if (context == null) {
            return "Profile";
        }

        if (StreamixSession.hasSelectedProfile(context)) {
            String profileName =
                    clean(
                            StreamixSession
                                    .getSelectedProfileName(
                                            context
                                    )
                    );

            if (!profileName.isEmpty()) {
                return profileName;
            }
        }

        String accountName =
                clean(
                        StreamixSession.getName(
                                context
                        )
                );

        if (
                !accountName.isEmpty()
                        && !"Streamix User".equalsIgnoreCase(
                        accountName
                )
        ) {
            String[] parts =
                    accountName.split(
                            "\\s+"
                    );

            if (
                    parts.length > 0
                            && !clean(parts[0]).isEmpty()
            ) {
                return clean(
                        parts[0]
                );
            }

            return accountName;
        }

        String email =
                clean(
                        StreamixSession.getEmail(
                                context
                        )
                );

        if (
                email.contains("@")
                        && email.indexOf('@') > 0
        ) {
            return email.substring(
                    0,
                    email.indexOf('@')
            );
        }

        return "Profile";
    }

    private static Bitmap createSelectedProfileBitmap(
            Context context,
            int sizeDp
    ) {
        int size =
                Math.max(
                        64,
                        Math.round(
                                sizeDp
                                        * context
                                        .getResources()
                                        .getDisplayMetrics()
                                        .density
                        )
                );

        Bitmap bitmap =
                Bitmap.createBitmap(
                        size,
                        size,
                        Bitmap.Config.ARGB_8888
                );

        Canvas canvas =
                new Canvas(
                        bitmap
                );

        float radius =
                size / 2f;

        Paint background =
                new Paint(
                        Paint.ANTI_ALIAS_FLAG
                );

        boolean kids =
                StreamixSession
                        .isSelectedProfileKids(
                                context
                        );

        if (kids) {
            background.setShader(
                    new LinearGradient(
                            0f,
                            0f,
                            size,
                            size,
                            new int[] {
                                    Color.rgb(
                                            145,
                                            63,
                                            225
                                    ),
                                    Color.rgb(
                                            245,
                                            44,
                                            137
                                    ),
                                    Color.rgb(
                                            255,
                                            156,
                                            45
                                    )
                            },
                            null,
                            Shader.TileMode.CLAMP
                    )
            );

            canvas.drawCircle(
                    radius,
                    radius,
                    radius,
                    background
            );

            Paint label =
                    new Paint(
                            Paint.ANTI_ALIAS_FLAG
                    );

            label.setColor(
                    Color.WHITE
            );

            label.setTextAlign(
                    Paint.Align.CENTER
            );

            label.setTypeface(
                    Typeface.create(
                            Typeface.DEFAULT,
                            Typeface.BOLD
                    )
            );

            label.setTextSize(
                    size * 0.245f
            );

            Paint.FontMetrics metrics =
                    label.getFontMetrics();

            float baseline =
                    radius
                            - (
                            metrics.ascent
                                    + metrics.descent
                    ) / 2f;

            canvas.drawText(
                    "KIDS",
                    radius,
                    baseline,
                    label
            );

            return bitmap;
        }

        background.setColor(
                selectedProfileColor(
                        context
                )
        );

        canvas.drawCircle(
                radius,
                radius,
                radius,
                background
        );

        Drawable smile =
                ContextCompat.getDrawable(
                        context,
                        R.drawable.ic_smiley_face
                );

        if (smile != null) {
            try {
                smile = smile.mutate();
                smile.setTint(
                        Color.WHITE
                );
            } catch (Exception ignored) {
            }

            int inset =
                    Math.round(
                            size * 0.29f
                    );

            smile.setBounds(
                    inset,
                    inset,
                    size - inset,
                    size - inset
            );

            smile.draw(
                    canvas
            );
        } else {
            String name =
                    clean(
                            StreamixSession
                                    .getSelectedProfileName(
                                            context
                                    )
                    );

            String initial =
                    name.isEmpty()
                            ? "S"
                            : name.substring(
                            0,
                            1
                    ).toUpperCase();

            Paint letter =
                    new Paint(
                            Paint.ANTI_ALIAS_FLAG
                    );

            letter.setColor(
                    Color.WHITE
            );

            letter.setTextAlign(
                    Paint.Align.CENTER
            );

            letter.setTypeface(
                    Typeface.create(
                            Typeface.DEFAULT,
                            Typeface.BOLD
                    )
            );

            letter.setTextSize(
                    size * 0.42f
            );

            Paint.FontMetrics metrics =
                    letter.getFontMetrics();

            float baseline =
                    radius
                            - (
                            metrics.ascent
                                    + metrics.descent
                    ) / 2f;

            canvas.drawText(
                    initial,
                    radius,
                    baseline,
                    letter
            );
        }

        return bitmap;
    }

    private static int selectedProfileColor(
            Context context
    ) {
        final int[] palette =
                new int[] {
                        Color.rgb(
                                77,
                                127,
                                247
                        ),
                        Color.rgb(
                                210,
                                235,
                                46
                        ),
                        Color.rgb(
                                164,
                                92,
                                246
                        ),
                        Color.rgb(
                                255,
                                111,
                                97
                        ),
                        Color.rgb(
                                39,
                                190,
                                160
                        )
                };

        int seed =
                StreamixSession
                        .getSelectedProfileId(
                                context
                        );

        if (seed == Integer.MIN_VALUE) {
            seed = 0;
        }

        return palette[
                Math.abs(seed)
                        % palette.length
                ];
    }

    private static String clean(
            String value
    ) {
        if (value == null) {
            return "";
        }

        String cleaned =
                value.trim();

        return "null".equalsIgnoreCase(
                cleaned
        )
                ? ""
                : cleaned;
    }
}
