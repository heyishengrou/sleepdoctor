package dev.sleepdoctor.core;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static dev.sleepdoctor.core.PowerTrace.*;
import static org.junit.jupiter.api.Assertions.*;

class PowerTraceTest {
    private static Point row(long ms,int pct,int source,int flags,int charge) {
        return new Point(ms,pct,source,flags,310,4000,charge,-200000,-199000,0,
                ms/10,ms,0,0,0);
    }
    private static Point unplugged(long ms,int pct) {
        return row(ms,pct,UNPLUGGED,0,UNKNOWN);
    }
    private static Report report(Point... points) {
        return new Report(Arrays.asList(points),points[points.length-1].ms,false);
    }
    @Test void scaleSupportsValidZeroAndRejectsSuspectReadings() {
        assertEquals(0,percentage(0,100));
        assertEquals(34,percentage(17,50));
        assertEquals(100,percentage(Integer.MAX_VALUE,Integer.MAX_VALUE));
        assertEquals(UNKNOWN,percentage(1,0));
        assertEquals(UNKNOWN,percentage(101,100));
        assertEquals(UNKNOWN,percentage(-1,100));
        Point p=new Point(0,321,8,0,1870,-1,0,UNKNOWN,UNKNOWN,8,0,0,0,0,0);
        assertEquals(UNKNOWN,p.percent);
        assertEquals(UNKNOWN,p.source);
        assertEquals(UNKNOWN,p.chargeUah);
        assertEquals(UNKNOWN,p.tempDeciC);
        assertEquals(UNKNOWN,p.voltageMv);
        assertEquals(UNKNOWN,p.thermal);
    }
    @Test void powerConnectionsTakePrecedenceOverStatus() {
        assertEquals(POWERED,supply(4,false,true));
        assertEquals(POWERED,supply(0,true,false));
        assertEquals(UNPLUGGED,supply(-1,false,true));
        assertEquals(UNKNOWN,supply(-1,false,false));
        assertEquals(UNPLUGGED,supply(0,false,false));
    }
    @Test void scheduleTracksElapsedTimeWithoutDriftOrCatchUpBursts() {
        Schedule s=new Schedule();
        assertTrue(s.due(0,false,false));
        assertFalse(s.due(30000,false,false));
        assertTrue(s.due(60000,true,false));
        assertTrue(s.due(301234,false,false));
        assertTrue(s.due(600010,false,false));
        assertTrue(s.due(1540000,false,false));
        assertFalse(s.due(1570000,false,false));
        assertTrue(s.due(1571000,false,true));
    }
    @Test void eightHourTraceIsSparseAndUsesDevicePointsPerHour() {
        List<Point> points=new ArrayList<>();
        Schedule schedule=new Schedule();
        for(long ms=0;ms<=8*HOUR_MS;ms+=30000) {
            if(schedule.due(ms,false,ms==8*HOUR_MS)) {
                int hours=(int)(ms/HOUR_MS);
                points.add(row(ms,85-hours,UNPLUGGED,hours==5?SAVER_SEEN:0,4000000-hours*50000));
            }
        }
        assertEquals(97,points.size());
        Report r=new Report(points,8*HOUR_MS,false);
        assertEquals(8,r.dropPoints);
        assertEquals(400000,r.dropUah);
        assertEquals(1.0,r.perHour);
        assertTrue(r.sawSaver);
        assertFalse(r.sawPower);
        assertEquals(100,r.coverage);
    }
    @Test void aPlugCycleWithinOneIntervalIsNotMistakenForDischarge() {
        Report r=report(unplugged(0,68),row(300000,66,0,POWER_SEEN|SUPPLY_CHANGED,UNKNOWN),
                unplugged(600000,65));
        assertTrue(r.sawPower);
        assertEquals(300000,r.dischargeMs);
        assertEquals(1,r.dropPoints);
        assertTrue(Double.isNaN(r.perHour));
    }
    @Test void chargingAndTransitionIntervalsNeverCountTowardsHourlyRate() {
        List<Point> points=new ArrayList<>();
        for (int i=0;i<7;i++)points.add(unplugged(i*INTERVAL_MS,70-i));
        points.add(row(7*INTERVAL_MS,73,POWERED,POWER_SEEN,2000000));
        points.add(row(8*INTERVAL_MS,90,POWERED,0,2400000));
        for(int i=9;i<=15;i++)points.add(unplugged(i*INTERVAL_MS,98-i));
        Report r=new Report(points,15*INTERVAL_MS,false);
        assertEquals(12,r.dropPoints);
        assertEquals(HOUR_MS,r.dischargeMs);
        assertEquals(12.0,r.perHour);
        assertTrue(r.sawPower);
        assertFalse(r.chargingOnly);
        assertEquals(UNKNOWN,r.dropUah);
    }
    @Test void shortSessionOrUnchangedGaugeNeverClaimsZeroEnergy() {
        Report shortRun=report(unplugged(0,65),unplugged(900,64));
        assertEquals(1,shortRun.dropPoints);
        assertTrue(Double.isNaN(shortRun.perHour));
        List<Point> flat=new ArrayList<>();
        for(int i=0;i<=12;i++)flat.add(unplugged(i*INTERVAL_MS,65));
        assertTrue(Double.isNaN(new Report(flat,HOUR_MS,false).perHour));
        Report plugged=report(row(0,80,1,0,3000000),row(45000,83,1,0,3100000));
        assertTrue(plugged.chargingOnly);
        assertEquals(UNKNOWN,plugged.dropPoints);
        assertEquals(0,plugged.dischargeMs);
    }
    @Test void gapsClockErrorsReboundsAndIncompleteRecoveryAreHandled() {
        Point a=unplugged(0,85),b=unplugged(300000,84);
        for(Report r:Arrays.asList(report(a),report(a,unplugged(MAX_GAP_MS+1,80)),
                report(a,unplugged(300000,86)),report(a,unplugged(300000,UNKNOWN)),
                report(a,b,a),new Report(Arrays.asList(a,b),300000,true),
                new Report(Arrays.asList(a,b),301000,false))) {
            assertEquals(UNKNOWN,r.dropPoints);
            assertTrue(Double.isNaN(r.perHour));
        }
    }
    @Test void recordsPeakTemperatureAndCapturesEvenWithUnsupportedCounters() {
        Point first=unplugged(0,80);
        Point peak=new Point(10000,79,0,0,358,UNKNOWN,UNKNOWN,UNKNOWN,UNKNOWN,3,500,9500,3,1,4);
        Report r=report(first,peak);
        assertEquals(358,r.peakDeciC);
        assertEquals(3,r.peakThermal);
        assertEquals(95.0,r.coverage);
        assertEquals(UNKNOWN,r.dropUah);
        assertEquals(1,r.dropPoints);
    }
    @Test void onePluggedReadingCannotEstablishThatTheWholeSessionWasPowered() {
        Point first=row(0,99,POWERED,0,UNKNOWN);
        Point last=row(300000,100,POWERED,0,UNKNOWN);
        assertTrue(report(first,last).chargingOnly);
        assertFalse(report(first).chargingOnly);
        assertFalse(new Report(Arrays.asList(first,last),300000,true).chargingOnly);
        assertFalse(report(first,row(400000,100,POWERED,0,UNKNOWN)).chargingOnly);
        Report disconnected=report(unplugged(0,80),row(300000,79,UNPLUGGED,SUPPLY_CHANGED,UNKNOWN));
        assertTrue(disconnected.sawPower);
        assertEquals(0,disconnected.dischargeMs);
    }
    @Test void inconsistentCounterDoesNotInvalidatePercentage() {
        Report r=report(row(0,77,0,0,3200000),row(300000,76,0,0,3204000));
        assertEquals(1,r.dropPoints);
        assertEquals(UNKNOWN,r.dropUah);
    }
}
