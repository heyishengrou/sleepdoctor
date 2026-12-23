package dev.sleepdoctor.core;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/** The detector owns and reuses each mono 16 kHz frame. Keep at most one preceding frame. */
public final class NightAudio {
    public static final int SNORE=1, VOICE=2, COUGH=4, MISSING=8, QUIET=16;
    public static final int MAX_CLIPS=20, MAX_SAMPLES=12*16000;
    public interface Sink { void save(long startMs, int mask, byte[] pcm); }
    private final Sink sink;
    private final ByteArrayOutputStream states=new ByteArrayOutputStream();
    private byte[] previous, pending;
    private long samples, start;
    private int used, kinds, gap, saved;

    /** A null sink means no audio buffering or persistence. */
    public NightAudio(Sink sink) { this.sink=sink; }
    public byte[] timeline() { return states.toByteArray(); }

    void window(float[] frame, int state) {
        states.write(state);
        long position=samples;
        samples+=frame.length;
        if (sink==null || saved>=MAX_CLIPS) return;
        int bits=state & 7;
        if (bits!=0 && used==0) {
            if (pending==null) pending=new byte[2*MAX_SAMPLES];
            start=position;
            if (previous!=null) {
                System.arraycopy(previous,0,pending,0,previous.length);
                used=previous.length;
                start-=used/2;
                previous=null;
            }
        }
        if (used>0) {
            kinds|=bits;
            used+=write(frame,pending,used);
            gap=bits!=0 ? 0 : gap+frame.length;
            if (gap>=30000 || used+frame.length*2>pending.length) flush();
        } else {
            if (previous==null) previous=new byte[frame.length*2];
            write(frame,previous,0);
        }
    }

    private static int write(float[] frame, byte[] dst, int offset) {
        int i=offset;
        for (float value:frame) {
            int sample=(int)(value*32768f);
            dst[i++]=(byte)sample;
            dst[i++]=(byte)(sample>>8);
        }
        return i-offset;
    }

    private void flush() {
        if (used==0) return;
        sink.save(start/16, kinds, Arrays.copyOf(pending,used));
        saved++;
        used=kinds=gap=0;
    }

    public void finish() {
        flush();
        pending=previous=null;
    }
}
