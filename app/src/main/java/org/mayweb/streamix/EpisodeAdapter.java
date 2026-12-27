package org.mayweb.streamix;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

public class EpisodeAdapter extends RecyclerView.Adapter<EpisodeAdapter.EpisodeViewHolder> {

    public interface OnEpisodeActionListener {
        void onEpisodeClick(Episode episode);
        void onEpisodeDownloadClick(Episode episode);
    }

    private final ArrayList<Episode> episodes = new ArrayList<>();
    private final OnEpisodeActionListener listener;
    private final boolean tvMode;

    public EpisodeAdapter(boolean tvMode, OnEpisodeActionListener listener) {
        this.tvMode = tvMode;
        this.listener = listener;
    }

    public void submitEpisodes(ArrayList<Episode> newEpisodes) {
        episodes.clear();

        if (newEpisodes != null) {
            episodes.addAll(newEpisodes);
        }

        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public EpisodeViewHolder onCreateViewHolder(
            @NonNull ViewGroup parent,
            int viewType
    ) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_episode, parent, false);

        if (tvMode) {
            RecyclerView.LayoutParams params =
                    new RecyclerView.LayoutParams(
                            dp(parent.getContext(), 430),
                            ViewGroup.LayoutParams.WRAP_CONTENT
                    );

            params.setMarginEnd(dp(parent.getContext(), 18));
            view.setLayoutParams(params);
            view.setFocusable(true);
            view.setFocusableInTouchMode(false);
        }

        return new EpisodeViewHolder(view);
    }

    @Override
    public void onBindViewHolder(
            @NonNull EpisodeViewHolder holder,
            int position
    ) {
        final Episode episode = episodes.get(position);

        String title = episode.name;

        if (title == null || title.trim().isEmpty()) {
            title = "Episode " + episode.episodeNumber;
        }

        if (episode.episodeNumber > 0) {
            title = episode.episodeNumber + ". " + title;
        }

        holder.episodeTitle.setText(title);

        StringBuilder meta = new StringBuilder();

        if (episode.episodeNumber > 0) {
            meta.append("S")
                    .append(episode.seasonNumber)
                    .append(" E")
                    .append(episode.episodeNumber);
        }

        String runtime = episode.getRuntimeText();

        if (runtime != null && !runtime.trim().isEmpty()) {
            appendMeta(meta, runtime.trim());
        }

        String airDate = formatAirDate(episode.airDate);

        if (!airDate.isEmpty()) {
            appendMeta(meta, airDate);
        }

        if (episode.voteAverage > 0) {
            appendMeta(
                    meta,
                    "★ " + String.format(
                            Locale.US,
                            "%.1f",
                            episode.voteAverage
                    )
            );
        }

        if (meta.length() == 0) {
            holder.episodeMeta.setVisibility(View.GONE);
        } else {
            holder.episodeMeta.setVisibility(View.VISIBLE);
            holder.episodeMeta.setText(meta.toString());
        }

        if (episode.overview == null || episode.overview.trim().isEmpty()) {
            holder.episodeOverview.setVisibility(View.GONE);
        } else {
            holder.episodeOverview.setVisibility(View.VISIBLE);
            holder.episodeOverview.setText(episode.overview.trim());
        }

        if (episode.stillUrl == null || episode.stillUrl.trim().isEmpty()) {
            holder.episodeImage.setImageResource(
                    R.drawable.streamix_overlay_1
            );
        } else {
            Glide.with(holder.itemView)
                    .load(episode.stillUrl)
                    .placeholder(R.drawable.streamix_overlay_1)
                    .error(R.drawable.streamix_overlay_1)
                    .centerCrop()
                    .dontAnimate()
                    .into(holder.episodeImage);
        }

        final String finalTitle = title;

        holder.itemView.setContentDescription(finalTitle);

        holder.episodeDownloadButton.setContentDescription(
                "Download " + finalTitle
        );

        holder.itemView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (listener != null) {
                    listener.onEpisodeClick(episode);
                }
            }
        });

        holder.episodeDownloadButton.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        if (listener != null) {
                            listener.onEpisodeDownloadClick(episode);
                        }
                    }
                }
        );
    }

    @Override
    public int getItemCount() {
        return episodes.size();
    }

    private static void appendMeta(
            StringBuilder builder,
            String value
    ) {
        if (value == null || value.trim().isEmpty()) {
            return;
        }

        if (builder.length() > 0) {
            builder.append(" • ");
        }

        builder.append(value);
    }

    private static String formatAirDate(String airDate) {
        if (airDate == null || airDate.trim().isEmpty()) {
            return "";
        }

        try {
            SimpleDateFormat input =
                    new SimpleDateFormat(
                            "yyyy-MM-dd",
                            Locale.US
                    );

            input.setLenient(false);

            Date date = input.parse(airDate.trim());

            if (date == null) {
                return airDate.trim();
            }

            SimpleDateFormat output =
                    new SimpleDateFormat(
                            "MMM d, yyyy",
                            Locale.US
                    );

            return output.format(date);

        } catch (Exception ignored) {
            return airDate.trim();
        }
    }

    private static int dp(
            Context context,
            int value
    ) {
        return Math.round(
                value *
                        context.getResources()
                                .getDisplayMetrics()
                                .density
        );
    }

    static class EpisodeViewHolder
            extends RecyclerView.ViewHolder {

        final ImageView episodeImage;
        final TextView episodeTitle;
        final TextView episodeMeta;
        final TextView episodeOverview;
        final ImageView episodeDownloadButton;

        EpisodeViewHolder(
                @NonNull View itemView
        ) {
            super(itemView);

            episodeImage =
                    itemView.findViewById(
                            R.id.episodeImage
                    );

            episodeTitle =
                    itemView.findViewById(
                            R.id.episodeTitle
                    );

            episodeMeta =
                    itemView.findViewById(
                            R.id.episodeMeta
                    );

            episodeOverview =
                    itemView.findViewById(
                            R.id.episodeOverview
                    );

            episodeDownloadButton =
                    itemView.findViewById(
                            R.id.episodeDownloadButton
                    );
        }
    }
}
