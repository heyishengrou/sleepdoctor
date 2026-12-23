package dev.sleepdoctor.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.Process;
import android.util.Log;

import java.util.concurrent.atomic.AtomicInteger;

import dev.sleepdoctor.core.PowerTrace;
import static dev.sleepdoctor.core.PowerTrace.*;

/** Owned by a single recording. No alarms, extra polling threads or wake locks. */
final class PowerMonitor implements AutoCloseable {
    private final Context app;
    private final PowerManager power;
    private final BatteryManager battery;
    private final long startCpu;
    private final PowerTrace.Schedule schedule=new PowerTrace.Schedule();
    private final AtomicInteger flags=new AtomicInteger();
    private final AtomicInteger thermalPeak=new AtomicInteger(UNKNOWN);
    private boolean registered;
    private Runnable stopThermal;
    private boolean disabled;

    private final BroadcastReceiver changes=new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String action=intent.getAction();
            if (Intent.ACTION_POWER_CONNECTED.equals(action)) {
                mark(SUPPLY_CHANGED | POWER_SEEN);
            } else if (Intent.ACTION_POWER_DISCONNECTED.equals(action)) {
                mark(SUPPLY_CHANGED);
            } else if (PowerManager.ACTION_POWER_SAVE_MODE_CHANGED.equals(action) && saver()) {
                mark(SAVER_SEEN);
            }
        }
    };

    static boolean enabled(Context context) {
        return context.getSharedPreferences("settings",Context.MODE_PRIVATE).getBoolean("powerReport",true);
    }

    PowerMonitor(Context context) {
        app=context.getApplicationContext();
        power=app.getSystemService(PowerManager.class);
        battery=app.getSystemService(BatteryManager.class);
        startCpu=Process.getElapsedCpuTime();
        IntentFilter filter=new IntentFilter(Intent.ACTION_POWER_CONNECTED);
        filter.addAction(Intent.ACTION_POWER_DISCONNECTED);
        filter.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
        try {
            if (Build.VERSION.SDK_INT>=33) app.registerReceiver(changes,filter,Context.RECEIVER_NOT_EXPORTED);
            else app.registerReceiver(changes,filter);
            registered=true;
        } catch (RuntimeException unsupported) {
            // Without change events a short charging period could go unnoticed.
            Log.w("PowerMonitor","Power changes unavailable");
        }
        if (power!=null && Build.VERSION.SDK_INT>=29) {
            try { stopThermal=Thermal.listen(power,thermalPeak); }
            catch (RuntimeException ignored) { /* Thermal reporting is optional. */ }
        }
    }

    private void mark(int value) { flags.getAndUpdate(old->old|value); }

    private boolean saver() {
        try { return power!=null && power.isPowerSaveMode(); }
        catch (RuntimeException unsupported) { return false; }
    }

    private int property(int property) {
        if (battery==null) return UNKNOWN;
        try {
            int result=battery.getIntProperty(property);
            // Before Android 9, unsupported integer properties could return zero.
            return result==0 && Build.VERSION.SDK_INT<28 ? UNKNOWN : result;
        } catch (RuntimeException unsupported) { return UNKNOWN; }
    }

    private int thermal() {
        int value=thermalPeak.getAndSet(UNKNOWN);
        if (power!=null && Build.VERSION.SDK_INT>=29) {
            try { value=Math.max(value,power.getCurrentThermalStatus()); }
            catch (RuntimeException ignored) { /* keep any observed peak */ }
        }
        return value;
    }

    private static final class Thermal {
        static Runnable listen(PowerManager power,AtomicInteger peak) {
            if (Build.VERSION.SDK_INT<29) return null;
            PowerManager.OnThermalStatusChangedListener listener=
                    status->peak.getAndUpdate(old->Math.max(old,status));
            power.addThermalStatusListener(listener);
            return ()->power.removeThermalStatusListener(listener);
        }
    }

    private Intent batteryState() {
        try {
            return app.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        } catch (RuntimeException unsupported) { return null; }
    }

    static int source(Intent state) {
        if (state==null || !state.getBooleanExtra(BatteryManager.EXTRA_PRESENT,true)) return UNKNOWN;
        int status=state.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
        return supply(state.getIntExtra(BatteryManager.EXTRA_PLUGGED,-1),
                status==BatteryManager.BATTERY_STATUS_CHARGING,
                status==BatteryManager.BATTERY_STATUS_DISCHARGING);
    }

    private Point snapshot(long elapsed, long samples, SharedPreferences summary) {
        int events=flags.getAndSet(0);
        if (saver()) events|=SAVER_SEEN;
        Intent b=batteryState();
        int charge=property(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
        int level=UNKNOWN,temp=UNKNOWN,voltage=UNKNOWN;
        if (b!=null && b.getBooleanExtra(BatteryManager.EXTRA_PRESENT,true)) {
            level=percentage(b.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),
                    b.getIntExtra(BatteryManager.EXTRA_SCALE,0));
            temp=b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,UNKNOWN);
            voltage=b.getIntExtra(BatteryManager.EXTRA_VOLTAGE,UNKNOWN);
        }
        return new Point(elapsed,level,registered?source(b):UNKNOWN,events,temp,voltage,charge,
                property(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW),
                property(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE),thermal(),
                Math.max(0,Process.getElapsedCpuTime()-startCpu),samples/16,
                summary.getLong("zero",0),summary.getInt("inferences",0),summary.getInt("windows",0));
    }

    /** Runs on the capture thread just after the parent checkpoint succeeds. */
    void checkpoint(NightBook db, long wall, SharedPreferences summary, long samples, boolean last) {
        if (disabled) return;
        long ms=summary.getLong("duration",0);
        if (!schedule.due(ms,flags.get()!=0,last)) return;
        try {
            db.powerPoint(wall,snapshot(ms,samples,summary));
        } catch (RuntimeException unavailable) {
            // Optional diagnostics must never terminate an otherwise working microphone session.
            disabled=true;
            Log.w("PowerMonitor","Device statistics unavailable for this session");
        }
    }

    @Override public void close() {
        if (registered) {
            try { app.unregisterReceiver(changes); } catch (RuntimeException ignored) {}
            registered=false;
        }
        if (stopThermal!=null) {
            try { stopThermal.run(); } catch (RuntimeException ignored) {}
            stopThermal=null;
        }
    }
}
