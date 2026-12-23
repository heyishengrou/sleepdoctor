package dev.sleepdoctor.app;

import android.annotation.SuppressLint;
import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.os.*;

import dev.sleepdoctor.core.SoundMeter;
import dev.sleepdoctor.core.NightAudio;

/** A new user decision is required for each session that retains audio. */
public final class NightService extends Service {
    private static final String CHANNEL = "night";
    private static final String STOP = "dev.sleepdoctor.app.STOP";
    private static final int RATE = 16000;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    // UI and service lifecycle callbacks are on the main thread. Only scalar snapshots
    // cross the capture thread boundary. No Activity or waveform is retained here.
    static boolean running;
    static boolean stopping;
    static boolean failed;
    static volatile long started;
    static volatile int zeroRun;
    private volatile boolean cancelled;
    private volatile AudioRecord recorder;
    private SoundModel analysis;
    private NightAudio journal;
    private PowerMonitor monitor;
    private long samples;
    private boolean keepClips, clipError;
    static volatile long completed;
    static volatile boolean storageError;

    static SharedPreferences store(Context context) {
        return context.getSharedPreferences("night", MODE_PRIVATE);
    }

    static void recover(Context context) {
        SharedPreferences prefs = store(context);
        if (!running && prefs.contains("wall")) {
            try { NightBook.get(context).recover(prefs); }
            catch (android.database.SQLException error) { storageError=true; }
        }
    }

    static void requestStop(Context context) {
        context.startService(new Intent(context, NightService.class).setAction(STOP));
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent == null || STOP.equals(intent.getAction()) || Ambience.playing) {
            if (Ambience.playing) failed = true;
            if (running) {
                stopping = true;
                cancelCapture();
            } else {
                stopSelf();
            }
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;
        keepClips=intent.getBooleanExtra("clips",false);
        storageError=clipError=false;
        samples=0;
        running = true;
        cancelled = stopping = failed = false;
        started = 0;
        zeroRun = 0;
        try {
            Notification notification = notification();
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(1, notification);
            }
            new Thread(this::capture, "night-meter").start();
        } catch (RuntimeException error) {
            finishSession(true);
        }
        return START_NOT_STICKY;
    }

    private Notification notification() {
        NotificationChannel channel = new NotificationChannel(CHANNEL, getString(R.string.channel),
                NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, NightService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL);
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return builder
                .setContentTitle(getString(R.string.recording))
                .setContentText(keepClips ? "仅在本机保存识别到的短片段" : "仅在本机分析，不保存录音")
                .setSmallIcon(R.drawable.moon).setOngoing(true).setContentIntent(open)
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null,
                        getString(R.string.stop), stop).build()).build();
    }

    @SuppressLint("MissingPermission") // The visible Activity requests permission; revocation is handled below.
    private void capture() {
        SoundMeter meter = new SoundMeter(RATE);
        long wall = 0;
        boolean error = false;
        try {
            analysis = ModelProvider.open(this);
            if (cancelled) return;
            if (PowerMonitor.enabled(this)) {
                try { monitor=new PowerMonitor(this); }
                catch (RuntimeException ignored) { monitor=null; }
            }
            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            if (min <= 0) throw new IllegalStateException("Unsupported sample rate");
            recorder = new AudioRecord(MediaRecorder.AudioSource.MIC, RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, RATE));
            recorder.startRecording();
            if (recorder.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                throw new IllegalStateException("Recording unavailable");
            }
            wall = System.currentTimeMillis();
            final long session=wall;
            journal=new NightAudio(keepClips ? (offset,mask,pcm) -> {
                if (clipError) return;
                try { NightBook.get(this).clip(session,offset,mask,pcm); }
                catch (android.database.SQLException failure) { clipError=true; }
            } : null);
            analysis.observe(journal);
            started = SystemClock.elapsedRealtime();
            save(meter, wall, 0, true, false);
            long checkpoint = started;
            short[] buffer = new short[RATE / 4];
            while (!cancelled) {
                int count = recorder.read(buffer, 0, buffer.length, AudioRecord.READ_BLOCKING);
                if (count <= 0) throw new IllegalStateException("Capture stopped");
                samples+=count;
                long zero = meter.zeroSeconds();
                long measured = meter.measuredSeconds();
                meter.accept(buffer, count);
                analysis.accept(buffer, count);
                if (meter.zeroSeconds() > zero) zeroRun++;
                if (meter.measuredSeconds() > measured) zeroRun = 0;
                long now = SystemClock.elapsedRealtime();
                if (now - checkpoint >= 30000) {
                    save(meter, wall, now-started, true, false);
                    checkpoint = now;
                }
            }
        } catch (RuntimeException ex) {
            error = !cancelled;
        } finally {
            AudioRecord current = recorder;
            recorder = null;
            if (current != null) current.release();
            if (wall != 0 && journal!=null) {
                long duration=SystemClock.elapsedRealtime()-started;
                journal.finish();
                save(meter, wall, duration, false, error);
                if (!storageError) completed=wall;
            }
            if (monitor!=null) { monitor.close();monitor=null; }
            if (analysis != null) analysis.close();
            boolean startupFailure = error && wall == 0;
            MAIN.post(() -> finishSession(startupFailure));
        }
    }

    private void save(SoundMeter meter, long wall, long duration, boolean active, boolean interrupted) {
        SharedPreferences.Editor edit = store(this).edit().clear();
        analysis.save(edit);
        edit.putBoolean("active", active).putBoolean("interrupted", interrupted)
                .putLong("wall", wall).putLong("duration",duration)
                .putLong("measured", meter.measuredSeconds()).putLong("zero", meter.zeroSeconds())
                .putFloat("peak", (float) meter.peakRmsDbfs().orElse(Double.NaN)).apply();
        try {
            NightBook db=NightBook.get(this);
            db.save(store(this),journal.timeline(),keepClips,clipError);
            if (monitor!=null) monitor.checkpoint(db,wall,store(this),samples,!active);
            if (!active) store(this).edit().clear().apply();
        } catch (android.database.SQLException failure) {
            storageError=true;
            cancelled=true;
        }
    }

    private void finishSession(boolean startupFailure) {
        failed = startupFailure;
        running = stopping = false;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void cancelCapture() {
        cancelled = true;
        // Unblock a read even if a device stops delivering audio frames.
        AudioRecord current = recorder;
        if (current != null) {
            try {
                current.stop();
            } catch (IllegalStateException ignored) {
                // Already released by the capture thread.
            }
        }
    }

    @Override public void onDestroy() {
        cancelCapture();
        super.onDestroy();
    }
}
