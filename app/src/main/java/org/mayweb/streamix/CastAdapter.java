package org.mayweb.streamix;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import java.util.ArrayList;

public class CastAdapter extends RecyclerView.Adapter<CastAdapter.CastViewHolder> {

    public interface OnCastClickListener {
        void onCastClick(CastMember cast, ImageView sharedImage);
    }

    private final ArrayList<CastMember> castList;
    private final OnCastClickListener listener;

    public CastAdapter(ArrayList<CastMember> castList) {
        this(castList, null);
    }

    public CastAdapter(ArrayList<CastMember> castList, OnCastClickListener listener) {
        this.castList = castList;
        this.listener = listener;
    }

    @NonNull
    @Override
    public CastViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_cast, parent, false);
        return new CastViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull CastViewHolder holder, int position) {
        final CastMember cast = castList.get(position);

        holder.castName.setText(cast.name == null ? "" : cast.name);

        if (cast.character == null || cast.character.trim().isEmpty()) {
            holder.castCharacter.setVisibility(View.GONE);
        } else {
            holder.castCharacter.setVisibility(View.VISIBLE);
            holder.castCharacter.setText(cast.character);
        }

        String profileUrl = cast.profileUrl;
        if (profileUrl == null || profileUrl.trim().isEmpty()) {
            holder.castImage.setImageResource(R.drawable.cast_placeholder);
        } else {
            Glide.with(holder.castImage.getContext())
                    .load(profileUrl)
                    .placeholder(R.drawable.cast_placeholder)
                    .error(R.drawable.cast_placeholder)
                    .circleCrop()
                    .dontAnimate()
                    .into(holder.castImage);
        }

        if (android.os.Build.VERSION.SDK_INT >= 21) {
            holder.castImage.setTransitionName("person_" + cast.personId);
        }

        holder.itemView.setOnClickListener(v -> {
            if (listener != null && cast.personId > 0) {
                listener.onCastClick(cast, holder.castImage);
            }
        });

        if (isTv(holder.itemView.getContext())) {
            holder.itemView.setOnFocusChangeListener((v, hasFocus) -> {
                float scale = hasFocus ? 1.055f : 1f;
                v.animate()
                        .scaleX(scale)
                        .scaleY(scale)
                        .setDuration(150L)
                        .start();
                holder.castName.setAlpha(hasFocus ? 1f : 0.92f);
                holder.castCharacter.setAlpha(hasFocus ? 1f : 0.72f);
            });
        }
    }

    private boolean isTv(Context context) {
        int uiMode = context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_TYPE_MASK;
        return uiMode == Configuration.UI_MODE_TYPE_TELEVISION
                || context.getResources().getConfiguration().smallestScreenWidthDp >= 720;
    }

    @Override
    public int getItemCount() {
        return castList == null ? 0 : castList.size();
    }

    static class CastViewHolder extends RecyclerView.ViewHolder {
        ImageView castImage;
        TextView castName;
        TextView castCharacter;

        CastViewHolder(@NonNull View itemView) {
            super(itemView);
            castImage = itemView.findViewById(R.id.castImage);
            castName = itemView.findViewById(R.id.castName);
            castCharacter = itemView.findViewById(R.id.castCharacter);
        }
    }
}
