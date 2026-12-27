package org.mayweb.streamix;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;

public class DownloadQualityAdapter
        extends RecyclerView.Adapter<DownloadQualityAdapter.QualityViewHolder> {

    public interface OnQualitySelectedListener {
        void onQualitySelected(DownloadQualityOption option);
    }

    private final ArrayList<DownloadQualityOption> items = new ArrayList<>();
    private final boolean tvMode;
    private final OnQualitySelectedListener listener;
    private int selectedPosition = -1;

    public DownloadQualityAdapter(
            boolean tvMode,
            OnQualitySelectedListener listener
    ) {
        this.tvMode = tvMode;
        this.listener = listener;
    }

    public void submitItems(ArrayList<DownloadQualityOption> newItems) {
        items.clear();
        if (newItems != null) items.addAll(newItems);
        selectedPosition = -1;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public QualityViewHolder onCreateViewHolder(
            @NonNull ViewGroup parent,
            int viewType
    ) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_download_quality, parent, false);

        view.setFocusable(tvMode);
        view.setFocusableInTouchMode(false);

        return new QualityViewHolder(view);
    }

    @Override
    public void onBindViewHolder(
            @NonNull final QualityViewHolder holder,
            int position
    ) {
        final DownloadQualityOption option = items.get(position);

        holder.resolution.setText(
                option.label != null && !option.label.trim().isEmpty()
                        ? option.label
                        : "Video"
        );

        holder.info.setText(option.getInfoText());
        holder.size.setText(option.getSizeLabel());

        holder.availability.setText(
                option.directDownloadPossible
                        ? "AVAILABLE"
                        : "UNAVAILABLE"
        );

        holder.badge.setText(
                option.releaseType != null && !option.releaseType.trim().isEmpty()
                        ? option.releaseType.trim()
                        : "SOURCE"
        );

        final boolean selected =
                holder.getAdapterPosition() == selectedPosition;

        holder.card.setSelected(selected);

        holder.check.setVisibility(
                selected ? View.VISIBLE : View.INVISIBLE
        );

        holder.itemView.setAlpha(
                option.directDownloadPossible ? 1f : 0.45f
        );

        holder.itemView.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        if (!option.directDownloadPossible) return;

                        int newPosition =
                                holder.getAdapterPosition();

                        if (newPosition == RecyclerView.NO_POSITION) {
                            return;
                        }

                        int oldPosition = selectedPosition;
                        selectedPosition = newPosition;

                        if (oldPosition >= 0 && oldPosition < items.size()) {
                            notifyItemChanged(oldPosition);
                        }

                        notifyItemChanged(selectedPosition);

                        if (listener != null) {
                            listener.onQualitySelected(option);
                        }
                    }
                }
        );
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class QualityViewHolder extends RecyclerView.ViewHolder {
        final LinearLayout card;
        final TextView resolution;
        final TextView badge;
        final TextView info;
        final TextView size;
        final TextView availability;
        final TextView check;

        QualityViewHolder(@NonNull View itemView) {
            super(itemView);

            card = itemView.findViewById(R.id.downloadQualityCard);
            resolution = itemView.findViewById(R.id.downloadQualityResolution);
            badge = itemView.findViewById(R.id.downloadQualityBadge);
            info = itemView.findViewById(R.id.downloadQualityInfo);
            size = itemView.findViewById(R.id.downloadQualitySize);
            availability = itemView.findViewById(R.id.downloadQualityAvailability);
            check = itemView.findViewById(R.id.downloadQualityCheck);
        }
    }
}
