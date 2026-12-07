/*
 * Copyright (C) 2026 Lokesh Sparrow
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package app.loki.extension;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.media.MediaRecorder;
import android.os.Build;
import android.provider.CallLog;
import android.telephony.PhoneStateListener;
import android.telephony.TelephonyManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Records Truecaller's calls. Nothing here touches Truecaller's obfuscated code: the call state comes from the
 * system's PHONE_STATE broadcast and a {@link PhoneStateListener}, which also work when Truecaller is updated.
 *
 * <p>Started from {@link MenuProvider} only when the manifest carries the call-recording flag, so the class is
 * inert in every other patched app. Android 10+ no longer gives third-party apps the call-audio source: the
 * recorder asks for it first anyway (some OEM ROMs allow it), then voice communication, then the microphone.
 * On most phones that means the recording captures the phone's microphone, so the other side is quiet unless the
 * call is on speaker. Root or a system install is the only way around that, and this patch cannot do it.
 */
@SuppressLint({"MissingPermission", "ForegroundServicePermission", "NotificationPermission"})
public final class CallRecorder {
    private static final String FLAG = "app.loki.menu.callrec";
    private static final String SWITCH = "call_recording";
    private static final String FOLDER = "call_recordings";

    static final int REQUEST_MIC = 7401;

    /** Quality first, compatibility last. Each one is tried after the previous one throws. */
    private static final int[] SOURCES = {
            MediaRecorder.AudioSource.VOICE_CALL,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.DEFAULT,
    };

    private static final Pattern FILE_NAME = Pattern.compile(
            "^(\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}-\\d{2})_(Incoming|Outgoing|Missed|Rejected|Blocked|Call)_(.*)$");

    /** Lengths read once per file, so the history screens do not open every recording again on each redraw. */
    private static final Map<String, Long> DURATIONS = new ConcurrentHashMap<>();

    private static volatile boolean checked;
    private static volatile boolean installed;

    private static MediaRecorder recorder;
    private static File temporary;

    private static boolean recording;
    private static boolean starting;
    private static long startedAt;
    private static boolean incomingCall;
    private static String callNumber;

    private static boolean pendingIncoming;
    private static String pendingNumber;
    private static String pendingOutgoing;

    private static PhoneStateListener listener;
    private static TelephonyManager telephony;

    private CallRecorder() {
    }

    // region Start-up

    /** Called once from MenuProvider, in every patched app. Does nothing unless this app has the recording flag. */
    public static void install(Context context) {
        if (checked || context == null) return;
        checked = true;
        try {
            Context app = context.getApplicationContext();
            if (app == null) app = context;
            if (!MenuInfo.on(app, FLAG)) return;
            installed = true;
            listen(app);
            LokiLog.debug("call recording: ready");
        } catch (Throwable error) {
            LokiLog.note("call recording: could not start: " + error);
        }
    }

    private static void listen(Context app) {
        try {
            telephony = (TelephonyManager) app.getSystemService(Context.TELEPHONY_SERVICE);
            if (telephony == null) {
                LokiLog.note("call recording: no telephony service");
                return;
            }
            listener = new PhoneStateListener() {
                @Override
                @SuppressWarnings("deprecation")
                public void onCallStateChanged(int state, String phoneNumber) {
                    onState(app, state, phoneNumber, null);
                }
            };
            telephony.listen(listener, PhoneStateListener.LISTEN_CALL_STATE);
        } catch (Throwable error) {
            LokiLog.note("call recording: cannot watch call state: " + error);
        }
    }

    // endregion

    // region The switch and permissions

    /** True while the user's switch is on. On by default, like the other Truecaller behaviours. */
    public static boolean enabled(Context context) {
        if (context == null) return true;
        try {
            return LokiSwitches.get(context, SWITCH);
        } catch (Throwable error) {
            return true;
        }
    }

    public static void setEnabled(Context context, boolean on) {
        if (context == null) return;
        LokiSwitches.set(context, SWITCH, on);
        if (!on) stop(context);
    }

    public static boolean hasPermission(Context context) {
        if (context == null || Build.VERSION.SDK_INT < 23) return context != null;
        try {
            return context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable error) {
            return false;
        }
    }

    public static void requestPermissions(Activity activity) {
        if (activity == null || Build.VERSION.SDK_INT < 23) return;
        try {
            List<String> wanted = new ArrayList<>();
            if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                wanted.add(Manifest.permission.RECORD_AUDIO);
            }
            if (Build.VERSION.SDK_INT >= 33
                    && activity.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    != PackageManager.PERMISSION_GRANTED) {
                wanted.add("android.permission.POST_NOTIFICATIONS");
            }
            if (!wanted.isEmpty()) {
                activity.requestPermissions(wanted.toArray(new String[0]), REQUEST_MIC);
            }
        } catch (Throwable error) {
            LokiLog.note("call recording: could not ask for the microphone: " + error);
        }
    }

    // endregion

    // region Call state

    /** The manifest receiver's entry point; the in-process listener calls {@link #onState} directly. */
    static synchronized void onOutgoing(Context context, String number) {
        if (context == null) return;
        Context app = application(context);
        if (!installed) install(app);
        if (!installed) return;
        if (!enabled(app)) return;
        pendingOutgoing = number;
    }

    @SuppressWarnings("deprecation")
    static synchronized void onState(Context context, int state, String phoneNumber, String outgoingNumber) {
        if (context == null) return;
        Context app = application(context);
        if (!installed) install(app);
        if (!installed) return;

        if (!enabled(app)) {
            if (recording || starting) stop(app);
            pendingIncoming = false;
            pendingNumber = null;
            pendingOutgoing = null;
            return;
        }

        switch (state) {
            case TelephonyManager.CALL_STATE_RINGING:
                pendingIncoming = true;
                pendingOutgoing = null;
                pendingNumber = phoneNumber != null && !phoneNumber.isEmpty() ? phoneNumber : null;
                break;
            case TelephonyManager.CALL_STATE_OFFHOOK:
                if (!recording && !starting) {
                    boolean incoming = pendingIncoming;
                    String number = pendingNumber;
                    if (outgoingNumber != null && !outgoingNumber.isEmpty()) {
                        incoming = false;
                        number = outgoingNumber;
                    } else if (pendingOutgoing != null && !pendingOutgoing.isEmpty()) {
                        incoming = false;
                        number = pendingOutgoing;
                    }
                    pendingIncoming = false;
                    pendingNumber = null;
                    pendingOutgoing = null;
                    start(app, incoming, number);
                } else {
                    pendingIncoming = false;
                    pendingNumber = null;
                    pendingOutgoing = null;
                }
                break;
            case TelephonyManager.CALL_STATE_IDLE:
                pendingIncoming = false;
                pendingNumber = null;
                pendingOutgoing = null;
                if (recording || starting) stop(app);
                break;
            default:
                break;
        }
    }

    // endregion

    // region Recording

    private static synchronized void start(Context app, boolean incoming, String number) {
        if (!enabled(app)) return;
        if (!hasPermission(app)) {
            LokiLog.note("call recording: microphone permission is not granted");
            return;
        }
        // A service that never reached begin() must not block the next call for ever.
        if (starting && System.currentTimeMillis() - startedAt > 8000) starting = false;
        if (recording || starting) return;

        startedAt = System.currentTimeMillis();
        incomingCall = incoming;
        callNumber = number;
        temporary = new File(folder(app), "rec_" + startedAt + ".m4a");
        starting = true;

        try {
            Intent intent = new Intent(app, CallRecorderService.class)
                    .setAction(CallRecorderService.ACTION_START);
            if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(intent);
            else app.startService(intent);
        } catch (Throwable error) {
            LokiLog.note("call recording: foreground service could not start: " + error);
            begin(app);
        }
    }

    /** Opens the stream. Called by the service when it is allowed to run, or directly when it is not. */
    static synchronized void begin(Context context) {
        if (recorder != null) {
            starting = false;
            return;
        }
        Context app = application(context);
        if (app == null) {
            starting = false;
            return;
        }
        if (!hasPermission(app)) {
            starting = false;
            LokiLog.note("call recording: microphone permission is not granted");
            return;
        }
        if (startedAt == 0) startedAt = System.currentTimeMillis();
        if (temporary == null) temporary = new File(folder(app), "rec_" + startedAt + ".m4a");

        for (int candidate : SOURCES) {
            MediaRecorder next = null;
            try {
                next = new MediaRecorder();
                next.setAudioSource(candidate);
                next.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                next.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                next.setOutputFile(temporary.getAbsolutePath());
                next.prepare();
                next.start();
                recorder = next;
                recording = true;
                starting = false;
                LokiLog.debug("call recording: started with source " + candidate);
                return;
            } catch (Throwable error) {
                if (next != null) {
                    try {
                        next.release();
                    } catch (Throwable ignored) {
                        // Nothing left to release.
                    }
                }
            }
        }

        recording = false;
        starting = false;
        temporary.delete();
        temporary = null;
        LokiLog.note("call recording: no audio source could start");
    }

    /** Stops the stream, removes the notification and saves the file. Safe to call more than once. */
    static synchronized void finish(Context context) {
        starting = false;
        MediaRecorder current = recorder;
        if (current == null) return;
        recorder = null;
        recording = false;

        try {
            current.stop();
        } catch (Throwable error) {
            LokiLog.debug("call recording: stop failed: " + error);
        }
        try {
            current.release();
        } catch (Throwable ignored) {
            // Already released by stop().
        }

        final File file = temporary;
        temporary = null;
        final long started = startedAt;
        final boolean incoming = incomingCall;
        final String number = callNumber;
        incomingCall = false;
        callNumber = null;

        if (file == null) return;
        if (!file.isFile() || file.length() < 2048) {
            file.delete();
            return;
        }
        final Context app = application(context);
        if (app == null) return;
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                save(app, file, started, incoming, number);
            }
        }, "loki-call-recording");
        thread.start();
    }

    static synchronized void stop(Context context) {
        Context app = application(context);
        if (app == null) return;
        finish(app);
        try {
            app.stopService(new Intent(app, CallRecorderService.class));
        } catch (Throwable ignored) {
            // Not running.
        }
    }

    public static boolean isRecording() {
        return recorder != null;
    }

    // endregion

    // region Naming and the history

    /**
     * Waits for the call log entry the system writes when the call ends, then names the file after the caller,
     * the direction and the time. The entry also gives the contact name, which the phone-state broadcast does not.
     */
    private static void save(Context app, File file, long start, boolean incoming, String fallback) {
        String number = fallback;
        String name = null;
        long duration = 0;
        int type = incoming ? CallLog.Calls.INCOMING_TYPE : CallLog.Calls.OUTGOING_TYPE;

        // The system writes the call-log row when the call ends, sometimes a moment after the last state change.
        Logged logged = null;
        if (canReadCallLog(app)) {
            for (int attempt = 0; attempt < 4 && logged == null; attempt++) {
                if (attempt > 0) {
                    try {
                        Thread.sleep(700);
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                logged = readCall(app, start);
            }
        }
        if (logged != null) {
            if (logged.number != null && !logged.number.isEmpty()) number = logged.number;
            if (logged.name != null && !logged.name.isEmpty()) name = logged.name;
            type = logged.type;
            duration = logged.duration;
        }

        String who = name != null && !name.trim().isEmpty() ? name : number;
        if (who == null || who.trim().isEmpty()) who = "Unknown number";
        String base = stamp(start) + "_" + label(type, incoming) + "_" + clean(who);
        File target = unique(new File(file.getParentFile(), base + ".m4a"));
        if (!move(file, target)) return;
        // Read the length now, off the UI thread, so the history lists open without touching every file.
        duration(target);
        LokiLog.debug("call recording: saved " + target.getName() + " (" + (target.length() / 1024) + " KB, "
                + duration + "s)");
    }

    private static boolean canReadCallLog(Context app) {
        if (Build.VERSION.SDK_INT < 23) return true;
        try {
            return app.checkSelfPermission(Manifest.permission.READ_CALL_LOG)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable error) {
            return false;
        }
    }

    /** The call-log row for the call that just ended, or null while the system has not written it yet. */
    private static Logged readCall(Context app, long start) {
        try {
            String[] projection = {
                    CallLog.Calls.NUMBER,
                    CallLog.Calls.CACHED_NAME,
                    CallLog.Calls.TYPE,
                    CallLog.Calls.DATE,
                    CallLog.Calls.DURATION,
            };
            // A ring can start a while before the call is answered, so look a minute back; the upper bound keeps
            // a name lookup from mistaking a newer call for this one.
            String selection = CallLog.Calls.DATE + ">=? AND " + CallLog.Calls.DATE + "<=?";
            String[] arguments = {
                    String.valueOf(start - 60_000),
                    String.valueOf(start + 120_000),
            };
            Cursor cursor = app.getContentResolver().query(
                    CallLog.Calls.CONTENT_URI, projection, selection, arguments, CallLog.Calls.DATE + " DESC");
            if (cursor != null) {
                try {
                    if (cursor.moveToFirst()) {
                        Logged logged = new Logged();
                        logged.number = cursor.getString(0);
                        logged.name = cursor.getString(1);
                        logged.type = cursor.getInt(2);
                        logged.duration = cursor.getLong(4);
                        return logged;
                    }
                } finally {
                    cursor.close();
                }
            }
        } catch (Throwable error) {
            LokiLog.debug("call recording: call log not readable: " + error);
        }
        return null;
    }

    private static final class Logged {
        String number;
        String name;
        int type;
        long duration;
    }

    private static String label(int type, boolean incoming) {
        if (type == CallLog.Calls.INCOMING_TYPE) return "Incoming";
        if (type == CallLog.Calls.OUTGOING_TYPE) return "Outgoing";
        if (type == CallLog.Calls.MISSED_TYPE) return "Missed";
        if (type == CallLog.Calls.REJECTED_TYPE) return "Rejected";
        if (type == CallLog.Calls.BLOCKED_TYPE) return "Blocked";
        return incoming ? "Incoming" : "Outgoing";
    }

    private static File unique(File file) {
        if (!file.exists()) return file;
        String name = file.getName();
        String base = name.endsWith(".m4a") ? name.substring(0, name.length() - 4) : name;
        File parent = file.getParentFile();
        for (int index = 2; ; index++) {
            File next = new File(parent, base + " (" + index + ").m4a");
            if (!next.exists()) return next;
        }
    }

    private static String clean(String value) {
        String text = value == null ? "" : value.trim();
        text = text.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").replaceAll("\\s+", " ").trim();
        if (text.isEmpty()) text = "Unknown";
        if (text.length() > 48) text = text.substring(0, 48).trim();
        return text;
    }

    private static String stamp(long millis) {
        return new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(new Date(millis));
    }

    private static boolean move(File from, File to) {
        if (from.renameTo(to)) return true;
        try (InputStream in = new FileInputStream(from);
             OutputStream out = new FileOutputStream(to)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            out.flush();
            from.delete();
            return true;
        } catch (Throwable error) {
            to.delete();
            LokiLog.note("call recording: could not save the file: " + error);
            return false;
        }
    }

    /** The finished recordings, newest first. Temporary files from an interrupted call are left out. */
    public static List<File> recordings(Context context) {
        List<File> files = new ArrayList<>();
        if (context == null) return files;
        try {
            File[] listed = folder(context).listFiles();
            if (listed != null) {
                for (File file : listed) {
                    String name = file.getName();
                    if (file.isFile() && name.endsWith(".m4a") && !name.startsWith("rec_")) files.add(file);
                }
            }
        } catch (Throwable error) {
            LokiLog.debug("call recording: could not list the folder: " + error);
        }
        Collections.sort(files, new Comparator<File>() {
            @Override
            public int compare(File left, File right) {
                return Long.compare(right.lastModified(), left.lastModified());
            }
        });
        return files;
    }

    /** One saved call: the caller's name, and the line the history lists show under it. */
    public static final class Recording {
        public final File file;
        public final String title;
        public final String subtitle;

        Recording(File file, String title, String subtitle) {
            this.file = file;
            this.title = title;
            this.subtitle = subtitle;
        }
    }

    /** Every finished recording, newest first, with its caller, time and length read from the file. */
    public static List<Recording> history(Context context) {
        List<Recording> items = new ArrayList<>();
        for (File file : recordings(context)) items.add(describe(file));
        return items;
    }

    /** The name, time and length one file shows in the history: Incoming · 7 Dec 2026, 22:00 · 1:23 · 890 KB. */
    public static Recording describe(File file) {
        String name = file.getName();
        String base = name.endsWith(".m4a") ? name.substring(0, name.length() - 4) : name;
        String title = base;
        String direction = "Call";
        long date = file.lastModified();

        Matcher matcher = FILE_NAME.matcher(base);
        if (matcher.matches()) {
            direction = matcher.group(2);
            String who = matcher.group(3).replace('_', ' ').trim();
            title = who.isEmpty() ? "Unknown number" : who;
            try {
                Date parsed = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).parse(matcher.group(1));
                if (parsed != null) date = parsed.getTime();
            } catch (Throwable ignored) {
                // The file's own timestamp then.
            }
        }

        String when = new SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()).format(new Date(date));
        long length = duration(file);
        StringBuilder subtitle = new StringBuilder(direction).append(" \u00b7 ").append(when);
        if (length > 0) subtitle.append(" \u00b7 ").append(clock(length));
        subtitle.append(" \u00b7 ").append(size(file.length()));
        return new Recording(file, title, subtitle.toString());
    }

    /** The file's length in milliseconds, cached: 0 while it is unreadable or still being written. */
    public static long duration(File file) {
        if (file == null) return 0;
        String key = file.getAbsolutePath() + ":" + file.length() + ":" + file.lastModified();
        Long known = DURATIONS.get(key);
        if (known != null) return known;
        long length = readDuration(file);
        DURATIONS.put(key, length);
        return length;
    }

    private static long readDuration(File file) {
        MediaMetadataRetriever retriever = null;
        try {
            retriever = new MediaMetadataRetriever();
            retriever.setDataSource(file.getAbsolutePath());
            String value = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            return value == null ? 0 : Long.parseLong(value);
        } catch (Throwable error) {
            return 0;
        } finally {
            if (retriever != null) {
                try {
                    retriever.release();
                } catch (Throwable ignored) {
                    // Already released.
                }
            }
        }
    }

    public static String clock(long millis) {
        long total = millis / 1000;
        long hours = total / 3600;
        long minutes = (total % 3600) / 60;
        long seconds = total % 60;
        if (hours > 0) {
            return String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.ROOT, "%d:%02d", minutes, seconds);
    }

    /** "3 recordings · 12.4 MB", for the Calls page. */
    public static String summary(Context context) {
        List<File> files = recordings(context);
        if (files.isEmpty()) return "No recordings yet";
        long bytes = 0;
        for (File file : files) bytes += file.length();
        return files.size() + (files.size() == 1 ? " recording" : " recordings") + " \u00b7 " + size(bytes);
    }

    public static String size(long bytes) {
        if (bytes >= 1024L * 1024L) {
            return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
        }
        if (bytes >= 1024L) return String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0);
        return bytes + " B";
    }

    public static void showRecordings(Context context) {
        if (context == null) return;
        try {
            Intent intent = new Intent(context, CallRecordingsActivity.class);
            if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Throwable error) {
            LokiLog.note("call recording: could not open the recordings: " + error);
        }
    }

    private static File folder(Context context) {
        File folder = new File(context.getFilesDir(), FOLDER);
        if (!folder.exists()) folder.mkdirs();
        return folder;
    }

    private static Context application(Context context) {
        if (context == null) return LokiLog.application();
        Context app = context.getApplicationContext();
        return app == null ? context : app;
    }

    // endregion
}
