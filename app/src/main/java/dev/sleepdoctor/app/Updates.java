package dev.sleepdoctor.app;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

/** Manual loopback-only channel. No audio, session metadata or identifiers leave the device. */
final class Updates {
    private static final String ROOT = "http://127.0.0.1:18435/";
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final int SAVE = 102;
    private final Activity screen;
    private final TextView link;
    private JSONObject offer;

    Updates(Activity screen, TextView link) {
        this.screen = screen;
        this.link = link;
        idle();
        link.setOnClickListener(v -> check());
    }

    private void idle() {
        link.setEnabled(true);
        link.setText(screen.getString(R.string.update_link, BuildConfig.VERSION_NAME));
    }

    private void check() {
        link.setEnabled(false);
        link.setText(R.string.checking);
        IO.execute(() -> {
            try {
                ByteArrayOutputStream json = new ByteArrayOutputStream();
                request("version.json", json, 4096);
                JSONObject meta = new JSONObject(json.toString(StandardCharsets.UTF_8.name()));
                if (!meta.getString("packageName").equals(screen.getPackageName())
                        || !meta.getString("sha256").matches("[a-f0-9]{64}")
                        || !meta.getString("versionName").matches("[a-zA-Z0-9.-]{1,48}")
                        || meta.getLong("bytes") <= 0 || meta.getLong("bytes") > 100_000_000L
                        || meta.getInt("versionCode") < 1) throw new IOException();
                screen.runOnUiThread(() -> show(meta));
            } catch (Exception ex) {
                message(R.string.update_offline);
            }
        });
    }

    private void show(JSONObject meta) {
        if (screen.isFinishing() || screen.isDestroyed()) return;
        idle();
        if (meta.optInt("versionCode") <= BuildConfig.VERSION_CODE) {
            message(R.string.current_version);
            return;
        }
        new AlertDialog.Builder(screen).setTitle(R.string.update_available)
                .setMessage(screen.getString(R.string.update_offer, meta.optString("versionName")))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.save_apk, (d,i) -> {
                    offer = meta;
                    Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/vnd.android.package-archive")
                            .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                            .putExtra(Intent.EXTRA_TITLE, "sleepDoctor-" + meta.optString("versionName") + ".apk");
                    try { screen.startActivityForResult(save, SAVE); }
                    catch (ActivityNotFoundException ex) { message(R.string.no_picker); }
                }).show();
    }

    void save(int code, int result, Intent data) {
        if (code != SAVE || result != Activity.RESULT_OK || data == null || data.getData() == null) return;
        if (offer == null) { message(R.string.update_failed); return; }
        Uri destination = data.getData();
        JSONObject meta = offer;
        offer = null;
        link.setEnabled(false);
        link.setText(R.string.downloading);
        IO.execute(() -> {
            File file = new File(screen.getCacheDir(), "candidate.apk");
            try {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                try (OutputStream out = new java.security.DigestOutputStream(new FileOutputStream(file),digest)) {
                    request("sleepDoctor.apk", out, meta.getLong("bytes"));
                }
                StringBuilder hash = new StringBuilder();
                for (byte b: digest.digest()) hash.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
                if (!meta.getString("sha256").equals(hash.toString()) || file.length()!=meta.getLong("bytes"))
                    throw new IOException();
                validate(file,meta);
                try (InputStream in = new FileInputStream(file);
                     OutputStream out = screen.getContentResolver().openOutputStream(destination,"wt")) {
                    if (out == null) throw new IOException();
                    copy(in,out,file.length());
                }
                message(R.string.saved);
            } catch (Exception ex) {
                message(R.string.update_failed);
            } finally {
                file.delete();
            }
        });
    }

    @SuppressWarnings("deprecation")
    private void validate(File file, JSONObject meta) throws Exception {
        PackageManager pm = screen.getPackageManager();
        PackageInfo apk = pm.getPackageArchiveInfo(file.getAbsolutePath(),PackageManager.GET_SIGNATURES);
        PackageInfo self = pm.getPackageInfo(screen.getPackageName(), PackageManager.GET_SIGNATURES);
        if (apk == null || !self.packageName.equals(apk.packageName) || apk.versionCode <= self.versionCode
                || apk.versionCode != meta.getInt("versionCode") || !meta.getString("versionName").equals(apk.versionName)
                || self.signatures == null || self.signatures.length != 1
                || !Arrays.equals(apk.signatures,self.signatures)) throw new IOException();
    }

    private static void request(String path, OutputStream out, long limit) throws IOException {
        HttpURLConnection conn = (HttpURLConnection)new URL(ROOT + path).openConnection(Proxy.NO_PROXY);
        try {
            conn.setConnectTimeout(2500);
            conn.setReadTimeout(5000);
            conn.setUseCaches(false);
            conn.setInstanceFollowRedirects(false);
            if (conn.getResponseCode()!=200) throw new IOException();
            try (InputStream in = conn.getInputStream()) { copy(in,out,limit); }
        } finally {
            conn.disconnect();
        }
    }

    private static void copy(InputStream in, OutputStream out, long limit) throws IOException {
        byte[] buffer = new byte[32768];
        int count;
        while ((count=in.read(buffer))!=-1) {
            limit -= count;
            if (limit < 0) throw new IOException();
            out.write(buffer,0,count);
        }
    }

    private void message(int id) {
        screen.runOnUiThread(() -> {
            if (screen.isFinishing() || screen.isDestroyed()) return;
            idle();
            new AlertDialog.Builder(screen).setMessage(id).setPositiveButton(android.R.string.ok,null).show();
        });
    }
}
