package dev.sleepdoctor.core;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NightAudioTest {
    @Test void unselectedSessionHasOnlyStates(){
        NightAudio a=new NightAudio(null);
        a.window(new float[15600],1);
        a.finish();
        assertArrayEquals(new byte[]{1},a.timeline());
    }
    @Test void clipsHavePreRollMergeHitsAndFlushAtStop(){
        List<byte[]> clips=new ArrayList<>();
        NightAudio a=new NightAudio((offset,mask,data)->{
            assertEquals(975,offset);assertEquals(3,mask);clips.add(data);
        });
        float[] frame=new float[15600];
        a.window(frame,0);frame[0]=-1f;a.window(frame,0);frame[0]=.5f;
        a.window(frame,1);a.window(frame,0);a.window(frame,2);
        a.finish();a.finish();
        assertEquals(1,clips.size());byte[] data=clips.get(0);
        assertEquals(4*31200,data.length);
        assertEquals((byte)128,data[1]);assertEquals(64,data[31201]);
    }
    @Test void quietOnlyDoesNotPersist(){
        NightAudio a=new NightAudio((o,m,b)->fail());
        float[] f=new float[48000];
        for(int i=0;i<100;i++)a.window(f,16);
        a.finish();
    }
    @Test void longHitsAreBoundedBothProfiles(){
        for(int size:new int[]{15600,48000}){
            List<Integer> sizes=new ArrayList<>();
            NightAudio a=new NightAudio((o,m,b)->sizes.add(b.length));
            float[] f=new float[size];
            for(int i=0;i<1000;i++)a.window(f,1);
            a.finish();assertEquals(20,sizes.size());
            assertTrue(sizes.stream().allMatch(n->n<=384000&&n>0));
        }
    }
    @Test void silenceAndLowVolumeDifferFromEvents(){
        NightAudio a=new NightAudio(null);
        EventDetector model=new EventDetector((x,y)->y[0][38]=1);
        model.observe(a);
        short[] input=new short[15600];
        model.accept(input,input.length);
        Arrays.fill(input,(short)1);model.accept(input,input.length);
        Arrays.fill(input,(short)3276);model.accept(input,input.length);
        assertArrayEquals(new byte[]{8,16,1},a.timeline());
    }
    @Test void overnightWakeTimeIsDeducted(){
        assertEquals(445,Rest.minutes(1380,420,35));
        assertEquals(60,Rest.minutes(400,460,0));
        assertEquals(-1,Rest.minutes(5,5,0));
        assertEquals(-1,Rest.minutes(400,460,60));
        assertEquals(-1,Rest.minutes(0,500,-1));
    }
    @Test void ageBandsAndUnknown(){
        assertEquals("未评估",Rest.guidance(0,320));
        assertEquals("低于建议时长",Rest.guidance(1,419));
        assertEquals("达到建议时长",Rest.guidance(1,420));
        assertEquals("达到建议时长",Rest.guidance(2,540));
        assertEquals("超过参考范围",Rest.guidance(2,541));
        assertEquals("达到建议时长",Rest.guidance(3,480));
        assertEquals("超过参考范围",Rest.guidance(3,481));
    }
    @Test void streakDoesNotBridgeMissingDates(){
        assertEquals(3,Rest.longest(new boolean[]{true,true,false,true,true,true,false}));
        assertEquals(0,Rest.longest(new boolean[30]));
    }
}
