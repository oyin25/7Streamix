package org.mayweb.streamix;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import java.util.ArrayList;

public class TrailerAdapter extends RecyclerView.Adapter<TrailerAdapter.TrailerViewHolder> {
	
	private final ArrayList<TrailerVideo> trailers;
	
	public TrailerAdapter(ArrayList<TrailerVideo> trailers) {
		this.trailers = trailers;
	}
	
	@NonNull
	@Override
	public TrailerViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
		View view = LayoutInflater.from(parent.getContext())
		.inflate(R.layout.item_trailer_video, parent, false);
		return new TrailerViewHolder(view);
	}
	
	@Override
	public void onBindViewHolder(@NonNull TrailerViewHolder holder, int position) {
		final TrailerVideo trailer = trailers.get(position);
		
		holder.trailerName.setText(trailer.name);
		
		if (trailer.type == null || trailer.type.trim().isEmpty()) {
			holder.trailerType.setText("Video");
		} else {
			holder.trailerType.setText(trailer.type);
		}
		
		String thumbUrl = trailer.thumbnailUrl;
		
		if (thumbUrl == null || thumbUrl.trim().isEmpty()) {
			holder.trailerThumb.setImageResource(R.drawable.streamix_overlay_1);
		} else {
			Glide.with(holder.trailerThumb.getContext())
			.load(thumbUrl)
			.placeholder(R.drawable.streamix_overlay_1)
			.error(R.drawable.streamix_overlay_1)
			.centerCrop()
			.dontAnimate()
			.into(holder.trailerThumb);
		}
		
        holder.itemView.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View view) {
				Context context = view.getContext();
				
				if (trailer.videoUrl == null || trailer.videoUrl.trim().isEmpty()) {
					return;
				}
				
				Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(trailer.videoUrl));
				context.startActivity(intent);
			}
		});
		holder.itemView.setOnLongClickListener(new View.OnLongClickListener() {
			@Override
			public boolean onLongClick(View view) {
				android.content.ClipboardManager clipboard =
				(android.content.ClipboardManager) view.getContext().getSystemService(Context.CLIPBOARD_SERVICE);
				
				android.content.ClipData clip =
				android.content.ClipData.newPlainText("Trailer Thumbnail", trailer.thumbnailUrl + "\n" + trailer.videoUrl);
				
				if (clipboard != null) {
					clipboard.setPrimaryClip(clip);
					android.widget.Toast.makeText(view.getContext(), "Trailer links copied", android.widget.Toast.LENGTH_SHORT).show();
				}
				
				return true;
			}
		});
	}
	
	@Override
	public int getItemCount() {
		return trailers == null ? 0 : trailers.size();
	}
	
	public static class TrailerViewHolder extends RecyclerView.ViewHolder {
		ImageView trailerThumb;
		TextView trailerName;
		TextView trailerType;
		
		public TrailerViewHolder(@NonNull View itemView) {
			super(itemView);
			
			trailerThumb = itemView.findViewById(R.id.trailerThumb);
			trailerName = itemView.findViewById(R.id.trailerName);
			trailerType = itemView.findViewById(R.id.trailerType);
		}
	}
}
