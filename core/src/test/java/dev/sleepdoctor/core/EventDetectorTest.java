package dev.sleepdoctor.core;

import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EventDetectorTest {
    @Test void cedUsesThreeSecondFramesWithItsOwnAudioSetIndices() {
        EventDetector d = new EventDetector(EventDetector.Profile.CED_TINY, (x,s)-> {
            assertEquals(48000,x.length);
            assertEquals(527,s[0].length);
            s[0][43]=.40f;
            s[0][47]=.50f;
            s[0][0]=.55f;
        });
        short[] input = signal(2000);
        for (int i=0;i<3;i++) d.accept(input,input.length);
        assertEquals(0,d.inferences());
        d.accept(input,1200);
        assertEquals(1,d.snoring());
        assertEquals(1,d.coughing());
        assertEquals(1,d.voice());
    }

    @Test void cedDoesNotCountYamnetLabelsOrBelowThresholdScores() {
        EventDetector d = new EventDetector(EventDetector.Profile.CED_TINY,(x,s)-> {
            s[0][38]=1f;
            s[0][42]=1f;
            s[0][43]=.399f;
            s[0][0]=.549f;
        });
        short[] samples = new short[48000];
        Arrays.fill(samples,(short)8000);
        d.accept(samples,samples.length);
        assertEquals(1,d.inferences());
        assertEquals(0,d.snoring()+d.coughing()+d.voice());
    }

    @Test void onlyCedInfersOnVeryQuietNonZeroInputAndBothSkipZeros() {
        EventDetector a = new EventDetector((x,s)->fail("A gate should skip"));
        EventDetector b = new EventDetector(EventDetector.Profile.CED_TINY,(x,s)->{});
        short[] samples = new short[48000];
        b.accept(samples,samples.length);
        a.accept(samples,samples.length);
        Arrays.fill(samples,(short)1);
        b.accept(samples,samples.length);
        a.accept(samples,samples.length);
        assertEquals(1,b.inferences());
        assertEquals(0,a.inferences());
        assertEquals(2,b.windows());
    }

    @Test void profileSelectionDoesNotChangeOriginalYamnetClasses() {
        EventDetector a = new EventDetector((x,s)-> {
            assertEquals(15600,x.length);
            assertEquals(521,s[0].length);
            s[0][43]=1f;
            s[0][47]=1f;
            s[0][0]=.55f;
        });
        a.accept(signal(2000),15600);
        assertEquals(1,a.voice());
        assertEquals(0,a.snoring()+a.coughing());
    }

    private static short[] signal(int level) {
        short[] data = new short[EventDetector.WINDOW];
        Arrays.fill(data,(short)level);
        return data;
    }

    @Test void quietAndMutedSkipInference() {
        EventDetector detector = new EventDetector((x,s)-> fail("quiet"));
        short[] hum = signal(4);
        for (int i=0; i<250; i++) detector.accept(hum,hum.length);
        detector.accept(signal(0),hum.length);
        assertEquals(251,detector.windows());
        assertEquals(0,detector.inferences());
    }

    @Test void mergesNearHitsButSeparatesLongGaps() {
        EventDetector d = new EventDetector((x,s)-> {s[0][38]=.6f;s[0][0]=.1f;s[0][42]=.8f;});
        for (int v : new int[]{3000,3000,0,3000,0,0,3000}) d.accept(signal(v),EventDetector.WINDOW);
        assertEquals(4,d.inferences());
        assertEquals(2,d.snoring());
        assertEquals(0,d.voice());
        assertEquals(2,d.coughing());
    }

    @Test void feedsExactFramesAndRespectsReadLength() {
        EventDetector d = new EventDetector((x,s)-> {
            assertEquals(-1f,x[0]);
            assertEquals(.5f,x[x.length-1]);
            s[0][0]=.9f;
        });
        d.accept(signal(-32768),3000);
        d.accept(signal(16384),12599);
        assertEquals(0,d.inferences());
        d.accept(signal(16384),1);
        assertEquals(1,d.voice());
        assertThrows(IllegalArgumentException.class,()->d.accept(new short[1],2));
    }

    @Test void gateOnlyKeepsOneQuietWindowAfterHit() {
        EventDetector d = new EventDetector((x,s)-> {});
        for (int v : new int[]{3000,4,4,4,4}) d.accept(signal(v),EventDetector.WINDOW);
        assertEquals(2,d.inferences());
    }
}
