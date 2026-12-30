package com.mynetbd.smsforwarder;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONException;

import java.io.IOException;

public class SettingsActivity extends Activity {
    private EditText url, token, sim1, sim2, senders;
    private Prefs p;
    private LinearLayout col;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        p = new Prefs(this);
        col = Ui.column(this, 16);

        head("১. ERP");
        url = field("Webhook URL (https://…/webhooks/payment-sms)", p.url(), InputType.TYPE_TEXT_VARIATION_URI);
        token = field(p.token().isEmpty() ? "ডিভাইস টোকেন" : "টোকেন সেভ আছে। বদলাতে চাইলে নতুনটা দিন", "", InputType.TYPE_TEXT_VARIATION_PASSWORD);

        head("২. যে নম্বরে টাকা আসে");
        note("ERP-তে যে নম্বর যোগ করা আছে হুবহু সেটাই। একটাই bKash নম্বর হলে SIM 2 খালি রাখুন। "
                + "ফোনের দুই SIM-এই bKash থাকলে দুটোই দিন, নাহলে এক নম্বরের টাকা অন্য নম্বরে ধরা হবে।");
        sim1 = field("SIM 1 নম্বর (01…)", p.sim1(), 0);
        sim1.setInputType(InputType.TYPE_CLASS_PHONE);
        sim2 = field("SIM 2 নম্বর (থাকলে)", p.sim2(), 0);
        sim2.setInputType(InputType.TYPE_CLASS_PHONE);
        senders = field("কোন sender-এর SMS", p.senders(), 0);

        col.addView(Ui.button(this, "সেভ করুন", v -> { if (save()) finish(); }));
        col.addView(Ui.button(this, "সেভ করে সংযোগ পরীক্ষা", v -> { if (save()) test(); }));

        head("৩. ফোনের অনুমতি");
        note("তিনটাই দরকার, নাহলে ফোন অ্যাপটা বন্ধ করে দিতে পারে।");
        col.addView(Ui.button(this, "SMS আর notification permission", v -> askPermissions()));
        col.addView(Ui.button(this, "Battery: সীমা তুলে দিন", v -> battery()));
        col.addView(Ui.button(this, "Autostart চালু করুন (Vivo / Xiaomi)", v -> autostart()));
        col.addView(Ui.button(this, "App info", v -> appInfo()));
        note("SMS permission চাপা না গেলে: App info → উপরের ⋮ → Allow restricted settings, তারপর আবার চাপুন।");

        ScrollView s = new ScrollView(this);
        s.addView(col);
        setContentView(s);
    }

    private void head(String s) {
        TextView t = Ui.text(this, s, 18, Ui.GREEN);
        t.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 4));
        col.addView(t);
    }

    private void note(String s) { col.addView(Ui.text(this, s, 13, Ui.GREY)); }

    private EditText field(String hint, String value, int variation) {
        col.addView(Ui.text(this, hint, 13, Ui.GREY));
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | variation);
        e.setText(value);
        col.addView(e);
        return e;
    }

    private static String val(EditText e) { return e.getText().toString().trim(); }

    private boolean save() {
        String u = val(url), t = val(token), a = val(sim1).replaceAll("[\\s-]", ""), b = val(sim2).replaceAll("[\\s-]", "");
        if (t.toLowerCase(java.util.Locale.ROOT).startsWith("bearer ")) t = t.substring(7).trim();
        if (t.isEmpty()) t = p.token();
        String wrong = null;
        if (!u.startsWith("https://")) wrong = "URL https:// দিয়ে শুরু হতে হবে";
        else if (!t.matches("[\\x21-\\x7E]+")) wrong = "টোকেন দিন (মাঝে ফাঁকা থাকবে না)";
        else if (a.isEmpty() && b.isEmpty()) wrong = "অন্তত একটা নম্বর দিন";
        else if (!okNumber(a) || !okNumber(b)) wrong = "নম্বর 01 দিয়ে ১১ সংখ্যার হতে হবে";
        else if (val(senders).isEmpty()) wrong = "Sender দিন, যেমন bKash";
        if (wrong != null) { toast(wrong); return false; }
        p.sp.edit().putString("url", u).putString("token", t).putString("sim1", a).putString("sim2", b)
                .putString("senders", val(senders))
                .putLong("since", p.since() == 0 ? System.currentTimeMillis() : p.since()).apply();
        toast("সেভ হয়েছে");
        return true;
    }

    private static boolean okNumber(String n) { return n.isEmpty() || n.matches("01[3-9]\\d{8}"); }

    /** Sends a text with no amount: the ERP logs it as Ignored, no money moves. */
    private void test() {
        String to = p.sim1().isEmpty() ? p.sim2() : p.sim1();
        new Thread(() -> {
            String msg;
            try {
                Forwarder.Reply r = Forwarder.post(p, "bKash", "MyNet SMS connection test message", to, System.currentTimeMillis());
                if (r.http < 200 || r.http >= 300) msg = Forwarder.explain(r.http);
                else if (r.message.toLowerCase(java.util.Locale.ROOT).contains("personal number"))
                    msg = "ERP-তে পৌঁছেছে, কিন্তু " + to + " নম্বরটা ERP-র Personal number হিসেবে যোগ করা নেই।";
                else msg = "ঠিক আছে। URL, টোকেন আর নম্বর মিলেছে।\n\nERP-র log-এ এই test-টা Ignored দেখাবে, সেটাই স্বাভাবিক।";
            } catch (IOException | JSONException e) {
                msg = "ERP-তে পৌঁছানো যায়নি। নেট আর URL দেখুন।";
            }
            String out = msg;
            runOnUiThread(() -> {
                if (!isFinishing()) new AlertDialog.Builder(this).setTitle("সংযোগ পরীক্ষা").setMessage(out).setPositiveButton("OK", null).show();
            });
        }).start();
    }

    private void askPermissions() {
        requestPermissions(Build.VERSION.SDK_INT >= 33
                ? new String[]{Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS, Manifest.permission.POST_NOTIFICATIONS}
                : new String[]{Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS}, 1);
    }

    @SuppressLint("BatteryLife")
    private void battery() {
        if (getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())) { toast("আগেই ঠিক করা আছে"); return; }
        open(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
    }

    private void autostart() {
        String[][] screens = {
                {"com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"},
                {"com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"},
                {"com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"},
        };
        for (String[] s : screens) {
            try {
                startActivity(new Intent().setComponent(new ComponentName(s[0], s[1])));
                return;
            } catch (ActivityNotFoundException | SecurityException ignored) { // next brand
            }
        }
        toast("এই ফোনে সরাসরি খোলা গেল না। App info থেকে Autostart খুঁজুন");
        appInfo();
    }

    private void appInfo() { open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); }

    private void open(Intent i) {
        try { startActivity(i); } catch (ActivityNotFoundException e) { toast("এই ফোনে এটা খোলা যায় না"); }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
