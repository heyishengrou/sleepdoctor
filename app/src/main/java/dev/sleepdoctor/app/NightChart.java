package dev.sleepdoctor.app;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.time.LocalDate;
import java.util.*;
import dev.sleepdoctor.core.NightAudio;

/** Draw only observed samples. Missing diary days leave gaps. */
final class NightChart extends View {
    static final int JADE=0xff8ae1c9, GOLD=0xffffc387, BLUE=0xff98b8ff, DIM=0xff45576c;
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private NightBook.Night recording;
    private int[] days;
    private boolean mood, snore;
    private int selected=-1;
    private java.util.function.IntConsumer listener;

    NightChart(Context c) { super(c); dp=getResources().getDisplayMetrics().density; }
    NightChart snoring(int[] counts) {
        days=counts;snore=true;setContentDescription("每天疑似鼾声次数，点按查看当天记录");return this;
    }
    NightChart timeline(NightBook.Night n) {
        recording=n; setContentDescription("夜间声音时间轴，点按查看对应时刻的声音状态");
        return this;
    }
    NightChart series(int[] values,boolean quality) {
        days=values; mood=quality;
        setContentDescription(quality?"晨起感受，点按可查看当天记录":"睡眠时长，点按可查看当天记录");
        return this;
    }
    void onPoint(java.util.function.IntConsumer cb) { listener=cb; setClickable(true); }
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction()==MotionEvent.ACTION_UP) {
            int count=days==null ? recording.states.length : days.length;
            float left=days==null?0:27*dp;
            selected=Math.max(0,Math.min(count-1,(int)((e.getX()-left)*count/(getWidth()-left))));
            performClick();
            invalidate();
        }
        return true;
    }
    @Override public boolean performClick() {
        super.performClick();
        if (listener!=null) listener.accept(Math.max(0,selected));
        return true;
    }
    static String describe(int state) {
        if ((state&NightAudio.MISSING)!=0) return "无信号";
        if (state==NightAudio.QUIET) return "低音量";
        if (state==0) return "未检出目标";
        List<String> names=new ArrayList<>();
        if ((state&1)!=0) names.add("疑似鼾声");
        if ((state&2)!=0) names.add("人声");
        if ((state&4)!=0) names.add("咳嗽");
        return String.join(" · ",names);
    }
    @Override protected void onDraw(Canvas c) {
        float w=getWidth(),h=getHeight();
        p.setStrokeCap(Paint.Cap.ROUND);
        if (days==null) {
            byte[] data=recording.states;
            int columns=Math.min(data.length,Math.max(1,(int)(w/(4*dp))));
            float step=w/columns;
            for (int i=0;i<columns;i++) {
                int hits=0, flags=0, ok=0;
                int end=(i+1)*data.length/columns;
                int start=i*data.length/columns;
                for(int j=start;j<end;j++) {
                    int s=data[j]; flags|=s;
                    if ((s&7)!=0) hits++;
                    if (s!=8) ok++;
                }
                p.setColor((flags&1)!=0?GOLD:(flags&6)!=0?BLUE:ok>0?JADE:DIM);
                float bar=ok==0?2*dp:h*(hits==0?.11f:.35f+.54f*hits/(end-start));
                float x=(i+.5f)*step;
                p.setStrokeWidth(Math.min(7*dp,step*.67f));
                c.drawLine(x,(h-bar)/2,x,(h+bar)/2,p);
            }
            if (selected>=0) {
                p.setStrokeWidth(1.5f*dp);p.setColor(Color.WHITE);
                float x=(selected+.5f)*w/data.length;
                c.drawLine(x,0,x,h,p);
            }
            return;
        }
        float left=27*dp, floor=h-9*dp, top=10*dp;
        int max=mood?3:snore?2:600;
        int unit=snore?2:120;
        if(!mood)for(int n:days)max=Math.max(max,((n+unit-1)/unit)*unit);
        p.setTextSize(dp*10);
        for(int k=0;k<=2;k++) {
            float y=floor-(floor-top)*k/2;
            p.setStrokeWidth(dp);p.setColor(0xff2b4359);c.drawLine(left,y,w,y,p);
            p.setColor(0xffabc3d7);
            String label=mood?(k==0?"疲惫":k==1?"一般":"舒畅"):snore?String.valueOf(max*k/2):(max*k/120)+"h";
            c.drawText(label,0,y+3*dp,p);
        }
        float step=(w-left)/days.length;
        float lastX=0,lastY=0;
        for(int i=0;i<days.length;i++) {
            float x=left+(i+.5f)*step;
            int n=days[i];
            if (snore?n<0:n==0) {lastX=0;continue;}
            float y=floor-(floor-top)*(mood?(n-1)/2f:(float)n/max);
            if(mood||snore) {
                p.setColor(snore?GOLD:BLUE);p.setStrokeWidth(2*dp);
                if(lastX>0)c.drawLine(lastX,lastY,x,y,p);
                c.drawCircle(x,y,Math.min(step*.37f,4*dp),p);
            } else {
                p.setColor(JADE);
                float r=Math.min(9*dp,step*.34f);
                c.drawRoundRect(x-r,y,x+r,floor,r,r,p);
            }
            lastX=x;lastY=y;
        }
    }
}
