package org.mayweb.streamix;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import java.util.List;

public class SearchPersonAdapter extends RecyclerView.Adapter<SearchPersonAdapter.PersonViewHolder> {

    private final List<Movie> peopleList;

    public SearchPersonAdapter(List<Movie> peopleList) {
        this.peopleList = peopleList;
    }

    @NonNull
    @Override
    public PersonViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_cast, parent, false);

        return new PersonViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull final PersonViewHolder holder, int position) {
        final Movie person = peopleList.get(position);

        holder.itemView.setFocusable(true);
        holder.itemView.setFocusableInTouchMode(false);
        holder.itemView.setClickable(true);

        holder.castName.setText(person.getTitle());

        String subtitle = person.getOverview();

        if (subtitle == null || subtitle.trim().isEmpty()) {
            subtitle = "Acting";
        }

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

        holder.itemView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {

                String text = person.getTitle();

                if (person.getOverview() != null && !person.getOverview().trim().isEmpty()) {
                    text = person.getTitle() + "\n" + person.getOverview();
                }

                Toast.makeText(v.getContext(), text, Toast.LENGTH_LONG).show();
            }
        });
    }

    @Override
    public int getItemViewType(int position) {
        return 7001; // never shares pooled cards with another adapter
    }

    @Override
    public int getItemCount() {
        return peopleList == null ? 0 : peopleList.size();
    }

    static class PersonViewHolder extends RecyclerView.ViewHolder {
        ImageView castImage;
        TextView castName;
        TextView castCharacter;

        PersonViewHolder(@NonNull View itemView) {
            super(itemView);

            castImage = itemView.findViewById(R.id.castImage);
            castName = itemView.findViewById(R.id.castName);
            castCharacter = itemView.findViewById(R.id.castCharacter);
        }
    }
}