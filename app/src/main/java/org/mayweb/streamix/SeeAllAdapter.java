package org.mayweb.streamix;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.app.ActivityOptionsCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class SeeAllAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    private static final int TYPE_POSTER = 1;
    private static final int TYPE_PERSON = 2;

    private final List<Movie> items;
    private final boolean peopleMode;
    private boolean tvMode;
    private int cardWidthPx;
    private int posterHeightPx;

    public SeeAllAdapter(List<Movie> items, boolean peopleMode) {
        this(items, peopleMode, false);
    }

    public SeeAllAdapter(List<Movie> items, boolean peopleMode, boolean tvMode) {
        this.items = items;
        this.peopleMode = peopleMode;
        this.tvMode = tvMode;
        setHasStableIds(true);
    }

    public void setTvMode(boolean tvMode) {
        if (this.tvMode == tvMode) return;
        this.tvMode = tvMode;
        notifyDataSetChanged();
    }

    public void setCardMetrics(int cardWidthPx, int posterHeightPx) {
        if (cardWidthPx <= 0 || posterHeightPx <= 0) return;
        boolean changed = this.cardWidthPx != cardWidthPx || this.posterHeightPx != posterHeightPx;
        this.cardWidthPx = cardWidthPx;
        this.posterHeightPx = posterHeightPx;
        if (changed) notifyDataSetChanged();
    }

    @Override
    public long getItemId(int position) {
        if (items == null || position < 0 || position >= items.size()) return RecyclerView.NO_ID;
        Movie item = items.get(position);
        if (item == null) return position;
        long type = "tv".equalsIgnoreCase(item.getMediaType()) ? 2L :
                ("person".equalsIgnoreCase(item.getMediaType()) ? 3L : 1L);
        return type * 1_000_000_000L + Math.max(0, item.getTmdbId());
    }

    @Override
    public int getItemViewType(int position) {
        if (peopleMode) return TYPE_PERSON;
        Movie item = items.get(position);
        return item != null && "person".equalsIgnoreCase(item.getMediaType()) ? TYPE_PERSON : TYPE_POSTER;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (viewType == TYPE_PERSON) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_cast, parent, false);
            return new PersonHolder(view);
        }
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_see_all_poster, parent, false);
        return new PosterHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        Movie item = items.get(position);
        if (item == null) return;
        if (holder instanceof PersonHolder) bindPerson((PersonHolder) holder, item);
        else if (holder instanceof PosterHolder) bindPoster((PosterHolder) holder, item);
    }

    private void bindPoster(@NonNull final PosterHolder holder, @NonNull final Movie movie) {
        applyMetrics(holder);

        holder.itemView.setFocusable(true);
        holder.itemView.setFocusableInTouchMode(false);
        holder.itemView.setClickable(true);
        holder.title.setText(movie.getTitle());

        String meta = buildPosterMeta(movie);
        if (meta.isEmpty()) {
            holder.date.setVisibility(View.GONE);
            holder.date.setText("");
        } else {
            holder.date.setVisibility(View.VISIBLE);
            holder.date.setText(meta);
        }

        String posterUrl = movie.getPosterUrl();
        if (posterUrl != null && !posterUrl.trim().isEmpty()) {
            Glide.with(holder.posterImage.getContext())
                    .load(posterUrl)
                    .placeholder(R.drawable.poster_placeholder_1)
                    .error(R.drawable.poster_placeholder_1)
                    .centerCrop()
                    .dontAnimate()
                    .into(holder.posterImage);
        } else {
            holder.posterImage.setImageResource(R.drawable.poster_placeholder_1);
        }

        String badge = movie.getBadgeText();
        if ((badge == null || badge.trim().isEmpty()) && isFutureReleaseDate(movie.getReleaseDate())) {
            badge = "UPCOMING";
        }
        if (badge != null && !badge.trim().isEmpty()) {
            holder.badge.setText(badge.trim().toUpperCase(Locale.US));
            holder.badge.setVisibility(View.VISIBLE);
        } else {
            holder.badge.setVisibility(View.GONE);
        }

        final String transitionName = "poster_" + movie.getMediaType() + "_" + movie.getTmdbId();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            holder.posterImage.setTransitionName(transitionName);
        }

        holder.itemView.setOnFocusChangeListener((view, hasFocus) -> {
            if (!tvMode) return;
            float scale = hasFocus ? 1.055f : 1f;
            view.animate()
                    .scaleX(scale)
                    .scaleY(scale)
                    .setDuration(hasFocus ? 150L : 120L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
            holder.title.setTextColor(hasFocus ? Color.WHITE : Color.parseColor("#F6F7F8"));
            holder.date.setTextColor(hasFocus ? Color.parseColor("#D5EA32") : Color.parseColor("#8D929A"));
            view.setTranslationZ(hasFocus ? dp(view.getContext(), 10) : 0f);
        });

        holder.itemView.setOnClickListener(v -> openDetails(v, holder.posterImage, movie, transitionName));
    }

    private void applyMetrics(PosterHolder holder) {
        if (cardWidthPx > 0) {
            ViewGroup.LayoutParams itemParams = holder.itemView.getLayoutParams();
            itemParams.width = cardWidthPx;
            holder.itemView.setLayoutParams(itemParams);
        }
        if (posterHeightPx > 0) {
            ViewGroup.LayoutParams posterParams = holder.posterRoot.getLayoutParams();
            posterParams.height = posterHeightPx;
            holder.posterRoot.setLayoutParams(posterParams);
        }
        holder.title.setTextSize(tvMode ? 15f : 13.5f);
        holder.date.setTextSize(tvMode ? 12.5f : 11.5f);
    }

    private void openDetails(View view, ImageView poster, Movie movie, String transitionName) {
        if (movie.getTmdbId() == 0) {
            Toast.makeText(view.getContext(), movie.getTitle(), Toast.LENGTH_SHORT).show();
            return;
        }
        Context context = view.getContext();
        Intent intent = new Intent(context, DetailsActivity.class);
        intent.putExtra("media_id", movie.getTmdbId());
        intent.putExtra("media_type", movie.getMediaType());
        intent.putExtra("title", movie.getTitle());
        intent.putExtra("overview", movie.getOverview());
        intent.putExtra("poster_url", movie.getPosterUrl());
        intent.putExtra("backdrop_url", movie.getBackdropUrl());
        intent.putExtra("transition_name", transitionName);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && context instanceof Activity) {
            Bundle options = ActivityOptionsCompat
                    .makeSceneTransitionAnimation((Activity) context, poster, transitionName)
                    .toBundle();
            context.startActivity(intent, options);
        } else {
            context.startActivity(intent);
        }
    }

    private String buildPosterMeta(Movie movie) {
        String year = extractYear(movie.getReleaseDate());
        double rating = movie.getRating();
        boolean hasRating = rating > 0.05d;
        String ratingText = hasRating ? String.format(Locale.US, "★ %.1f", rating) : "";
        if (!ratingText.isEmpty() && !year.isEmpty()) return ratingText + "  •  " + year;
        if (!ratingText.isEmpty()) return ratingText;
        return year;
    }

    private String extractYear(String date) {
        if (date == null) return "";
        String value = date.trim();
        if (value.length() >= 4 && value.substring(0, 4).matches("\\d{4}")) return value.substring(0, 4);
        return "";
    }

    private void bindPerson(@NonNull PersonHolder holder, @NonNull final Movie person) {
        applyPersonMetrics(holder);
        holder.itemView.setFocusable(true);
        holder.itemView.setFocusableInTouchMode(false);
        holder.itemView.setClickable(true);
        holder.castName.setText(person.getTitle());

        String subtitle = person.getOverview();
        if (subtitle == null || subtitle.trim().isEmpty()) subtitle = "Acting";
        holder.castCharacter.setText(subtitle);

        String profileUrl = person.getPosterUrl();
        if (profileUrl != null && !profileUrl.trim().isEmpty()) {
            Glide.with(holder.castImage.getContext())
                    .load(profileUrl)
                    .placeholder(R.drawable.icon_person_3_round)
                    .error(R.drawable.icon_person_3_round)
                    .circleCrop()
                    .dontAnimate()
                    .into(holder.castImage);
        } else {
            holder.castImage.setImageResource(R.drawable.icon_person_3_round);
        }

        holder.itemView.setOnFocusChangeListener((view, hasFocus) -> {
            if (!tvMode) return;
            float scale = hasFocus ? 1.06f : 1f;
            view.animate().scaleX(scale).scaleY(scale).setDuration(140L).start();
            holder.castCharacter.setTextColor(hasFocus ? Color.parseColor("#D5EA32") : Color.parseColor("#8A8F97"));
        });

        holder.itemView.setOnClickListener(v -> Toast.makeText(v.getContext(), person.getTitle(), Toast.LENGTH_SHORT).show());
    }

    private void applyPersonMetrics(PersonHolder holder) {
        if (cardWidthPx > 0) {
            ViewGroup.LayoutParams lp = holder.itemView.getLayoutParams();
            lp.width = cardWidthPx;
            holder.itemView.setLayoutParams(lp);
        }
        if (posterHeightPx > 0) {
            int size = Math.min(posterHeightPx, Math.max(cardWidthPx - dp(holder.itemView.getContext(), 18), dp(holder.itemView.getContext(), tvMode ? 118 : 86)));
            ViewGroup.LayoutParams shell = holder.castShell.getLayoutParams();
            shell.height = size;
            holder.castShell.setLayoutParams(shell);
        }
        holder.castName.setTextSize(tvMode ? 14f : 12.5f);
        holder.castCharacter.setTextSize(tvMode ? 12f : 10.5f);
    }

    private boolean isFutureReleaseDate(String releaseDate) {
        if (releaseDate == null || releaseDate.trim().isEmpty()) return false;
        try {
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            format.setLenient(false);
            Date release = format.parse(releaseDate);
            java.util.Calendar todayCal = java.util.Calendar.getInstance();
            todayCal.set(java.util.Calendar.HOUR_OF_DAY, 0);
            todayCal.set(java.util.Calendar.MINUTE, 0);
            todayCal.set(java.util.Calendar.SECOND, 0);
            todayCal.set(java.util.Calendar.MILLISECOND, 0);
            return release != null && release.after(todayCal.getTime());
        } catch (Exception ignored) {
            return false;
        }
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    @Override
    public int getItemCount() {
        return items == null ? 0 : items.size();
    }

    static class PosterHolder extends RecyclerView.ViewHolder {
        FrameLayout posterRoot;
        ImageView posterImage;
        TextView title;
        TextView date;
        TextView badge;

        PosterHolder(@NonNull View itemView) {
            super(itemView);
            posterRoot = itemView.findViewById(R.id.seeAllPosterRoot);
            posterImage = itemView.findViewById(R.id.seeAllPosterImage);
            title = itemView.findViewById(R.id.seeAllPosterTitle);
            date = itemView.findViewById(R.id.seeAllPosterDate);
            badge = itemView.findViewById(R.id.seeAllPosterBadge);
        }
    }

    static class PersonHolder extends RecyclerView.ViewHolder {
        FrameLayout castShell;
        ImageView castImage;
        TextView castName;
        TextView castCharacter;

        PersonHolder(@NonNull View itemView) {
            super(itemView);
            castShell = itemView.findViewById(R.id.castImageShell);
            castImage = itemView.findViewById(R.id.castImage);
            castName = itemView.findViewById(R.id.castName);
            castCharacter = itemView.findViewById(R.id.castCharacter);
        }
    }
}
