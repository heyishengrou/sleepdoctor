package dev.sleepdoctor.core;

import java.util.Arrays;

/** Single producer. Both profiles accept mono PCM16 at 16 kHz. */
public final class EventDetector {
    public interface Classifier {
        void classify(float[] input, float[][] scores);
    }

    public static final int WINDOW = 15600;
    public enum Profile {
        YAMNET(WINDOW, 521, 38, 42, true),
        CED_TINY(48000, 527, 43, 47, false);

        final int samples, classes, snore, cough;
        final boolean gate;
        Profile(int samples, int classes, int snore, int cough, boolean gate) {
            this.samples = samples;
            this.classes = classes;
            this.snore = snore;
            this.cough = cough;
            this.gate = gate;
        }
    }

    private final Profile profile;
    private final float[] frame;
    private final float[][] output;
    private final Classifier classifier;
    private NightAudio journal;

    public void observe(NightAudio journal) { this.journal = journal; }
    private int used, follow, windows, inferences;
    private long energy;
    private double floor = -65;
    private final Counter snoring = new Counter(.40f);
    private final Counter voice = new Counter(.55f);
    private final Counter coughing = new Counter(.50f);

    public EventDetector(Classifier classifier) {
        this(Profile.YAMNET, classifier);
    }

    public EventDetector(Profile profile, Classifier classifier) {
        this.profile = profile;
        this.frame = new float[profile.samples];
        this.output = new float[1][profile.classes];
        this.classifier = classifier;
    }

    public void accept(short[] input, int count) {
        if (count < 0 || count > input.length) throw new IllegalArgumentException("PCM length");
        for (int n=0; n<count; n++) {
            int sample = input[n];
            frame[used++] = sample / 32768f;
            energy += sample * sample;
            if (used == frame.length) {
                complete();
                used = 0;
                energy = 0;
            }
        }
    }

    private void complete() {
        windows++;
        if (energy == 0) {
            follow = 0;
            if (journal != null) journal.window(frame, NightAudio.MISSING);
            return;
        }
        if (profile.gate) {
            double db = 10 * Math.log10(energy / (frame.length * 32768.0 * 32768.0));
            boolean triggered = db >= Math.max(-58, Math.min(-32, floor + 9));
            if (!triggered) floor += .06 * (db - floor);
            if (!triggered && follow == 0) {
                if (journal != null) journal.window(frame, NightAudio.QUIET);
                return;
            }
            follow = triggered ? 1 : follow - 1;
        }
        Arrays.fill(output[0], 0);
        classifier.classify(frame, output);
        inferences++;
        int mask = snoring.observe(output[0][profile.snore], windows) ? NightAudio.SNORE : 0;
        if (voice.observe(output[0][0], windows)) mask |= NightAudio.VOICE;
        if (coughing.observe(output[0][profile.cough], windows)) mask |= NightAudio.COUGH;
        if (journal != null) journal.window(frame, mask);
    }

    public int snoring() { return snoring.count; }
    public int voice() { return voice.count; }
    public int coughing() { return coughing.count; }
    public int inferences() { return inferences; }
    public int windows() { return windows; }

    // A single missed window does not split a sustained sound into two events.
    private static final class Counter {
        final float threshold;
        int count, last = -2;
        Counter(float threshold) { this.threshold = threshold; }
        boolean observe(float score, int window) {
            if (score >= threshold) {
                if (window - last > 2) count++;
                last = window;
                return true;
            }
            return false;
        }
    }
}
