package org.mayweb.streamix;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class CommunityActivity
        extends AppCompatActivity {

    private StreamixAccountApiClient accountApi;

    private final ArrayList<CommunityPost> posts =
            new ArrayList<>();

    private CommunityFeedAdapter feedAdapter;

    private RecyclerView feedRecycler;
    private TextView feedState;

    private EditText composerInput;
    private TextView postButton;

    private LinearLayout attachmentCard;
    private ImageView attachmentImage;
    private TextView attachmentTitle;
    private TextView attachmentMeta;

    private String attachedMediaType = "";
    private int attachedTmdbId = 0;

    private String previewTitle = "";
    private String previewBackdrop = "";

    private boolean posting = false;

    @Override
    protected void onCreate(
            Bundle savedInstanceState
    ) {
        super.onCreate(
                savedInstanceState
        );

        configureWindow();

        if (
                !StreamixSession.isLoggedIn(
                        this
                )
        ) {
            startActivity(
                    new Intent(
                            this,
                            LoginActivity.class
                    )
            );

            finish();
            return;
        }

        accountApi =
                new StreamixAccountApiClient(
                        this
                );

        readIntent();

        buildUi();

        loadFeed();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        if (
                accountApi != null
        ) {
            accountApi.shutdown();
        }
    }

    private void configureWindow() {
        Window window =
                getWindow();

        window.setStatusBarColor(
                Color.BLACK
        );

        window.setNavigationBarColor(
                Color.BLACK
        );

        window.addFlags(
                WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
        );

        window.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        );
    }

    private void readIntent() {
        attachedMediaType =
                clean(
                        getIntent()
                                .getStringExtra(
                                        "composer_media_type"
                                )
                );

        attachedTmdbId =
                getIntent()
                        .getIntExtra(
                                "composer_tmdb_id",
                                0
                        );

        previewTitle =
                clean(
                        getIntent()
                                .getStringExtra(
                                        "composer_preview_title"
                                )
                );

        previewBackdrop =
                clean(
                        getIntent()
                                .getStringExtra(
                                        "composer_preview_backdrop"
                                )
                );

        if (
                attachedTmdbId <= 0
        ) {
            attachedMediaType =
                    "";
        }

        if (
                !"tv".equalsIgnoreCase(
                        attachedMediaType
                )
        ) {
            attachedMediaType =
                    attachedTmdbId > 0
                            ? "movie"
                            : "";
        }
    }

    private void buildUi() {
        LinearLayout root =
                new LinearLayout(
                        this
                );

        root.setOrientation(
                LinearLayout.VERTICAL
        );

        root.setBackgroundColor(
                Color.BLACK
        );

        root.setLayoutParams(
                new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                )
        );

        setContentView(
                root
        );

        // ========================================================
        // TOP BAR
        // ========================================================

        root.addView(
                buildTopBar()
        );

        // ========================================================
        // FEED STATE
        // ========================================================

        feedState =
                text(
                        13f,
                        Color.parseColor(
                                "#8E8E93"
                        ),
                        false
                );

        feedState.setGravity(
                Gravity.CENTER
        );

        feedState.setPadding(
                dp(16),
                dp(10),
                dp(16),
                dp(8)
        );

        feedState.setText(
                "Loading Community…"
        );

        root.addView(
                feedState
        );

        // ========================================================
        // FEED
        //
        // The feed owns all remaining height. The composer is added
        // AFTER it, so Community now feels like a chat room instead
        // of a form sitting above the conversation.
        // ========================================================

        feedRecycler =
                new RecyclerView(
                        this
                );

        feedRecycler.setLayoutManager(
                new LinearLayoutManager(
                        this
                )
        );

        feedRecycler.setItemAnimator(
                null
        );

        feedRecycler.setClipToPadding(
                false
        );

        feedRecycler.setOverScrollMode(
                View.OVER_SCROLL_NEVER
        );

        feedRecycler.setPadding(
                0,
                0,
                0,
                dp(10)
        );

        feedAdapter =
                new CommunityFeedAdapter(
                        this,
                        new CommunityFeedAdapter.Listener() {

                            @Override
                            public void onOpenComments(
                                    CommunityPost post,
                                    LinearLayout inlineHost,
                                    TextView commentsButton
                            ) {
                                showInlineComments(
                                        post,
                                        inlineHost,
                                        commentsButton
                                );
                            }

                            @Override
                            public void onCloseComments(
                                    CommunityPost post,
                                    LinearLayout inlineHost
                            ) {
                                if (inlineHost != null) {
                                    inlineHost.removeAllViews();
                                }
                            }

                            @Override
                            public void onOpenMedia(
                                    CommunityPost post
                            ) {
                                openMedia(
                                        post
                                );
                            }

                            @Override
                            public void onEdit(
                                    CommunityPost post
                            ) {
                                editPost(
                                        post
                                );
                            }

                            @Override
                            public void onDelete(
                                    CommunityPost post
                            ) {
                                deletePost(
                                        post
                                );
                            }

                            @Override
                            public void onReport(
                                    CommunityPost post
                            ) {
                                reportPost(
                                        post
                                );
                            }
                        }
                );

        feedRecycler.setAdapter(
                feedAdapter
        );

        root.addView(
                feedRecycler,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        0,
                        1f
                )
        );

        // ========================================================
        // FIXED BOTTOM COMPOSER
        // ========================================================

        root.addView(
                buildComposer()
        );
    }

    private View buildTopBar() {
        LinearLayout bar =
                new LinearLayout(
                        this
                );

        bar.setOrientation(
                LinearLayout.HORIZONTAL
        );

        bar.setGravity(
                Gravity.CENTER_VERTICAL
        );

        bar.setPadding(
                dp(14),
                dp(10),
                dp(14),
                dp(8)
        );

        TextView back =
                text(
                        26f,
                        Color.WHITE,
                        false
                );

        back.setText(
                "‹"
        );

        back.setGravity(
                Gravity.CENTER
        );

        back.setClickable(
                true
        );

        back.setFocusable(
                true
        );

        bar.addView(
                back,
                new LinearLayout.LayoutParams(
                        dp(44),
                        dp(44)
                )
        );

        TextView title =
                text(
                        24f,
                        Color.WHITE,
                        true
                );

        title.setText(
                "Community"
        );

        LinearLayout.LayoutParams titleParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                );

        titleParams.leftMargin =
                dp(6);

        bar.addView(
                title,
                titleParams
        );

        TextView refresh =
                text(
                        13f,
                        Color.parseColor(
                                "#D5EA32"
                        ),
                        true
                );

        refresh.setText(
                "Refresh"
        );

        refresh.setGravity(
                Gravity.CENTER
        );

        refresh.setPadding(
                dp(10),
                0,
                dp(4),
                0
        );

        refresh.setClickable(
                true
        );

        bar.addView(
                refresh,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        dp(44)
                )
        );

        back.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View view
                    ) {
                        finish();
                    }
                }
        );

        refresh.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View view
                    ) {
                        loadFeed();
                    }
                }
        );

        return bar;
    }

    private View buildComposer() {
        LinearLayout shell =
                new LinearLayout(
                        this
                );

        shell.setOrientation(
                LinearLayout.VERTICAL
        );

        shell.setPadding(
                dp(12),
                dp(8),
                dp(12),
                dp(11)
        );

        shell.setBackgroundColor(
                Color.parseColor(
                        "#050505"
                )
        );

        // ========================================================
        // OPTIONAL STREAMIX MEDIA ATTACHMENT
        // ========================================================

        attachmentCard =
                new LinearLayout(
                        this
                );

        attachmentCard.setOrientation(
                LinearLayout.HORIZONTAL
        );

        attachmentCard.setGravity(
                Gravity.CENTER_VERTICAL
        );

        attachmentCard.setPadding(
                dp(7),
                dp(7),
                dp(7),
                dp(7)
        );

        attachmentCard.setBackground(
                rounded(
                        "#111113",
                        13,
                        "#29292D"
                )
        );

        attachmentImage =
                new ImageView(
                        this
                );

        attachmentImage.setScaleType(
                ImageView.ScaleType.CENTER_CROP
        );

        attachmentCard.addView(
                attachmentImage,
                new LinearLayout.LayoutParams(
                        dp(88),
                        dp(54)
                )
        );

        LinearLayout mediaTextBox =
                new LinearLayout(
                        this
                );

        mediaTextBox.setOrientation(
                LinearLayout.VERTICAL
        );

        LinearLayout.LayoutParams mediaTextParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                );

        mediaTextParams.leftMargin =
                dp(10);

        attachmentCard.addView(
                mediaTextBox,
                mediaTextParams
        );

        attachmentTitle =
                text(
                        13.5f,
                        Color.WHITE,
                        true
                );

        attachmentTitle.setMaxLines(
                1
        );

        attachmentTitle.setEllipsize(
                TextUtils.TruncateAt.END
        );

        mediaTextBox.addView(
                attachmentTitle
        );

        attachmentMeta =
                text(
                        11f,
                        Color.parseColor(
                                "#96969C"
                        ),
                        false
                );

        mediaTextBox.addView(
                attachmentMeta
        );

        shell.addView(
                attachmentCard
        );

        // ========================================================
        // CHAT-STYLE COMPOSER
        // ========================================================

        LinearLayout composerRow =
                new LinearLayout(
                        this
                );

        composerRow.setOrientation(
                LinearLayout.HORIZONTAL
        );

        composerRow.setGravity(
                Gravity.CENTER_VERTICAL
        );

        composerRow.setPadding(
                dp(11),
                dp(4),
                dp(5),
                dp(4)
        );

        composerRow.setBackground(
                rounded(
                        "#111113",
                        18,
                        "#29292D"
                )
        );

        LinearLayout.LayoutParams composerRowParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        composerRowParams.topMargin =
                attachedTmdbId > 0
                        ? dp(8)
                        : 0;

        shell.addView(
                composerRow,
                composerRowParams
        );

        composerInput =
                new EditText(
                        this
                );

        composerInput.setTextColor(
                Color.WHITE
        );

        composerInput.setHintTextColor(
                Color.parseColor(
                        "#77777D"
                )
        );

        composerInput.setHint(
                "Message Community…"
        );

        composerInput.setTextSize(
                14f
        );

        composerInput.setBackgroundColor(
                Color.TRANSPARENT
        );

        composerInput.setInputType(
                InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                        | InputType.TYPE_TEXT_FLAG_MULTI_LINE
        );

        composerInput.setMinLines(
                1
        );

        composerInput.setMaxLines(
                4
        );

        composerRow.addView(
                composerInput,
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                )
        );

        postButton =
                text(
                        12.5f,
                        Color.parseColor(
                                "#141414"
                        ),
                        true
                );

        postButton.setText(
                "Post"
        );

        postButton.setGravity(
                Gravity.CENTER
        );

        postButton.setBackground(
                rounded(
                        "#D5EA32",
                        17,
                        null
                )
        );

        postButton.setClickable(
                true
        );

        postButton.setFocusable(
                true
        );

        LinearLayout.LayoutParams postParams =
                new LinearLayout.LayoutParams(
                        dp(68),
                        dp(36)
                );

        postParams.leftMargin =
                dp(7);

        composerRow.addView(
                postButton,
                postParams
        );

        bindAttachmentPreview();

        boolean kids =
                StreamixSession
                        .isSelectedProfileKids(
                                this
                        );

        composerInput.setEnabled(
                !kids
        );

        postButton.setEnabled(
                !kids
        );

        postButton.setAlpha(
                kids
                        ? 0.45f
                        : 1f
        );

        if (kids) {
            composerInput.setHint(
                    "Community is read-only on Kids profiles"
            );
        }

        postButton.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View view
                    ) {
                        publishPost();
                    }
                }
        );

        return shell;
    }

    private void bindAttachmentPreview() {
        if (
                attachedTmdbId <= 0
        ) {
            attachmentCard.setVisibility(
                    View.GONE
            );

            return;
        }

        attachmentCard.setVisibility(
                View.VISIBLE
        );

        attachmentTitle.setText(
                !previewTitle.isEmpty()
                        ? previewTitle
                        : "Attached Streamix title"
        );

        attachmentMeta.setText(
                "tv".equalsIgnoreCase(
                        attachedMediaType
                )
                        ? "TV Show"
                        : "Movie"
        );

        if (
                !previewBackdrop.isEmpty()
        ) {
            Glide.with(
                    this
            )
                    .load(
                            previewBackdrop
                    )
                    .centerCrop()
                    .into(
                            attachmentImage
                    );

        } else {
            attachmentImage.setImageResource(
                    R.drawable.default_image
            );
        }
    }

    private void publishPost() {
        if (
                posting
        ) {
            return;
        }

        if (
                StreamixSession
                        .isSelectedProfileKids(
                                this
                        )
        ) {
            Toast.makeText(
                    this,
                    "Community posting is unavailable on Kids profiles.",
                    Toast.LENGTH_SHORT
            ).show();

            return;
        }

        String body =
                composerInput.getText()
                        != null
                        ? composerInput
                        .getText()
                        .toString()
                        .trim()
                        : "";

        if (
                body.isEmpty()
        ) {
            return;
        }

        posting =
                true;

        postButton.setEnabled(
                false
        );

        postButton.setAlpha(
                0.55f
        );

        /*
         * IMPORTANT:
         * Only media_type + tmdb_id are submitted.
         * previewTitle / previewBackdrop are never sent.
         */
        accountApi.createCommunityPost(
                body,
                attachedMediaType,
                attachedTmdbId,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(
                            JSONObject result
                    ) {
                        posting =
                                false;

                        postButton.setEnabled(
                                true
                        );

                        postButton.setAlpha(
                                1f
                        );

                        composerInput.setText(
                                ""
                        );

                        attachedMediaType =
                                "";

                        attachedTmdbId =
                                0;

                        previewTitle =
                                "";

                        previewBackdrop =
                                "";

                        attachmentCard.setVisibility(
                                View.GONE
                        );

                        loadFeed();
                    }

                    @Override
                    public void onError(
                            String error
                    ) {
                        posting =
                                false;

                        postButton.setEnabled(
                                true
                        );

                        postButton.setAlpha(
                                1f
                        );

                        Toast.makeText(
                                CommunityActivity.this,
                                error,
                                Toast.LENGTH_SHORT
                        ).show();
                    }
                }
        );
    }

    private void loadFeed() {
        feedState.setVisibility(
                View.VISIBLE
        );

        feedState.setText(
                "Loading Community…"
        );

        accountApi.getCommunityFeed(
                1,
                20,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(
                            JSONObject result
                    ) {
                        posts.clear();
                        posts.addAll(
                                parsePosts(
                                        result
                                )
                        );

                        feedAdapter.submit(
                                posts
                        );

                        feedState.setVisibility(
                                posts.isEmpty()
                                        ? View.VISIBLE
                                        : View.GONE
                        );

                        feedState.setText(
                                posts.isEmpty()
                                        ? "No Community posts yet."
                                        : ""
                        );
                    }

                    @Override
                    public void onError(
                            String error
                    ) {
                        feedState.setVisibility(
                                View.VISIBLE
                        );

                        feedState.setText(
                                error != null
                                        && !error.trim().isEmpty()
                                        ? error
                                        : "Unable to load Community."
                        );
                    }
                }
        );
    }

    private ArrayList<CommunityPost> parsePosts(
            JSONObject root
    ) {
        ArrayList<CommunityPost> result =
                new ArrayList<>();

        if (
                root == null
        ) {
            return result;
        }

        JSONObject data =
                root.optJSONObject(
                        "data"
                );

        JSONArray items =
                data != null
                        ? data.optJSONArray(
                        "items"
                )
                        : root.optJSONArray(
                        "items"
                );

        if (
                items == null
        ) {
            return result;
        }

        for (
                int i = 0;
                i < items.length();
                i++
        ) {
            CommunityPost post =
                    CommunityPost.fromJson(
                            items.optJSONObject(
                                    i
                            )
                    );

            if (
                    post != null
                            && post.id > 0
            ) {
                result.add(
                        post
                );
            }
        }

        return result;
    }

    private void openMedia(
            CommunityPost post
    ) {
        if (
                post == null
                        || post.media == null
                        || post.media.tmdbId <= 0
        ) {
            return;
        }

        CommunityMedia media =
                post.media;

        Intent intent =
                new Intent(
                        this,
                        DetailsActivity.class
                );

        intent.putExtra(
                "media_id",
                media.tmdbId
        );

        intent.putExtra(
                "media_type",
                media.mediaType
        );

        intent.putExtra(
                "title",
                media.title
        );

        intent.putExtra(
                "poster_url",
                media.posterUrl
        );

        intent.putExtra(
                "backdrop_url",
                media.backdropUrl
        );

        intent.putExtra(
                "release_date",
                media.releaseDate
        );

        startActivity(
                intent
        );
    }

    private void editPost(
            final CommunityPost post
    ) {
        if (
                post == null
                        || !post.isOwnPost()
                        || post.deleted
        ) {
            return;
        }

        showTextDialog(
                "Edit post",
                post.body,
                "Save",
                new TextSubmitter() {
                    @Override
                    public void submit(
                            String value
                    ) {
                        accountApi.updateCommunityPost(
                                post.id,
                                value,
                                simpleRefreshCallback()
                        );
                    }
                }
        );
    }

    private void deletePost(
            final CommunityPost post
    ) {
        if (
                post == null
                        || !post.isOwnPost()
                        || post.deleted
        ) {
            return;
        }

        new AlertDialog.Builder(
                this
        )
                .setTitle(
                        "Delete post?"
                )
                .setMessage(
                        "Comments remain structurally available under the deleted post."
                )
                .setNegativeButton(
                        "Cancel",
                        null
                )
                .setPositiveButton(
                        "Delete",
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(
                                    DialogInterface dialog,
                                    int which
                            ) {
                                accountApi.deleteCommunityPost(
                                        post.id,
                                        simpleRefreshCallback()
                                );
                            }
                        }
                )
                .show();
    }

    private void reportPost(
            final CommunityPost post
    ) {
        if (
                post == null
                        || post.deleted
        ) {
            return;
        }

        showTextDialog(
                "Report post",
                "",
                "Report",
                new TextSubmitter() {
                    @Override
                    public void submit(
                            String value
                    ) {
                        accountApi.reportCommunityPost(
                                post.id,
                                value,
                                new StreamixAccountApiClient.Callback<JSONObject>() {
                                    @Override
                                    public void onSuccess(
                                            JSONObject result
                                    ) {
                                        Toast.makeText(
                                                CommunityActivity.this,
                                                "Report received.",
                                                Toast.LENGTH_SHORT
                                        ).show();
                                    }

                                    @Override
                                    public void onError(
                                            String error
                                    ) {
                                        Toast.makeText(
                                                CommunityActivity.this,
                                                error,
                                                Toast.LENGTH_SHORT
                                        ).show();
                                    }
                                }
                        );
                    }
                }
        );
    }

    private StreamixAccountApiClient.Callback<JSONObject>
    simpleRefreshCallback() {
        return new StreamixAccountApiClient.Callback<JSONObject>() {
            @Override
            public void onSuccess(
                    JSONObject result
            ) {
                loadFeed();
            }

            @Override
            public void onError(
                    String error
            ) {
                Toast.makeText(
                        CommunityActivity.this,
                        error,
                        Toast.LENGTH_SHORT
                ).show();
            }
        };
    }

    // ============================================================
    // INLINE COMMUNITY CONVERSATION
    //
    // Comments no longer open in an AlertDialog. Tapping the comment count
    // expands a conversation directly beneath the original post, like X /
    // Threads. Only a small page is loaded initially.
    // ============================================================

    private void showInlineComments(
            final CommunityPost post,
            final LinearLayout host,
            final TextView commentsButton
    ) {
        if (
                post == null
                        || post.id <= 0
                        || host == null
        ) {
            return;
        }

        host.removeAllViews();
        host.setVisibility(
                View.VISIBLE
        );

        View divider =
                new View(
                        this
                );

        divider.setBackgroundColor(
                Color.parseColor(
                        "#242428"
                )
        );

        LinearLayout.LayoutParams dividerParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(1)
                );

        dividerParams.topMargin =
                dp(5);

        host.addView(
                divider,
                dividerParams
        );

        // The first composer visually belongs to the original post.
        host.addView(
                buildInlineReplyComposer(
                        post,
                        null,
                        "Post your reply",
                        new CommentPostedListener() {
                            @Override
                            public void onPosted() {
                                post.commentCount =
                                        Math.max(
                                                0,
                                                post.commentCount
                                        ) + 1;

                                feedAdapter.updateCommentsLabel(
                                        commentsButton,
                                        post
                                );

                                showInlineComments(
                                        post,
                                        host,
                                        commentsButton
                                );
                            }
                        }
                )
        );

        final TextView state =
                text(
                        12.5f,
                        Color.parseColor(
                                "#8E8E93"
                        ),
                        false
                );

        state.setGravity(
                Gravity.CENTER
        );

        state.setPadding(
                dp(8),
                dp(10),
                dp(8),
                dp(8)
        );

        state.setText(
                "Loading replies…"
        );

        host.addView(
                state
        );

        final LinearLayout list =
                new LinearLayout(
                        this
                );

        list.setOrientation(
                LinearLayout.VERTICAL
        );

        host.addView(
                list
        );

        final LinearLayout moreHost =
                new LinearLayout(
                        this
                );

        moreHost.setOrientation(
                LinearLayout.VERTICAL
        );

        host.addView(
                moreHost
        );

        loadCommunityCommentsPage(
                post,
                list,
                state,
                moreHost,
                commentsButton,
                1,
                false
        );
    }


    private void loadCommunityCommentsPage(
            final CommunityPost post,
            final LinearLayout list,
            final TextView state,
            final LinearLayout moreHost,
            final TextView commentsButton,
            final int page,
            final boolean append
    ) {
        if (
                post == null
                        || post.id <= 0
        ) {
            return;
        }

        if (!append) {
            list.removeAllViews();

            state.setVisibility(
                    View.VISIBLE
            );

            state.setText(
                    "Loading replies…"
            );
        }

        moreHost.removeAllViews();

        accountApi.getCommunityComments(
                post.id,
                page,
                3,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(
                            JSONObject result
                    ) {
                        ArrayList<CommunityComment> comments =
                                parseCommunityComments(
                                        result
                                );

                        int total =
                                parseCommunityPaginationTotal(
                                        result
                                );

                        int totalPages =
                                parseCommunityPaginationTotalPages(
                                        result
                                );

                        if (total >= 0) {
                            post.commentCount =
                                    total;

                            feedAdapter.updateCommentsLabel(
                                    commentsButton,
                                    post
                            );
                        }

                        if (
                                page == 1
                                        && comments.isEmpty()
                        ) {
                            state.setVisibility(
                                    View.VISIBLE
                            );

                            state.setText(
                                    "No replies yet. Be the first to reply."
                            );

                        } else {
                            state.setVisibility(
                                    View.GONE
                            );
                        }

                        for (
                                CommunityComment comment
                                : comments
                        ) {
                            list.addView(
                                    buildCommunityCommentRow(
                                            post,
                                            comment,
                                            0,
                                            commentsButton
                                    )
                            );
                        }

                        if (page < totalPages) {
                            TextView more =
                                    smallAction(
                                            "See more comments"
                                    );

                            more.setTextColor(
                                    Color.parseColor(
                                            "#D5EA32"
                                    )
                            );

                            more.setPadding(
                                    dp(42),
                                    dp(10),
                                    dp(8),
                                    dp(9)
                            );

                            moreHost.addView(
                                    more
                            );

                            more.setOnClickListener(
                                    new View.OnClickListener() {
                                        @Override
                                        public void onClick(
                                                View view
                                        ) {
                                            more.setEnabled(
                                                    false
                                            );

                                            more.setText(
                                                    "Loading…"
                                            );

                                            loadCommunityCommentsPage(
                                                    post,
                                                    list,
                                                    state,
                                                    moreHost,
                                                    commentsButton,
                                                    page + 1,
                                                    true
                                            );
                                        }
                                    }
                            );
                        }
                    }

                    @Override
                    public void onError(
                            String error
                    ) {
                        if (!append) {
                            state.setVisibility(
                                    View.VISIBLE
                            );

                            state.setText(
                                    error != null
                                            && !error.trim().isEmpty()
                                            ? error.trim()
                                            : "Unable to load replies."
                            );
                        }
                    }
                }
        );
    }


    private View buildInlineReplyComposer(
            final CommunityPost post,
            final CommunityComment parent,
            String hint,
            final CommentPostedListener listener
    ) {
        final LinearLayout shell =
                new LinearLayout(
                        this
                );

        shell.setOrientation(
                LinearLayout.HORIZONTAL
        );

        shell.setGravity(
                Gravity.TOP
        );

        shell.setPadding(
                0,
                dp(9),
                0,
                dp(8)
        );

        FrameLayout gutter =
                new FrameLayout(
                        this
                );

        LinearLayout.LayoutParams gutterParams =
                new LinearLayout.LayoutParams(
                        dp(42),
                        ViewGroup.LayoutParams.MATCH_PARENT
                );

        shell.addView(
                gutter,
                gutterParams
        );

        View line =
                new View(
                        this
                );

        line.setBackgroundColor(
                Color.parseColor(
                        "#303036"
                )
        );

        FrameLayout.LayoutParams lineParams =
                new FrameLayout.LayoutParams(
                        dp(2),
                        ViewGroup.LayoutParams.MATCH_PARENT
                );

        lineParams.gravity =
                Gravity.CENTER_HORIZONTAL;

        gutter.addView(
                line,
                lineParams
        );

        ImageView avatar =
                new ImageView(
                        this
                );

        avatar.setScaleType(
                ImageView.ScaleType.CENTER_CROP
        );

        FrameLayout.LayoutParams avatarParams =
                new FrameLayout.LayoutParams(
                        dp(34),
                        dp(34)
                );

        avatarParams.gravity =
                Gravity.TOP
                        | Gravity.CENTER_HORIZONTAL;

        gutter.addView(
                avatar,
                avatarParams
        );

        loadCurrentProfileAvatar(
                avatar
        );

        LinearLayout content =
                new LinearLayout(
                        this
                );

        content.setOrientation(
                LinearLayout.VERTICAL
        );

        shell.addView(
                content,
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                )
        );

        if (parent != null) {
            String parentName =
                    parent.author != null
                            && parent.author.name != null
                            && !parent.author.name.trim().isEmpty()
                            ? parent.author.name.trim()
                            : "Streamix User";

            TextView replying =
                    text(
                            11.5f,
                            Color.parseColor(
                                    "#8E8E93"
                            ),
                            false
                    );

            replying.setText(
                    "Replying to "
                            + parentName
            );

            content.addView(
                    replying
            );
        }

        LinearLayout inputRow =
                new LinearLayout(
                        this
                );

        inputRow.setOrientation(
                LinearLayout.HORIZONTAL
        );

        inputRow.setGravity(
                Gravity.CENTER_VERTICAL
        );

        inputRow.setPadding(
                dp(10),
                dp(3),
                dp(5),
                dp(3)
        );

        inputRow.setBackground(
                rounded(
                        "#101012",
                        16,
                        "#29292D"
                )
        );

        LinearLayout.LayoutParams inputRowParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        inputRowParams.topMargin =
                parent != null
                        ? dp(5)
                        : 0;

        content.addView(
                inputRow,
                inputRowParams
        );

        final EditText input =
                new EditText(
                        this
                );

        input.setTextColor(
                Color.WHITE
        );

        input.setHintTextColor(
                Color.parseColor(
                        "#707076"
                )
        );

        input.setHint(
                hint != null
                        && !hint.trim().isEmpty()
                        ? hint.trim()
                        : "Post your reply"
        );

        input.setTextSize(
                13.5f
        );

        input.setBackgroundColor(
                Color.TRANSPARENT
        );

        input.setInputType(
                InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                        | InputType.TYPE_TEXT_FLAG_MULTI_LINE
        );

        input.setMinLines(1);
        input.setMaxLines(4);

        inputRow.addView(
                input,
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                )
        );

        final TextView send =
                text(
                        11.5f,
                        Color.parseColor(
                                "#141414"
                        ),
                        true
                );

        send.setText(
                "Reply"
        );

        send.setGravity(
                Gravity.CENTER
        );

        send.setBackground(
                rounded(
                        "#D5EA32",
                        15,
                        null
                )
        );

        send.setClickable(
                true
        );

        inputRow.addView(
                send,
                new LinearLayout.LayoutParams(
                        dp(62),
                        dp(34)
                )
        );

        final boolean kids =
                StreamixSession
                        .isSelectedProfileKids(
                                this
                        );

        input.setEnabled(
                !kids
        );

        send.setEnabled(
                !kids
        );

        send.setAlpha(
                kids
                        ? 0.45f
                        : 1f
        );

        if (kids) {
            input.setHint(
                    "Read-only on Kids profiles"
            );
        }

        send.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View view
                    ) {
                        if (kids) {
                            return;
                        }

                        String value =
                                input.getText()
                                        != null
                                        ? input.getText()
                                        .toString()
                                        .trim()
                                        : "";

                        if (value.isEmpty()) {
                            return;
                        }

                        send.setEnabled(
                                false
                        );

                        accountApi.createCommunityComment(
                                post.id,
                                value,
                                parent != null
                                        ? parent.id
                                        : 0L,
                                new StreamixAccountApiClient.Callback<JSONObject>() {
                                    @Override
                                    public void onSuccess(
                                            JSONObject result
                                    ) {
                                        input.setText(
                                                ""
                                        );

                                        send.setEnabled(
                                                true
                                        );

                                        hideKeyboard(
                                                input
                                        );

                                        if (listener != null) {
                                            listener.onPosted();
                                        }
                                    }

                                    @Override
                                    public void onError(
                                            String error
                                    ) {
                                        send.setEnabled(
                                                true
                                        );

                                        Toast.makeText(
                                                CommunityActivity.this,
                                                error,
                                                Toast.LENGTH_SHORT
                                        ).show();
                                    }
                                }
                        );
                    }
                }
        );

        if (parent != null && !kids) {
            input.postDelayed(
                    new Runnable() {
                        @Override
                        public void run() {
                            input.requestFocus();
                            showKeyboard(input);
                        }
                    },
                    90L
            );
        }

        return shell;
    }


    private View buildCommunityCommentRow(
            final CommunityPost post,
            final CommunityComment item,
            int depth,
            final TextView commentsButton
    ) {
        final int safeDepth =
                Math.min(
                        5,
                        Math.max(
                                0,
                                depth
                        )
                );

        final LinearLayout root =
                new LinearLayout(
                        this
                );

        root.setOrientation(
                LinearLayout.HORIZONTAL
        );

        LinearLayout.LayoutParams rootParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        rootParams.leftMargin =
                dp(
                        safeDepth * 20
                );

        rootParams.topMargin =
                dp(2);

        root.setLayoutParams(
                rootParams
        );

        // ========================================================
        // LEFT THREAD GUTTER
        // ========================================================

        FrameLayout gutter =
                new FrameLayout(
                        this
                );

        root.addView(
                gutter,
                new LinearLayout.LayoutParams(
                        dp(42),
                        ViewGroup.LayoutParams.MATCH_PARENT
                )
        );

        View connector =
                new View(
                        this
                );

        connector.setBackgroundColor(
                Color.parseColor(
                        "#303036"
                )
        );

        FrameLayout.LayoutParams connectorParams =
                new FrameLayout.LayoutParams(
                        dp(2),
                        ViewGroup.LayoutParams.MATCH_PARENT
                );

        connectorParams.gravity =
                Gravity.CENTER_HORIZONTAL;

        gutter.addView(
                connector,
                connectorParams
        );

        ImageView avatar =
                new ImageView(
                        this
                );

        avatar.setScaleType(
                ImageView.ScaleType.CENTER_CROP
        );

        FrameLayout.LayoutParams avatarParams =
                new FrameLayout.LayoutParams(
                        dp(34),
                        dp(34)
                );

        avatarParams.gravity =
                Gravity.TOP
                        | Gravity.CENTER_HORIZONTAL;

        gutter.addView(
                avatar,
                avatarParams
        );

        loadCommunityAuthorAvatar(
                avatar,
                item.author
        );

        // ========================================================
        // COMMENT CONTENT
        // ========================================================

        LinearLayout content =
                new LinearLayout(
                        this
                );

        content.setOrientation(
                LinearLayout.VERTICAL
        );

        content.setPadding(
                dp(4),
                dp(2),
                0,
                dp(9)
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
                        this
                );

        header.setOrientation(
                LinearLayout.HORIZONTAL
        );

        header.setGravity(
                Gravity.CENTER_VERTICAL
        );

        content.addView(
                header
        );

        String name =
                item.author != null
                        && item.author.name != null
                        && !item.author.name.trim().isEmpty()
                        ? item.author.name.trim()
                        : "Streamix User";

        TextView author =
                text(
                        12.8f,
                        Color.WHITE,
                        true
                );

        author.setText(
                name
        );

        header.addView(
                author
        );

        TextView time =
                text(
                        10.8f,
                        Color.parseColor(
                                "#77777D"
                        ),
                        false
                );

        time.setText(
                "  ·  "
                        + compactCommunityDate(
                        item.createdAt,
                        item.edited
                )
        );

        header.addView(
                time
        );

        final TextView body =
                text(
                        13.8f,
                        item.deleted
                                ? Color.parseColor(
                                "#8E8E93"
                        )
                                : Color.parseColor(
                                "#F2F2F2"
                        ),
                        false
                );

        body.setText(
                item.deleted
                        ? "Comment deleted"
                        : item.body
        );

        LinearLayout.LayoutParams bodyParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        bodyParams.topMargin =
                dp(4);

        content.addView(
                body,
                bodyParams
        );

        LinearLayout actions =
                new LinearLayout(
                        this
                );

        actions.setOrientation(
                LinearLayout.HORIZONTAL
        );

        actions.setGravity(
                Gravity.CENTER_VERTICAL
        );

        TextView reply =
                smallAction(
                        "Reply"
                );

        TextView replies =
                smallAction(
                        item.replyCount == 1
                                ? "1 reply"
                                : item.replyCount
                                + " replies"
                );

        TextView edit =
                smallAction(
                        "Edit"
                );

        TextView delete =
                smallAction(
                        "Delete"
                );

        TextView report =
                smallAction(
                        "Report"
                );

        actions.addView(reply);
        actions.addView(replies);
        actions.addView(edit);
        actions.addView(delete);
        actions.addView(report);

        content.addView(
                actions
        );

        final LinearLayout replyComposerHost =
                new LinearLayout(
                        this
                );

        replyComposerHost.setOrientation(
                LinearLayout.VERTICAL
        );

        content.addView(
                replyComposerHost
        );

        final LinearLayout nested =
                new LinearLayout(
                        this
                );

        nested.setOrientation(
                LinearLayout.VERTICAL
        );

        content.addView(
                nested
        );

        boolean kids =
                StreamixSession
                        .isSelectedProfileKids(
                                this
                        );

        reply.setVisibility(
                !item.deleted && !kids
                        ? View.VISIBLE
                        : View.GONE
        );

        /*
         * Only top-level rows own the "N replies" expander. Once a
         * thread is open, descendants are already ordered by the tree
         * returned from the backend, so another expander would duplicate
         * sibling replies.
         */
        replies.setVisibility(
                safeDepth == 0
                        && item.replyCount > 0
                        ? View.VISIBLE
                        : View.GONE
        );

        boolean own =
                item.isOwnComment()
                        && !item.deleted
                        && !kids;

        edit.setVisibility(
                own
                        ? View.VISIBLE
                        : View.GONE
        );

        delete.setVisibility(
                own
                        ? View.VISIBLE
                        : View.GONE
        );

        report.setVisibility(
                !own
                        && !item.deleted
                        && !kids
                        ? View.VISIBLE
                        : View.GONE
        );

        reply.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View view
                    ) {
                        if (
                                replyComposerHost.getChildCount() > 0
                        ) {
                            replyComposerHost.removeAllViews();
                            return;
                        }

                        replyComposerHost.addView(
                                buildInlineReplyComposer(
                                        post,
                                        item,
                                        "Post your reply",
                                        new CommentPostedListener() {
                                            @Override
                                            public void onPosted() {
                                                item.replyCount =
                                                        Math.max(
                                                                0,
                                                                item.replyCount
                                                        ) + 1;

                                                post.commentCount =
                                                        Math.max(
                                                                0,
                                                                post.commentCount
                                                        ) + 1;

                                                feedAdapter.updateCommentsLabel(
                                                        commentsButton,
                                                        post
                                                );

                                                replyComposerHost.removeAllViews();

                                                loadCommunityThreadInto(
                                                        post,
                                                        item,
                                                        nested,
                                                        commentsButton
                                                );
                                            }
                                        }
                                )
                        );
                    }
                }
        );

        replies.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View view
                    ) {
                        if (
                                nested.getChildCount() > 0
                        ) {
                            nested.removeAllViews();
                            return;
                        }

                        loadCommunityThreadInto(
                                post,
                                item,
                                nested,
                                commentsButton
                        );
                    }
                }
        );

        edit.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View view
                    ) {
                        showTextDialog(
                                "Edit comment",
                                item.body,
                                "Save",
                                new TextSubmitter() {
                                    @Override
                                    public void submit(
                                            String value
                                    ) {
                                        accountApi.updateCommunityComment(
                                                item.id,
                                                value,
                                                new StreamixAccountApiClient.Callback<JSONObject>() {
                                                    @Override
                                                    public void onSuccess(
                                                            JSONObject result
                                                    ) {
                                                        CommunityComment updated =
                                                                CommunityComment.fromJson(
                                                                        result != null
                                                                                ? result.optJSONObject(
                                                                                "data"
                                                                        )
                                                                                : null
                                                                );

                                                        if (updated != null) {
                                                            item.body =
                                                                    updated.body;

                                                            item.edited =
                                                                    updated.edited;
                                                        } else {
                                                            item.body =
                                                                    value;

                                                            item.edited =
                                                                    true;
                                                        }

                                                        body.setText(
                                                                item.body
                                                        );
                                                    }

                                                    @Override
                                                    public void onError(
                                                            String error
                                                    ) {
                                                        Toast.makeText(
                                                                CommunityActivity.this,
                                                                error,
                                                                Toast.LENGTH_SHORT
                                                        ).show();
                                                    }
                                                }
                                        );
                                    }
                                }
                        );
                    }
                }
        );

        delete.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View view
                    ) {
                        accountApi.deleteCommunityComment(
                                item.id,
                                new StreamixAccountApiClient.Callback<JSONObject>() {
                                    @Override
                                    public void onSuccess(
                                            JSONObject result
                                    ) {
                                        item.deleted =
                                                true;

                                        item.body =
                                                "Comment deleted";

                                        body.setText(
                                                "Comment deleted"
                                        );

                                        reply.setVisibility(
                                                View.GONE
                                        );

                                        edit.setVisibility(
                                                View.GONE
                                        );

                                        delete.setVisibility(
                                                View.GONE
                                        );
                                    }

                                    @Override
                                    public void onError(
                                            String error
                                    ) {
                                        Toast.makeText(
                                                CommunityActivity.this,
                                                error,
                                                Toast.LENGTH_SHORT
                                        ).show();
                                    }
                                }
                        );
                    }
                }
        );

        report.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View view
                    ) {
                        showTextDialog(
                                "Report comment",
                                "",
                                "Report",
                                new TextSubmitter() {
                                    @Override
                                    public void submit(
                                            String value
                                    ) {
                                        accountApi.reportCommunityComment(
                                                item.id,
                                                value,
                                                new StreamixAccountApiClient.Callback<JSONObject>() {
                                                    @Override
                                                    public void onSuccess(
                                                            JSONObject result
                                                    ) {
                                                        Toast.makeText(
                                                                CommunityActivity.this,
                                                                "Report received.",
                                                                Toast.LENGTH_SHORT
                                                        ).show();
                                                    }

                                                    @Override
                                                    public void onError(
                                                            String error
                                                    ) {
                                                        Toast.makeText(
                                                                CommunityActivity.this,
                                                                error,
                                                                Toast.LENGTH_SHORT
                                                        ).show();
                                                    }
                                                }
                                        );
                                    }
                                }
                        );
                    }
                }
        );

        return root;
    }


    private void loadCommunityThreadInto(
            final CommunityPost post,
            final CommunityComment selected,
            final LinearLayout nested,
            final TextView commentsButton
    ) {
        nested.removeAllViews();

        TextView loading =
                text(
                        12f,
                        Color.parseColor(
                                "#8E8E93"
                        ),
                        false
                );

        loading.setText(
                "Loading replies…"
        );

        loading.setPadding(
                dp(16),
                dp(8),
                dp(4),
                dp(8)
        );

        nested.addView(
                loading
        );

        accountApi.getCommunityCommentThread(
                selected.id,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(
                            JSONObject result
                    ) {
                        nested.removeAllViews();

                        ArrayList<CommunityComment> thread =
                                flattenCommunityThread(
                                        parseCommunityComments(
                                                result
                                        )
                                );

                        long rootId =
                                findCommunityRootId(
                                        thread,
                                        selected
                                );

                        ArrayList<CommunityComment> descendants =
                                new ArrayList<>();

                        for (
                                CommunityComment item
                                : thread
                        ) {
                            if (
                                    item == null
                                            || item.id == rootId
                            ) {
                                continue;
                            }

                            descendants.add(
                                    item
                            );
                        }

                        renderCommunityReplyChunk(
                                post,
                                descendants,
                                nested,
                                commentsButton,
                                0
                        );
                    }

                    @Override
                    public void onError(
                            String error
                    ) {
                        nested.removeAllViews();

                        Toast.makeText(
                                CommunityActivity.this,
                                error,
                                Toast.LENGTH_SHORT
                        ).show();
                    }
                }
        );
    }


    private void renderCommunityReplyChunk(
            final CommunityPost post,
            final ArrayList<CommunityComment> replies,
            final LinearLayout nested,
            final TextView commentsButton,
            final int start
    ) {
        if (
                replies == null
                        || start >= replies.size()
        ) {
            return;
        }

        int end =
                Math.min(
                        replies.size(),
                        start + 3
                );

        for (
                int i = start;
                i < end;
                i++
        ) {
            CommunityComment item =
                    replies.get(i);

            nested.addView(
                    buildCommunityCommentRow(
                            post,
                            item,
                            Math.max(
                                    1,
                                    item.depth
                            ),
                            commentsButton
                    )
            );
        }

        if (end < replies.size()) {
            final TextView more =
                    smallAction(
                            "See more replies ("
                                    + (replies.size() - end)
                                    + ")"
                    );

            more.setTextColor(
                    Color.parseColor(
                            "#D5EA32"
                    )
            );

            more.setPadding(
                    dp(42),
                    dp(8),
                    dp(8),
                    dp(8)
            );

            nested.addView(
                    more
            );

            more.setOnClickListener(
                    new View.OnClickListener() {
                        @Override
                        public void onClick(
                                View view
                        ) {
                            nested.removeView(
                                    more
                            );

                            renderCommunityReplyChunk(
                                    post,
                                    replies,
                                    nested,
                                    commentsButton,
                                    start + 3
                            );
                        }
                    }
            );
        }
    }


    private int parseCommunityPaginationTotalPages(
            JSONObject root
    ) {
        JSONObject data =
                root != null
                        ? root.optJSONObject(
                        "data"
                )
                        : null;

        JSONObject pagination =
                data != null
                        ? data.optJSONObject(
                        "pagination"
                )
                        : null;

        return pagination != null
                ? Math.max(
                1,
                pagination.optInt(
                        "total_pages",
                        1
                )
        )
                : 1;
    }


    private int parseCommunityPaginationTotal(
            JSONObject root
    ) {
        JSONObject data =
                root != null
                        ? root.optJSONObject(
                        "data"
                )
                        : null;

        JSONObject pagination =
                data != null
                        ? data.optJSONObject(
                        "pagination"
                )
                        : null;

        if (pagination == null) {
            return -1;
        }

        return Math.max(
                0,
                pagination.optInt(
                        "total",
                        0
                )
        );
    }


    private void loadCurrentProfileAvatar(
            ImageView image
    ) {
        if (image == null) {
            return;
        }

        String avatar =
                clean(
                        StreamixSession
                                .getSelectedProfileAvatar(
                                        this
                                )
                );

        if (avatar.isEmpty()) {
            avatar =
                    clean(
                            StreamixSession
                                    .getAvatarUrl(
                                            this
                                    )
                    );
        }

        if (!avatar.isEmpty()) {
            Glide.with(
                    this
            )
                    .load(
                            avatar
                    )
                    .placeholder(
                            R.drawable.icon_person_3_round
                    )
                    .error(
                            R.drawable.icon_person_3_round
                    )
                    .circleCrop()
                    .into(
                            image
                    );

        } else {
            image.setImageResource(
                    R.drawable.icon_person_3_round
            );
        }
    }


    private void loadCommunityAuthorAvatar(
            ImageView image,
            SocialAuthor author
    ) {
        if (image == null) {
            return;
        }

        String avatar =
                author != null
                        ? clean(
                        author.avatarUrl
                )
                        : "";

        if (!avatar.isEmpty()) {
            Glide.with(
                    this
            )
                    .load(
                            avatar
                    )
                    .placeholder(
                            R.drawable.icon_person_3_round
                    )
                    .error(
                            R.drawable.icon_person_3_round
                    )
                    .circleCrop()
                    .into(
                            image
                    );

        } else {
            image.setImageResource(
                    R.drawable.icon_person_3_round
            );
        }
    }


    private String compactCommunityDate(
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
            result +=
                    " · edited";
        }

        return result;
    }


    private void showKeyboard(
            EditText input
    ) {
        if (input == null) {
            return;
        }

        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager)
                        getSystemService(
                                INPUT_METHOD_SERVICE
                        );

        if (imm != null) {
            imm.showSoftInput(
                    input,
                    android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT
            );
        }
    }


    private void hideKeyboard(
            EditText input
    ) {
        if (input == null) {
            return;
        }

        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager)
                        getSystemService(
                                INPUT_METHOD_SERVICE
                        );

        if (imm != null) {
            imm.hideSoftInputFromWindow(
                    input.getWindowToken(),
                    0
            );
        }

        input.clearFocus();
    }


    private interface CommentPostedListener {
        void onPosted();
    }


    private ArrayList<CommunityComment>
    parseCommunityComments(
            JSONObject root
    ) {
        ArrayList<CommunityComment> result =
                new ArrayList<>();

        if (
                root == null
        ) {
            return result;
        }

        JSONObject data =
                root.optJSONObject(
                        "data"
                );

        JSONArray items =
                data != null
                        ? data.optJSONArray(
                        "items"
                )
                        : root.optJSONArray(
                        "items"
                );

        if (
                items == null
        ) {
            return result;
        }

        for (
                int i = 0;
                i < items.length();
                i++
        ) {
            CommunityComment item =
                    CommunityComment.fromJson(
                            items.optJSONObject(
                                    i
                            )
                    );

            if (
                    item != null
                            && item.id > 0
            ) {
                result.add(
                        item
                );
            }
        }

        return result;
    }

    private ArrayList<CommunityComment>
    flattenCommunityThread(
            ArrayList<CommunityComment> thread
    ) {
        ArrayList<CommunityComment> output =
                new ArrayList<>();

        if (
                thread == null
                        || thread.isEmpty()
        ) {
            return output;
        }

        LinkedHashMap<Long, CommunityComment>
                byId =
                new LinkedHashMap<>();

        HashMap<Long, ArrayList<CommunityComment>>
                children =
                new HashMap<>();

        CommunityComment root =
                null;

        for (
                CommunityComment item
                : thread
        ) {
            if (
                    item == null
                            || item.id <= 0
            ) {
                continue;
            }

            byId.put(
                    item.id,
                    item
            );

            if (
                    item.parentCommentId <= 0
                            && root == null
            ) {
                root =
                        item;
            }

            if (
                    item.parentCommentId > 0
            ) {
                ArrayList<CommunityComment> list =
                        children.get(
                                item.parentCommentId
                        );

                if (
                        list == null
                ) {
                    list =
                            new ArrayList<>();

                    children.put(
                            item.parentCommentId,
                            list
                    );
                }

                list.add(
                        item
                );
            }
        }

        if (
                root == null
        ) {
            root =
                    thread.get(
                            0
                    );
        }

        appendCommunityTree(
                root,
                0,
                children,
                output
        );

        for (
                CommunityComment item
                : byId.values()
        ) {
            if (
                    !containsCommunityId(
                            output,
                            item.id
                    )
            ) {
                item.depth =
                        1;

                output.add(
                        item
                );
            }
        }

        return output;
    }

    private void appendCommunityTree(
            CommunityComment item,
            int depth,
            Map<Long, ArrayList<CommunityComment>>
                    children,
            ArrayList<CommunityComment> output
    ) {
        if (
                item == null
        ) {
            return;
        }

        item.depth =
                depth;

        output.add(
                item
        );

        ArrayList<CommunityComment> direct =
                children.get(
                        item.id
                );

        if (
                direct == null
        ) {
            return;
        }

        for (
                CommunityComment child
                : direct
        ) {
            appendCommunityTree(
                    child,
                    depth + 1,
                    children,
                    output
            );
        }
    }

    private long findCommunityRootId(
            List<CommunityComment> thread,
            CommunityComment fallback
    ) {
        if (
                thread != null
        ) {
            for (
                    CommunityComment item
                    : thread
            ) {
                if (
                        item != null
                                && item.parentCommentId <= 0
                ) {
                    return item.id;
                }
            }
        }

        return fallback != null
                ? (
                fallback.rootCommentId > 0
                        ? fallback.rootCommentId
                        : fallback.id
        )
                : 0L;
    }

    private boolean containsCommunityId(
            List<CommunityComment> list,
            long id
    ) {
        if (
                list == null
        ) {
            return false;
        }

        for (
                CommunityComment item
                : list
        ) {
            if (
                    item != null
                            && item.id == id
            ) {
                return true;
            }
        }

        return false;
    }

    private TextView smallAction(
            String value
    ) {
        TextView view =
                text(
                        11f,
                        Color.parseColor(
                                "#B9B9BE"
                        ),
                        true
                );

        view.setText(
                value
        );

        view.setPadding(
                0,
                dp(6),
                dp(16),
                dp(6)
        );

        view.setClickable(
                true
        );

        return view;
    }

    private void showTextDialog(
            String title,
            String initialValue,
            String positiveText,
            final TextSubmitter submitter
    ) {
        final EditText input =
                new EditText(
                        this
                );

        input.setText(
                initialValue != null
                        ? initialValue
                        : ""
        );

        input.setTextColor(
                Color.WHITE
        );

        input.setHintTextColor(
                Color.parseColor(
                        "#77777D"
                )
        );

        input.setInputType(
                InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                        | InputType.TYPE_TEXT_FLAG_MULTI_LINE
        );

        input.setMinLines(
                3
        );

        input.setMaxLines(
                8
        );

        AlertDialog dialog =
                new AlertDialog.Builder(
                        this
                )
                        .setTitle(
                                title
                        )
                        .setView(
                                input
                        )
                        .setNegativeButton(
                                "Cancel",
                                null
                        )
                        .setPositiveButton(
                                positiveText,
                                null
                        )
                        .create();

        dialog.setOnShowListener(
                new DialogInterface.OnShowListener() {
                    @Override
                    public void onShow(
                            DialogInterface dialogInterface
                    ) {
                        AlertDialog alert =
                                (AlertDialog)
                                        dialogInterface;

                        alert.getButton(
                                AlertDialog.BUTTON_POSITIVE
                        )
                                .setOnClickListener(
                                        new View.OnClickListener() {
                                            @Override
                                            public void onClick(
                                                    View view
                                            ) {
                                                String value =
                                                        input.getText()
                                                        != null
                                                        ? input.getText()
                                                        .toString()
                                                        .trim()
                                                        : "";

                                                if (
                                                        value.isEmpty()
                                                ) {
                                                    return;
                                                }

                                                alert.dismiss();

                                                if (
                                                        submitter != null
                                                ) {
                                                    submitter.submit(
                                                            value
                                                    );
                                                }
                                            }
                                        }
                                );
                    }
                }
        );

        dialog.show();
    }

    private TextView text(
            float size,
            int color,
            boolean bold
    ) {
        TextView view =
                new TextView(
                        this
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

    private GradientDrawable rounded(
            String color,
            int radiusDp,
            String stroke
    ) {
        GradientDrawable drawable =
                new GradientDrawable();

        drawable.setColor(
                Color.parseColor(
                        color
                )
        );

        drawable.setCornerRadius(
                dp(
                        radiusDp
                )
        );

        if (
                stroke != null
        ) {
            drawable.setStroke(
                    dp(1),
                    Color.parseColor(
                            stroke
                    )
            );
        }

        return drawable;
    }

    private int dp(
            int value
    ) {
        return Math.round(
                value
                        * getResources()
                        .getDisplayMetrics()
                        .density
        );
    }

    private String clean(
            String value
    ) {
        if (
                value == null
        ) {
            return "";
        }

        String result =
                value.trim();

        if (
                "null".equalsIgnoreCase(
                        result
                )
                        || "undefined".equalsIgnoreCase(
                        result
                )
        ) {
            return "";
        }

        return result;
    }

    private interface TextSubmitter {
        void submit(String value);
    }
}
