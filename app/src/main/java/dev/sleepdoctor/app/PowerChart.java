package dev.sleepdoctor.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

import static dev.sleepdoctor.core.PowerTrace.*;

/** Time, not sample number, determines position. Do not draw through an unknown interval. */
final class PowerChart extends View {
    private static final int MINT=0xff90e4ce, AMBER=0xffffc28c, MUTE=0xffa7bbcf;
    private List<Point> points;
    private long wall,span;
    private final float unit;
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private int low,high;
    private int[] ticks;
    private String[] labels;
    private String start,end;
    private IntConsumer select;
    private int selected;

    PowerChart(Context context) {
        super(context);
        unit=getResources().getDisplayMetrics().density;
    }
    PowerChart bind(List<Point> points,long wall,IntConsumer select) {
        this.points=points;
        this.wall=wall;
        this.select=select;
        selected=points.size()-1;
        span=Math.max(1,points.get(selected).ms);
        int min=100,max=0;
        for(Point p:points) if(p.validLevel()) {
            min=Math.min(min,p.percent);
            max=Math.max(max,p.percent);
        }
        int range=Math.max(10,max-min+4);
        low=Math.max(0,Math.min(100-range,(min+max-range)/2));
        high=Math.min(100,low+range);
        ticks=new int[]{low,(low+high)/2,high};
        labels=new String[]{low+"%",ticks[1]+"%",high+"%"};
        start=time(0);end=time(span);
        setClickable(true);
        setContentDescription("整机剩余电量，点按查看各时刻的记录。薄荷色为未接电，橙色为接电或切换时段。");
        return this;
    }
    private float x(long offset) {
        return 39*unit+(getWidth()-49*unit)*(offset/(float)span);
    }
    private float y(int percent) {
        return 12*unit+(getHeight()-42*unit)*(high-percent)/(high-low);
    }
    private String time(long ms) {
        return new SimpleDateFormat(span>=120000?"HH:mm":"HH:mm:ss",Locale.CHINA).format(new Date(wall+ms));
    }
    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        if(points==null)return;
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setTextSize(11*unit);
        pen.setTextAlign(Paint.Align.LEFT);
        for(int i=0;i<ticks.length;i++) {
            float yy=y(ticks[i]);
            pen.setColor(0xff31475e);pen.setStrokeWidth(unit*.7f);
            c.drawLine(x(0),yy,x(span),yy,pen);
            pen.setColor(MUTE);c.drawText(labels[i],0,yy+4*unit,pen);
        }
        float base=getHeight()-6*unit;
        c.drawText(start,x(0),base,pen);
        pen.setTextAlign(Paint.Align.RIGHT);c.drawText(end,getWidth(),base,pen);
        Point prior=null;
        for(Point p:points) {
            if(!p.validLevel()) {prior=null;continue;}
            float px=x(p.ms), py=y(p.percent);
            if(prior!=null && p.ms-prior.ms<=MAX_GAP_MS) {
                boolean mixed=prior.source==POWERED || p.source==POWERED || p.has(POWER_SEEN|SUPPLY_CHANGED);
                pen.setColor(mixed?AMBER:unpluggedSpan(prior,p)?MINT:MUTE);
                pen.setStrokeWidth(2*unit);
                c.drawLine(x(prior.ms),y(prior.percent),px,py,pen);
            }
            pen.setColor(p.source==POWERED?AMBER:p.source==UNPLUGGED?MINT:MUTE);
            c.drawCircle(px,py,points.size()<25?3*unit:1.5f*unit,pen);
            prior=p;
        }
        Point p=points.get(selected);
        float px=x(p.ms);
        pen.setColor(0x88f1f6ff);pen.setStrokeWidth(unit);
        c.drawLine(px,y(low),px,y(high),pen);
        if(p.validLevel()) {
            pen.setColor(0xffeef6ff);c.drawCircle(px,y(p.percent),5*unit,pen);
            pen.setColor(0xff193448);c.drawCircle(px,y(p.percent),2.5f*unit,pen);
        }
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
        if(event.getActionMasked()==MotionEvent.ACTION_UP) {
            int closest=0;
            for(int i=1;i<points.size();i++) {
                if(Math.abs(event.getX()-x(points.get(i).ms))<Math.abs(event.getX()-x(points.get(closest).ms))) closest=i;
            }
            selected=closest;
            performClick();
        }
        return true;
    }
    @Override public boolean performClick() {
        super.performClick();select.accept(selected);invalidate();return true;
    }
}
