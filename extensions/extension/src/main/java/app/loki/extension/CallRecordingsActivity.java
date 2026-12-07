/*
 * Copyright (C) 2026 Lokesh Sparrow
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package app.loki.extension;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The recording history: one row per call, tap to play, long press to share, open with another app or delete. Built
 * in code because an extension cannot ship layout resources. Opened from Loki Patches › Calls.
 */
public final class CallRecordingsActivity extends Activity {
    static final String EXTRA_FILTER = "filter";

    private ListView list;
    private TextView status;
    private TextView empty;
    private LinearLayout permission;
    private Button showAll;
    private RecordingAdapter adapter;

    private MediaPlayer player;
    private Uri playing;
    private String filter;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        filter = getIntent().getStringExtra(EXTRA_FILTER);
        if (filter != null && filter.trim().isEmpty()) filter = null;
        setTitle(filter == null ? "Call recordings" : "Call recordings \u00b7 " + filter);

        int pad = dp(16);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, 0);

        status = new TextView(this);
        status.setTextSize(14);
        status.setTextColor(themeColor(android.R.attr.textColorPrimary));
        status.setPadding(0, 0, 0, dp(4));
        root.addView(status);

        TextView where = new TextView(this);
        where.setText("Files: " + CallRecorder.location() + ". Long press a recording to share it or open it "
                + "in another app.");
        where.setTextSize(12);
        where.setTextColor(themeColor(android.R.attr.textColorSecondary));
        where.setPadding(0, 0, 0, dp(12));
        root.addView(where);

        showAll = new Button(this);
        showAll.setText("Show all recordings");
        showAll.setOnClickListener(view -> {
            filter = null;
            setTitle("Call recordings");
            showAll.setVisibility(View.GONE);
            refresh();
        });
        showAll.setVisibility(filter == null ? View.GONE : View.VISIBLE);
        root.addView(showAll);

        permission = new LinearLayout(this);
        permission.setOrientation(LinearLayout.VERTICAL);
        permission.setPadding(0, 0, 0, dp(12));
        Button allow = new Button(this);
        allow.setText("Allow microphone access");
        allow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                CallRecorder.requestPermissions(CallRecordingsActivity.this);
            }
        });
        permission.addView(allow);
        permission.setVisibility(View.GONE);
        root.addView(permission);

        list = new ListView(this);
        adapter = new RecordingAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> play(adapter.items.get(position)));
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            showActions(adapter.items.get(position));
            return true;
        });
        root.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        empty = new TextView(this);
        empty.setText("No recordings yet.\n\nWhile \"Record calls\" is on, incoming and outgoing calls are saved "
                + "to Music/Loki Call Recordings automatically.");
        empty.setGravity(Gravity.CENTER);
        empty.setTextColor(themeColor(android.R.attr.textColorSecondary));
        empty.setPadding(pad, dp(48), pad, pad);
        empty.setVisibility(View.GONE);
        root.addView(empty, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // A call ending while this screen is open leaves the new file for the next focus.
        if (hasFocus) refresh();
    }

    @Override
    protected void onPause() {
        stopPlayback();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopPlayback();
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == CallRecorder.REQUEST_MIC) refresh();
    }

    private void refresh() {
        if (isFinishing()) return;
        final Context context = this;
        final String query = filter;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<CallRecorder.Recording> items = new ArrayList<>();
                for (CallRecorder.Recording recording : CallRecorder.history(context)) {
                    if (matches(recording, query)) items.add(recording);
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        adapter.setItems(items);
                        boolean hasFiles = !items.isEmpty();
                        list.setVisibility(hasFiles ? View.VISIBLE : View.GONE);
                        empty.setVisibility(hasFiles ? View.GONE : View.VISIBLE);
                        empty.setText(query == null
                                ? "No recordings yet.\n\nWhile \"Record calls\" is on, incoming and outgoing calls are "
                                        + "saved to Music/Loki Call Recordings automatically."
                                : "No recordings for " + query + " yet.");
                        permission.setVisibility(CallRecorder.hasPermission(CallRecordingsActivity.this)
                                ? View.GONE : View.VISIBLE);
                        showAll.setVisibility(query == null ? View.GONE : View.VISIBLE);
                        status.setText(statusText(items.size(), totalSize(items)));
                    }
                });
            }
        }, "loki-recordings").start();
    }

    /** A recording belongs to a contact when its caller or its line (direction, time, length) names that contact. */
    private static boolean matches(CallRecorder.Recording recording, String query) {
        if (query == null) return true;
        String needle = query.trim().toLowerCase(Locale.getDefault());
        if (needle.isEmpty()) return true;
        String line = (recording.title + " " + recording.subtitle).toLowerCase(Locale.getDefault());
        if (line.contains(needle)) return true;
        String digits = needle.replaceAll("\\D+", "");
        return !digits.isEmpty() && line.replaceAll("\\D+", "").contains(digits);
    }

    private String statusText(int count, long bytes) {
        if (!CallRecorder.hasPermission(this)) {
            return "Microphone access is needed before calls can be recorded. Allow it below.";
        }
        if (!CallRecorder.enabled(this)) {
            return "Record calls is off. Turn it on in Loki Patches \u203a Calls.";
        }
        String total = CallRecorder.size(bytes);
        if (CallRecorder.isRecording()) return "Recording now. " + count + " saved \u00b7 " + total;
        return count + (count == 1 ? " recording" : " recordings") + " \u00b7 " + total;
    }

    private static long totalSize(List<CallRecorder.Recording> items) {
        long bytes = 0;
        for (CallRecorder.Recording recording : items) bytes += recording.size;
        return bytes;
    }

    private void play(CallRecorder.Recording recording) {
        if (playing != null && playing.equals(recording.uri)) {
            stopPlayback();
            refresh();
            return;
        }
        stopPlayback();
        MediaPlayer next = new MediaPlayer();
        try {
            next.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            next.setDataSource(this, recording.uri);
            next.setOnCompletionListener(mp -> {
                stopPlayback();
                refresh();
            });
            next.setOnErrorListener((mp, what, extra) -> {
                LokiLog.note("call recording: player error " + what);
                stopPlayback();
                refresh();
                return true;
            });
            next.prepare();
            next.start();
            player = next;
            playing = recording.uri;
            adapter.setPlaying(recording.uri);
            status.setText("Playing " + recording.title);
        } catch (Throwable error) {
            try {
                next.release();
            } catch (Throwable ignored) {
                // Nothing to release.
            }
            LokiLog.note("call recording: could not play the file: " + error);
            Toast.makeText(this, "Could not play this recording: " + error.getMessage(), Toast.LENGTH_LONG).show();
            refresh();
        }
    }

    private void stopPlayback() {
        if (player != null) {
            try {
                player.stop();
            } catch (Throwable ignored) {
                // Already stopped.
            }
            try {
                player.release();
            } catch (Throwable ignored) {
                // Already released.
            }
        }
        player = null;
        playing = null;
        if (adapter != null) adapter.setPlaying(null);
    }

    private void showActions(final CallRecorder.Recording recording) {
        String[] actions = {"Play", "Open with another app", "Share", "Delete"};
        new AlertDialog.Builder(this)
                .setTitle(recording.title)
                .setItems(actions, (dialog, which) -> {
                    if (which == 0) {
                        play(recording);
                    } else if (which == 1) {
                        openOutside(CallRecorder.viewIntent(recording));
                    } else if (which == 2) {
                        openOutside(CallRecorder.shareIntent(recording));
                    } else {
                        confirmDelete(recording);
                    }
                })
                .show();
    }

    private void openOutside(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException error) {
            LokiLog.note("call recording: no app can open or share the audio: " + error);
            Toast.makeText(this, "No app on this phone can open this recording.", Toast.LENGTH_LONG).show();
        } catch (Throwable error) {
            LokiLog.note("call recording: could not open the audio: " + error);
            Toast.makeText(this, "Could not open this recording: " + error.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void confirmDelete(final CallRecorder.Recording recording) {
        new AlertDialog.Builder(this)
                .setTitle("Delete recording?")
                .setMessage(recording.title)
                .setPositiveButton("Delete", (dialog, which) -> {
                    if (playing != null && playing.equals(recording.uri)) stopPlayback();
                    if (!CallRecorder.delete(this, recording)) {
                        LokiLog.note("call recording: could not delete " + recording.title);
                    }
                    refresh();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /** A theme colour, because a TextView built in code does not always pick the dark theme's text colour. */
    private int themeColor(int attribute) {
        TypedValue value = new TypedValue();
        if (getTheme().resolveAttribute(attribute, value, true)) {
            return value.resourceId != 0 ? getColor(value.resourceId) : value.data;
        }
        return 0xFF000000;
    }

    private final class RecordingAdapter extends BaseAdapter {
        final List<CallRecorder.Recording> items = new ArrayList<>();
        private Uri nowPlaying;

        void setItems(List<CallRecorder.Recording> next) {
            items.clear();
            items.addAll(next);
            notifyDataSetChanged();
        }

        void setPlaying(Uri uri) {
            nowPlaying = uri;
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public CallRecorder.Recording getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convert, ViewGroup parent) {
            View row = convert;
            if (row == null) {
                row = LayoutInflater.from(CallRecordingsActivity.this)
                        .inflate(android.R.layout.simple_list_item_2, parent, false);
            }
            CallRecorder.Recording recording = items.get(position);
            TextView title = row.findViewById(android.R.id.text1);
            TextView subtitle = row.findViewById(android.R.id.text2);
            boolean current = nowPlaying != null && nowPlaying.equals(recording.uri);
            title.setText(current ? "\u25B6 " + recording.title : recording.title);
            subtitle.setText(recording.subtitle);
            return row;
        }
    }
}
