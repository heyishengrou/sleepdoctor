package dev.sleepdoctor.app;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import static dev.sleepdoctor.core.PowerTrace.*;

/** Compact by default so sleep and audio remain the focus of a nightly report. */
final class PowerCard {
    private static final int WHITE=0xffeef5fb,MUTE=0xffa7bbcf,MINT=0xff90e4ce,GOLD=0xffffc28c;
    private static final int FULL=LinearLayout.LayoutParams.MATCH_PARENT,AUTO=LinearLayout.LayoutParams.WRAP_CONTENT;
    private final NightBook.Night night;
    private final List<Point> points;
    private final Report report;
    private final LinearLayout details;
    private final TextView readout;
    private boolean created;

    PowerCard(LinearLayout card,NightBook.Night night,List<Point> points) {
        Context c=card.getContext();
        this.night=night;
        this.points=points;
        report=new Report(points,night.duration,night.interrupted);
        details=new LinearLayout(c);
        LinearLayout header=new LinearLayout(c);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=text("整机电量",17,WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title,new LinearLayout.LayoutParams(0,AUTO,1));
        TextView button=text("电量详情  ⌄",14,MINT);
        button.setMinHeight(dp(48));button.setGravity(Gravity.CENTER);button.setFocusable(true);
        header.addView(button);
        card.addView(header,FULL,AUTO);
        String status=report.incomplete?"记录不完整":report.gap?"读数不完整":
                report.chargingOnly?"全程接电":report.sawPower?"期间接电":"未接电";
        String range=points.size()==1?"仅一次采样  "+level(report.first):
                level(report.first)+"  →  "+level(report.last);
        TextView levels=text(range+"     ·     "+status,17,WHITE);
        card.addView(levels,FULL,AUTO);
        if(report.peakDeciC!=UNKNOWN) line(card,"采样最高电池温度  "+temperature(report.peakDeciC),MUTE);
        details.setOrientation(LinearLayout.VERTICAL);details.setVisibility(LinearLayout.GONE);
        card.addView(details,FULL,AUTO);
        readout=text("",13,WHITE);
        button.setOnClickListener(v->{
            boolean open=details.getVisibility()!=LinearLayout.VISIBLE;
            if(open && !created) {buildDetails();created=true;}
            details.setVisibility(open?LinearLayout.VISIBLE:LinearLayout.GONE);
            button.setText(open?"收起  ⌃":"电量详情  ⌄");
            if(open) bringIntoView(card);
        });
    }

    private void buildDetails() {
        if(points.size()>1 && report.last.ms>0) {
            boolean any=false;
            for(Point point:points) any|=point.validLevel();
            if(any) {
                details.addView(new PowerChart(details.getContext()).bind(points,night.wall,this::select),FULL,dp(145));
                if(report.sawPower) line(details,"橙色表示接电或电源切换时段",GOLD);
                details.addView(readout,FULL,AUTO);
                select(points.size()-1);
                line(details,"点按曲线查看采样值，断线表示缺少读数。",MUTE);
            }
        }
        if(report.incomplete) line(details,"记录不完整，仅显示已保存的采样值。",GOLD);
        else if(report.gap) line(details,"电池读数或采样时间不连续，未估算耗电。",GOLD);
        else if(report.rebound) line(details,"未接电时电量读数回升，未估算耗电。",GOLD);
        else if(report.dischargeMs==0) line(details,"没有连续的未接电区间，未估算耗电。",MUTE);
        else {
            String delta=report.dropPoints>0?"下降 "+report.dropPoints+" 个百分点":"电量刻度未变";
            line(details,"未接电 "+duration(report.dischargeMs)+"   ·   "+delta,MINT);
            if(!Double.isNaN(report.perHour))
                line(details,String.format(Locale.CHINA,"平均每小时下降 %.2f 个百分点",report.perHour),WHITE);
            else if(report.dischargeMs<HOUR_MS) line(details,"未接电采样不足 1 小时，暂不换算每小时降幅。",MUTE);
            else line(details,"电量刻度未变时也可能有消耗。",MUTE);
            if(report.sawPower) line(details,"已排除接电和切换电源的区间。",MUTE);
        }
        line(details,"整机变化包含系统和其他应用的用电。",MUTE);
        if(report.sawSaver) line(details,"监测期间系统曾开启省电模式。",MUTE);
        if(report.peakThermal>=1) {
            String[] names={"","轻微","中度","严重","危急","紧急","关机级别"};
            line(details,"系统报告的最高热状态  ·  "+names[report.peakThermal],GOLD);
        }
        TextView more=text("查看采集情况",14,MINT);
        more.setMinHeight(dp(48));more.setGravity(Gravity.CENTER_VERTICAL);more.setFocusable(true);
        details.addView(more,FULL,AUTO);
        LinearLayout diagnostics=new LinearLayout(details.getContext());diagnostics.setOrientation(LinearLayout.VERTICAL);
        details.addView(diagnostics,FULL,AUTO);diagnostics.setVisibility(LinearLayout.GONE);
        Point end=report.last;
        line(diagnostics,"设备采样 "+points.size()+" 次   ·   "+(night.ced?"CED-tiny":"YAMNet"),WHITE);
        if (!Double.isNaN(report.coverage))
            line(diagnostics,String.format(Locale.CHINA,"音频采集时长占比 %.1f%%，其中全零输入 %d 秒",report.coverage,end.zeroSeconds),MUTE);
        line(diagnostics,"采集占比含静音，根据收到的采样数估算。",MUTE);
        line(diagnostics,String.format(Locale.CHINA,"应用进程 CPU 用时 %.2f 秒",end.cpuMs/1000d),MUTE);
        line(diagnostics,"模型推理 "+end.inferences+" / "+end.windows+" 个窗口",MUTE);
        if(report.dropUah!=UNKNOWN)
            line(diagnostics,String.format(Locale.CHINA,"未接电区间整机电荷量减少约 %.1f mAh",report.dropUah/1000d),MUTE);
        if(end.voltageMv!=UNKNOWN) line(diagnostics,String.format(Locale.CHINA,"末次电池电压 %.2f V",end.voltageMv/1000d),MUTE);
        if(end.currentUa!=UNKNOWN || end.averageUa!=UNKNOWN)
            line(diagnostics,"末次电流 "+current(end.currentUa)+"   ·   系统均值 "+current(end.averageUa),MUTE);
        line(diagnostics,"仅显示设备可提供的指标。电流正值表示充入，负值表示放电，平均电流的统计时段由设备决定。",MUTE);
        more.setOnClickListener(v->{
            boolean open=diagnostics.getVisibility()!=LinearLayout.VISIBLE;
            diagnostics.setVisibility(open?LinearLayout.VISIBLE:LinearLayout.GONE);
            more.setText(open?"收起采集情况":"查看采集情况");
            if(open) bringIntoView(diagnostics);
        });
    }

    private void select(int index) {
        Point point=points.get(index);
        String stamp=new SimpleDateFormat("HH:mm:ss",Locale.CHINA).format(new Date(night.wall+point.ms));
        String source=point.source==POWERED?"接电":point.source==UNPLUGGED?"未接电":"电源未知";
        readout.setText(String.format(Locale.CHINA,"%s    %s    %s    %s",stamp,level(point),temperature(point.tempDeciC),source));
    }
    private static void bringIntoView(LinearLayout view) {
        view.post(()->view.requestRectangleOnScreen(new Rect(0,0,view.getWidth(),view.getHeight()),false));
    }
    private static String duration(long ms) {
        long seconds=ms/1000;
        if(seconds<60)return Math.max(seconds,1)+" 秒";
        return (seconds>=3600 ? seconds/3600+" 小时 ":"")+seconds/60%60+" 分";
    }
    private static String level(Point p) { return p.validLevel()?p.percent+"%":"—"; }
    private static String temperature(int t) { return t==UNKNOWN?"—":String.format(Locale.CHINA,"%.1f °C",t/10d); }
    private static String current(int ua) { return ua==UNKNOWN?"—":String.format(Locale.CHINA,"%.1f mA",ua/1000d); }
    private int dp(int value){return Math.round(details.getResources().getDisplayMetrics().density*value);}
    private TextView text(String s,int size,int color) {
        TextView t=new TextView(details.getContext());t.setText(s);t.setTextSize(size);t.setTextColor(color);
        return t;
    }
    private void line(LinearLayout parent,String s,int color) {
        TextView t=text(s,14,color);t.setLineSpacing(dp(2),1);t.setPadding(0,dp(7),0,0);parent.addView(t,FULL,AUTO);
    }
}
