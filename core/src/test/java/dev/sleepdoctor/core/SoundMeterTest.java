package dev.sleepdoctor.core;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SoundMeterTest {
    @Test void skipsFragmentsOnOppositeSidesOfAnInterruption() {
        SoundMeter meter = new SoundMeter(4);
        meter.accept(new short[]{100, 100, 100}, 3);
        meter.markInterruption();
        meter.accept(new short[]{0, 0, 0}, 3);
        assertEquals(0, meter.measuredSeconds());
        assertEquals(0, meter.zeroSeconds());
        meter.accept(new short[]{0}, 1);
        assertEquals(1, meter.zeroSeconds());
        assertTrue(meter.peakRmsDbfs().isEmpty());
    }

    @Test void interruptionsKeepCompletedMeasurements() {
        SoundMeter meter = new SoundMeter(2);
        meter.accept(new short[]{16384, -16384, 0, 0, 32767}, 5);
        meter.markInterruption();
        meter.accept(new short[]{1, 1}, 2);
        meter.markInterruption();
        assertEquals(2, meter.interruptions());
        assertEquals(2, meter.measuredSeconds());
        assertEquals(1, meter.zeroSeconds());
        assertEquals(-6.0206, meter.peakRmsDbfs().getAsDouble(), 0.0001);
    }

    @Test void rejectsInvalidConfigurationAndReadErrors() {
        assertThrows(IllegalArgumentException.class, () -> new SoundMeter(0));
        SoundMeter meter = new SoundMeter(4);
        assertThrows(IllegalArgumentException.class, () -> meter.accept(new short[4], -3));
        assertThrows(IllegalArgumentException.class, () -> meter.accept(new short[4], 5));
        assertTrue(meter.peakRmsDbfs().isEmpty());
    }

    @Test void skipsUnfinishedTailAndStaleBufferBytes() {
        SoundMeter meter = new SoundMeter(4);
        meter.accept(new short[]{0, 0, 32767}, 2);
        meter.accept(new short[]{0, 0, 1}, 3);
        assertEquals(1, meter.zeroSeconds());
        assertEquals(0, meter.measuredSeconds());
        assertTrue(meter.peakRmsDbfs().isEmpty());
    }

    @Test void spansArbitraryReadBoundariesAndKeepsLoudestRms() {
        SoundMeter meter = new SoundMeter(2);
        meter.accept(new short[]{16384}, 1);
        meter.accept(new short[]{-16384, 0, 0, 1000, 1000}, 5);
        assertEquals(1, meter.zeroSeconds());
        assertEquals(2, meter.measuredSeconds());
        assertEquals(-6.0206, meter.peakRmsDbfs().getAsDouble(), 0.0001);
    }

    @Test void fullScaleDoesNotOverflow() {
        short[] samples = new short[16000];
        Arrays.fill(samples, Short.MIN_VALUE);
        SoundMeter meter = new SoundMeter(16000);
        meter.accept(samples, samples.length);
        assertEquals(0.0, meter.peakRmsDbfs().getAsDouble());
    }

    @Test void eightHoursOfSyntheticPcmStayCountable() {
        SoundMeter meter = new SoundMeter(16000);
        short[] samples = new short[16000];
        for (int i = 0; i < 8 * 3600; i++) {
            samples[0] = (short) (i % 2);
            meter.accept(samples, samples.length);
        }
        assertEquals(14400, meter.measuredSeconds());
        assertEquals(14400, meter.zeroSeconds());
    }
}
