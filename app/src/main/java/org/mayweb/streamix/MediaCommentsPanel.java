package org.mayweb.streamix;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class MediaCommentsPanel {

    private final Activity activity;
    private final StreamixAccountApiClient api;

    private final String mediaType;
    private final int tmdbId;

    private final RecyclerView recyclerView;
    private final TextView stateView;
    private final EditText composerInput;
    private final View sendButton;

    private final MediaCommentAdapter adapter;

    private final ArrayList<MediaComment> roots =
            new ArrayList<>();

    private final HashMap<Long, ArrayList<MediaComment>>
            expandedThreads =
            new HashMap<>();

    private boolean loaded = false;
    private boolean loading = false;
    private boolean countLoading = false;

    private int totalCount = 0;
    private CountListener countListener;

    public interface CountListener {
        void onCountChanged(int count);
    }

    public MediaCommentsPanel(
            Activity activity,
            StreamixAccountApiClient api,
            String mediaType,
            int tmdbId,
            RecyclerView recyclerView,
            TextView stateView,
            EditText composerInput,
            View sendButton
    ) {
        this.activity =
                activity;

        this.api =
                api;

        this.mediaType =
                "tv".equalsIgnoreCase(
                        mediaType
                )
                        ? "tv"
                        : "movie";

        this.tmdbId =
                tmdbId;

        this.recyclerView =
                recyclerView;

        this.stateView =
                stateView;

        this.composerInput =
                composerInput;

        this.sendButton =
                sendButton;

        adapter =
                new MediaCommentAdapter(
                        activity,
                        new MediaCommentAdapter.Listener() {
                            @Override
                            public void onReply(
                                    MediaComment comment
                            ) {
                                replyTo(
                                        comment
                                );
                            }

                            @Override
                            public void onEdit(
                                    MediaComment comment
                            ) {
                                edit(
                                        comment
                                );
                            }

                            @Override
                            public void onDelete(
                                    MediaComment comment
                            ) {
                                delete(
                                        comment
                                );
                            }

                            @Override
                            public void onReport(
                                    MediaComment comment
                            ) {
                                report(
                                        comment
                                );
                            }

                            @Override
                            public void onToggleThread(
                                    MediaComment comment
                            ) {
                                toggleThread(
                                        comment
                                );
                            }
                        }
                );

        recyclerView.setLayoutManager(
                new LinearLayoutManager(
                        activity
                )
        );

        recyclerView.setNestedScrollingEnabled(
                false
        );

        recyclerView.setItemAnimator(
                null
        );

        recyclerView.setAdapter(
                adapter
        );

        configureComposer();
    }

    public boolean isLoaded() {
        return loaded;
    }

    public int getTotalCount() {
        return totalCount;
    }

    public void setCountListener(
            CountListener listener
    ) {
        countListener =
                listener;

        if (
                listener != null
                        && (
                        loaded
                        || totalCount > 0
                )
        ) {
            notifyCountChanged();
        }
    }

    /**
     * Lightweight count lookup for the Details tab. Only one item is
     * requested; pagination.total carries the real discussion count.
     */
    public void loadCount() {
        if (
                countLoading
                        || api == null
                        || tmdbId <= 0
        ) {
            return;
        }

        countLoading =
                true;

        api.getMediaComments(
                mediaType,
                tmdbId,
                1,
                1,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(
                            JSONObject result
                    ) {
                        countLoading =
                                false;

                        totalCount =
                                parseTotalCount(
                                        result,
                                        totalCount
                                );

                        notifyCountChanged();
                    }

                    @Override
                    public void onError(
                            String error
                    ) {
                        countLoading =
                                false;
                    }
                }
        );
    }

    public void load() {
        if (
                loading
                        || api == null
                        || tmdbId <= 0
        ) {
            return;
        }

        loading =
                true;

        showState(
                "Loading comments…",
                true
        );

        api.getMediaComments(
                mediaType,
                tmdbId,
                1,
                20,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(
                            JSONObject result
                    ) {
                        loading =
                                false;

                        loaded =
                                true;

                        expandedThreads.clear();

                        roots.clear();
                        roots.addAll(
                                parseItems(
                                        result
                                )
                        );

                        totalCount =
                                parseTotalCount(
                                        result,
                                        roots.size()
                                );

                        notifyCountChanged();

                        for (
                                MediaComment item
                                : roots
                        ) {
                            item.depth =
                                    0;
                        }

                        rebuildRows();

                        if (
                                roots.isEmpty()
                        ) {
                            showState(
                                    "No comments yet. Start the conversation.",
                                    true
                            );

                        } else {
                            showState(
                                    "",
                                    false
                            );
                        }
                    }

                    @Override
                    public void onError(
                            String error
                    ) {
                        loading =
                                false;

                        showState(
                                error != null
                                        && !error.trim().isEmpty()
                                        ? error
                                        : "Unable to load comments.",
                                true
                        );
                    }
                }
        );
    }

    public void refresh() {
        loaded =
                false;

        load();
    }

    private void configureComposer() {
        boolean kids =
                StreamixSession
                        .isSelectedProfileKids(
                                activity
                        );

        composerInput.setEnabled(
                !kids
        );

        sendButton.setEnabled(
                !kids
        );

        sendButton.setAlpha(
                kids
                        ? 0.45f
                        : 1f
        );

        composerInput.setHint(
                kids
                        ? "Comments are read-only on Kids profiles"
                        : "Add a comment…"
        );

        sendButton.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View view
                    ) {
                        postRootComment();
                    }
                }
        );
    }

    private void postRootComment() {
        if (
                StreamixSession
                        .isSelectedProfileKids(
                                activity
                        )
        ) {
            Toast.makeText(
                    activity,
                    "Kids profiles can read comments but cannot post.",
                    Toast.LENGTH_SHORT
            ).show();

            return;
        }

        String text =
                composerInput.getText()
                        != null
                        ? composerInput
                        .getText()
                        .toString()
                        .trim()
                        : "";

        if (text.isEmpty()) {
            return;
        }

        setComposerBusy(
                true
        );

        api.createMediaComment(
                mediaType,
                tmdbId,
                text,
                0L,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(
                            JSONObject result
                    ) {
                        setComposerBusy(
                                false
                        );

                        composerInput.setText(
                                ""
                        );

                        refresh();
                    }

                    @Override
                    public void onError(
                            String error
                    ) {
                        setComposerBusy(
                                false
                        );

                        Toast.makeText(
                                activity,
                                error,
                                Toast.LENGTH_SHORT
                        ).show();
                    }
                }
        );
    }

    private void replyTo(
            final MediaComment parent
    ) {
        if (
                parent == null
                        || parent.id <= 0
                        || parent.deleted
        ) {
            return;
        }

        if (
                StreamixSession
                        .isSelectedProfileKids(
                                activity
                        )
        ) {
            Toast.makeText(
                    activity,
                    "Kids profiles can read comments but cannot reply.",
                    Toast.LENGTH_SHORT
            ).show();

            return;
        }

        showEditorDialog(
                "Reply to "
                        + authorName(
                        parent
                ),
                "",
                "Reply",
                new TextSubmitter() {
                    @Override
                    public void submit(
                            final String text
                    ) {
                        api.createMediaComment(
                                mediaType,
                                tmdbId,
                                text,
                                parent.id,
                                new StreamixAccountApiClient.Callback<JSONObject>() {
                                    @Override
                                    public void onSuccess(
                                            JSONObject result
                                    ) {
                                        loadThread(
                                                parent
                                        );
                                    }

                                    @Override
                                    public void onError(
                                            String error
                                    ) {
                                        Toast.makeText(
                                                activity,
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

    private void edit(
            final MediaComment item
    ) {
        if (
                item == null
                        || !item.isOwnComment()
                        || item.deleted
        ) {
            return;
        }

        showEditorDialog(
                "Edit comment",
                item.body,
                "Save",
                new TextSubmitter() {
                    @Override
                    public void submit(
                            String text
                    ) {
                        api.updateMediaComment(
                                item.id,
                                text,
                                new StreamixAccountApiClient.Callback<JSONObject>() {
                                    @Override
                                    public void onSuccess(
                                            JSONObject result
                                    ) {
                                        refresh();
                                    }

                                    @Override
                                    public void onError(
                                            String error
                                    ) {
                                        Toast.makeText(
                                                activity,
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

    private void delete(
            final MediaComment item
    ) {
        if (
                item == null
                        || !item.isOwnComment()
                        || item.deleted
        ) {
            return;
        }

        new AlertDialog.Builder(
                activity
        )
                .setTitle(
                        "Delete comment?"
                )
                .setMessage(
                        item.replyCount > 0
                                ? "Replies will remain visible under a deleted-comment marker."
                                : "This comment will be removed."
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
                                api.deleteMediaComment(
                                        item.id,
                                        new StreamixAccountApiClient.Callback<JSONObject>() {
                                            @Override
                                            public void onSuccess(
                                                    JSONObject result
                                            ) {
                                                refresh();
                                            }

                                            @Override
                                            public void onError(
                                                    String error
                                            ) {
                                                Toast.makeText(
                                                        activity,
                                                        error,
                                                        Toast.LENGTH_SHORT
                                                ).show();
                                            }
                                        }
                                );
                            }
                        }
                )
                .show();
    }

    private void report(
            final MediaComment item
    ) {
        if (
                item == null
                        || item.id <= 0
                        || item.deleted
        ) {
            return;
        }

        showEditorDialog(
                "Report comment",
                "",
                "Report",
                new TextSubmitter() {
                    @Override
                    public void submit(
                            String text
                    ) {
                        if (
                                text.length() < 3
                        ) {
                            Toast.makeText(
                                    activity,
                                    "Please enter a short reason.",
                                    Toast.LENGTH_SHORT
                            ).show();

                            return;
                        }

                        api.reportMediaComment(
                                item.id,
                                text,
                                new StreamixAccountApiClient.Callback<JSONObject>() {
                                    @Override
                                    public void onSuccess(
                                            JSONObject result
                                    ) {
                                        Toast.makeText(
                                                activity,
                                                "Report received.",
                                                Toast.LENGTH_SHORT
                                        ).show();
                                    }

                                    @Override
                                    public void onError(
                                            String error
                                    ) {
                                        Toast.makeText(
                                                activity,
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

    private void toggleThread(
            MediaComment comment
    ) {
        if (
                comment == null
                        || comment.id <= 0
                        || comment.replyCount <= 0
        ) {
            return;
        }

        long rootId =
                getRootId(
                        comment
                );

        if (
                expandedThreads
                        .containsKey(
                                rootId
                        )
        ) {
            expandedThreads.remove(
                    rootId
            );

            rebuildRows();
            return;
        }

        loadThread(
                comment
        );
    }

    private void loadThread(
            final MediaComment comment
    ) {
        showState(
                "Loading replies…",
                true
        );

        api.getMediaCommentThread(
                comment.id,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(
                            JSONObject result
                    ) {
                        ArrayList<MediaComment>
                                thread =
                                parseItems(
                                        result
                                );

                        if (
                                thread.isEmpty()
                        ) {
                            showState(
                                    "",
                                    false
                            );
                            return;
                        }

                        ArrayList<MediaComment>
                                flattened =
                                flattenThread(
                                        thread
                                );

                        long rootId =
                                getRootIdFromThread(
                                        flattened,
                                        comment
                                );

                        expandedThreads.put(
                                rootId,
                                flattened
                        );

                        showState(
                                "",
                                false
                        );

                        rebuildRows();
                    }

                    @Override
                    public void onError(
                            String error
                    ) {
                        showState(
                                "",
                                false
                        );

                        Toast.makeText(
                                activity,
                                error,
                                Toast.LENGTH_SHORT
                        ).show();
                    }
                }
        );
    }

    private ArrayList<MediaComment> flattenThread(
            ArrayList<MediaComment> thread
    ) {
        ArrayList<MediaComment> result =
                new ArrayList<>();

        if (
                thread == null
                        || thread.isEmpty()
        ) {
            return result;
        }

        LinkedHashMap<Long, MediaComment>
                byId =
                new LinkedHashMap<>();

        HashMap<Long, ArrayList<MediaComment>>
                children =
                new HashMap<>();

        MediaComment root =
                null;

        for (
                MediaComment item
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
                ArrayList<MediaComment>
                        list =
                        children.get(
                                item.parentCommentId
                        );

                if (list == null) {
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

        appendTree(
                root,
                0,
                children,
                result
        );

        /*
         * Defensive fallback for malformed/orphaned rows.
         */
        for (
                MediaComment item
                : byId.values()
        ) {
            if (
                    !containsId(
                            result,
                            item.id
                    )
            ) {
                item.depth =
                        1;

                result.add(
                        item
                );
            }
        }

        return result;
    }

    private void appendTree(
            MediaComment item,
            int depth,
            Map<Long, ArrayList<MediaComment>> children,
            ArrayList<MediaComment> output
    ) {
        if (
                item == null
                        || output == null
        ) {
            return;
        }

        item.depth =
                Math.max(
                        0,
                        depth
                );

        output.add(
                item
        );

        ArrayList<MediaComment>
                direct =
                children.get(
                        item.id
                );

        if (
                direct == null
        ) {
            return;
        }

        for (
                MediaComment child
                : direct
        ) {
            appendTree(
                    child,
                    depth + 1,
                    children,
                    output
            );
        }
    }

    private void rebuildRows() {
        ArrayList<MediaComment>
                display =
                new ArrayList<>();

        for (
                MediaComment root
                : roots
        ) {
            if (
                    root == null
            ) {
                continue;
            }

            root.depth =
                    0;

            display.add(
                    root
            );

            ArrayList<MediaComment>
                    thread =
                    expandedThreads.get(
                            root.id
                    );

            if (
                    thread == null
            ) {
                continue;
            }

            for (
                    MediaComment item
                    : thread
            ) {
                if (
                        item != null
                                && item.id
                                != root.id
                ) {
                    display.add(
                            item
                    );
                }
            }
        }

        adapter.submit(
                display
        );
    }

    private void notifyCountChanged() {
        if (countListener == null) {
            return;
        }

        activity.runOnUiThread(
                new Runnable() {
                    @Override
                    public void run() {
                        if (countListener != null) {
                            countListener.onCountChanged(
                                    Math.max(
                                            0,
                                            totalCount
                                    )
                            );
                        }
                    }
                }
        );
    }


    private int parseTotalCount(
            JSONObject root,
            int fallback
    ) {
        if (root == null) {
            return Math.max(
                    0,
                    fallback
            );
        }

        JSONObject data =
                root.optJSONObject(
                        "data"
                );

        JSONObject pagination =
                data != null
                        ? data.optJSONObject(
                        "pagination"
                )
                        : null;

        if (pagination == null) {
            pagination =
                    root.optJSONObject(
                            "pagination"
                    );
        }

        if (
                pagination != null
                        && pagination.has(
                        "total"
                )
        ) {
            return Math.max(
                    0,
                    pagination.optInt(
                            "total",
                            fallback
                    )
            );
        }

        if (
                data != null
                        && data.has(
                        "total"
                )
        ) {
            return Math.max(
                    0,
                    data.optInt(
                            "total",
                            fallback
                    )
            );
        }

        if (root.has("total")) {
            return Math.max(
                    0,
                    root.optInt(
                            "total",
                            fallback
                    )
            );
        }

        JSONArray items =
                data != null
                        ? data.optJSONArray(
                        "items"
                )
                        : root.optJSONArray(
                        "items"
                );

        if (items != null) {
            return Math.max(
                    0,
                    items.length()
            );
        }

        return Math.max(
                0,
                fallback
        );
    }


    private ArrayList<MediaComment> parseItems(
            JSONObject root
    ) {
        ArrayList<MediaComment> result =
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
            MediaComment item =
                    MediaComment.fromJson(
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

    private long getRootId(
            MediaComment item
    ) {
        if (
                item == null
        ) {
            return 0L;
        }

        if (
                item.rootCommentId > 0
        ) {
            return item.rootCommentId;
        }

        if (
                item.parentCommentId <= 0
        ) {
            return item.id;
        }

        return item.id;
    }

    private long getRootIdFromThread(
            List<MediaComment> thread,
            MediaComment fallback
    ) {
        if (
                thread != null
        ) {
            for (
                    MediaComment item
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

        return getRootId(
                fallback
        );
    }

    private boolean containsId(
            List<MediaComment> list,
            long id
    ) {
        if (
                list == null
        ) {
            return false;
        }

        for (
                MediaComment item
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

    private String authorName(
            MediaComment item
    ) {
        if (
                item != null
                        && item.author != null
                        && item.author.name != null
                        && !item.author.name
                        .trim()
                        .isEmpty()
        ) {
            return item.author.name
                    .trim();
        }

        return "comment";
    }

    private void setComposerBusy(
            boolean busy
    ) {
        composerInput.setEnabled(
                !busy
                        && !StreamixSession
                        .isSelectedProfileKids(
                                activity
                        )
        );

        sendButton.setEnabled(
                !busy
                        && !StreamixSession
                        .isSelectedProfileKids(
                                activity
                        )
        );

        sendButton.setAlpha(
                busy
                        ? 0.45f
                        : 1f
        );
    }

    private void showState(
            String text,
            boolean visible
    ) {
        if (
                stateView == null
        ) {
            return;
        }

        stateView.setText(
                text != null
                        ? text
                        : ""
        );

        stateView.setVisibility(
                visible
                        ? View.VISIBLE
                        : View.GONE
        );
    }

    private void showEditorDialog(
            String title,
            String initial,
            String positive,
            final TextSubmitter submitter
    ) {
        final EditText input =
                new EditText(
                        activity
                );

        input.setTextColor(
                Color.WHITE
        );

        input.setHintTextColor(
                Color.parseColor(
                        "#77777D"
                )
        );

        input.setText(
                initial != null
                        ? initial
                        : ""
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

        input.setGravity(
                Gravity.TOP
        );

        int horizontal =
                dp(
                        18
                );

        input.setPadding(
                horizontal,
                dp(12),
                horizontal,
                dp(12)
        );

        AlertDialog dialog =
                new AlertDialog.Builder(
                        activity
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
                                positive,
                                null
                        )
                        .create();

        dialog.setOnShowListener(
                new DialogInterface.OnShowListener() {
                    @Override
                    public void onShow(
                            final DialogInterface dialogInterface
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

    private int dp(
            int value
    ) {
        return Math.round(
                value
                        * activity.getResources()
                        .getDisplayMetrics()
                        .density
        );
    }

    private interface TextSubmitter {
        void submit(String text);
    }
}
