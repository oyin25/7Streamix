package org.mayweb.streamix;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import java.util.ArrayList;
import java.util.List;

public class ProfileAdapter
        extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    public interface OnProfileActionListener {
        void onProfileClicked(Profile profile, int position);
        void onAddClicked();
        void onEditToggled(boolean editModeNowOn);
    }

    private final ArrayList<Profile> items =
            new ArrayList<>();

    private final OnProfileActionListener listener;

    private boolean editMode = false;
    private int selectedProfileId = 0;

    public ProfileAdapter(
            List<Profile> initialItems,
            OnProfileActionListener listener
    ) {
        if (initialItems != null) {
            items.addAll(initialItems);
        }

        this.listener = listener;
    }

    public void setItems(List<Profile> newItems) {
        items.clear();

        if (newItems != null) {
            items.addAll(newItems);
        }

        notifyDataSetChanged();
    }

    public void setSelectedProfileId(int profileId) {
        selectedProfileId = profileId;
        notifyDataSetChanged();
    }

    public boolean isEditMode() {
        return editMode;
    }

    public void setEditMode(boolean value) {
        editMode = value;
        notifyDataSetChanged();
    }

    @Override
    public int getItemViewType(int position) {
        return items.get(position).getViewType();
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(
            @NonNull ViewGroup parent,
            int viewType
    ) {
        LayoutInflater inflater =
                LayoutInflater.from(parent.getContext());

        if (viewType == Profile.TYPE_ACTION) {
            View view = inflater.inflate(
                    R.layout.item_profile_action,
                    parent,
                    false
            );

            return new ActionViewHolder(view);
        }

        View view = inflater.inflate(
                R.layout.item_profile,
                parent,
                false
        );

        return new ProfileViewHolder(view);
    }

    @Override
    public void onBindViewHolder(
            @NonNull RecyclerView.ViewHolder holder,
            int position
    ) {
        Profile item = items.get(position);

        if (holder instanceof ProfileViewHolder) {
            bindProfile(
                    (ProfileViewHolder) holder,
                    item
            );
        } else if (holder instanceof ActionViewHolder) {
            bindAction(
                    (ActionViewHolder) holder,
                    item
            );
        }
    }

    private void bindProfile(
            final ProfileViewHolder holder,
            final Profile profile
    ) {
        holder.name.setText(
                profile.getName()
        );

        final boolean selected =
                profile.getId() == selectedProfileId;

        holder.name.setTextColor(
                selected
                        ? Color.parseColor("#D5EA32")
                        : Color.WHITE
        );

        holder.editBadge.setVisibility(
                editMode
                        ? View.VISIBLE
                        : View.GONE
        );

        bindAvatar(
                holder,
                profile
        );

        holder.avatarFrame.setContentDescription(
                profile.getName()
                        + (
                        profile.isKids()
                                ? ", Kids profile"
                                : ", profile"
                )
                        + (
                        selected
                                ? ", selected"
                                : ""
                )
        );

        View.OnClickListener clickListener =
                new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        if (listener == null) {
                            return;
                        }

                        int adapterPosition =
                                holder.getAdapterPosition();

                        if (
                                adapterPosition
                                        == RecyclerView.NO_POSITION
                        ) {
                            return;
                        }

                        listener.onProfileClicked(
                                profile,
                                adapterPosition
                        );
                    }
                };

        holder.avatarFrame.setOnClickListener(
                clickListener
        );

        holder.itemView.setOnClickListener(
                clickListener
        );

        holder.avatarFrame.setFocusable(
                true
        );

        holder.avatarFrame.setFocusableInTouchMode(
                false
        );

        holder.itemView.setFocusable(
                false
        );

        holder.avatarFrame.setOnFocusChangeListener(
                new View.OnFocusChangeListener() {
                    @Override
                    public void onFocusChange(
                            View view,
                            boolean hasFocus
                    ) {
                        if (hasFocus) {
                            holder.avatarFrame.setForeground(
                                    createFocusRing(
                                            holder.itemView,
                                            2,
                                            "#D5EA32"
                                    )
                            );

                            holder.name.setTextColor(
                                    Color.parseColor("#D5EA32")
                            );
                        } else {
                            holder.avatarFrame.setForeground(
                                    holder.normalForeground
                            );

                            holder.name.setTextColor(
                                    selected
                                            ? Color.parseColor("#D5EA32")
                                            : Color.WHITE
                            );
                        }
                    }
                }
        );
    }

    private void bindAvatar(
            ProfileViewHolder holder,
            Profile profile
    ) {
        String avatarUrl =
                clean(
                        profile.getAvatarUrl()
                );

        if (!avatarUrl.isEmpty()) {
            holder.avatarFrame.setBackgroundResource(
                    R.drawable.bg_avatar_rounded
            );

            holder.avatarFrame.setBackgroundTintList(
                    null
            );

            holder.kidsLabel.setVisibility(
                    View.GONE
            );

            holder.face.setVisibility(
                    View.VISIBLE
            );

            ViewGroup.LayoutParams params =
                    holder.face.getLayoutParams();

            params.width =
                    ViewGroup.LayoutParams.MATCH_PARENT;

            params.height =
                    ViewGroup.LayoutParams.MATCH_PARENT;

            holder.face.setLayoutParams(
                    params
            );

            holder.face.setScaleType(
                    ImageView.ScaleType.CENTER_CROP
            );

            Glide.with(
                    holder.itemView.getContext()
            )
                    .load(avatarUrl)
                    .placeholder(
                            profile.isKids()
                                    ? R.drawable.ic_smiley_face
                                    : R.drawable.ic_smiley_face
                    )
                    .error(
                            R.drawable.ic_smiley_face
                    )
                    .into(
                            holder.face
                    );

            return;
        }

        Glide.with(
                holder.itemView.getContext()
        ).clear(
                holder.face
        );

        ViewGroup.LayoutParams params =
                holder.face.getLayoutParams();

        params.width =
                dp(holder.itemView, 40);

        params.height =
                dp(holder.itemView, 40);

        holder.face.setLayoutParams(
                params
        );

        holder.face.setScaleType(
                ImageView.ScaleType.CENTER_INSIDE
        );

        if (profile.isKids()) {
            holder.avatarFrame.setBackgroundResource(
                    R.drawable.bg_kids_avatar
            );

            holder.avatarFrame.setBackgroundTintList(
                    null
            );

            holder.face.setVisibility(
                    View.GONE
            );

            holder.kidsLabel.setVisibility(
                    View.VISIBLE
            );
        } else {
            holder.avatarFrame.setBackgroundResource(
                    R.drawable.bg_avatar_rounded
            );

            holder.avatarFrame.setBackgroundTintList(
                    ColorStateList.valueOf(
                            profile.getFallbackAvatarColor()
                    )
            );

            holder.face.setImageResource(
                    R.drawable.ic_smiley_face
            );

            holder.face.setVisibility(
                    View.VISIBLE
            );

            holder.kidsLabel.setVisibility(
                    View.GONE
            );
        }
    }

    private void bindAction(
            final ActionViewHolder holder,
            final Profile profile
    ) {
        final boolean editTile =
                profile.getActionKind()
                        == Profile.ACTION_EDIT;

        holder.label.setText(
                editTile
                        ? (
                        editMode
                                ? "Done"
                                : "Edit"
                )
                        : "Add"
        );

        holder.icon.setImageResource(
                profile.getActionIconRes()
        );

        holder.actionFrame.setContentDescription(
                editTile
                        ? (
                        editMode
                                ? "Done editing profiles"
                                : "Edit profiles"
                )
                        : "Add profile"
        );

        holder.actionFrame.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        if (listener == null) {
                            return;
                        }

                        if (editTile) {
                            setEditMode(
                                    !editMode
                            );

                            listener.onEditToggled(
                                    editMode
                            );
                        } else {
                            listener.onAddClicked();
                        }
                    }
                }
        );

        holder.actionFrame.setFocusable(
                true
        );

        holder.actionFrame.setFocusableInTouchMode(
                false
        );

        holder.actionFrame.setOnFocusChangeListener(
                new View.OnFocusChangeListener() {
                    @Override
                    public void onFocusChange(
                            View view,
                            boolean hasFocus
                    ) {
                        holder.actionFrame.setForeground(
                                hasFocus
                                        ? createFocusRing(
                                        holder.itemView,
                                        2,
                                        "#D5EA32"
                                )
                                        : holder.normalForeground
                        );

                        holder.label.setTextColor(
                                hasFocus
                                        ? Color.parseColor("#D5EA32")
                                        : Color.parseColor("#A8A8AE")
                        );
                    }
                }
        );
    }

    private static Drawable createFocusRing(
            View reference,
            int strokeDp,
            String color
    ) {
        GradientDrawable drawable =
                new GradientDrawable();

        drawable.setShape(
                GradientDrawable.RECTANGLE
        );

        drawable.setColor(
                Color.TRANSPARENT
        );

        drawable.setCornerRadius(
                dp(reference, 22)
        );

        drawable.setStroke(
                dp(reference, strokeDp),
                Color.parseColor(color)
        );

        return drawable;
    }

    private static int dp(
            View reference,
            int value
    ) {
        return Math.round(
                value
                        * reference
                        .getResources()
                        .getDisplayMetrics()
                        .density
        );
    }

    private static String clean(String value) {
        if (value == null) {
            return "";
        }

        String result = value.trim();

        return "null".equalsIgnoreCase(result)
                ? ""
                : result;
    }

    static class ProfileViewHolder
            extends RecyclerView.ViewHolder {

        final FrameLayout avatarFrame;
        final ImageView face;
        final TextView kidsLabel;
        final FrameLayout editBadge;
        final TextView name;
        final Drawable normalForeground;

        ProfileViewHolder(View itemView) {
            super(itemView);

            avatarFrame =
                    itemView.findViewById(
                            R.id.frame_avatar
                    );

            face =
                    itemView.findViewById(
                            R.id.img_avatar_face
                    );

            kidsLabel =
                    itemView.findViewById(
                            R.id.txt_kids_label
                    );

            editBadge =
                    itemView.findViewById(
                            R.id.frame_edit_badge
                    );

            name =
                    itemView.findViewById(
                            R.id.txt_profile_name
                    );

            normalForeground =
                    avatarFrame.getForeground();
        }
    }

    static class ActionViewHolder
            extends RecyclerView.ViewHolder {

        final FrameLayout actionFrame;
        final ImageView icon;
        final TextView label;
        final Drawable normalForeground;

        ActionViewHolder(View itemView) {
            super(itemView);

            actionFrame =
                    itemView.findViewById(
                            R.id.frame_action
                    );

            icon =
                    itemView.findViewById(
                            R.id.img_action_icon
                    );

            label =
                    itemView.findViewById(
                            R.id.txt_action_label
                    );

            normalForeground =
                    actionFrame.getForeground();
        }
    }
}
