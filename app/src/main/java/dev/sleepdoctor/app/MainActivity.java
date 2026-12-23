package dev.sleepdoctor.app;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;

import java.text.SimpleDateFormat;
import java.util.*;

import java.time.*;
import java.time.format.DateTimeFormatter;
import dev.sleepdoctor.core.Rest;
import dev.sleepdoctor.core.NightAudio;
import dev.sleepdoctor.core.PowerTrace;
import static dev.sleepdoctor.app.NightBook.*;

public final class MainActivity extends Activity {
    private static final int WHITE=0xffeef5fb,MUTE=0xffa7bbcf,MINT=0xff90e4ce,
            GOLD=0xffffc28c,BLUE=0xffa9c4ff,INK=0xff091422,CARD=0xff12253b;
    private static final int MIC=10, NOTIFY=11, FULL=-1, AUTO=-2;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final String[] moodNames={"疲惫","一般","舒畅"};
    private final String[] ages={"暂不评估","18–60 岁","61–64 岁","65 岁及以上"};
    private final String[] targets={"","至少 7 小时","7–9 小时","7–8 小时"};
    private boolean visible,authorized,pending,startingMusic,saveClips;
    private int page,previous,period=7;
    private long selected;
    private LocalDate date=LocalDate.now(),last=LocalDate.now();
    private NightBook db;
    private ClipPlayer player;
    private LinearLayout body,nav;
    private ScrollView scroll;
    private TextView timer,action,hint,music,modelLink;
    private Updates updates;
    private boolean active;
    private final Runnable refresh=this::update;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        db=NightBook.get(this);
        player=new ClipPlayer(this);
        NightService.recover(this);
        if(state!=null) {
            page=state.getInt("page");previous=state.getInt("previous");selected=state.getLong("selected");
            date=LocalDate.parse(state.getString("day"));last=LocalDate.parse(state.getString("last"));
            period=state.getInt("period",7);
        }
        if(NightService.running) page=0;
        LinearLayout root=column();
        root.setBackgroundColor(INK);
        scroll=new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        body=column();scroll.addView(body);
        root.addView(scroll,new LinearLayout.LayoutParams(FULL,0,1));
        nav=row();nav.setBackgroundColor(0xff0e1e30);
        root.addView(nav,FULL,AUTO);
        root.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                    i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());
            return i;
        });
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        else root.setFitsSystemWindows(true);
        setContentView(root);
        if(Build.VERSION.SDK_INT>=33)getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0,this::back);
        render();
    }
    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putInt("page",page);b.putInt("previous",previous);b.putLong("selected",selected);
        b.putString("day",date.toString());b.putString("last",last.toString());b.putInt("period",period);
    }
    // API 33+ registers OnBackInvokedCallback above. This override serves API 26–32.
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Override public void onBackPressed(){back();}
    private void back() {
        if(page==4)go(previous);
        else if(page!=0)go(0);
        else moveTaskToBack(true);
    }
    private void go(int target){page=target;render();}
    private void detail(long wall){previous=page;selected=wall;go(4);}
    private void render() {
        player.close();
        body.removeAllViews();nav.removeAllViews();
        body.setPadding(0,0,0,dp(22));
        active=NightService.running||pending;
        String[] tabs={"今晚","日历","趋势","设置"};
        int[] icons={R.drawable.tab_night,R.drawable.tab_date,R.drawable.tab_trend,R.drawable.tab_settings};
        for(int i=0;i<tabs.length;i++){
            final int id=i;
            boolean focus=(page==4?previous:page)==i;
            TextView tab=link(tabs[i],12,focus?MINT:MUTE,v->go(id));
            android.graphics.drawable.Drawable icon=getDrawable(icons[i]).mutate();
            icon.setTint(focus?MINT:MUTE);
            tab.setCompoundDrawablesWithIntrinsicBounds(null,icon,null,null);
            tab.setCompoundDrawablePadding(dp(4));
            tab.setPadding(0,dp(10),0,dp(9));
            tab.setSelected(focus);
            nav.addView(tab,weight());
        }
        nav.setVisibility(active?View.GONE:View.VISIBLE);
        if(page==0) home();
        else if(page==1) calendar();
        else if(page==2) trends();
        else if(page==3) settings();
        else report();
        scroll.scrollTo(0,0);
        update();
    }
    private void home() {
        FrameLayout sky=new FrameLayout(this);
        sky.addView(new LakeView(this),FULL,FULL);
        LinearLayout bar=row();
        TextView logo=label("sleepDoctor",22,WHITE);
        logo.setTypeface(Typeface.SERIF,Typeface.ITALIC);
        bar.addView(logo,weight());
        bar.addView(label(fmt(LocalDate.now(),"M月d日  EEE"),14,WHITE));
        bar.setPadding(dp(22),dp(14),dp(22),0);sky.addView(bar,FULL,AUTO);
        body.addView(sky,FULL,dp(active?285:198));
        if(active) {
            body.addView(center("正在聆听夜间声音",17,MINT));
            timer=center("",46,WHITE);
            timer.setTypeface(Typeface.create("sans-serif-light",Typeface.NORMAL));
            timer.setFontFeatureSettings("tnum");
            body.addView(timer);
        } else {
            TextView greeting=strong("今晚，好好睡一觉",23,WHITE);
            greeting.setGravity(Gravity.CENTER);
            body.addView(greeting);
        }
        hint=label("",13,MUTE);hint.setGravity(Gravity.CENTER);body.addView(hint,spaced(AUTO,7));
        action=link(active?"结束监测":"开始监测",18,INK,v->{
            if(NightService.running){NightService.requestStop(this);action.setEnabled(false);}
            else consent();
        });
        action.setTypeface(Typeface.DEFAULT_BOLD);
        action.setCompoundDrawablesWithIntrinsicBounds(active?R.drawable.stop:R.drawable.mic,0,0,0);
        action.setCompoundDrawablePadding(dp(10));
        action.setBackground(button(active?0xffffc8aa:MINT));
        action.setMinHeight(dp(56));
        action.setPaddingRelative(dp(26),dp(8),dp(26),dp(8));
        body.addView(action,spaced(FULL,18));
        if(active)return;
        music=link("",14,BLUE,v->{});
        music.setOnClickListener(v -> {
            if (Ambience.playing) {
                stopService(new Intent(this,Ambience.class));
                return;
            }
            new AlertDialog.Builder(this).setTitle(R.string.relax)
                    .setItems(new String[]{getString(R.string.waves), getString(R.string.rain)},(dialog,index) ->
                            new AlertDialog.Builder(this).setTitle(R.string.timer_title)
                                    .setItems(R.array.durations,(d,i) -> play(index==0,new int[]{15,30,60}[i]))
                                    .show()).show();
        });

        body.addView(music,spaced(FULL,4));
        LinearLayout check=card();
        Diary today=db.entry(LocalDate.now());
        header(check,today==null?"晨起打卡":"今日已打卡",today==null?"去打卡  ›":"编辑  ›",v->edit(LocalDate.now()));
        check.addView(label(today==null?"记下睡了多久、醒来时的感受。":duration(today.minutes())+"   ·   "+moodNames[today.mood],14,today==null?MUTE:MINT));
        section("最近监测","全部历史  ›",v->{date=LocalDate.now();go(1);});
        List<Night> recent=db.recent();
        if(recent.isEmpty()) notice("还没有夜间记录","开始监测后，这里将显示声音时间轴和可回听的片段。");
        else for(Night n:recent)nightRow(n);
    }

    private void consent() {
        CheckBox option=new CheckBox(this);
        option.setText("仅本次保存命中的声音片段");
        option.setPadding(dp(6),dp(10),dp(12),dp(10));
        LinearLayout box=column();box.setPadding(dp(18),0,dp(14),0);box.addView(option);
        new AlertDialog.Builder(this).setTitle(R.string.consent_title).setMessage(R.string.consent_body)
                .setView(box).setNegativeButton("取消",null)
                .setPositiveButton(R.string.proceed,(d,i)->{saveClips=option.isChecked();permissions();}).show();
    }

    private void settings() {
        title("设置","监测与隐私");
        LinearLayout box=card();
        if("gray".equals(BuildConfig.BUILD_TYPE)) {
            modelLink=link("",15,MINT,v->chooseModel());
            box.addView(modelLink,FULL,AUTO);showModel();
        }
        CheckBox power=new CheckBox(this);
        power.setText("记录监测期间的整机电量");
        power.setTextSize(15);
        power.setTextColor(WHITE);
        power.setMinHeight(dp(48));
        power.setChecked(PowerMonitor.enabled(this));
        power.setOnCheckedChangeListener((v,enabled)->getSharedPreferences("settings",0)
                .edit().putBoolean("powerReport",enabled).apply());
        box.addView(power,FULL,AUTO);
        note(box,"从下次监测起生效。电量、电池温度和采集情况保存在本机，随监测报告一起删除。");
        note(box,"开始监测时可单独允许保存声音片段。未勾选时不保存录音。");
        note(box,"短片段可能包含同住者的声音。每次最多 20 段，每段最长 12 秒。本机保留最近 120 段，超出时自动移除最早的片段。");
        note(box,"在日历中打开报告可删除单段或整次监测。打卡可单独删除。睡眠记录与音频仅保存在本机。");
        if("gray".equals(BuildConfig.BUILD_TYPE)) {
            TextView version=link("",15,MINT,v->{});
            body.addView(version,spaced(FULL,10));
            updates=new Updates(this,version);
        }
        notice("关于睡眠建议","参考 CDC 成人每日睡眠时长与 NHLBI 睡眠呼吸暂停症状说明。仅供生活记录，不用于诊断。手机声音无法确定深睡、浅睡或 REM。");
    }

    private void update() {
        main.removeCallbacks(refresh);
        if(!visible)return;
        if(NightService.running||NightService.failed)pending=false;
        if(NightService.completed!=0 && !NightService.running) {
            long wall=NightService.completed;NightService.completed=0;
            if(page==0){previous=0;selected=wall;go(4);return;}
        }
        if(active!=(NightService.running||pending)) {render();return;}
        if(Ambience.playing)startingMusic=false;
        boolean listening=Ambience.playing||startingMusic;
        if(page==0) {
            action.setEnabled(!pending&&!NightService.stopping&&!listening);
            action.setAlpha(action.isEnabled()?1:.45f);
            if(active) {
                timer.setText(clock(NightService.started>0?(SystemClock.elapsedRealtime()-NightService.started)/1000:0));
                hint.setText(NightService.stopping?"正在生成报告…":NightService.zeroRun>=3?"暂无声音信号，请检查麦克风":"锁屏后仍在监测");
            } else {
                hint.setText(NightService.storageError?"存储空间不足或记录写入失败":NightService.failed?getString(R.string.failed):
                        listening?getString(R.string.stop_first):"声音在本机分析  ·  可选择保存片段");
                music.setText(Ambience.playing?getString(R.string.playing,getString(Ambience.sound),
                    clock(Math.max(0,Ambience.until-SystemClock.elapsedRealtime())/1000)):getString(R.string.music_link));
            }
        }
        if(active||listening)main.postDelayed(refresh,1000);
    }
    private void showModel() {
        boolean ced = getSharedPreferences("settings", MODE_PRIVATE).getBoolean("ced", false);
        modelLink.setText(ced ? R.string.mode_ced : R.string.mode_yamnet);
    }

    private void chooseModel() {
        if (pending || NightService.running || NightService.stopping) return;
        SharedPreferences settings = getSharedPreferences("settings", MODE_PRIVATE);
        new AlertDialog.Builder(this).setTitle(R.string.mode_title)
                .setSingleChoiceItems(R.array.modes, settings.getBoolean("ced", false) ? 1 : 0,
                        (dialog, index) -> {
                            if (!pending && !NightService.running && !NightService.stopping) {
                                settings.edit().putBoolean("ced", index == 1).apply();
                                showModel();
                            }
                            dialog.dismiss();
                        })
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void play(boolean waves, int minutes) {
        if (!visible || pending || NightService.running) return;
        try {
            startForegroundService(new Intent(this,Ambience.class).putExtra("waves",waves)
                    .putExtra("minutes",minutes));
            startingMusic = true;
            music.postDelayed(() -> { startingMusic = false; update(); }, 2500);
            update();
        } catch (RuntimeException ex) {
            Toast.makeText(this,R.string.music_error,Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (updates != null) updates.save(code, result, data);
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        NightService.recover(this);
        if (authorized) begin();
        update();
    }

    @Override protected void onPause() {
        visible = false;
        player.close();
        main.removeCallbacks(refresh);
        super.onPause();
    }

    private void permissions() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC);
        } else if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                !getSharedPreferences("settings", MODE_PRIVATE).getBoolean("askedNotifications", false)) {
            getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("askedNotifications", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFY);
        } else {
            authorized = true;
            if (visible) begin();
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if (grants.length == 0) return;
        if (code == MIC && grants[0] != PackageManager.PERMISSION_GRANTED) {
            new AlertDialog.Builder(this).setMessage(R.string.permission_denied)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.settings, (d,i) -> startActivity(new Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:"+getPackageName()))))
                    .show();
        } else if (code == MIC || code == NOTIFY) {
            permissions();
        }
    }

    private void begin() {
        authorized = false;
        if (NightService.running || pending) return;
        NightService.failed = false;
        try {
            pending = true;
            startForegroundService(new Intent(this, NightService.class).putExtra("clips",saveClips));
        } catch (RuntimeException ex) {
            pending = false;
            NightService.failed = true;
        }
        update();
    }


    private void calendar() {
        title("睡眠日历","记录按结束日期归档  ·  点日期查阅");
        LinearLayout box=card();
        LocalDate first=date.withDayOfMonth(1),end=first.plusMonths(1).minusDays(1);
        LocalDate today=LocalDate.now();
        arrows(box,fmt(date,"yyyy 年 M 月"),()->{date=first.minusMonths(1);render();},()->{
            date=first.plusMonths(1);render();
        },end.isBefore(today),this::pickDate);
        Set<LocalDate> nights=db.monitored(first,end);
        Map<LocalDate,Diary> diary=db.entries(first,end);
        LinearLayout weekdays=row();box.addView(weekdays,FULL,AUTO);
        for(char ch:"一二三四五六日".toCharArray()){
            TextView t=label(String.valueOf(ch),12,MUTE);t.setGravity(Gravity.CENTER);t.setMinHeight(dp(30));
            weekdays.addView(t,weight());
        }
        int offset=first.getDayOfWeek().getValue()-1;
        for(int i=0;i<end.getDayOfMonth()+offset;i+=7) {
            LinearLayout line=row();box.addView(line,FULL,AUTO);
            for(int j=0;j<7;j++) {
                LocalDate d=first.plusDays(i+j-offset);
                boolean inside=!d.isBefore(first)&&!d.isAfter(end);
                boolean focus=date.equals(d);
                boolean checked=diary.containsKey(d);
                String flags=(checked?"✓":"")+(nights.contains(d)?"•":"");
                TextView cell=link(inside?d.getDayOfMonth()+"\n"+flags:"",14,focus?INK:
                        d.isAfter(today)?0xff556a82:checked?MINT:nights.contains(d)?BLUE:WHITE,
                        v->{date=d;render();});
                cell.setMinHeight(dp(44));cell.setEnabled(inside&&!d.isAfter(today));
                if(focus)cell.setBackground(surface(MINT,15));
                else if(d.equals(today)&&inside)cell.setBackground(surface(0xff274359,15));
                if(inside)cell.setContentDescription(d.toString()+(checked?" 已打卡":"")+(nights.contains(d)?" 有监测":""));
                line.addView(cell,weight());
            }
        }
        note(box,"✓ 已打卡   • 有监测     本月打卡 "+diary.size()+" 天");
        Diary entry=diary.get(date);
        section(fmt(date,"M月d日  EEE"),entry==null?"补记打卡  ›":"编辑打卡  ›",v->edit(date));
        if(entry!=null)assessment(entry,true);
        List<Night> rows=db.nights(date);
        if(rows.isEmpty())notice("当天没有监测","仍可手动打卡，记录自己的睡眠感受。");
        for(Night n:rows)nightRow(n);
        List<Night> recent=db.recent();
        recent.removeIf(n->n.day.equals(date));
        if(!recent.isEmpty())section("最近监测","回到今天",v->{date=LocalDate.now();render();});
        for(Night n:recent)nightRow(n);
    }
    private void pickDate() {
        DatePickerDialog picker=new DatePickerDialog(this,(v,y,m,d)->{
            date=LocalDate.of(y,m+1,d);render();
        },date.getYear(),date.getMonthValue()-1,date.getDayOfMonth());
        picker.getDatePicker().setMaxDate(System.currentTimeMillis());picker.show();
    }

    private void edit(LocalDate day) {
        Diary old=db.entry(day);
        int[] times=old==null?new int[]{1380,420}:new int[]{old.bed,old.wake};
        LinearLayout form=column();form.setPadding(dp(22),0,dp(22),0);
        LinearLayout line=row();form.addView(line,FULL,AUTO);
        for(int i=0;i<2;i++) {
            int k=i;
            String prefix=i==0?"入睡  ":"醒来  ";
            TextView t=link(prefix+hm(times[i]),16,MINT,v->{});
            t.setOnClickListener(v->new TimePickerDialog(this,(x,h,m)->{
                times[k]=h*60+m;t.setText(String.format(Locale.CHINA,"%s%s",prefix,hm(times[k])));
            },times[k]/60,times[k]%60,true).show());
            line.addView(t,weight());
        }
        note(form,"按醒来日打卡。点击修改时间，入睡晚于醒来按跨夜计算。请确认实际时间。");
        EditText awake=new EditText(this);awake.setHint("夜间清醒合计（分钟，默认 0）");
        awake.setTextSize(14);awake.setSingleLine(true);
        awake.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        if(old!=null)awake.setText(String.valueOf(old.awake));
        form.addView(awake,FULL,AUTO);
        note(form,"醒来感觉如何？");
        RadioGroup feeling=new RadioGroup(this);
        feeling.setOrientation(LinearLayout.HORIZONTAL);
        for(int i=0;i<3;i++) {
            RadioButton radio=new RadioButton(this);radio.setId(View.generateViewId());radio.setText(moodNames[i]);
            feeling.addView(radio,new RadioGroup.LayoutParams(0,dp(48),1));
        }
        if(old!=null)feeling.check(feeling.getChildAt(old.mood).getId());
        form.addView(feeling,FULL,AUTO);
        note(form,"年龄段（成人时长参考，可不选）");
        Spinner age=new Spinner(this);
        age.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,ages));
        age.setSelection(old==null?getSharedPreferences("settings",0).getInt("age",0):old.age);
        form.addView(age,FULL,dp(50));
        ScrollView pane=new ScrollView(this);pane.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(fmt(day,"M月d日")+" · 睡眠打卡")
                .setView(pane).setNegativeButton("取消",null).setPositiveButton("保存打卡",null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            int minutes=0;
            if(awake.length()>0) {
                try {minutes=Integer.parseInt(awake.getText().toString());}
                catch(NumberFormatException ex){minutes=-1;}
            }
            int mood=feeling.indexOfChild(feeling.findViewById(feeling.getCheckedRadioButtonId()));
            if(mood<0){toast("请先选择醒来时的感受");return;}
            Diary entry=new Diary(day,times[0],times[1],minutes,mood,age.getSelectedItemPosition());
            if(entry.minutes()<1) {awake.setError("时间不能相同，清醒时长应短于卧床时间");return;}
            if(day.equals(LocalDate.now()) && times[1]>LocalTime.now().toSecondOfDay()/60) {
                toast("醒来时间不能晚于现在");return;
            }
            db.checkIn(entry);
            getSharedPreferences("settings",0).edit().putInt("age",entry.age).apply();
            dialog.dismiss();date=day;
            if(page==0)go(1);else render();
        });
    }

    private void assessment(Diary entry,boolean deletable) {
        LinearLayout b=card();
        int mins=entry.minutes();
        String rating=Rest.guidance(entry.age,mins);
        b.addView(strong(duration(mins)+"   ·   "+moodNames[entry.mood],21,WHITE));
        note(b,hm(entry.bed)+"  —  "+hm(entry.wake)+"     清醒 "+entry.awake+" 分钟");
        if(entry.age>0) {
            accent(b,rating+"   ·   "+targets[entry.age],mins<420?GOLD:MINT);
            if(mins<420)note(b,"距离 7 小时还差 "+duration(420-mins)+"。试着固定起床时间，今晚为睡眠多留些时间。");
            else if(entry.mood==0)note(b,"时长之外，也要留意夜间觉醒和白天困倦。如果持续疲惫，建议咨询医生。");
            else note(b,"保持规律作息，睡前半小时放下电子设备，观察次日感受。");
            note(b,"按打卡估算  ·  CDC "+ages[entry.age]+" 每日建议，不含未记录的午睡。");
        } else note(b,"未选择成人年龄段，仅展示打卡记录。");
        if(deletable)b.addView(link("删除打卡",13,GOLD,v->confirm("删除当天打卡？","保留监测报告和声音片段。",()->{
            db.removeDiary(entry.day);render();
        })));
    }

    private void trends() {
        title("睡眠趋势","按打卡与监测记录回顾作息");
        LinearLayout toggle=row();toggle.setBackground(surface(CARD,22));body.addView(toggle,spaced(FULL,14));
        for(int days:new int[]{7,30}) {
            TextView item=link(days+" 天",15,days==period?INK:MUTE,v->{period=days;last=LocalDate.now();render();});
            if(days==period)item.setBackground(surface(MINT,22));
            toggle.addView(item,weight());
        }
        LocalDate first=last.minusDays(period-1);
        LinearLayout box=card();
        arrows(box,fmt(first,"yy.MM.dd")+" – "+fmt(last,"MM.dd"),()->{last=last.minusDays(period);render();},
                ()->{last=last.plusDays(period);render();},last.isBefore(LocalDate.now()),()->{last=LocalDate.now();render();});
        Map<LocalDate,Diary> entries=db.entries(first,last);
        int[] hours=new int[period], moods=new int[period];boolean[] marks=new boolean[period];
        int total=0,shortDays=0,rated=0,tired=0;
        for(int i=0;i<period;i++){
            Diary d=entries.get(first.plusDays(i));if(d==null)continue;
            hours[i]=d.minutes();moods[i]=d.mood+1;marks[i]=true;total+=hours[i];
            if(d.mood==0)tired++;
            if(d.age!=0){rated++;if(hours[i]<420)shortDays++;}
        }
        LinearLayout line=row();box.addView(line,FULL,AUTO);
        stat(line,"已打卡",entries.size()+" 天");stat(line,"最长连续",Rest.longest(marks)+" 天");
        stat(line,"有监测",db.monitored(first,last).size()+" 天");
        int[] snores=db.snoring(first,period);
        if(entries.isEmpty()){
            soundTrend(first,snores);
            notice("这段时间还没有打卡","按真实入睡和醒来时间打卡，生成睡眠时长和晨起感受趋势。");
            body.addView(link("去日历补记  ›",16,MINT,v->{date=last;go(1);}),spaced(FULL,8));return;
        }
        graph("平均睡眠   "+duration(total/entries.size()),hours,false,first);
        graph("晨起感受   ·   疲惫 "+tired+" 天",moods,true,first);
        soundTrend(first,snores);
        LinearLayout advice=card();advice.addView(strong("本期回顾",17,WHITE));
        if(rated>0)note(advice,"已选择成人年龄段的 "+rated+" 天中，有 "+shortDays+" 天记录的睡眠不足 7 小时。");
        if(shortDays>0)note(advice,"试着每天在相近时间睡觉和起床，留足休息时间。");
        if(tired>0)note(advice,"若经常醒来仍疲惫、白天困倦，或伴随响鼾和憋醒，请咨询医生。");
        note(advice,"按醒来日计算，空白表示未打卡。图表不将缺失记录计为零，点按图表可查看当天。");
    }
    private void soundTrend(LocalDate first,int[] data){
        int sum=0,valid=0;
        for(int n:data)if(n>=0){valid++;sum+=n;}
        if(valid==0)return;
        LinearLayout b=card();b.addView(strong("疑似鼾声   ·   共 "+sum+" 次",17,WHITE));
        NightChart graph=new NightChart(this).snoring(data);
        graph.onPoint(i->{date=first.plusDays(i);go(1);});
        b.addView(graph,FULL,dp(110));
        axis(b,fmt(first,"M/d"),fmt(first.plusDays(period/2),"M/d"),fmt(last,"M/d"));
        note(b,"同日多次监测合计，空白表示无有效记录。监测长短和模型会影响次数，不能用来判断严重程度。");
    }
    private void graph(String heading,int[] values,boolean mood,LocalDate first){
        LinearLayout b=card();b.addView(strong(heading,17,WHITE));
        NightChart graph=new NightChart(this).series(values,mood);
        graph.onPoint(i->{date=first.plusDays(i);go(1);});
        b.addView(graph,FULL,dp(mood?104:148));
        axis(b,fmt(first,"M/d"),fmt(first.plusDays(period/2),"M/d"),fmt(last,"M/d"));
    }

    private void report() {
        Night n=db.night(selected);
        if(n==null){go(0);return;}
        LinearLayout top=row();body.addView(top,spaced(FULL,10));
        top.addView(link("‹  返回",15,MINT,v->back()));
        top.addView(center("夜间报告",18,WHITE),weight());
        top.addView(link("删除",14,GOLD,v->confirm("删除本次监测？","将同时删除对应的声音片段和电量记录，保留当天打卡。",()->{
            db.removeNight(n.wall);back();
        })));
        LinearLayout b=card();
        b.addView(label(fmt(n.day,"yyyy 年 M 月 d 日")+"    ·    "+(n.ced?"CED-tiny":"YAMNet"),13,MUTE));
        accent(b,"监测 "+elapsed(n.duration),WHITE);
        note(b,at(n.wall)+"  —  "+at(n.wall+n.duration)+"    ·    监测时长不代表睡眠时长");
        if(n.interrupted)note(b,getString(R.string.cut_short));
        if(n.error)note(b,"分类异常，结果可能不完整。");
        if(!n.signal)note(b,"未获得完整的有效信号，请检查麦克风或录制时间。");
        if(n.signal && !n.error) {
            LinearLayout counts=row();b.addView(counts,FULL,AUTO);
            stat(counts,"疑似鼾声",n.snore+" 次");stat(counts,"夜间人声",n.voice+" 次");stat(counts,"疑似咳嗽",n.cough+" 次");
        }
        if(n.states.length>0) {
            LinearLayout chart=card();
            chart.addView(strong("声音状态",17,WHITE));
            int missing=0,snoring=0,voices=0;
            for(int value:n.states) {
                if(value==NightAudio.MISSING)missing++;
                if((value&NightAudio.SNORE)!=0)snoring++;
                if((value&NightAudio.VOICE)!=0)voices++;
            }
            if(missing==n.states.length)note(chart,"全程无信号，无法判断声音状态。");
            else {
                if(snoring+voices>0) {
                    note(chart,"鼾声窗口约 "+elapsed((long)snoring*n.windowMs())+
                        "   ·   人声窗口约 "+elapsed((long)voices*n.windowMs()));
                } else note(chart,"有效时段内未检出鼾声或人声。");
                if(missing>0)note(chart,"无信号约 "+elapsed((long)missing*n.windowMs())+"，已标为灰色。");
            }
            NightChart view=new NightChart(this).timeline(n);
            TextView point=label("点按时间轴查看状态",13,MUTE);
            view.onPoint(i->point.setText(String.format(Locale.CHINA,"%s   %s",at(n.wall+(long)i*n.windowMs()),NightChart.describe(n.states[i]))));
            chart.addView(view,FULL,dp(84));
            axis(chart,at(n.wall),"",at(n.wall+(long)n.states.length*n.windowMs()));
            LinearLayout keys=row();chart.addView(keys,FULL,AUTO);
            keys.addView(label("● 鼾声   ",12,GOLD));keys.addView(label("● 人声或咳嗽   ",12,BLUE));
            keys.addView(label("● 无目标   ",12,MINT));keys.addView(label("● 无信号",12,0xff8396ad));
            chart.addView(point,FULL,AUTO);
            note(chart,"柱高表示该时段的目标声音占比。仅凭声音不能判断睡眠阶段或确认梦话。");
        }
        section("片段回放",n.clips+" 段",null);
        if(n.lost)notice("部分片段未保存","请检查设备剩余空间。");
        if(n.clips==0)notice("没有可回放的片段",!n.allowed?"本次未开启片段保存。开始监测时可勾选，仅本次有效。":"片段可能未命中、已删除或超出保留上限。");
        else {
            LinearLayout clips=card();
            for(Clip clip:db.clips(n.wall)){
                LinearLayout line=row();clips.addView(line,FULL,AUTO);
                String name=NightChart.describe(clip.mask);
                TextView play=link("▶   "+name+"\n     "+at(n.wall+clip.offset)+"   ·   "+String.format(Locale.CHINA,"%.1f 秒",clip.length/1000f),14,MINT,v->{
                    if(NightService.running||Ambience.playing)toast("请先停止监测或助眠声");
                    else player.play(name,db.pcm(clip.id));
                });
                play.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);play.setMinHeight(dp(64));line.addView(play,weight());
                line.addView(link("删除",13,GOLD,v->confirm("删除这个片段？","仅删除声音，识别统计会保留。",()->{db.removeClip(clip.id);render();})));
            }
            note(clips,"相邻命中可以合并，单次最多保存 20 段。播放前请注意周围环境和音量。");
        }
        Diary entry=db.entry(n.day);
        List<PowerTrace.Point> power=db.power(n.wall);
        if(!power.isEmpty())new PowerCard(card(),n,power);
        section("睡眠感受",entry==null?"去打卡  ›":"编辑  ›",v->edit(n.day));
        if(entry!=null)assessment(entry,false);
        else notice("还没有当天的打卡","填写入睡、醒来时间和清醒分钟，查看时长评估。");
        if(n.snore>0)notice("留意呼吸感受","如果经常响鼾、睡时呼吸停顿、憋醒或白天嗜睡，建议咨询医生。声音记录不能诊断呼吸暂停。");
    }

    private void nightRow(Night n) {
        LinearLayout b=card();
        b.setFocusable(true);b.setOnClickListener(v->detail(n.wall));
        LinearLayout line=row();
        line.addView(strong(fmt(n.day,"M月d日  EEE"),16,WHITE),weight());
        line.addView(label("监测 "+elapsed(n.duration)+"   ›",14,MINT));b.addView(line,FULL,AUTO);
        String status=n.interrupted?"监测中断":n.error?"分类不可用":!n.signal?"有效信号不足":
            "鼾声 "+n.snore+"   人声 "+n.voice+"   片段 "+n.clips;
        note(b,at(n.wall).substring(0,5)+" – "+at(n.wall+n.duration).substring(0,5)+"    ·    "+status);
    }
    private String at(long ms){return new SimpleDateFormat("HH:mm:ss",Locale.CHINA).format(new Date(ms));}
    private String fmt(LocalDate d,String pattern){return d.format(DateTimeFormatter.ofPattern(pattern,Locale.CHINA));}
    private String hm(int min){return String.format(Locale.ROOT,"%02d:%02d",min/60,min%60);}
    private String elapsed(long ms){return ms<60000?Math.round(ms/1000d)+" 秒":duration((int)(ms/60000));}
    private String duration(int m){return (m>=60?m/60+" 小时 ":"")+(m%60!=0?m%60+" 分":"");}
    private void toast(String text){Toast.makeText(this,text,Toast.LENGTH_SHORT).show();}
    private void confirm(String title,String text,Runnable yes) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(text).setNegativeButton("取消",null)
                .setPositiveButton("删除",(d,i)->yes.run()).show();
    }
    private LinearLayout.LayoutParams weight(){return new LinearLayout.LayoutParams(0,AUTO,1);}
    private TextView center(String text,int size,int color) {
        TextView t=label(text,size,color);t.setGravity(Gravity.CENTER);return t;
    }
    private TextView link(String text,int size,int color,View.OnClickListener cb) {
        TextView t=center(text,size,color);t.setMinHeight(dp(48));t.setMinWidth(dp(44));t.setFocusable(true);
        t.setOnClickListener(cb);return t;
    }
    private TextView strong(String text,int size,int color) {
        TextView t=label(text,size,color);t.setTypeface(Typeface.DEFAULT_BOLD);return t;
    }
    private void title(String name,String subtitle) {
        body.addView(strong(name,28,WHITE),spaced(FULL,20));body.addView(label(subtitle,14,MUTE),spaced(FULL,6));
    }
    private void header(LinearLayout b,String text,String more,View.OnClickListener click) {
        LinearLayout h=row();h.addView(strong(text,17,WHITE),weight());
        h.addView(click==null?label(more,14,MUTE):link(more,14,MINT,click));b.addView(h,FULL,AUTO);
    }
    private void section(String text,String more,View.OnClickListener click) {
        LinearLayout b=column();body.addView(b,spaced(FULL,16));header(b,text,more,click);
    }
    private void arrows(LinearLayout parent,String title,Runnable prev,Runnable next,boolean enabled,Runnable jump) {
        LinearLayout r=row();parent.addView(r,FULL,AUTO);
        TextView back=link("‹",28,MINT,v->prev.run());back.setContentDescription("上一周期");r.addView(back);
        r.addView(link(title,16,WHITE,v->jump.run()),weight());
        TextView forward=link("›",28,enabled?MINT:0xff445a70,v->next.run());
        forward.setEnabled(enabled);forward.setContentDescription("下一周期");r.addView(forward);
    }
    private LinearLayout card() {
        LinearLayout box=column();box.setGravity(Gravity.START);
        box.setPadding(dp(17),dp(14),dp(17),dp(17));box.setBackground(surface(CARD,21));
        body.addView(box,spaced(FULL,12));return box;
    }
    private void note(LinearLayout box,String text) {
        TextView t=label(text,14,MUTE);t.setPadding(0,dp(7),0,0);t.setLineSpacing(dp(3),1);box.addView(t,FULL,AUTO);
    }
    private void accent(LinearLayout box,String text,int color) {
        TextView t=strong(text,18,color);t.setPadding(0,dp(12),0,0);box.addView(t,FULL,AUTO);
    }
    private void notice(String heading,String text){
        LinearLayout b=card();b.addView(strong(heading,16,WHITE));note(b,text);
    }
    private void axis(LinearLayout b,String left,String center,String right) {
        LinearLayout l=row();b.addView(l,FULL,AUTO);
        l.addView(label(left,12,MUTE));l.addView(center(center,12,MUTE),weight());l.addView(label(right,12,MUTE));
    }
    private void stat(LinearLayout line,String name,String text) {
        LinearLayout stack=column();stack.setPadding(0,dp(14),0,0);
        stack.addView(center(name,13,MUTE));stack.addView(center(text,17,MINT));line.addView(stack,weight());
    }
    private static String clock(long seconds) {
        return String.format(Locale.ROOT,"%02d:%02d:%02d", seconds/3600, seconds/60%60, seconds%60);
    }

    private LinearLayout row() {
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        return line;
    }

    private LinearLayout column() {
        LinearLayout stack = new LinearLayout(this);
        stack.setOrientation(LinearLayout.VERTICAL);
        stack.setGravity(Gravity.CENTER_HORIZONTAL);
        return stack;
    }

    private TextView label(String text, int size, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(color);
        view.setTextSize(size);
        return view;
    }

    private GradientDrawable surface(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private RippleDrawable button(int color) {
        return new RippleDrawable(android.content.res.ColorStateList.valueOf(0x35091422),
                surface(color, 32), null);
    }

    private LinearLayout.LayoutParams spaced(int width, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width,AUTO);
        lp.setMargins(dp(22), dp(top), dp(22), 0);
        return lp;
    }

    private int dp(int amount) { return Math.round(amount * getResources().getDisplayMetrics().density); }
}
