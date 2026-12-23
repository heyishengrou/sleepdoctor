package dev.sleepdoctor.app;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.FileOutputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static dev.sleepdoctor.core.PowerTrace.*;

/** The only target for this runner is an isolated test application. No gray app data is opened. */
public final class PowerProbe extends Instrumentation {
    private final Bundle status=new Bundle();
    @Override public void onCreate(Bundle args) { start(); }

    @Override public void onStart() {
        Context ctx=getTargetContext();
        try {
            check("dev.sleepdoctor.app.lab.power".equals(ctx.getPackageName()),"unexpected target");
            check(PowerMonitor.source(null)==UNKNOWN,"absent battery");
            check(PowerMonitor.source(new Intent().putExtra(BatteryManager.EXTRA_PLUGGED,1))==POWERED,"AC");
            check(PowerMonitor.source(new Intent().putExtra(BatteryManager.EXTRA_PLUGGED,0))==UNPLUGGED,"unplugged");
            check(PowerMonitor.source(new Intent().putExtra(BatteryManager.EXTRA_STATUS,
                    BatteryManager.BATTERY_STATUS_CHARGING))==POWERED,"charging status");
            check(PowerMonitor.source(new Intent().putExtra(BatteryManager.EXTRA_PRESENT,false)
                    .putExtra(BatteryManager.EXTRA_PLUGGED,1))==UNKNOWN,"battery unavailable");
            status.putString("supply","PASS");
            long clockHz=android.system.Os.sysconf(android.system.OsConstants._SC_CLK_TCK);
            check(clockHz>0,"process clock frequency");
            status.putLong("clockHz",clockHz);
            verifyMigration(ctx);
            verifyScreen(ctx);
            status.putString("energy","PASS");
            finish(Activity.RESULT_OK,status);
        } catch (Throwable ex) {
            status.putString("failure",android.util.Log.getStackTraceString(ex));
            finish(Activity.RESULT_CANCELED,status);
        }
    }

    private static void check(boolean ok,String message) {
        if(!ok)throw new AssertionError(message);
    }

    private void verifyMigration(Context context) {
        String test="migration-probe.db";
        context.deleteDatabase(test);
        try {
            try(SQLiteDatabase v1=context.openOrCreateDatabase(test,Context.MODE_PRIVATE,null)) {
                v1.execSQL("CREATE TABLE night(wall INTEGER PRIMARY KEY, day TEXT NOT NULL, duration INTEGER, snore INTEGER, voice INTEGER, cough INTEGER, ced INTEGER, interrupted INTEGER, error INTEGER, allowed INTEGER, signal INTEGER, states BLOB, lost INTEGER DEFAULT 0)");
                v1.execSQL("CREATE TABLE diary(day TEXT PRIMARY KEY, bed INTEGER, wake INTEGER, awake INTEGER, mood INTEGER, age INTEGER)");
                v1.execSQL("CREATE TABLE clip(id INTEGER PRIMARY KEY AUTOINCREMENT, wall INTEGER NOT NULL REFERENCES night(wall) ON DELETE CASCADE, offset INTEGER, mask INTEGER, pcm BLOB NOT NULL)");
                v1.execSQL("INSERT INTO night VALUES(1200,'2026-01-01',5000,1,0,0,0,0,0,1,1,X'0100',0)");
                v1.execSQL("INSERT INTO clip VALUES(1,1200,0,1,X'03040506')");
                v1.execSQL("INSERT INTO diary VALUES('2026-01-01',1380,420,40,2,1)");
                v1.setVersion(1);
            }
            try(NightBook db=new NightBook(context,test)) {
                check(db.getReadableDatabase().getVersion()==2,"schema upgrade");
                check(db.power(1200).isEmpty(),"old reports must not invent energy data");
                check(db.night(1200).snore==1 && db.night(1200).states[0]==1,"old report");
                check(db.pcm(1)[3]==6 && db.night(1200).clips==1,"old clip");
                check(db.entry(LocalDate.of(2026,1,1)).minutes()==440,"old diary");
                db.powerPoint(1200,sample(0,75,0));
                db.powerPoint(1200,sample(0,70,0));
                db.powerPoint(1200,sample(5000,69,0));
            }
            try(NightBook db=new NightBook(context,test)) {
                List<Point> points=db.power(1200);
                check(points.size()==2 && points.get(0).percent==70,"duplicate offset");
                check(points.get(1).ms==5000 && points.get(1).currentUa<0,"persist and order");
                db.removeNight(1200);
                check(db.power(1200).isEmpty() && db.pcm(1)==null,"delete related audio and energy");
                check(db.entry(LocalDate.of(2026,1,1))!=null,"keep check-in");
            }
            status.putString("migration","PASS");
        } finally {context.deleteDatabase(test);}
    }

    private static Point sample(long ms,int level,int source) {
        return new Point(ms,level,source,0,302+(int)(ms/INTERVAL_MS)%14,3830,level*42000,
                -35000,-44000,0,ms/500,ms,(int)(ms/600000),(int)(ms/14000),(int)(ms/975));
    }

    private void verifyScreen(Context ctx) throws Exception {
        NightBook db=NightBook.get(ctx);
        long wall=LocalDateTime.of(2025,2,10,23,15).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        long duration=8*HOUR_MS;
        // Reserved synthetic key belongs exclusively to this probe.
        db.removeNight(wall);
        MainActivity activity=null;
        try {
            db.getWritableDatabase().execSQL("INSERT INTO night(wall,day,duration,snore,voice,cough,ced,interrupted,error,allowed,signal) "+
                    "VALUES(?,'2025-02-11',?,1,0,0,0,0,0,0,1)",new Object[]{wall,duration});
            for(int i=0;i<=96;i++) db.powerPoint(wall,sample(i*INTERVAL_MS,86-i/12,UNPLUGGED));
            List<Point> points=db.power(wall);
            Report summary=new Report(points,duration,false);
            check(points.size()==97 && summary.perHour==1.0 && summary.dropUah==336000,"8 h fixture");
            activity=(MainActivity)startActivitySync(new Intent(ctx,MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            MainActivity screen=activity;
            java.lang.reflect.Method open=MainActivity.class.getDeclaredMethod("detail",long.class);
            open.setAccessible(true);
            onUi(()->{
                try {open.invoke(screen,wall);}
                catch(ReflectiveOperationException e) {throw new RuntimeException(e);}
            });
            waitForIdleSync();
            View root=screen.getWindow().getDecorView();
            onUi(()->{
                check(find(root,"86%  →  78%")!=null,"endpoint labels");
                check(find(root,"平均每小时下降")==null,"details should be collapsed");
                find(root,"电量详情").performClick();
            });
            waitForIdleSync();
            SystemClock.sleep(650);
            onUi(()->{
                check(find(root,"平均每小时下降 1.00")!=null,"rate label");
                PowerChart chart=chart(root);
                check(chart!=null && chart.getWidth()>0,"curve not attached");
                tap(chart,0);
                check(find(root,"23:15:00    86%")!=null,"select first point");
                tap(chart,chart.getWidth()-1);
                check(find(root,"07:15:00    78%")!=null,"select last point");
            });
            Bitmap bitmap=getUiAutomation().takeScreenshot();
            if(bitmap!=null) {
                try(FileOutputStream out=ctx.openFileOutput("energy-sample.png",Context.MODE_PRIVATE)) {
                    bitmap.compress(Bitmap.CompressFormat.PNG,100,out);
                } finally {bitmap.recycle();}
            }
            onUi(()->{
                find(root,"查看采集情况").performClick();
                check(find(root,"设备采样 97 次")!=null,"sampling count");
                check(find(root,"采集时长占比 100.0%")!=null,"coverage");
            });
            status.putString("curve","PASS");
            db.getWritableDatabase().delete("power_point","wall=?",new String[]{Long.toString(wall)});
            db.getWritableDatabase().execSQL("UPDATE night SET duration=30000, interrupted=1 WHERE wall=?",
                    new Object[]{wall});
            db.powerPoint(wall,sample(0,87,POWERED));
            onUi(()->{
                try { open.invoke(screen,wall); }
                catch(ReflectiveOperationException e) { throw new RuntimeException(e); }
                check(find(root,"仅一次采样")!=null,"single sample");
                check(find(root,"全程接电")==null,"incomplete record cannot prove continuous power");
                find(root,"电量详情").performClick();
                check(find(root,"记录不完整，仅显示")!=null,"interruption notice");
                check(find(root,"平均每小时下降")==null && chart(root)==null,"no extrapolation");
            });
            status.putString("recovery","PASS");
        } finally {
            if(activity!=null) {runOnMainSync(activity::finish);waitForIdleSync();}
            db.removeNight(wall);
        }
    }

    private static PowerChart chart(View root) {
        if(root instanceof PowerChart) return (PowerChart)root;
        if(root instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)root;
            for(int i=0;i<group.getChildCount();i++) {
                PowerChart found=chart(group.getChildAt(i));
                if(found!=null) return found;
            }
        }
        return null;
    }
    private static void tap(PowerChart chart,float x) {
        long now=SystemClock.uptimeMillis();
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}) {
            MotionEvent event=MotionEvent.obtain(now,now,action,x,chart.getHeight()/2f,0);
            try { chart.dispatchTouchEvent(event); }
            finally { event.recycle(); }
        }
    }

    private void onUi(Runnable action) {
        AtomicReference<Throwable> thrown=new AtomicReference<>();
        runOnMainSync(()->{try {action.run();}catch(Throwable t){thrown.set(t);}});
        if(thrown.get()!=null)throw new AssertionError(thrown.get());
    }
    private static View find(View root,String part) {
        if(root instanceof TextView && ((TextView)root).getText().toString().contains(part))return root;
        if(root instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)root;
            for(int i=0;i<group.getChildCount();i++) {
                View match=find(group.getChildAt(i),part);
                if(match!=null)return match;
            }
        }
        return null;
    }
}
