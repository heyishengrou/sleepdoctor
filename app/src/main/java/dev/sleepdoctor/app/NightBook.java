package dev.sleepdoctor.app;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import java.time.*;
import java.util.*;
import dev.sleepdoctor.core.Rest;
import dev.sleepdoctor.core.PowerTrace;

/** Private to this app. The session key is its original start time in ms. */
final class NightBook extends SQLiteOpenHelper {
    private static NightBook shared;
    static synchronized NightBook get(Context c) {
        if (shared==null) shared=new NightBook(c.getApplicationContext());
        return shared;
    }
    NightBook(Context c) { this(c,"nights.db"); }
    NightBook(Context c,String name) { super(c,name,null,2); }
    @Override public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
        try (Cursor cursor=db.rawQuery("PRAGMA secure_delete=ON",null)) { cursor.moveToFirst(); }
    }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE night(wall INTEGER PRIMARY KEY, day TEXT NOT NULL, duration INTEGER, snore INTEGER, voice INTEGER, cough INTEGER, ced INTEGER, interrupted INTEGER, error INTEGER, allowed INTEGER, signal INTEGER, states BLOB, lost INTEGER DEFAULT 0)");
        db.execSQL("CREATE INDEX night_date ON night(day)");
        db.execSQL("CREATE TABLE clip(id INTEGER PRIMARY KEY AUTOINCREMENT, wall INTEGER NOT NULL REFERENCES night(wall) ON DELETE CASCADE, offset INTEGER, mask INTEGER, pcm BLOB NOT NULL)");
        db.execSQL("CREATE INDEX clip_parent ON clip(wall)");
        db.execSQL("CREATE TABLE diary(day TEXT PRIMARY KEY, bed INTEGER, wake INTEGER, awake INTEGER, mood INTEGER, age INTEGER)");
        createPowerTable(db);
    }
    private static void createPowerTable(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE power_point("+
                "wall INTEGER NOT NULL REFERENCES night(wall) ON DELETE CASCADE,"+
                "elapsed INTEGER NOT NULL,level INTEGER,source INTEGER,flags INTEGER,temp INTEGER,"+
                "voltage INTEGER,charge INTEGER,current_ua INTEGER,average_ua INTEGER,thermal INTEGER,"+
                "cpu INTEGER,captured INTEGER,zero_secs INTEGER,inferences INTEGER,windows INTEGER,"+
                "PRIMARY KEY(wall,elapsed)) WITHOUT ROWID");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion) {
        if (oldVersion==1 && newVersion==2) createPowerTable(db);
        else throw new IllegalStateException("Missing sleep history migration");
    }
    void powerPoint(long wall,PowerTrace.Point p) {
        getWritableDatabase().execSQL("INSERT OR REPLACE INTO power_point(wall,elapsed,level,source,flags,"+
                "temp,voltage,charge,current_ua,average_ua,thermal,cpu,captured,zero_secs,inferences,windows) "+
                "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",new Object[]{wall,p.ms,p.percent,p.source,p.flags,
                p.tempDeciC,p.voltageMv,p.chargeUah,p.currentUa,p.averageUa,p.thermal,
                p.cpuMs,p.capturedMs,p.zeroSeconds,p.inferences,p.windows});
    }
    List<PowerTrace.Point> power(long wall) {
        List<PowerTrace.Point> list=new ArrayList<>();
        try (Cursor c=getReadableDatabase().rawQuery("SELECT elapsed,level,source,flags,temp,voltage,"+
                "charge,current_ua,average_ua,thermal,cpu,captured,zero_secs,inferences,windows "+
                "FROM power_point WHERE wall=? ORDER BY elapsed",key(wall))) {
            while (c.moveToNext()) list.add(new PowerTrace.Point(c.getLong(0),c.getInt(1),c.getInt(2),
                    c.getInt(3),c.getInt(4),c.getInt(5),c.getInt(6),c.getInt(7),c.getInt(8),
                    c.getInt(9),c.getLong(10),c.getLong(11),c.getLong(12),c.getInt(13),c.getInt(14)));
        }
        return list;
    }
    static LocalDate day(long ms) {
        return Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate();
    }
    private static String[] key(long value) { return new String[]{Long.toString(value)}; }
    private static String[] key(LocalDate date) { return new String[]{date.toString()}; }

    void save(SharedPreferences prefs, byte[] states, boolean allowed, boolean lost) {
        long wall=prefs.getLong("wall",0);
        if (wall<=0) return;
        long duration=prefs.getLong("duration",0);
        ContentValues row=new ContentValues();
        row.put("wall",wall);
        row.put("duration",duration);
        row.put("day",day(wall+duration).toString());
        for (String name : new String[]{"snore","voice","cough"}) row.put(name,prefs.getInt(name,0));
        row.put("ced",prefs.getBoolean("ced",false));
        row.put("signal",prefs.getLong("measured",0)>0);
        row.put("error",prefs.getBoolean("modelError",false));
        row.put("interrupted",prefs.getBoolean("interrupted",false) || prefs.getBoolean("active",false));
        if (states!=null) {
            row.put("states",states);
            row.put("allowed",allowed);
            row.put("lost",lost);
        }
        SQLiteDatabase db=getWritableDatabase();
        if (db.update("night",row,"wall=?",key(wall))==0) db.insertOrThrow("night",null,row);
    }

    void recover(SharedPreferences prefs) {
        long wall=prefs.getLong("wall",0);
        if (wall==0) return;
        if (night(wall)==null) save(prefs,null,false,false);
        prefs.edit().clear().apply();
    }

    void clip(long wall,long offset,int mask,byte[] bytes) {
        ContentValues row=new ContentValues();
        row.put("wall",wall); row.put("offset",offset); row.put("mask",mask); row.put("pcm",bytes);
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            db.insertOrThrow("clip",null,row);
            db.execSQL("DELETE FROM clip WHERE id IN (SELECT id FROM clip ORDER BY id DESC LIMIT -1 OFFSET 120)");
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    static final class Night {
        final long wall,duration;
        final int snore,voice,cough,clips;
        final boolean ced,interrupted,error,allowed,signal,lost;
        final LocalDate day;
        final byte[] states;
        Night(Cursor c) {
            wall=c.getLong(0); duration=c.getLong(1); day=LocalDate.parse(c.getString(2));
            snore=c.getInt(3); voice=c.getInt(4); cough=c.getInt(5);
            ced=c.getInt(6)!=0; interrupted=c.getInt(7)!=0; error=c.getInt(8)!=0;
            allowed=c.getInt(9)!=0; signal=c.getInt(10)!=0; lost=c.getInt(11)!=0;
            clips=c.getInt(12); states=c.isNull(13)?new byte[0]:c.getBlob(13);
        }
        int windowMs() { return ced?3000:975; }
    }
    private List<Night> read(String where, String[] args, boolean detail) {
        List<Night> results=new ArrayList<>();
        String sql="SELECT wall,duration,day,snore,voice,cough,ced,interrupted,error,allowed,signal,lost,"+
                "(SELECT COUNT(*) FROM clip WHERE clip.wall=night.wall),"+(detail?"states":"NULL")+" FROM night "+where;
        try(Cursor c=getReadableDatabase().rawQuery(sql,args)) {
            while(c.moveToNext()) results.add(new Night(c));
        }
        return results;
    }
    Night night(long wall) {
        List<Night> rows=read("WHERE wall=?",key(wall),true);
        return rows.isEmpty()?null:rows.get(0);
    }
    List<Night> recent() { return read("ORDER BY wall DESC LIMIT 5",null,false); }
    int[] snoring(LocalDate first,int period) {
        int[] counts=new int[period];Arrays.fill(counts,-1);
        String sql="SELECT day,SUM(snore) FROM night WHERE signal=1 AND error=0 AND duration>=CASE WHEN ced=1 THEN 3000 ELSE 975 END AND day BETWEEN ? AND ? GROUP BY day";
        try(Cursor c=getReadableDatabase().rawQuery(sql,new String[]{first.toString(),first.plusDays(period-1).toString()})) {
            while(c.moveToNext())counts[(int)(LocalDate.parse(c.getString(0)).toEpochDay()-first.toEpochDay())]=c.getInt(1);
        }
        return counts;
    }
    List<Night> nights(LocalDate date) { return read("WHERE day=? ORDER BY wall DESC",key(date),false); }
    Set<LocalDate> monitored(LocalDate first,LocalDate last) {
        Set<LocalDate> days=new HashSet<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT DISTINCT day FROM night WHERE day BETWEEN ? AND ?",
                new String[]{first.toString(),last.toString()})) {
            while(c.moveToNext()) days.add(LocalDate.parse(c.getString(0)));
        }
        return days;
    }

    static final class Clip {
        final long id,offset;
        final int mask,length;
        Clip(Cursor c) {
            id=c.getLong(0); offset=c.getLong(1); mask=c.getInt(2); length=c.getInt(3)/32;
        }
    }
    List<Clip> clips(long wall) {
        List<Clip> rows=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,offset,mask,length(pcm) FROM clip WHERE wall=? ORDER BY offset",key(wall))) {
            while(c.moveToNext()) rows.add(new Clip(c));
        }
        return rows;
    }
    byte[] pcm(long id) {
        try(Cursor c=getReadableDatabase().rawQuery("SELECT pcm FROM clip WHERE id=?",key(id))) {
            return c.moveToFirst()?c.getBlob(0):null;
        }
    }
    void removeClip(long id) { getWritableDatabase().delete("clip","id=?",key(id)); }
    void removeNight(long wall) { getWritableDatabase().delete("night","wall=?",key(wall)); }
    void removeDiary(LocalDate day) { getWritableDatabase().delete("diary","day=?",key(day)); }

    static final class Diary {
        final LocalDate day;
        final int bed,wake,awake,mood,age;
        Diary(LocalDate day,int bed,int wake,int awake,int mood,int age) {
            this.day=day; this.bed=bed; this.wake=wake; this.awake=awake; this.mood=mood; this.age=age;
        }
        int minutes() { return Rest.minutes(bed,wake,awake); }
    }
    void checkIn(Diary d) {
        if (d.minutes()<=0 || d.day.isAfter(LocalDate.now())) throw new IllegalArgumentException();
        ContentValues row=new ContentValues();
        row.put("day",d.day.toString()); row.put("bed",d.bed); row.put("wake",d.wake);
        row.put("awake",d.awake); row.put("mood",d.mood); row.put("age",d.age);
        getWritableDatabase().replaceOrThrow("diary",null,row);
    }
    Map<LocalDate,Diary> entries(LocalDate first, LocalDate last) {
        Map<LocalDate,Diary> result=new TreeMap<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT day,bed,wake,awake,mood,age FROM diary WHERE day BETWEEN ? AND ?",
                new String[]{first.toString(),last.toString()})) {
            while(c.moveToNext()) {
                LocalDate day=LocalDate.parse(c.getString(0));
                result.put(day,new Diary(day,c.getInt(1),c.getInt(2),c.getInt(3),c.getInt(4),c.getInt(5)));
            }
        }
        return result;
    }
    Diary entry(LocalDate day) { return entries(day,day).get(day); }
}
