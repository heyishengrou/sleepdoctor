package dev.sleepdoctor.app;

import android.app.*;
import android.os.Bundle;
import android.content.SharedPreferences;
import java.io.*;
import java.nio.*;

/** Runs against the actual packaged asset and native library using a synthetic TTS fixture. */
public final class ModelProbe extends Instrumentation {
    @Override public void onCreate(Bundle args) { start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        SharedPreferences prefs = getTargetContext().getSharedPreferences("probe",0);
        try (SoundModel model = new SoundModel(getTargetContext());
             DataInputStream audio = new DataInputStream(getContext().getAssets().open("probe.pcm"))) {
            ByteArrayOutputStream fixture = new ByteArrayOutputStream();
            byte[] bytes = new byte[8000];
            short[] block = new short[4000];
            int count;
            while ((count=audio.read(bytes))>0) fixture.write(bytes,0,count);
            java.nio.ShortBuffer pcm = ByteBuffer.wrap(fixture.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            long startCpu = android.os.Process.getElapsedCpuTime();
            for (int round=0;round<10;round++) {
                pcm.rewind();
                while (pcm.hasRemaining()) {
                    int size = Math.min(pcm.remaining(),block.length);
                    pcm.get(block,0,size);
                    model.accept(block,size);
                }
            }
            result.putLong("cpuMillis",android.os.Process.getElapsedCpuTime()-startCpu);
            result.putLong("audioMillis",pcm.capacity()*10000L/16000);
            SharedPreferences.Editor edit = prefs.edit().clear();
            model.save(edit);
            edit.apply();
            result.putString("summary",prefs.getAll().toString());
            if (model.unavailable || prefs.getInt("voice",0)<1 || prefs.getInt("inferences",0)<1)
                throw new AssertionError("Synthetic speech missing");
            result.putString("probe","PASS");
            finish(Activity.RESULT_OK,result);
        } catch (Throwable t) {
            result.putString("failure",t.toString());
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
