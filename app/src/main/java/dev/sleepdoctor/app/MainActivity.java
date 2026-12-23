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

public final class MainActivity extends Activity {
    private static final int WHITE = 0xffedf5f9, MUTE = 0xffa1b6c9, MINT = 0xff92e0d0;
    private static final int MIC = 10, NOTIFY = 11;
    private static final int FULL = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int AUTO = ViewGroup.LayoutParams.WRAP_CONTENT;
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView title, timer, hint, date, action;
    private LinearLayout report, body;
    private Updates updates;
    private TextView music;
    private TextView modelLink;
    private boolean startingMusic;
    private boolean pending, visible, authorized;
    private long displayed = -1;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            boolean recording = NightService.running;
            boolean finishing = NightService.stopping;
            if (recording || NightService.failed) pending = false;
            boolean busy = recording || pending;
            if (modelLink != null) modelLink.setVisibility(busy || finishing ? View.GONE : View.VISIBLE);
            title.setText(finishing ? R.string.finishing : recording ? R.string.recording :
                    pending ? R.string.starting : R.string.ready);
            long start = NightService.started;
            timer.setText(clock(recording && start > 0 ? (SystemClock.elapsedRealtime() - start)/1000 : 0));
            if (Ambience.playing) startingMusic = false;
            boolean listening = Ambience.playing || startingMusic;
            action.setEnabled(!pending && !finishing && !listening);
            action.setAlpha(listening ? .4f : 1f);
            music.setVisibility(busy ? View.GONE : View.VISIBLE);
            music.setEnabled(!startingMusic);
            music.setText(Ambience.playing ? getString(R.string.playing,getString(Ambience.sound),
                    clock(Math.max(0,Ambience.until-SystemClock.elapsedRealtime())/1000)) : getString(R.string.music_link));
            action.setText(recording ? R.string.stop : R.string.start);
            int icon = recording ? R.drawable.stop : R.drawable.mic;
            if (!Objects.equals(action.getTag(), icon)) {
                action.setTag(icon);
                action.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
                action.setBackground(button(recording ? 0xffffd4bf : MINT));
            }
            hint.setText(listening ? R.string.stop_first : NightService.failed ? R.string.failed :
                    recording && NightService.zeroRun >= 3 ? R.string.no_input : R.string.privacy);
            report.setVisibility(busy ? View.GONE : View.VISIBLE);
            if (busy) displayed = -1;
            else renderReport();
            if (busy || listening) main.postDelayed(this, 1000);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        else getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xff091422);
        scroll.setVerticalScrollBarEnabled(false);
        body = column();
        scroll.addView(body);
        FrameLayout sky = new FrameLayout(this);
        sky.addView(new LakeView(this), FULL, FULL);
        LinearLayout bar = row();
        TextView brand = label("sleepDoctor", 22, WHITE);
        brand.setTypeface(Typeface.SERIF, Typeface.ITALIC);
        bar.addView(brand, new LinearLayout.LayoutParams(0, AUTO, 1));
        date = label("", 13, 0xffc3d5e4);
        bar.addView(date);
        sky.addView(bar, FULL, AUTO);
        int height = Math.max(244, Math.min(368, (int)(getResources().getConfiguration().screenHeightDp*.41f)));
        body.addView(sky, FULL, dp(height));
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            bar.setPadding(dp(26), insets.getSystemWindowInsetTop()+dp(12), dp(26), 0);
            body.setPadding(0, 0, 0, dp(24)+insets.getSystemWindowInsetBottom());
            return insets;
        });

        title = label("", 16, MINT);
        title.setLetterSpacing(.12f);
        title.setGravity(Gravity.CENTER);
        body.addView(title);
        timer = label("", 51, WHITE);
        timer.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        timer.setFontFeatureSettings("tnum");
        timer.setLetterSpacing(.04f);
        timer.setGravity(Gravity.CENTER);
        timer.setAutoSizeTextTypeUniformWithConfiguration(26, 51, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        body.addView(timer, spaced(FULL, 5));
        action = label("", 18, 0xff102534);
        action.setTypeface(Typeface.DEFAULT_BOLD);
        action.setCompoundDrawablePadding(dp(10));
        action.setPaddingRelative(dp(60), dp(16), dp(60), dp(16));
        action.setMinHeight(dp(58));
        action.setGravity(Gravity.CENTER);
        action.setFocusable(true);
        action.setOnClickListener(v -> {
            if (NightService.running) {
                NightService.requestStop(this);
                action.setEnabled(false);
            } else {
                new AlertDialog.Builder(this).setTitle(R.string.consent_title)
                        .setMessage(R.string.consent_body).setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.proceed, (d, which) -> permissions()).show();
            }
        });
        body.addView(action, spaced(AUTO, 20));
        hint = label("", 13, MUTE);
        hint.setGravity(Gravity.CENTER);
        body.addView(hint, spaced(AUTO, 13));
        music = label("",15,MINT);
        music.setGravity(Gravity.CENTER);
        music.setBackground(surface(0xff142c3c,24));
        music.setMinHeight(dp(48));
        music.setPadding(dp(20),dp(8),dp(20),dp(8));
        music.setFocusable(true);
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
        body.addView(music, spaced(AUTO, 15));
        if ("gray".equals(BuildConfig.BUILD_TYPE)) {
            modelLink = label("", 14, MINT);
            modelLink.setMinHeight(dp(48));
            modelLink.setGravity(Gravity.CENTER);
            modelLink.setFocusable(true);
            modelLink.setOnClickListener(v -> chooseModel());
            body.addView(modelLink, spaced(FULL, 3));
            showModel();
        }
        report = column();
        report.setGravity(Gravity.START);
        report.setPadding(dp(20), dp(12), dp(20), dp(20));
        GradientDrawable card = surface(0xff112135, 24);
        card.setStroke(dp(1), 0xff20384e);
        report.setBackground(card);
        body.addView(report, spaced(FULL, 18));
        if ("gray".equals(BuildConfig.BUILD_TYPE)) {
            TextView version = label("", 14, MINT);
            version.setMinHeight(dp(48));
            version.setGravity(Gravity.CENTER);
            version.setFocusable(true);
            body.addView(version, spaced(FULL, 9));
            updates = new Updates(this, version);
        }
        setContentView(scroll);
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
        date.setText(new SimpleDateFormat("M月d日  EEE", Locale.CHINA).format(new Date()));
        NightService.recover(this);
        if (authorized) begin();
        update();
    }

    @Override protected void onPause() {
        visible = false;
        main.removeCallbacks(refresh);
        super.onPause();
    }

    private void update() {
        main.removeCallbacks(refresh);
        if (visible) refresh.run();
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
            startForegroundService(new Intent(this, NightService.class));
        } catch (RuntimeException ex) {
            pending = false;
            NightService.failed = true;
        }
        update();
    }

    private void renderReport() {
        SharedPreferences prefs = NightService.store(this);
        long wall = prefs.getLong("wall", 0);
        if (displayed == wall) return;
        displayed = wall;
        report.removeAllViews();
        LinearLayout header = row();
        header.setMinimumHeight(dp(46));
        header.addView(label(getString(R.string.recent), 17, WHITE), new LinearLayout.LayoutParams(0,AUTO,1));
        report.addView(header, FULL, AUTO);
        if (wall == 0) {
            report.addView(label(getString(R.string.empty), 14, MUTE));
            return;
        }
        TextView delete = label(getString(R.string.remove), 14, 0xffffbda7);
        delete.setGravity(Gravity.CENTER);
        delete.setMinHeight(dp(48));
        delete.setMinWidth(dp(48));
        delete.setFocusable(true);
        delete.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle(R.string.delete_title)
                .setMessage(R.string.delete_body).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.remove, (d,i) -> {
                    prefs.edit().clear().apply();
                    renderReport();
                }).show());
        header.addView(delete);
        String when = new SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(new Date(wall));
        report.addView(label(when + "   ·   " + getString(R.string.duration,
                clock(prefs.getLong("duration",0)/1000)), 13, MUTE));
        if (prefs.getBoolean("interrupted", false)) {
            report.addView(label(getString(R.string.cut_short), 14, 0xffffbe99));
        }
        long measured = prefs.getLong("measured",0), zero = prefs.getLong("zero",0);
        float peak = prefs.getFloat("peak", Float.NaN);
        LinearLayout stats = row();
        stats.setPadding(0, dp(20), 0, dp(16));
        stat(stats, R.string.measured, clock(measured));
        stat(stats, R.string.silent, clock(zero));
        stat(stats, R.string.level, Float.isNaN(peak) ? "—" : String.format(Locale.ROOT, "%.1f dBFS", peak));
        report.addView(stats, FULL, AUTO);
        if (prefs.getBoolean("modelError",false)) {
            report.addView(label(getString(R.string.model_error),14,0xffffbe99));
        } else if (measured > 0 && prefs.contains("inferences")) {
            LinearLayout events = row();
            events.setPadding(0,dp(4),0,dp(16));
            stat(events,R.string.snore,String.valueOf(prefs.getInt("snore",0)));
            stat(events,R.string.voice,String.valueOf(prefs.getInt("voice",0)));
            stat(events,R.string.cough,String.valueOf(prefs.getInt("cough",0)));
            report.addView(events,FULL,AUTO);
            int detail = prefs.getBoolean("ced", false) ? R.string.ced_inferences : R.string.inferences;
            report.addView(label(getString(detail, prefs.getInt("inferences",0),
                    prefs.getInt("windows",0)),12,MUTE));
            report.addView(label(getString(R.string.candidates),13,MUTE));
        }
        int note = measured > 0 ? R.string.report_note : zero > 0 ? R.string.zero_note : R.string.short_note;
        report.addView(label(getString(note), 13, MUTE));
    }

    private void stat(LinearLayout parent, int name, String value) {
        LinearLayout item = column();
        TextView caption = label(getString(name), 12, MUTE);
        TextView number = label(value, 15, MINT);
        caption.setGravity(Gravity.CENTER);
        number.setGravity(Gravity.CENTER);
        number.setAutoSizeTextTypeUniformWithConfiguration(10, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        item.addView(caption);
        item.addView(number);
        parent.addView(item, new LinearLayout.LayoutParams(0,AUTO,1));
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
