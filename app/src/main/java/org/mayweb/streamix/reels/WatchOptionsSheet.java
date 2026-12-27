package org.mayweb.streamix.reels;

import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.bumptech.glide.Glide;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.mayweb.streamix.R;

import java.util.ArrayList;
import java.util.List;

/** Clean provider chooser shown by the lime Watch now button. */
public final class WatchOptionsSheet {

    public interface Listener {
        void onOptionSelected(ReelItem item, ReelItem.WatchOption option);
        void onSheetDismissed();
    }

    private WatchOptionsSheet() {
    }

    public static void show(Context context,
                            final ReelItem item,
                            final Listener listener) {
        final BottomSheetDialog dialog = new BottomSheetDialog(context, R.style.ReelSheetDialog);
        LayoutInflater inflater = LayoutInflater.from(context);
        View content = inflater.inflate(R.layout.sheet_reel_watch, null, false);

        ImageView poster = content.findViewById(R.id.sheet_poster);
        TextView movie = content.findViewById(R.id.sheet_movie);
        View close = content.findViewById(R.id.sheet_btn_close);
        LinearLayout options = content.findViewById(R.id.sheet_options);

        movie.setText(TextUtils.isEmpty(item.title) ? "" : item.title);
        if (!TextUtils.isEmpty(item.posterUrl)) {
            Glide.with(context).load(item.posterUrl).centerCrop().into(poster);
        }

        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });

        List<ReelItem.WatchOption> rows = new ArrayList<>();
        if (item.watchOptions != null) rows.addAll(item.watchOptions);

        boolean hasStreamix = false;
        for (ReelItem.WatchOption option : rows) {
            if (option.type == ReelItem.WatchOption.TYPE_STREAMIX) {
                hasStreamix = true;
                break;
            }
        }

        if (!hasStreamix) {
            rows.add(0, new ReelItem.WatchOption(
                    ReelItem.WatchOption.TYPE_STREAMIX,
                    null,
                    null).withBadge("In app"));
        }

        for (final ReelItem.WatchOption option : rows) {
            View row = inflater.inflate(R.layout.item_reel_watch_option, options, false);
            bindRow(context, row, option);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    listener.onOptionSelected(item, option);
                    dialog.dismiss();
                }
            });
            options.addView(row);
        }

        dialog.setContentView(content);

        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface d) {
                View sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
                if (sheet != null) {
                    sheet.setBackgroundColor(Color.TRANSPARENT);
                    BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(sheet);
                    behavior.setSkipCollapsed(true);
                    behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                }
            }
        });

        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                listener.onSheetDismissed();
            }
        });

        dialog.show();
    }

    private static void bindRow(Context context, View row, ReelItem.WatchOption option) {
        View frame = row.findViewById(R.id.option_icon_frame);
        ImageView icon = row.findViewById(R.id.option_icon);
        ImageView logo = row.findViewById(R.id.option_logo);
        TextView title = row.findViewById(R.id.option_title);
        TextView subtitle = row.findViewById(R.id.option_subtitle);
        TextView badge = row.findViewById(R.id.option_badge);

        int iconRes;
        int defaultTitle;
        int subtitleRes;

        switch (option.type) {
            case ReelItem.WatchOption.TYPE_STREAMIX:
                iconRes = R.drawable.ic_reel_play;
                defaultTitle = R.string.reels_option_streamix_title;
                subtitleRes = R.string.reels_option_streamix_subtitle;
                break;

            case ReelItem.WatchOption.TYPE_CINEMA:
                iconRes = R.drawable.ic_reel_ticket;
                defaultTitle = R.string.reels_option_cinema_title;
                subtitleRes = R.string.reels_option_cinema_subtitle;
                break;

            case ReelItem.WatchOption.TYPE_RENT:
                iconRes = R.drawable.ic_reel_tv;
                defaultTitle = R.string.reels_option_rent_title;
                subtitleRes = R.string.reels_option_rent_subtitle;
                break;

            case ReelItem.WatchOption.TYPE_STREAMING:
            default:
                iconRes = R.drawable.ic_reel_tv;
                defaultTitle = R.string.reels_option_streaming_title;
                subtitleRes = R.string.reels_option_streaming_subtitle;
                break;
        }

        title.setText(TextUtils.isEmpty(option.provider)
                ? context.getString(defaultTitle)
                : option.provider);
        subtitle.setText(subtitleRes);
        icon.setImageResource(iconRes);

        if (option.type == ReelItem.WatchOption.TYPE_STREAMIX) {
            frame.setBackgroundResource(R.drawable.bg_reel_option_icon_accent);
            icon.setColorFilter(ContextCompat.getColor(context, R.color.reel_on_accent));
        } else {
            frame.setBackgroundResource(R.drawable.bg_reel_option_icon);
            icon.setColorFilter(ContextCompat.getColor(context, R.color.reel_text_primary));
        }

        if (!TextUtils.isEmpty(option.logoUrl)) {
            logo.setVisibility(View.VISIBLE);
            icon.setVisibility(View.GONE);
            Glide.with(context).load(option.logoUrl).centerCrop().into(logo);
        } else {
            logo.setVisibility(View.GONE);
            icon.setVisibility(View.VISIBLE);
        }

        if (!TextUtils.isEmpty(option.badge)) {
            badge.setText(option.badge);
            badge.setVisibility(View.VISIBLE);
        } else {
            badge.setVisibility(View.GONE);
        }
    }
}
