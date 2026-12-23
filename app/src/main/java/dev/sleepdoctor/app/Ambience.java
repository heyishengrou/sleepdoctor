package dev.sleepdoctor.app;

import android.app.*;
import android.content.*;
import android.media.*;
import android.os.*;
import android.widget.Toast;

/** User-initiated local playback. A focus loss or a disconnected headset ends playback. */
public final class Ambience extends Service {
    static boolean playing;
    static int sound;
    static long until;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private AudioFocusRequest focus;
    private boolean registered;
    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { stopSelf(); }
    };

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent == null || "stop".equals(intent.getAction()) || NightService.running) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (playing) return START_NOT_STICKY;
        int minutes = intent.getIntExtra("minutes",15);
        if (minutes != 15 && minutes != 30 && minutes != 60) minutes = 15;
        boolean waves = intent.getBooleanExtra("waves",true);
        sound = waves ? R.string.waves : R.string.rain;
        try {
            String channel = "ambience";
            getSystemService(NotificationManager.class).createNotificationChannel(
                    new NotificationChannel(channel,getString(R.string.relax),NotificationManager.IMPORTANCE_LOW));
            PendingIntent open = PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),
                    PendingIntent.FLAG_IMMUTABLE);
            PendingIntent stop = PendingIntent.getService(this,2,new Intent(this,Ambience.class)
                    .setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
            startForeground(2,new Notification.Builder(this,channel).setSmallIcon(R.drawable.moon)
                    .setContentTitle(getString(sound)).setContentText(getString(R.string.auto_end,minutes))
                    .setContentIntent(open).setOngoing(true)
                    .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,
                            getString(R.string.stop_music),stop).build()).build());
            AudioAttributes attrs = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
            AudioManager manager = getSystemService(AudioManager.class);
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener(change -> { if (change < 0) stopSelf(); }).build();
            if (manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
                throw new IllegalStateException("Audio focus denied");
            IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisy,filter,RECEIVER_NOT_EXPORTED);
            else registerReceiver(noisy,filter);
            registered = true;
            player = MediaPlayer.create(this,waves ? R.raw.waves : R.raw.rain,attrs,AudioManager.AUDIO_SESSION_ID_GENERATE);
            if (player == null) throw new IllegalStateException("Audio unavailable");
            player.setOnErrorListener((p,a,b)->{stopSelf();return true;});
            player.setLooping(true);
            player.start();
            playing = true;
            until = SystemClock.elapsedRealtime()+minutes*60000L;
            main.postDelayed(this::fade,minutes*60000L-10000);
        } catch (RuntimeException e) {
            Toast.makeText(this,R.string.music_error,Toast.LENGTH_SHORT).show();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void fade() {
        float remaining = (until-SystemClock.elapsedRealtime())/10000f;
        if (remaining <= 0) { stopSelf(); return; }
        player.setVolume(remaining,remaining);
        main.postDelayed(this::fade,250);
    }

    @Override public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (registered) unregisterReceiver(noisy);
        if (player != null) player.release();
        if (focus != null) getSystemService(AudioManager.class).abandonAudioFocusRequest(focus);
        playing = false;
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
