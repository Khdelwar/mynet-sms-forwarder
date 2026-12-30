package com.mynetbd.smsforwarder;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() { reload(); ui.postDelayed(this, 3000); }
    };
    private List<Db.Msg> rows = new ArrayList<>();
    private Adapter adapter;
    private TextView banner, summary;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = Ui.column(this, 12);

        banner = Ui.text(this, "", 14, Ui.RED);
        banner.setBackground(Ui.card(this, 0xFFFDECEA));
        int p = Ui.dp(this, 12);
        banner.setPadding(p, p, p, p);
        banner.setOnClickListener(v -> openSettings());
        root.addView(banner);

        summary = Ui.text(this, "", 16, Ui.INK);
        summary.setPadding(0, p, 0, p / 2);
        root.addView(summary);

        LinearLayout bar = new LinearLayout(this);
        LinearLayout.LayoutParams w = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        bar.addView(Ui.button(this, "সব Resend", v -> resendAll()), w);
        bar.addView(Ui.button(this, "পুরনো SMS", v -> askOld()), w);
        bar.addView(Ui.button(this, "সেটিংস", v -> openSettings()), w);
        root.addView(bar);

        ListView list = new ListView(this);
        adapter = new Adapter();
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        if (new Prefs(this).ready()) {
            Forwarder.schedulePeriodic(this);
            KeepAliveService.start(this);
            // Opening the app retries everything that is stuck and looks for SMS missed while it was stopped.
            work(() -> { Db.get(this).requeueFailed(); Forwarder.catchUp(this); });
        }
        ui.post(tick);
    }

    @Override protected void onPause() { ui.removeCallbacks(tick); super.onPause(); }

    private void openSettings() { startActivity(new Intent(this, SettingsActivity.class)); }

    private void work(Runnable before) {
        new Thread(() -> {
            before.run();
            if (Forwarder.flush(this)) Forwarder.scheduleSend(this);
            KeepAliveService.refresh(this);
            ui.post(this::reload);
        }).start();
    }

    private void resendAll() {
        toast("বাকি আর ব্যর্থ সব আবার পাঠানো হচ্ছে");
        work(() -> Db.get(this).requeueFailed());
    }

    private void askOld() {
        if (!new Prefs(this).ready()) { openSettings(); return; }
        new AlertDialog.Builder(this).setTitle("গত ৩ দিনের SMS আনবেন?")
                .setMessage("Inbox-এ গত ৩ দিনের যত টাকা আসার SMS আছে, যেগুলো এই অ্যাপ এখনো পাঠায়নি, সব ERP-তে যাবে।\n\n"
                        + "আগে TrxID ছাড়া হাতে জমা দেওয়া থাকলে সেই টাকা ERP-তে দুবার উঠতে পারে।")
                .setNegativeButton("না", null)
                .setPositiveButton("আনুন", (d, x) -> work(() -> {
                    int n = Forwarder.scanInbox(this, System.currentTimeMillis() - 3 * Forwarder.DAY);
                    ui.post(() -> toast(n < 0 ? "SMS permission দেওয়া নেই" : n + " টি নতুন SMS পাওয়া গেছে"));
                })).show();
    }

    private void resend(Db.Msg m) {
        Prefs p = new Prefs(this);
        if (SmsRules.receiverFor(m.slot, p.sim1(), p.sim2()) == null && !p.sim1().isEmpty()) {
            new AlertDialog.Builder(this).setTitle("কোন নম্বরে টাকা এসেছে?")
                    .setItems(new String[]{"SIM 1: " + p.sim1(), "SIM 2: " + p.sim2()}, (d, i) -> send(m, i)).show();
        } else {
            send(m, m.slot);
        }
    }

    private void send(Db.Msg m, int slot) {
        toast("পাঠানো হচ্ছে");
        work(() -> Db.get(this).requeue(m.id, slot));
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private void reload() {
        Db db = Db.get(this);
        rows = db.recent();
        adapter.notifyDataSetChanged();
        int bad = db.count(Db.FAILED);
        summary.setText("পাঠানো " + db.count(Db.SENT) + "  ·  বাকি " + db.count(Db.PENDING) + "  ·  ব্যর্থ " + bad);
        summary.setTextColor(bad > 0 ? Ui.RED : Ui.INK);
        String problem = !new Prefs(this).ready() ? "সেটিংস বাকি: এখানে চেপে ERP ঠিকানা, টোকেন আর নম্বর দিন"
                : !granted(Manifest.permission.RECEIVE_SMS) || !granted(Manifest.permission.READ_SMS)
                ? "SMS permission দেওয়া নেই, তাই কিছুই যাবে না। এখানে চাপুন" : null;
        banner.setText(problem);
        banner.setVisibility(problem == null ? View.GONE : View.VISIBLE);
    }

    private boolean granted(String perm) { return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED; }

    private static String label(Db.Msg m) {
        if (Db.PENDING.equals(m.state)) return m.attempts == 0 ? "বাকি" : "আবার চেষ্টা হবে (" + m.attempts + "/" + Forwarder.MAX_ATTEMPTS + ")";
        if (Db.FAILED.equals(m.state)) return "ব্যর্থ";
        switch (m.erpStatus) {
            case "credited": return "ERP-তে জমা হয়েছে";
            case "queued": return "Mismatch Queue-তে গেছে";
            case "duplicate": return "আগেই নেওয়া (Duplicate)";
            case "ignored": return "ERP নেয়নি (Ignored)";
            default: return "ERP পেয়েছে" + (m.erpStatus.isEmpty() ? "" : " (" + m.erpStatus + ")");
        }
    }

    private static int color(Db.Msg m) {
        if (Db.FAILED.equals(m.state) || "ignored".equals(m.erpStatus)) return Ui.RED;
        if (Db.PENDING.equals(m.state) || "queued".equals(m.erpStatus)) return Ui.AMBER;
        return "duplicate".equals(m.erpStatus) ? Ui.GREY : Ui.GREEN;
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return rows.get(i).id; }

        @Override public View getView(int i, View old, ViewGroup parent) {
            Db.Msg m = rows.get(i);
            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            LinearLayout col = Ui.column(MainActivity.this, 8);
            col.addView(Ui.text(MainActivity.this, "৳" + SmsRules.amount(m.body) + "  ·  " + m.sender + "  ·  " + SmsRules.trxId(m.body), 16, Ui.INK));
            col.addView(Ui.text(MainActivity.this, label(m), 14, color(m)));
            if (!m.note.isEmpty()) col.addView(Ui.text(MainActivity.this, m.note, 13, Ui.GREY));
            col.addView(Ui.text(MainActivity.this, DateFormat.format("dd/MM/yyyy hh:mm a", m.receivedAt).toString(), 12, Ui.GREY));
            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            boolean done = Db.SENT.equals(m.state) && !"ignored".equals(m.erpStatus);
            if (!done) row.addView(Ui.button(MainActivity.this, "Resend", v -> resend(m)));
            return row;
        }
    }
}
