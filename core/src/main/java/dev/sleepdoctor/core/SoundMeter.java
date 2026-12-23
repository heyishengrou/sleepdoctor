package dev.sleepdoctor.core;

import java.util.OptionalDouble;

/**
 * Single-producer meter for mono PCM16. No waveforms are stored.
 * An all-zero second is ambiguous (muted, interrupted, or truly silent).
 */
public final class SoundMeter {
    private final int sampleRate;
    private int pending;
    private long energy;
    private long measuredSeconds;
    private long zeroSeconds;
    private long maxEnergy;
    private long interruptions;

    public SoundMeter(int sampleRate) {
        if (sampleRate <= 0) throw new IllegalArgumentException("Invalid sample rate");
        this.sampleRate = sampleRate;
    }

    /** Accept only the samples returned by the most recent read. */
    public void accept(short[] samples, int count) {
        if (count < 0 || count > samples.length) throw new IllegalArgumentException("Invalid read");
        int offset = 0;
        while (offset < count) {
            int size = Math.min(sampleRate - pending, count - offset);
            int end = offset + size;
            while (offset < end) {
                int value = samples[offset++];
                energy += value * value;
            }
            pending += size;
            if (pending == sampleRate) {
                if (energy == 0) {
                    zeroSeconds++;
                } else {
                    measuredSeconds++;
                    maxEnergy = Math.max(maxEnergy, energy);
                }
                pending = 0;
                energy = 0;
            }
        }
    }

    /** Call once per known capture break so unrelated fragments never form a window. */
    public void markInterruption() {
        pending = 0;
        energy = 0;
        interruptions++;
    }

    public long interruptions() { return interruptions; }
    public long measuredSeconds() { return measuredSeconds; }
    public long zeroSeconds() { return zeroSeconds; }

    /** Highest complete one-second RMS in dBFS. This is not calibrated SPL. */
    public OptionalDouble peakRmsDbfs() {
        if (maxEnergy == 0) return OptionalDouble.empty();
        return OptionalDouble.of(10.0 * Math.log10(maxEnergy / (sampleRate * 32768.0 * 32768.0)));
    }
}
