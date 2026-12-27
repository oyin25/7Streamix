package org.mayweb.streamix;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.cardview.widget.CardView;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import java.util.ArrayList;
import java.util.Locale;

public class PersonCreditAdapter extends RecyclerView.Adapter<PersonCreditAdapter.Holder> {

    public interface OnCreditClickListener {
        void onCreditClick(PersonCredit credit, ImageView sharedPoster);
    }

    private final ArrayList<PersonCredit> items = new ArrayList<>();
    private final boolean compact;
    private final OnCreditClickListener listener;

    public PersonCreditAdapter(boolean compact, OnCreditClickListener listener) {
        this.compact = compact;
        this.listener = listener;
    }

    public void submit(ArrayList<PersonCredit> credits) {
        items.clear();
        if (credits != null) items.addAll(credits);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_person_credit, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        PersonCredit item = items.get(position);
        holder.title.setText(item.title == null ? "" : item.title);

        String year = yearOf(item.releaseDate);
        String rating = item.rating > 0
                ? String.format(Locale.US, "★ %.1f", item.rating)
                : "";
        String type = "tv".equalsIgnoreCase(item.mediaType) ? "Series" : "Movie";

        StringBuilder meta = new StringBuilder();
        if (!year.isEmpty()) meta.append(year);
        if (!rating.isEmpty()) {
            if (meta.length() > 0) meta.append("  •  ");
            meta.append(rating);
        }
        if (meta.length() > 0) meta.append("  •  ");
        meta.append(type);
        holder.meta.setText(meta.toString());

        String role = clean(item.character);
        if (role.isEmpty()) role = clean(item.job);
        if (role.isEmpty() || compact) {
            holder.role.setVisibility(View.GONE);
        } else {
            holder.role.setVisibility(View.VISIBLE);
            holder.role.setText(role);
        }

        if (item.posterUrl == null || item.posterUrl.trim().isEmpty()) {
            holder.poster.setImageResource(R.drawable.poster_placeholder_1);
        } else {
            Glide.with(holder.poster.getContext())
                    .load(item.posterUrl)
                    .placeholder(R.drawable.poster_placeholder_1)
                    .error(R.drawable.poster_placeholder_1)
                    .centerCrop()
                    .into(holder.poster);
        }

        boolean tv = isTv(holder.itemView.getContext());
        if (compact) {
            int width = dp(holder.itemView.getContext(), tv ? 152 : 126);
            ViewGroup.LayoutParams lp = holder.itemView.getLayoutParams();
            lp.width = width;
            holder.itemView.setLayoutParams(lp);
        }

        ViewGroup.LayoutParams cardLp = holder.card.getLayoutParams();
        cardLp.height = dp(holder.itemView.getContext(), compact ? (tv ? 210 : 174) : (tv ? 250 : 180));
        holder.card.setLayoutParams(cardLp);

        if (android.os.Build.VERSION.SDK_INT >= 21) {
            holder.poster.setTransitionName("credit_" + item.mediaType + "_" + item.tmdbId);
        }

        holder.itemView.setOnClickListener(v -> {
            if (listener != null && item.tmdbId > 0) {
                listener.onCreditClick(item, holder.poster);
            }
        });

        holder.itemView.setOnFocusChangeListener((v, hasFocus) -> {
            if (!isTv(v.getContext())) return;
            float scale = hasFocus ? 1.045f : 1f;
            v.animate().scaleX(scale).scaleY(scale).setDuration(150L).start();
            holder.card.setCardElevation(dp(v.getContext(), hasFocus ? 8 : 0));
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static String yearOf(String date) {
        if (date == null || date.length() < 4) return "";
        return date.substring(0, 4);
    }

    private static boolean isTv(Context context) {
        int type = context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_TYPE_MASK;
        return type == Configuration.UI_MODE_TYPE_TELEVISION
                || context.getResources().getConfiguration().smallestScreenWidthDp >= 720;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static class Holder extends RecyclerView.ViewHolder {
        CardView card;
        ImageView poster;
        TextView title;
        TextView meta;
        TextView role;

        Holder(@NonNull View itemView) {
            super(itemView);
            card = itemView.findViewById(R.id.personCreditCard);
            poster = itemView.findViewById(R.id.personCreditPoster);
            title = itemView.findViewById(R.id.personCreditTitle);
            meta = itemView.findViewById(R.id.personCreditMeta);
            role = itemView.findViewById(R.id.personCreditRole);
        }
    }
}
