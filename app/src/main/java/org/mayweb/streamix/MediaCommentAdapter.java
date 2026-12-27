package org.mayweb.streamix;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import java.util.ArrayList;
import java.util.List;

public class MediaCommentAdapter
        extends RecyclerView.Adapter<MediaCommentAdapter.CommentHolder> {

    public interface Listener {
        void onReply(MediaComment comment);
        void onEdit(MediaComment comment);
        void onDelete(MediaComment comment);
        void onReport(MediaComment comment);
        void onToggleThread(MediaComment comment);
    }

    private final Context context;
    private final Listener listener;

    private final ArrayList<MediaComment> items =
            new ArrayList<>();

    public MediaCommentAdapter(
            Context context,
            Listener listener
    ) {
        this.context =
                context;

        this.listener =
                listener;
    }

    public void submit(
            List<MediaComment> data
    ) {
        items.clear();

        if (data != null) {
            items.addAll(
                    data
            );
        }

        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public CommentHolder onCreateViewHolder(
            @NonNull ViewGroup parent,
            int viewType
    ) {
        LinearLayout root =
                new LinearLayout(
                        parent.getContext()
                );

        root.setOrientation(
                LinearLayout.HORIZONTAL
        );

        root.setLayoutParams(
                new RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        root.setPadding(
                dp(2),
                dp(5),
                dp(4),
                dp(5)
        );

        View connector =
                new View(
                        parent.getContext()
                );

        LinearLayout.LayoutParams
                connectorParams =
                new LinearLayout.LayoutParams(
                        dp(2),
                        ViewGroup.LayoutParams.MATCH_PARENT
                );

        connectorParams.rightMargin =
                dp(10);

        root.addView(
                connector,
                connectorParams
        );

        LinearLayout content =
                new LinearLayout(
                        parent.getContext()
                );

        content.setOrientation(
                LinearLayout.VERTICAL
        );

        content.setPadding(
                dp(12),
                dp(10),
                dp(12),
                dp(8)
        );

        root.addView(
                content,
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                )
        );

        LinearLayout header =
                new LinearLayout(
                        parent.getContext()
                );

        header.setOrientation(
                LinearLayout.HORIZONTAL
        );

        header.setGravity(
                Gravity.CENTER_VERTICAL
        );

        ImageView avatar =
                new ImageView(
                        parent.getContext()
                );

        avatar.setScaleType(
                ImageView.ScaleType.CENTER_CROP
        );

        header.addView(
                avatar,
                new LinearLayout.LayoutParams(
                        dp(34),
                        dp(34)
                )
        );

        LinearLayout authorBox =
                new LinearLayout(
                        parent.getContext()
                );

        authorBox.setOrientation(
                LinearLayout.VERTICAL
        );

        LinearLayout.LayoutParams authorParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                );

        authorParams.leftMargin =
                dp(10);

        header.addView(
                authorBox,
                authorParams
        );

        TextView author =
                textView(
                        14f,
                        Color.WHITE,
                        true
                );

        author.setMaxLines(
                1
        );

        author.setEllipsize(
                TextUtils.TruncateAt.END
        );

        authorBox.addView(
                author
        );

        TextView time =
                textView(
                        11.5f,
                        Color.parseColor(
                                "#8E8E93"
                        ),
                        false
                );

        authorBox.addView(
                time
        );

        content.addView(
                header
        );

        TextView body =
                textView(
                        14f,
                        Color.parseColor(
                                "#F2F2F2"
                        ),
                        false
                );

        body.setLineSpacing(
                0f,
                1.12f
        );

        LinearLayout.LayoutParams bodyParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        bodyParams.topMargin =
                dp(9);

        content.addView(
                body,
                bodyParams
        );

        LinearLayout actions =
                new LinearLayout(
                        parent.getContext()
                );

        actions.setOrientation(
                LinearLayout.HORIZONTAL
        );

        actions.setGravity(
                Gravity.CENTER_VERTICAL
        );

        LinearLayout.LayoutParams actionsParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        actionsParams.topMargin =
                dp(8);

        content.addView(
                actions,
                actionsParams
        );

        TextView reply =
                actionView(
                        "Reply"
                );

        TextView thread =
                actionView(
                        "Replies"
                );

        TextView edit =
                actionView(
                        "Edit"
                );

        TextView delete =
                actionView(
                        "Delete"
                );

        TextView report =
                actionView(
                        "Report"
                );

        actions.addView(
                reply
        );

        actions.addView(
                thread
        );

        actions.addView(
                edit
        );

        actions.addView(
                delete
        );

        actions.addView(
                report
        );

        return new CommentHolder(
                root,
                connector,
                content,
                avatar,
                author,
                time,
                body,
                reply,
                thread,
                edit,
                delete,
                report
        );
    }

    @Override
    public void onBindViewHolder(
            @NonNull CommentHolder holder,
            int position
    ) {
        final MediaComment item =
                items.get(
                        position
                );

        int depth =
                Math.max(
                        0,
                        Math.min(
                                item.depth,
                                6
                        )
                );

        RecyclerView.LayoutParams rootParams =
                (RecyclerView.LayoutParams)
                        holder.itemView
                                .getLayoutParams();

        rootParams.leftMargin =
                dp(
                        depth * 18
                );

        holder.itemView
                .setLayoutParams(
                        rootParams
                );

        holder.connector
                .setVisibility(
                        depth > 0
                                ? View.VISIBLE
                                : View.INVISIBLE
                );

        holder.connector
                .setBackgroundColor(
                        depth > 0
                                ? Color.parseColor(
                                "#414141"
                        )
                                : Color.TRANSPARENT
                );

        holder.content
                .setBackground(
                        createCardBackground(
                                depth > 0
                        )
                );

        SocialAuthor socialAuthor =
                item.author != null
                        ? item.author
                        : new SocialAuthor(
                        0,
                        "Streamix User",
                        "",
                        false
                );

        holder.author.setText(
                socialAuthor.name.isEmpty()
                        ? "Streamix User"
                        : socialAuthor.name
        );

        String timeText =
                formatDate(
                        item.createdAt
                );

        if (
                item.edited
                        && !item.deleted
        ) {
            timeText =
                    timeText
                            + "  •  edited";
        }

        holder.time.setText(
                timeText
        );

        holder.body.setText(
                item.deleted
                        ? "Comment deleted"
                        : item.body
        );

        holder.body.setTextColor(
                item.deleted
                        ? Color.parseColor(
                        "#8E8E93"
                )
                        : Color.parseColor(
                        "#F2F2F2"
                )
        );

        String avatarUrl =
                socialAuthor.avatarUrl;

        if (
                avatarUrl != null
                        && !avatarUrl.trim().isEmpty()
        ) {
            Glide.with(
                    holder.avatar
            )
                    .load(
                            avatarUrl
                    )
                    .placeholder(
                            R.drawable.icon_person_3_round
                    )
                    .error(
                            R.drawable.icon_person_3_round
                    )
                    .circleCrop()
                    .into(
                            holder.avatar
                    );

        } else {
            holder.avatar
                    .setImageResource(
                            R.drawable.icon_person_3_round
                    );
        }

        boolean deleted =
                item.deleted;

        holder.reply.setVisibility(
                deleted
                        ? View.GONE
                        : View.VISIBLE
        );

        holder.thread.setVisibility(
                item.replyCount > 0
                        ? View.VISIBLE
                        : View.GONE
        );

        holder.thread.setText(
                item.replyCount == 1
                        ? "1 reply"
                        : item.replyCount
                        + " replies"
        );

        boolean own =
                item.isOwnComment()
                        && !deleted;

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
                !own && !deleted
                        ? View.VISIBLE
                        : View.GONE
        );

        holder.reply.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View view
                    ) {
                        if (listener != null) {
                            listener.onReply(
                                    item
                            );
                        }
                    }
                }
        );

        holder.thread.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View view
                    ) {
                        if (listener != null) {
                            listener.onToggleThread(
                                    item
                            );
                        }
                    }
                }
        );

        holder.edit.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View view
                    ) {
                        if (listener != null) {
                            listener.onEdit(
                                    item
                            );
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
                            listener.onDelete(
                                    item
                            );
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
                            listener.onReport(
                                    item
                            );
                        }
                    }
                }
        );
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private TextView actionView(
            String text
    ) {
        TextView view =
                textView(
                        11.5f,
                        Color.parseColor(
                                "#B9B9BE"
                        ),
                        true
                );

        view.setText(
                text
        );

        view.setGravity(
                Gravity.CENTER
        );

        view.setPadding(
                0,
                dp(5),
                dp(18),
                dp(5)
        );

        view.setClickable(
                true
        );

        view.setFocusable(
                true
        );

        return view;
    }

    private TextView textView(
            float size,
            int color,
            boolean bold
    ) {
        TextView view =
                new TextView(
                        context
                );

        view.setTextSize(
                size
        );

        view.setTextColor(
                color
        );

        if (bold) {
            view.setTypeface(
                    Typeface.DEFAULT,
                    Typeface.BOLD
            );
        }

        return view;
    }

    private GradientDrawable createCardBackground(
            boolean reply
    ) {
        GradientDrawable drawable =
                new GradientDrawable();

        drawable.setColor(
                reply
                        ? Color.parseColor(
                        "#111111"
                )
                        : Color.parseColor(
                        "#0D0D0F"
                )
        );

        drawable.setCornerRadius(
                dp(14)
        );

        drawable.setStroke(
                dp(1),
                Color.parseColor(
                        "#202024"
                )
        );

        return drawable;
    }

    private String formatDate(
            String value
    ) {
        if (
                value == null
                        || value.trim().isEmpty()
        ) {
            return "";
        }

        String clean =
                value.trim();

        if (
                clean.length() >= 16
        ) {
            return clean.substring(
                    0,
                    16
            );
        }

        return clean;
    }

    private int dp(
            int value
    ) {
        return Math.round(
                value
                        * context.getResources()
                        .getDisplayMetrics()
                        .density
        );
    }

    static class CommentHolder
            extends RecyclerView.ViewHolder {

        final View connector;
        final LinearLayout content;
        final ImageView avatar;
        final TextView author;
        final TextView time;
        final TextView body;
        final TextView reply;
        final TextView thread;
        final TextView edit;
        final TextView delete;
        final TextView report;

        CommentHolder(
                @NonNull View itemView,
                View connector,
                LinearLayout content,
                ImageView avatar,
                TextView author,
                TextView time,
                TextView body,
                TextView reply,
                TextView thread,
                TextView edit,
                TextView delete,
                TextView report
        ) {
            super(
                    itemView
            );

            this.connector =
                    connector;

            this.content =
                    content;

            this.avatar =
                    avatar;

            this.author =
                    author;

            this.time =
                    time;

            this.body =
                    body;

            this.reply =
                    reply;

            this.thread =
                    thread;

            this.edit =
                    edit;

            this.delete =
                    delete;

            this.report =
                    report;
        }
    }
}
