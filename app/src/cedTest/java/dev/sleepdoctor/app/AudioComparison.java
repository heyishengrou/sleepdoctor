package dev.sleepdoctor.app;

import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.os.Debug;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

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
            result.putString("comparison","PASS");
            finish(Activity.RESULT_OK,result);
        } catch (Throwable t) {
            result.putString("failure",android.util.Log.getStackTraceString(t));
            finish(Activity.RESULT_CANCELED,result);
        } finally {
            prefs.edit().clear().apply();
        }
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
