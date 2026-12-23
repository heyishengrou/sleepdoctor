package dev.sleepdoctor.app;

import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.os.Debug;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import dev.sleepdoctor.core.NightAudio;
import java.time.LocalDate;

/** Paired replay through the same model and summary writer used by NightService. */
public final class AudioComparison extends Instrumentation {
    private boolean reverse;
    @Override public void onCreate(Bundle args) {
        reverse = args != null && "BA".equals(args.getString("order"));
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        SharedPreferences prefs = getTargetContext().getSharedPreferences("pairedReplay",0);
        try (BufferedReader names = new BufferedReader(new InputStreamReader(
                getContext().getAssets().open("ab/cases.txt"), StandardCharsets.US_ASCII))) {
            int count = 0;
            for (String id; (id = names.readLine()) != null;) {
                short[] samples = load(id);
                compare(id,samples,prefs);
                count++;
                if ("talk".equals(id) || "oldman".equals(id)) {
                    // Sensitivity stress case. Peak is reduced to -60 dBFS for both engines.
                    int max = 1;
                    for (short s : samples) max = Math.max(max,Math.abs((int)s));
                    for (int i=0;i<samples.length;i++) samples[i]=(short)Math.round(samples[i]*32f/max);
                    compare(id+"_low",samples,prefs);
                    count++;
                }
            }
            if (count != 17) throw new AssertionError("Missing inputs: "+count);
            verifyHistory(prefs);
            result.putString("comparison","PASS");
            finish(Activity.RESULT_OK,result);
        } catch (Throwable t) {
            result.putString("failure",android.util.Log.getStackTraceString(t));
            finish(Activity.RESULT_CANCELED,result);
        } finally {
            prefs.edit().clear().apply();
        }
    }

    private void verifyHistory(SharedPreferences prefs) throws IOException {
        Context ctx=getTargetContext();
        String name="paired-history.db";
        try (NightBook db=new NightBook(ctx,name)) {
            long wall=System.currentTimeMillis()-60000;
            prefs.edit().clear().putLong("wall",wall).putBoolean("active",true).commit();
            db.recover(prefs);
            if(!db.night(wall).interrupted || prefs.contains("wall"))throw new AssertionError("Recovery");
            db.removeNight(wall);
            LocalDate day=LocalDate.now().minusDays(1);
            db.checkIn(new NightBook.Diary(day,1380,420,10,2,1));
            db.checkIn(new NightBook.Diary(day,1380,420,20,1,1));
            if(db.entry(day).minutes()!=460 || db.entries(day,day).size()!=1)throw new AssertionError("Diary");
            for(boolean allowed:new boolean[]{false,true}) {
                for(String id:new String[]{"oldman","talk","silence"}) {
                    short[] pcm=load(id);
                    NightAudio journal=new NightAudio(allowed?(offset,mask,data)->db.clip(wall,offset,mask,data):null);
                    try(SoundModel model=reverse?ModelProvider.open(ctx):new SoundModel(ctx)) {
                        model.observe(journal);
                        prefs.edit().clear().putLong("wall",wall).putLong("duration",pcm.length/16).putLong("measured",pcm.length/16000).commit();
                        db.save(prefs,journal.timeline(),allowed,false);
                        model.accept(pcm,pcm.length);
                        journal.finish();
                        SharedPreferences.Editor edit=prefs.edit();
                        model.save(edit);edit.commit();
                        db.save(prefs,journal.timeline(),allowed,false);
                        boolean expected=allowed&&!"silence".equals(id);
                        if(model.unavailable||db.night(wall).states.length==0||expected!=!db.clips(wall).isEmpty())
                            throw new AssertionError("Clip state "+id);
                        if(expected) {
                            NightBook.Clip first=db.clips(wall).get(0);
                            byte[] stored=db.pcm(first.id);
                            if(stored.length==0||stored.length>384000)throw new AssertionError("Clip bounds");
                            for(int k=0;k<stored.length/2;k++) {
                                int sample=(short)((stored[2*k]&255)|(stored[2*k+1]<<8));
                                if(pcm[(int)first.offset*16+k]!=sample)throw new AssertionError("Clip differs");
                            }
                            if("oldman".equals(id))verifyPlayer(db,wall);
                            db.removeClip(first.id);
                            if(db.pcm(first.id)!=null)throw new AssertionError("Clip removal");
                        }
                        db.removeNight(wall);
                        if(!db.clips(wall).isEmpty())throw new AssertionError("Cascade");
                    }
                }
            }
            prefs.edit().clear().putLong("wall",wall).commit();
            db.save(prefs,new byte[0],true,false);
            for(int i=0;i<121;i++)db.clip(wall,i,1,new byte[16]);
            if(db.clips(wall).size()!=120 || db.clips(wall).get(0).offset!=1)throw new AssertionError("Retention");
            db.removeNight(wall);
            db.removeDiary(day);
            if(db.entry(day)!=null)throw new AssertionError("Diary removal");
            Bundle result=new Bundle();result.putString("history","PASS");sendStatus(1,result);
        } finally { ctx.deleteDatabase(name); }
    }

    private static Object field(Object obj,String name) throws ReflectiveOperationException {
        java.lang.reflect.Field field=obj.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(obj);
    }

    private static android.view.View playButton(android.view.View view) {
        if(view instanceof android.widget.TextView &&
                ((android.widget.TextView)view).getText().toString().startsWith("▶")) return view;
        if(view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group=(android.view.ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){
                android.view.View v=playButton(group.getChildAt(i));
                if(v!=null)return v;
            }
        }
        return null;
    }

    // Exercise the actual report's button, system audio output, seek, pause and release.
    // Only the test Activity is bound to the disposable isolated database.
    private void verifyPlayer(NightBook db,long wall) throws IOException {
        MainActivity screen=(MainActivity)startActivitySync(new Intent(getTargetContext(),MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
        try {
            java.lang.reflect.Field book=MainActivity.class.getDeclaredField("db");book.setAccessible(true);
            java.lang.reflect.Method open=MainActivity.class.getDeclaredMethod("detail",long.class);open.setAccessible(true);
            runOnMainSync(()->{
                try {book.set(screen,db);open.invoke(screen,wall);}
                catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
            });
            waitForIdleSync();
            android.view.View button=playButton(screen.getWindow().getDecorView());
            if(button==null)throw new AssertionError("Missing report playback action");
            android.os.SystemClock.sleep(600);
            capture("sample-report");
            runOnMainSync(()->button.performClick());
            android.os.SystemClock.sleep(450);
            ClipPlayer player=(ClipPlayer)field(screen,"player");
            android.media.AudioTrack track=(android.media.AudioTrack)field(player,"track");
            if(track==null || track.getPlaybackHeadPosition()==0) throw new AssertionError("No audio playback");
            android.widget.Button toggle=(android.widget.Button)field(player,"toggle");
            runOnMainSync(()->toggle.performClick());
            if(track.getPlayState()!=android.media.AudioTrack.PLAYSTATE_PAUSED)throw new AssertionError("Pause");
            android.os.SystemClock.sleep(250);
            capture("sample-player");
            runOnMainSync(()->{player.seekTo(8000);toggle.performClick();});
            android.os.SystemClock.sleep(300);
            if(track.getPlaybackHeadPosition()<=8000)throw new AssertionError("Seek and resume");
            runOnMainSync(player::close);
            if(track.getState()!=android.media.AudioTrack.STATE_UNINITIALIZED)throw new AssertionError("Release");
            int[] demo={430,375,475,415,390,485,450};
            for(int i=0;i<demo.length;i++) {
                db.checkIn(new NightBook.Diary(LocalDate.now().minusDays(6-i),1380,demo[i]-60,0,
                        demo[i]>450?2:demo[i]<400?0:1,1));
            }
            java.lang.reflect.Method go=MainActivity.class.getDeclaredMethod("go",int.class);go.setAccessible(true);
            runOnMainSync(()->{
                try {go.invoke(screen,2);}
                catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
            });
            android.os.SystemClock.sleep(600);
            capture("sample-trend");
            Bundle status=new Bundle();status.putString("playback","PASS");sendStatus(1,status);
        } catch(ReflectiveOperationException e) {throw new IOException(e);}
        finally {runOnMainSync(screen::finish);waitForIdleSync();}
    }

    private void capture(String name) throws IOException {
        // Only the isolated fixture report or its player is visible here.
        android.graphics.Bitmap shot=getUiAutomation().takeScreenshot();
        if(shot==null)return;
        try(FileOutputStream out=getTargetContext().openFileOutput(name+".png",Context.MODE_PRIVATE)) {
            shot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
        } finally {shot.recycle();}
    }

    private short[] load(String id) throws IOException {
        try (InputStream in = getContext().getAssets().open("ab/"+id+".pcm");
             ByteArrayOutputStream dst = new ByteArrayOutputStream()) {
            byte[] data = new byte[32768];
            for (int n; (n=in.read(data))!=-1;) dst.write(data,0,n);
            if (dst.size()<96000 || dst.size()%2!=0) throw new IOException(id);
            short[] samples = new short[dst.size()/2];
            ByteBuffer.wrap(dst.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples);
            return samples;
        }
    }

    private void compare(String id, short[] samples, SharedPreferences prefs) {
        for (boolean a : new boolean[]{!reverse,reverse}) {
            String engine = a?"A":"B";
            try (SoundModel model = a ? new SoundModel(getTargetContext()) : ModelProvider.open(getTargetContext())) {
                if (model.unavailable) throw new AssertionError(engine+" unavailable");
                short[] chunk = new short[4000];
                long start = Debug.threadCpuTimeNanos();
                long wallStart = System.nanoTime();
                for (int offset=0; offset<samples.length; offset+=chunk.length) {
                    int n = Math.min(samples.length-offset,chunk.length);
                    System.arraycopy(samples,offset,chunk,0,n);
                    model.accept(chunk,n);
                }
                // Same silent post-roll lets the last original samples reach a full window.
                Arrays.fill(chunk,(short)0);
                for (int i=0;i<12;i++) model.accept(chunk,chunk.length);
                long wallUs = (System.nanoTime()-wallStart)/1000;
                long cpuUs = (Debug.threadCpuTimeNanos()-start)/1000;
                SharedPreferences.Editor edit = prefs.edit().clear();
                model.save(edit);
                edit.apply();
                if (prefs.getBoolean("modelError",true)) throw new AssertionError(id+" "+engine+" inference failed");
                int snore=prefs.getInt("snore",-1), voice=prefs.getInt("voice",-1);
                int cough=prefs.getInt("cough",-1), inferred=prefs.getInt("inferences",-1);
                int windows=prefs.getInt("windows",-1);
                if (windows != (samples.length+48000)/(a?15600:48000) || inferred<0 || inferred>windows ||
                        snore<0 || voice<0 || cough<0) throw new AssertionError("Invalid summary "+id);
                if ("silence".equals(id) && snore+voice+cough+inferred!=0) throw new AssertionError("Silence triggered");
                Bundle line = new Bundle();
                line.putString("pair",id+","+engine+","+samples.length+","+snore+","+voice+","+cough+
                        ","+inferred+","+windows+","+cpuUs+","+wallUs);
                sendStatus(1,line);
            }
        }
    }
}
