package dev.sleepdoctor.core;

/** Diary arithmetic. Unknown ages and incomplete data never receive a health label. */
public final class Rest {
    private Rest() {}
    public static int minutes(int bedtime,int wake,int awake) {
        if (bedtime<0 || bedtime>=1440 || wake<0 || wake>=1440 || awake<0) return -1;
        int elapsed=(wake-bedtime+1440)%1440;
        return elapsed>awake ? elapsed-awake : -1;
    }
    public static String guidance(int age, int minutes) {
        if (minutes<=0 || minutes>=1440 || age<1 || age>3) return "未评估";
        if (minutes<420) return "低于建议时长";
        if ((age==2 && minutes>540) || (age==3 && minutes>480)) return "超过参考范围";
        return "达到建议时长";
    }
    public static int longest(boolean[] entries) {
        int best=0, run=0;
        for (boolean day : entries) {
            run=day ? run+1 : 0;
            best=Math.max(best,run);
        }
        return best;
    }
}
