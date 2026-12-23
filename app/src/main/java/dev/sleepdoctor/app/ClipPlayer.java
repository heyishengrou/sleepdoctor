package dev.sleepdoctor.app;

import android.app.*;
import android.media.*;
import android.os.*;
import android.widget.*;
import java.util.Locale;

/** One in-memory PCM player. Never writes a temporary audio file. */
final class ClipPlayer {
    private final Activity context;
    private final Handler main=new Handler(Looper.getMainLooper());
    private AudioTrack track;
    private AlertDialog dialog;
    private SeekBar seek;
    private TextView clock;
    private Button toggle;
    private final Runnable ticker=new Runnable() {
        @Override public void run() {
            if(track==null)return;
            int pos=track.getPlaybackHeadPosition();
            boolean done=pos>=seek.getMax()-1;
            if(done) {track.pause();toggle.setText("重播");}
            if(!seek.isPressed())seek.setProgress(Math.min(pos,seek.getMax()));
            clock.setText(String.format(Locale.CHINA,"%.1f 秒  /  %.1f 秒",pos/16000f,seek.getMax()/16000f));
            if(!done)main.postDelayed(this,120);
        }
    };
    ClipPlayer(Activity c){context=c;}
    void seekTo(int sample) {
        if(track==null)return;
        boolean resume=track.getPlayState()==AudioTrack.PLAYSTATE_PLAYING;
        track.pause();
        track.setPlaybackHeadPosition(Math.max(0,Math.min(sample,seek.getMax()-1)));
        if(resume)track.play();
        tick();
    }
    void play(String name,byte[] audio) {
        close();
        if(audio==null || audio.length==0)return;
        try {
            track=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(new AudioFormat.Builder().setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(16000).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(audio.length).build();
            if(track.write(audio,0,audio.length)!=audio.length) throw new IllegalStateException();
            LinearLayout panel=new LinearLayout(context);
            panel.setOrientation(LinearLayout.VERTICAL);
            int pad=(int)(22*context.getResources().getDisplayMetrics().density);
            panel.setPadding(pad,pad,pad,0);
            clock=new TextView(context);panel.addView(clock);
            seek=new SeekBar(context);seek.setMax(audio.length/2);panel.addView(seek);
            seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                boolean resume;
                public void onProgressChanged(SeekBar v,int i,boolean user) {}
                public void onStartTrackingTouch(SeekBar v) {
                    resume=track.getPlayState()==AudioTrack.PLAYSTATE_PLAYING;
                    track.pause();
                }
                public void onStopTrackingTouch(SeekBar v) {
                    seekTo(v.getProgress());
                    if(resume)track.play();
                    toggle.setText(resume?"暂停":"继续播放");
                    tick();
                }
            });
            dialog=new AlertDialog.Builder(context).setTitle(name).setView(panel)
                    .setPositiveButton("关闭",null).setNeutralButton("暂停",null).create();
            dialog.setOnDismissListener(d -> {if(d==dialog)close();});
            dialog.show();
            toggle=dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            toggle.setOnClickListener(v-> {
                if(track.getPlayState()==AudioTrack.PLAYSTATE_PLAYING) {
                    track.pause();toggle.setText("继续播放");
                } else {
                    if(track.getPlaybackHeadPosition()>=seek.getMax()-1) track.setPlaybackHeadPosition(0);
                    track.play();toggle.setText("暂停");tick();
                }
            });
            track.play();tick();
        } catch(RuntimeException e) {
            close();
            Toast.makeText(context,"无法播放，请检查音频设备",Toast.LENGTH_SHORT).show();
        }
    }
    private void tick(){main.removeCallbacks(ticker);ticker.run();}
    void close() {
        main.removeCallbacks(ticker);
        if(dialog!=null) {AlertDialog d=dialog;dialog=null;d.dismiss();}
        if(track!=null){track.release();track=null;}
    }
}
