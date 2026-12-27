package org.mayweb.streamix;

import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import java.util.ArrayList;
import java.util.Locale;

public class OfflineDownloadAdapter
        extends RecyclerView.Adapter<OfflineDownloadAdapter.DownloadViewHolder> {

    public interface OnDownloadClickListener {
        void onDownloadClick(
                OfflineDownloadItem item
        );

        void onDownloadLongClick(
                OfflineDownloadItem item
        );
    }

    private final ArrayList<OfflineDownloadItem> items =
            new ArrayList<>();

    private final boolean tvMode;
    private final OnDownloadClickListener listener;

    public OfflineDownloadAdapter(
            boolean tvMode,
            OnDownloadClickListener listener
    ) {
        this.tvMode = tvMode;
        this.listener = listener;
    }

    public void submitItems(
            ArrayList<OfflineDownloadItem> newItems
    ) {
        items.clear();

        if (newItems != null) {
            items.addAll(newItems);
        }

        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public DownloadViewHolder onCreateViewHolder(
            @NonNull ViewGroup parent,
            int viewType
    ) {
        View view =
                LayoutInflater.from(
                        parent.getContext()
                ).inflate(
                        R.layout.item_offline_download,
                        parent,
                        false
                );

        if (tvMode) {
            view.setFocusable(true);
            view.setFocusableInTouchMode(false);
        }

        return new DownloadViewHolder(
                view
        );
    }

    @Override
    public void onBindViewHolder(
            @NonNull final DownloadViewHolder holder,
            int position
    ) {
        final OfflineDownloadItem item =
                items.get(position);

        holder.title.setText(
                item.getPrimaryTitle()
        );

        String episodeLine =
                item.getEpisodeLine();

        if (episodeLine.isEmpty()) {
            holder.episodeLine
                    .setVisibility(
                            View.GONE
                    );
        } else {
            holder.episodeLine
                    .setVisibility(
                            View.VISIBLE
                    );

            holder.episodeLine
                    .setText(
                            episodeLine
                    );
        }

        StringBuilder meta =
                new StringBuilder();

        meta.append(
                item.getQualityLabel()
        );

        String size =
                item.getSizeText();

        if (!size.isEmpty()) {
            meta.append(" • ")
                    .append(size);
        }

        holder.meta.setText(
                meta.toString()
        );

        bindStatus(
                holder,
                item
        );

        bindProgress(
                holder,
                item
        );

        String artwork =
                item.getArtworkUrl();

        if (artwork.isEmpty()) {
            holder.artwork
                    .setImageResource(
                            R.drawable.streamix_overlay_1
                    );
        } else {
            Glide.with(
                    holder.itemView
            )
                    .load(artwork)
                    .placeholder(
                            R.drawable.streamix_overlay_1
                    )
                    .error(
                            R.drawable.streamix_overlay_1
                    )
                    .centerCrop()
                    .dontAnimate()
                    .into(
                            holder.artwork
                    );
        }

        holder.itemView
                .setContentDescription(
                        buildContentDescription(
                                item
                        )
                );

        holder.itemView
                .setOnClickListener(
                        new View.OnClickListener() {
                            @Override
                            public void onClick(
                                    View view
                            ) {
                                if (listener != null) {
                                    listener.onDownloadClick(
                                            item
                                    );
                                }
                            }
                        }
                );

        holder.itemView
                .setOnLongClickListener(
                        new View.OnLongClickListener() {
                            @Override
                            public boolean onLongClick(
                                    View view
                            ) {
                                if (listener != null) {
                                    listener.onDownloadLongClick(
                                            item
                                    );
                                }

                                return true;
                            }
                        }
                );

        holder.action
                .setOnClickListener(
                        new View.OnClickListener() {
                            @Override
                            public void onClick(
                                    View view
                            ) {
                                if (listener == null) {
                                    return;
                                }

                                if (item.isReadyOffline()) {
                                    listener.onDownloadClick(
                                            item
                                    );
                                } else {
                                    listener.onDownloadLongClick(
                                            item
                                    );
                                }
                            }
                        }
                );

        holder.action
                .setOnLongClickListener(
                        new View.OnLongClickListener() {
                            @Override
                            public boolean onLongClick(
                                    View view
                            ) {
                                if (listener != null) {
                                    listener.onDownloadLongClick(
                                            item
                                    );
                                }

                                return true;
                            }
                        }
                );
    }

    private void bindProgress(
            DownloadViewHolder holder,
            OfflineDownloadItem item
    ) {
        if (!item.shouldShowProgress()) {
            holder.progressBlock
                    .setVisibility(
                            View.GONE
                    );

            holder.progressBar
                    .setProgress(
                            0
                    );

            holder.progressText
                    .setText(
                            ""
                    );

            return;
        }

        holder.progressBlock
                .setVisibility(
                        View.VISIBLE
                );

        long total =
                item.getProgressTotalBytes();

        if (total > 0) {
            holder.progressBar
                    .setIndeterminate(
                            false
                    );

            holder.progressBar
                    .setProgress(
                            item.getProgressPercent()
                    );
        } else {
            holder.progressBar
                    .setIndeterminate(
                            true
                    );
        }

        holder.progressText
                .setText(
                        item.getProgressText()
                );
    }

    private void bindStatus(
            DownloadViewHolder holder,
            OfflineDownloadItem item
    ) {
        if (item.isReadyOffline()) {
            holder.status.setText(
                    "READY OFFLINE"
            );

            holder.status.setTextColor(
                    Color.parseColor(
                            "#D5EA32"
                    )
            );

            holder.actionText.setText(
                    "Watch offline"
            );

            holder.actionIcon
                    .setImageResource(
                            R.drawable.play
                    );

            return;
        }

        String status =
                item.getEffectiveStatus()
                        .toLowerCase(
                                Locale.US
                        );

        if (
                "started".equals(status)
                        || "downloading".equals(status)
                        || "prepared".equals(status)
        ) {
            holder.status.setText(
                    "DOWNLOADING"
            );

            holder.status.setTextColor(
                    Color.parseColor(
                            "#D5EA32"
                    )
            );

            holder.actionText.setText(
                    "Manage"
            );

            holder.actionIcon
                    .setImageResource(
                            R.drawable.ic_download_streamix
                    );

            return;
        }

        if ("paused".equals(status)) {
            holder.status.setText(
                    "PAUSED"
            );

            holder.status.setTextColor(
                    Color.parseColor(
                            "#FFD166"
                    )
            );

            holder.actionText.setText(
                    "Resume"
            );

            holder.actionIcon
                    .setImageResource(
                            R.drawable.ic_download_streamix
                    );

            return;
        }

        if ("retrying".equals(status)) {
            holder.status.setText(
                    "RECONNECTING"
            );

            holder.status.setTextColor(
                    Color.parseColor(
                            "#FFD166"
                    )
            );

            holder.actionText.setText(
                    "Retry now"
            );

            holder.actionIcon
                    .setImageResource(
                            R.drawable.ic_download_streamix
                    );

            return;
        }

        if ("failed".equals(status)) {
            holder.status.setText(
                    "FAILED"
            );

            holder.status.setTextColor(
                    Color.parseColor(
                            "#E57373"
                    )
            );

            holder.actionText.setText(
                    "Options"
            );

            holder.actionIcon
                    .setImageResource(
                            R.drawable.ic_download_streamix
                    );

            return;
        }

        if ("deleted".equals(status)) {
            holder.status.setText(
                    "REMOVED"
            );

            holder.status.setTextColor(
                    Color.parseColor(
                            "#9E9E9E"
                    )
            );

            holder.actionText.setText(
                    "Download again"
            );

            holder.actionIcon
                    .setImageResource(
                            R.drawable.ic_download_streamix
                    );

            return;
        }

        holder.status.setText(
                status.isEmpty()
                        ? "NOT OFFLINE"
                        : status.toUpperCase(
                        Locale.US
                )
        );

        holder.status.setTextColor(
                Color.parseColor(
                        "#A0A0A0"
                )
        );

        holder.actionText.setText(
                "Options"
        );

        holder.actionIcon
                .setImageResource(
                        R.drawable.ic_download_streamix
                );
    }

    private String buildContentDescription(
            OfflineDownloadItem item
    ) {
        StringBuilder builder =
                new StringBuilder(
                        item.getPrimaryTitle()
                );

        String episode =
                item.getEpisodeLine();

        if (!episode.isEmpty()) {
            builder.append(", ")
                    .append(episode);
        }

        builder.append(", ")
                .append(
                        item.isReadyOffline()
                                ? "ready offline"
                                : item.getEffectiveStatus()
                );

        if (item.shouldShowProgress()) {
            builder.append(", ")
                    .append(
                            item.getProgressText()
                    );
        }

        return builder.toString();
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class DownloadViewHolder
            extends RecyclerView.ViewHolder {

        final LinearLayout root;
        final ImageView artwork;

        final TextView title;
        final TextView episodeLine;
        final TextView meta;
        final TextView status;

        final LinearLayout progressBlock;
        final ProgressBar progressBar;
        final TextView progressText;

        final LinearLayout action;
        final ImageView actionIcon;
        final TextView actionText;

        DownloadViewHolder(
                @NonNull View itemView
        ) {
            super(itemView);

            root =
                    itemView.findViewById(
                            R.id.offlineDownloadRoot
                    );

            artwork =
                    itemView.findViewById(
                            R.id.offlineDownloadArtwork
                    );

            title =
                    itemView.findViewById(
                            R.id.offlineDownloadTitle
                    );

            episodeLine =
                    itemView.findViewById(
                            R.id.offlineDownloadEpisode
                    );

            meta =
                    itemView.findViewById(
                            R.id.offlineDownloadMeta
                    );

            status =
                    itemView.findViewById(
                            R.id.offlineDownloadStatus
                    );

            progressBlock =
                    itemView.findViewById(
                            R.id.offlineDownloadProgressBlock
                    );

            progressBar =
                    itemView.findViewById(
                            R.id.offlineDownloadProgressBar
                    );

            progressText =
                    itemView.findViewById(
                            R.id.offlineDownloadProgressText
                    );

            action =
                    itemView.findViewById(
                            R.id.offlineDownloadAction
                    );

            actionIcon =
                    itemView.findViewById(
                            R.id.offlineDownloadActionIcon
                    );

            actionText =
                    itemView.findViewById(
                            R.id.offlineDownloadActionText
                    );
        }
    }
}
