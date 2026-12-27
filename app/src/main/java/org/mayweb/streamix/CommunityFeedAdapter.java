package org.mayweb.streamix;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

public class CommunityFeedAdapter
        extends RecyclerView.Adapter<CommunityFeedAdapter.PostHolder> {

    public interface Listener {
        void onOpenComments(
                CommunityPost post,
                LinearLayout inlineHost,
                TextView commentsButton
        );

        void onCloseComments(
                CommunityPost post,
                LinearLayout inlineHost
        );

        void onOpenMedia(CommunityPost post);
        void onEdit(CommunityPost post);
        void onDelete(CommunityPost post);
        void onReport(CommunityPost post);
    }

    private final Context context;
    private final Listener listener;

    private final ArrayList<CommunityPost> items =
            new ArrayList<>();

    private final HashSet<Long> expandedPostIds =
            new HashSet<>();

    public CommunityFeedAdapter(
            Context context,
            Listener listener
    ) {
        this.context = context;
        this.listener = listener;
    }

    public void submit(
            List<CommunityPost> posts
    ) {
        items.clear();

        if (posts != null) {
            items.addAll(posts);
        }

        expandedPostIds.clear();
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public PostHolder onCreateViewHolder(
            @NonNull ViewGroup parent,
            int viewType
    ) {
        View view =
                LayoutInflater
                        .from(parent.getContext())
                        .inflate(
                                R.layout.item_community_post,
                                parent,
                                false
                        );

        return new PostHolder(view);
    }

    @Override
    public void onBindViewHolder(
            @NonNull final PostHolder holder,
            int position
    ) {
        final CommunityPost post =
                items.get(position);

        SocialAuthor postAuthor =
                post.author != null
                        ? post.author
                        : new SocialAuthor(
                        0,
                        "Streamix User",
                        "",
                        false
                );

        holder.author.setText(
                postAuthor.name != null
                        && !postAuthor.name.trim().isEmpty()
                        ? postAuthor.name.trim()
                        : "Streamix User"
        );

        holder.time.setText(
                formatDate(
                        post.createdAt,
                        post.edited
                )
        );

        holder.body.setText(
                post.deleted
                        ? "Post deleted"
                        : safe(post.body)
        );

        if (
                postAuthor.avatarUrl != null
                        && !postAuthor.avatarUrl.trim().isEmpty()
        ) {
            Glide.with(holder.avatar)
                    .load(postAuthor.avatarUrl.trim())
                    .placeholder(R.drawable.icon_person_3_round)
                    .error(R.drawable.icon_person_3_round)
                    .circleCrop()
                    .into(holder.avatar);
        } else {
            Glide.with(holder.avatar)
                    .clear(holder.avatar);

            holder.avatar.setImageResource(
                    R.drawable.icon_person_3_round
            );
        }

        bindMedia(
                holder,
                post
        );

        updateCommentsLabel(
                holder.comments,
                post
        );

        holder.inlineCommentsHost
                .removeAllViews();

        holder.inlineCommentsHost
                .setVisibility(
                        View.GONE
                );

        /*
         * If RecyclerView recycled a previously expanded row,
         * close that expansion. The user can reopen it with one tap.
         */
        expandedPostIds.remove(
                post.id
        );

        holder.comments.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View view
                    ) {
                        if (listener == null) {
                            return;
                        }

                        if (
                                holder.inlineCommentsHost
                                        .getVisibility()
                                        == View.VISIBLE
                        ) {
                            holder.inlineCommentsHost
                                    .removeAllViews();

                            holder.inlineCommentsHost
                                    .setVisibility(
                                            View.GONE
                                    );

                            expandedPostIds.remove(
                                    post.id
                            );

                            listener.onCloseComments(
                                    post,
                                    holder.inlineCommentsHost
                            );

                        } else {
                            holder.inlineCommentsHost
                                    .setVisibility(
                                            View.VISIBLE
                                    );

                            expandedPostIds.add(
                                    post.id
                            );

                            listener.onOpenComments(
                                    post,
                                    holder.inlineCommentsHost,
                                    holder.comments
                            );
                        }
                    }
                }
        );

        boolean own =
                post.isOwnPost()
                        && !post.deleted;

        holder.edit.setVisibility(
                own
                        ? View.VISIBLE
                        : View.GONE
        );

        holder.delete.setVisibility(
                own
                        ? View.VISIBLE
                        : View.GONE
        );

        holder.report.setVisibility(
                !own && !post.deleted
                        ? View.VISIBLE
                        : View.GONE
        );

        holder.edit.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View view
                    ) {
                        if (listener != null) {
                            listener.onEdit(post);
                        }
                    }
                }
        );

        holder.delete.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View view
                    ) {
                        if (listener != null) {
                            listener.onDelete(post);
                        }
                    }
                }
        );

        holder.report.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View view
                    ) {
                        if (listener != null) {
                            listener.onReport(post);
                        }
                    }
                }
        );
    }

    private void bindMedia(
            @NonNull final PostHolder holder,
            @NonNull final CommunityPost post
    ) {
        CommunityMedia media =
                post.media;

        if (
                media == null
                        || media.tmdbId <= 0
        ) {
            holder.mediaShell
                    .setVisibility(
                            View.GONE
                    );

            holder.mediaShell
                    .setOnClickListener(
                            null
                    );

            Glide.with(holder.mediaImage)
                    .clear(holder.mediaImage);

            return;
        }

        holder.mediaShell
                .setVisibility(
                        View.VISIBLE
                );

        holder.mediaTitle.setText(
                media.title != null
                        && !media.title.trim().isEmpty()
                        ? media.title.trim()
                        : "Streamix title"
        );

        String typeText =
                "tv".equalsIgnoreCase(
                        media.mediaType
                )
                        ? "TV Show"
                        : "Movie";

        String meta =
                typeText;

        if (
                media.releaseDate != null
                        && media.releaseDate.length() >= 4
        ) {
            meta =
                    media.releaseDate.substring(
                            0,
                            4
                    )
                            + " • "
                            + typeText;
        }

        holder.mediaMeta.setText(
                meta
        );

        String artwork =
                media.bestArtwork();

        if (
                artwork != null
                        && !artwork.trim().isEmpty()
        ) {
            Glide.with(holder.mediaImage)
                    .load(artwork.trim())
                    .placeholder(
                            R.drawable.default_image
                    )
                    .error(
                            R.drawable.default_image
                    )
                    .centerCrop()
                    .into(holder.mediaImage);

        } else {
            Glide.with(holder.mediaImage)
                    .clear(holder.mediaImage);

            holder.mediaImage.setImageResource(
                    R.drawable.default_image
            );
        }

        holder.mediaShell
                .setOnClickListener(
                        new View.OnClickListener() {
                            @Override
                            public void onClick(
                                    View view
                            ) {
                                if (listener != null) {
                                    listener.onOpenMedia(
                                            post
                                    );
                                }
                            }
                        }
                );
    }

    public void updateCommentsLabel(
            TextView commentsView,
            CommunityPost post
    ) {
        if (
                commentsView == null
                        || post == null
        ) {
            return;
        }

        commentsView.setText(
                post.commentCount == 1
                        ? "1 comment"
                        : post.commentCount
                        + " comments"
        );
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private String formatDate(
            String value,
            boolean edited
    ) {
        String result =
                value != null
                        ? value.trim()
                        : "";

        if (result.length() >= 16) {
            result =
                    result.substring(
                            0,
                            16
                    );
        }

        if (edited) {
            result =
                    result
                            + "  •  edited";
        }

        return result;
    }

    private String safe(
            String value
    ) {
        return value != null
                ? value
                : "";
    }

    static class PostHolder
            extends RecyclerView.ViewHolder {

        final ImageView avatar;
        final TextView author;
        final TextView time;
        final TextView body;

        final FrameLayout mediaShell;
        final ImageView mediaImage;
        final TextView mediaTitle;
        final TextView mediaMeta;

        final TextView comments;
        final TextView edit;
        final TextView delete;
        final TextView report;

        final LinearLayout inlineCommentsHost;

        PostHolder(
                @NonNull View itemView
        ) {
            super(itemView);

            avatar =
                    itemView.findViewById(
                            R.id.postAvatar
                    );

            author =
                    itemView.findViewById(
                            R.id.postAuthorName
                    );

            time =
                    itemView.findViewById(
                            R.id.postTimestamp
                    );

            body =
                    itemView.findViewById(
                            R.id.postBody
                    );

            mediaShell =
                    itemView.findViewById(
                            R.id.postMediaShell
                    );

            mediaImage =
                    itemView.findViewById(
                            R.id.postMediaImage
                    );

            mediaTitle =
                    itemView.findViewById(
                            R.id.postMediaTitle
                    );

            mediaMeta =
                    itemView.findViewById(
                            R.id.postMediaSub
                    );

            comments =
                    itemView.findViewById(
                            R.id.postCommentCount
                    );

            edit =
                    itemView.findViewById(
                            R.id.postEdit
                    );

            delete =
                    itemView.findViewById(
                            R.id.postDelete
                    );

            report =
                    itemView.findViewById(
                            R.id.postReport
                    );

            inlineCommentsHost =
                    itemView.findViewById(
                            R.id.inlineCommentsHost
                    );
        }
    }
}
