package org.mayweb.streamix;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/** Used only by ChooseProfileActivity. The app's other profile adapters stay intact. */
public final class StreamixProfileChooserAdapter
    extends RecyclerView.Adapter<StreamixProfileChooserAdapter.TileHolder> {

  public interface OnProfileActionListener {
    void onProfileClicked(Profile profile, int position, View avatarView);

    void onAddClicked();

    void onEditToggled(boolean editing);
  }

  private static final int ACCENT = Color.rgb(213, 234, 50);
  private static final String[] COLOR_IDS = {"coral", "teal", "blue", "gold", "violet"};
  private static final int[] COLORS = {
    Color.rgb(255, 107, 96),
    Color.rgb(34, 185, 165),
    Color.rgb(68, 134, 213),
    Color.rgb(219, 164, 59),
    Color.rgb(150, 112, 189)
  };
  private final ArrayList<Profile> items = new ArrayList<>();
  private final OnProfileActionListener listener;
  private boolean editing;
  private boolean television;
  private int selectedId;
  private int cellWidth;
  private int avatarSize;

  public StreamixProfileChooserAdapter(List<Profile> source, OnProfileActionListener listener) {
    if (source != null) items.addAll(source);
    this.listener = listener;
  }

  public void setTvMode(boolean enabled) {
    television = enabled;
  }

  public boolean isEditMode() {
    return editing;
  }

  public void setItems(List<Profile> source) {
    ArrayList<Profile> copy = new ArrayList<>(source);
    items.clear();
    items.addAll(copy);
    notifyDataSetChanged();
  }

  public void setSelectedProfileId(int id) {
    if (selectedId != id) {
      selectedId = id;
      notifyDataSetChanged();
    }
  }

  public void setEditMode(boolean enabled) {
    if (editing != enabled) {
      editing = enabled;
      notifyDataSetChanged();
    }
  }

  public void setTileMetrics(int width, int avatar) {
    if (cellWidth == width && avatarSize == avatar) return;
    cellWidth = width;
    avatarSize = avatar;
    notifyDataSetChanged();
  }

  @Override
  public int getItemCount() {
    return items.size();
  }

  @Override
  public TileHolder onCreateViewHolder(ViewGroup parent, int viewType) {
    View view =
        LayoutInflater.from(parent.getContext()).inflate(R.layout.sx_profile_item, parent, false);
    return new TileHolder(view);
  }

  @Override
  public void onBindViewHolder(final TileHolder holder, int position) {
    final Profile profile = items.get(position);
    final boolean real = profile != null && profile.isRealProfile();
    // The supplied activity appends optional Add, then Edit, after all real profiles.
    final boolean editAction = !real && position == items.size() - 1;
    final Context context = holder.itemView.getContext();
    final int width = cellWidth > 0 ? cellWidth : dp(context, 152);
    final int side = avatarSize > 0 ? avatarSize : dp(context, 128);
    ViewGroup.LayoutParams outer = holder.itemView.getLayoutParams();
    outer.width = width;
    outer.height = ViewGroup.LayoutParams.WRAP_CONTENT;
    holder.itemView.setLayoutParams(outer);
    ViewGroup.LayoutParams art = holder.art.getLayoutParams();
    art.width = side;
    art.height = side;
    holder.art.setLayoutParams(art);
    holder.name.setTextSize(17);
    StreamixProfileUi.applyTypeface(holder.itemView);
    holder.art.setClipToOutline(true);
    Glide.with(holder.portrait).clear(holder.portrait);
    holder.portrait.setColorFilter(null);
    holder.kids.setVisibility(real && profile.isKids() ? View.VISIBLE : View.GONE);
    holder.editOverlay.setVisibility(real && editing ? View.VISIBLE : View.GONE);

    if (real) {
      String name = profile.getName() == null ? "" : profile.getName();
      holder.name.setText(name);
      holder.art.setBackground(shape(colorFor(profile), side * .21f, 0, 0));
      holder.portrait.setImageResource(R.drawable.sx_profile_smile);
      String url = profile.getAvatarUrl();
      if (url != null && (url.startsWith("https://") || url.startsWith("http://"))) {
        Glide.with(holder.portrait)
            .load(url)
            .placeholder(R.drawable.sx_profile_smile)
            .error(R.drawable.sx_profile_smile)
            .centerCrop()
            .into(holder.portrait);
      }
      holder.itemView.setContentDescription(
          (editing ? "Edit " : "Watch as ")
              + name
              + (profile.isKids() ? ", Kids profile" : "")
              + (profile.getId() == selectedId ? ", current profile" : ""));
    } else {
      holder.name.setText(editAction ? (editing ? "Done" : "Edit") : "Add");
      holder.art.setBackground(
          shape(Color.rgb(32, 32, 35), side * .21f, dp(context, 1), 0xFF4A4A4F));
      holder.portrait.setImageResource(
          editAction
              ? (editing ? R.drawable.sx_profile_done : R.drawable.sx_profile_edit)
              : R.drawable.sx_profile_add);
      holder.itemView.setContentDescription(
          editAction ? (editing ? "Done editing profiles" : "Manage profiles") : "Add profile");
    }
    holder.itemView.setSelected(real && profile.getId() == selectedId);
    updateFocus(holder);
    holder.itemView.setOnFocusChangeListener(
        new View.OnFocusChangeListener() {
          @Override
          public void onFocusChange(View view, boolean focused) {
            updateFocus(holder);
          }
        });
    holder.itemView.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            int index = holder.getBindingAdapterPosition();
            if (index == RecyclerView.NO_POSITION) return;
            Profile current = items.get(index);
            if (current != null && current.isRealProfile()) {
              listener.onProfileClicked(current, index, holder.art);
            } else if (index == items.size() - 1) {
              editing = !editing;
              notifyDataSetChanged();
              listener.onEditToggled(editing);
              holder.itemView.sendAccessibilityEvent(
                  AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
            } else {
              listener.onAddClicked();
            }
          }
        });
  }

  private void updateFocus(TileHolder holder) {
    Context context = holder.itemView.getContext();
    boolean focused = holder.itemView.hasFocus();
    boolean selected = holder.itemView.isSelected();
    float radius = (avatarSize > 0 ? avatarSize : dp(context, 128)) * .21f;
    holder.ring.setBackground(
        shape(Color.TRANSPARENT, radius, dp(context, focused ? 3 : selected ? 2 : 0), ACCENT));
    holder.name.setTextColor(focused || selected ? ACCENT : Color.rgb(228, 228, 232));
    holder.art.animate().cancel();
    float scale = focused ? 1.035f : 1f;
    holder
        .art
        .animate()
        .scaleX(scale)
        .scaleY(scale)
        .setDuration(StreamixProfileUi.animationsEnabled(context) ? 150L : 0L)
        .start();
  }

  private int colorFor(Profile profile) {
    String id = "";
    try {
      JSONObject json = profile.toJson();
      if (json != null) id = json.optString("avatar_id", "");
    } catch (Exception ignored) {
    }
    for (int i = 0; i < COLOR_IDS.length; i++)
      if (COLOR_IDS[i].equalsIgnoreCase(id)) return COLORS[i];
    return COLORS[Math.abs(profile.getId() % COLORS.length)];
  }

  private static GradientDrawable shape(int color, float radius, int stroke, int strokeColor) {
    GradientDrawable drawable = new GradientDrawable();
    drawable.setColor(color);
    drawable.setCornerRadius(radius);
    if (stroke > 0) drawable.setStroke(stroke, strokeColor);
    return drawable;
  }

  private static int dp(Context context, int value) {
    return Math.round(value * context.getResources().getDisplayMetrics().density);
  }

  @Override
  public void onViewRecycled(TileHolder holder) {
    Glide.with(holder.portrait).clear(holder.portrait);
    holder.art.animate().cancel();
    holder.art.setScaleX(1f);
    holder.art.setScaleY(1f);
    super.onViewRecycled(holder);
  }

  static final class TileHolder extends RecyclerView.ViewHolder {
    final FrameLayout art;
    final ImageView portrait;
    final View ring;
    final View editOverlay;
    final TextView name;
    final TextView kids;

    TileHolder(View view) {
      super(view);
      art = view.findViewById(R.id.sx_profile_art);
      portrait = view.findViewById(R.id.sx_profile_portrait);
      ring = view.findViewById(R.id.sx_profile_ring);
      editOverlay = view.findViewById(R.id.sx_profile_edit_overlay);
      name = view.findViewById(R.id.sx_profile_name);
      kids = view.findViewById(R.id.sx_profile_kids);
    }
  }
}
