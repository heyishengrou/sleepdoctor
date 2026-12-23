package dev.sleepdoctor.core;

import java.util.List;

/** Measurements refer to the whole device unless explicitly labelled as process counters.
 * Times are relative to the recording's monotonic start, including time asleep. */
public final class PowerTrace {
    private PowerTrace() {}

    public static final long INTERVAL_MS = 5 * 60_000L;
    public static final long HOUR_MS = 3_600_000L;
    public static final long MAX_GAP_MS = INTERVAL_MS + 35_000;
    public static final int UNKNOWN = Integer.MIN_VALUE;
    public static final int UNPLUGGED = 0, POWERED = 1;
    public static final int SUPPLY_CHANGED = 1, POWER_SEEN = 2, SAVER_SEEN = 4;

    public static int percentage(int level, int scale) {
        if (level < 0 || scale <= 0 || level > scale) return UNKNOWN;
        return (int)Math.round(100.0 * level / scale);
    }

    /** At least one affirmative charging or connected signal excludes a discharge interval. */
    public static int supply(int plugged, boolean charging, boolean discharging) {
        if (plugged > 0 || charging) return POWERED;
        if (plugged == 0 || discharging) return UNPLUGGED;
        return UNKNOWN;
    }

    public static final class Point {
        public final long ms;
        public final int percent, source, flags, tempDeciC, voltageMv, chargeUah;
        public final int currentUa, averageUa, thermal;
        public final long cpuMs, capturedMs, zeroSeconds;
        public final int inferences, windows;

        public Point(long ms, int percent, int source, int flags, int tempDeciC, int voltageMv,
                     int chargeUah, int currentUa, int averageUa, int thermal,
                     long cpuMs, long capturedMs, long zeroSeconds, int inferences, int windows) {
            this.ms=ms;
            this.percent=percent>=0 && percent<=100 ? percent : UNKNOWN;
            this.source=source==POWERED || source==UNPLUGGED ? source : UNKNOWN;
            this.flags=flags;
            this.tempDeciC=tempDeciC>=-500 && tempDeciC<=1000 ? tempDeciC : UNKNOWN;
            this.voltageMv=voltageMv>0 ? voltageMv : UNKNOWN;
            this.chargeUah=chargeUah>0 ? chargeUah : UNKNOWN;
            this.currentUa=currentUa;
            this.averageUa=averageUa;
            this.thermal=thermal>=0 && thermal<=6 ? thermal : UNKNOWN;
            this.cpuMs=cpuMs;
            this.capturedMs=capturedMs;
            this.zeroSeconds=zeroSeconds;
            this.inferences=inferences;
            this.windows=windows;
        }

        public boolean has(int mask) { return (flags & mask)!=0; }
        public boolean validLevel() { return percent!=UNKNOWN; }
    }

    /** Single producer. Check on existing audio checkpoints only. Events never create alarms. */
    public static final class Schedule {
        private long next;
        public boolean due(long elapsed, boolean changed, boolean finished) {
            if (elapsed<0) return false;
            if (elapsed>=next) {
                next=(elapsed / INTERVAL_MS+1)*INTERVAL_MS;
                return true;
            }
            return changed || finished;
        }
    }

    public static boolean unpluggedSpan(Point a, Point b) {
        long width=b.ms-a.ms;
        return width>0 && width<=MAX_GAP_MS && a.validLevel() && b.validLevel()
                && a.source==UNPLUGGED && b.source==UNPLUGGED
                && !b.has(SUPPLY_CHANGED|POWER_SEEN);
    }

    /** No interpolation over missing samples, no negative consumption, no app-attribution. */
    public static final class Report {
        public final Point first, last;
        public final long dischargeMs, dropUah;
        public final int dropPoints, peakDeciC, peakThermal;
        public final boolean sawPower, sawSaver, chargingOnly, gap, rebound, incomplete;
        public final double perHour, coverage;

        public Report(List<Point> rows, long sessionMs, boolean interrupted) {
            if (rows.isEmpty()) throw new IllegalArgumentException("Empty trace");
            first=rows.get(0);last=rows.get(rows.size()-1);
            int peak=UNKNOWN, hot=UNKNOWN, drop=0;
            long eligible=0, used=0;
            boolean counter=true, power=false, saving=false, rising=false, missing=false, pluggedOnly=true;
            Point prev=null;
            for (Point p : rows) {
                peak=Math.max(peak,p.tempDeciC);
                hot=Math.max(hot,p.thermal);
                power|=p.source==POWERED || p.has(POWER_SEEN|SUPPLY_CHANGED);
                saving|=p.has(SAVER_SEEN);
                pluggedOnly &= p.source==POWERED && !p.has(SUPPLY_CHANGED);
                missing |= !p.validLevel() || p.source==UNKNOWN;
                if (prev!=null) {
                    long width=p.ms-prev.ms;
                    if (width<=0 || width>MAX_GAP_MS) missing=true;
                    if (unpluggedSpan(prev,p)) {
                        if (p.percent>prev.percent) rising=true;
                        eligible+=width;
                        drop+=prev.percent-p.percent;
                        if (p.chargeUah==UNKNOWN || prev.chargeUah==UNKNOWN ||
                                p.chargeUah>prev.chargeUah) counter=false;
                        else used+=(long)prev.chargeUah-p.chargeUah;
                    }
                }
                prev=p;
            }
            incomplete=interrupted || first.ms!=0 || last.ms!=sessionMs || rows.size()<2;
            sawPower=power;sawSaver=saving;gap=missing;rebound=rising;
            chargingOnly=pluggedOnly && !incomplete && !missing;
            peakDeciC=peak;peakThermal=hot;
            dischargeMs=eligible;
            boolean reliable=!incomplete && !missing && !rising && eligible>0;
            dropPoints=reliable ? drop : UNKNOWN;
            dropUah=reliable && counter && used>0 ? used : UNKNOWN;
            // A one-point change in a short session gives a misleading hourly extrapolation.
            perHour=reliable && eligible>=HOUR_MS && drop>0
                    ? drop*(double)HOUR_MS/eligible : Double.NaN;
            coverage=sessionMs>0 && last.ms==sessionMs && last.capturedMs>=0
                    ? Math.min(100,100.0*last.capturedMs/sessionMs) : Double.NaN;
        }
    }
}
