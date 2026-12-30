package com.mynetbd.smsforwarder;

import android.Manifest;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.os.Build;
import android.provider.Telephony;
import android.telephony.SubscriptionManager;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Queue, inbox catch-up and sending. Every entry point ends in flush(). */
final class Forwarder {
    static final int MAX_ATTEMPTS = 10;
    static final long DAY = 24L * 60 * 60 * 1000;
    private static final int JOB_SEND = 1, JOB_PERIODIC = 2;
    private static final Object SEND_LOCK = new Object();

    private Forwarder() {}

    static final class Reply {
        final int http;
        final String status, message;
        Reply(int http, String status, String message) { this.http = http; this.status = status; this.message = message; }
    }

    static int slotOf(int subId) {
        if (subId < 0 || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return -1;
        int slot = SubscriptionManager.getSlotIndex(subId);
        return slot >= 0 ? slot : -1;
    }

    /** Stores one SMS if it is incoming money from an allowed sender. */
    static boolean offer(Context c, String sender, String body, long at, int slot) {
        if (!SmsRules.senderAllowed(sender, new Prefs(c).senders()) || !SmsRules.isIncomingPayment(body)) return false;
        return Db.get(c).add(sender, body, at, slot);
    }

    /** Picks up SMS that came while the app was stopped. @return how many were new, -1 without permission */
    static int scanInbox(Context c, long from) {
        if (c.checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) return -1;
        int found = 0;
        String[] withSub = {"address", "body", "date", "sub_id"};
        String[] plain = {"address", "body", "date"};
        for (String[] cols : new String[][]{withSub, plain}) {
            try (Cursor cur = c.getContentResolver().query(Telephony.Sms.Inbox.CONTENT_URI, cols,
                    "date>=?", new String[]{String.valueOf(from)}, "date ASC")) {
                if (cur == null) continue;
                while (cur.moveToNext()) {
                    String sender = cur.getString(0), body = cur.getString(1);
                    if (sender == null || body == null) continue;
                    int slot = cols.length > 3 && !cur.isNull(3) ? slotOf(cur.getInt(3)) : -1;
                    if (offer(c, sender, body, cur.getLong(2), slot)) found++;
                }
                return found;
            } catch (RuntimeException e) { // some phones have no sub_id column
                Log.w("MyNetSms", "Inbox read failed: " + e.getClass().getSimpleName());
            }
        }
        return found;
    }

    static void catchUp(Context c) {
        Prefs p = new Prefs(c);
        if (!p.ready() || p.since() == 0) return;
        long now = System.currentTimeMillis();
        scanInbox(c, Math.max(p.since(), now - 7 * DAY));
        Db.get(c).prune(now - 90 * DAY);
    }

    /** Sends all pending SMS in order. @return true when something is still waiting */
    static boolean flush(Context c) {
        synchronized (SEND_LOCK) {
            Prefs p = new Prefs(c);
            Db db = Db.get(c);
            if (!p.ready()) return false;
            for (Db.Msg m : db.pending()) {
                String to = SmsRules.receiverFor(m.slot, p.sim1(), p.sim2());
                if (to == null) {
                    db.result(m.id, Db.FAILED, "", "কোন SIM-এ এসেছে বোঝা যায়নি। Resend চেপে SIM বেছে দিন", m.attempts);
                    continue;
                }
                int tries = m.attempts + 1;
                try {
                    Reply r = post(p, m.sender, m.body, to, m.receivedAt);
                    if (r.http >= 200 && r.http < 300) {
                        db.result(m.id, Db.SENT, r.status, r.message, tries);
                    } else {
                        boolean again = SmsRules.retryable(r.http) && tries < MAX_ATTEMPTS;
                        db.result(m.id, again ? Db.PENDING : Db.FAILED, "", explain(r.http), tries);
                        if (r.http == 401) break; // same token for all: stop knocking
                    }
                } catch (IOException e) {
                    db.result(m.id, tries < MAX_ATTEMPTS ? Db.PENDING : Db.FAILED, "", "ERP-তে পৌঁছানো যায়নি (নেট বা সার্ভার)", tries);
                    break; // the rest would fail the same way
                } catch (JSONException e) {
                    db.result(m.id, Db.FAILED, "", "SMS পড়া যায়নি", tries);
                }
            }
            return db.count(Db.PENDING) > 0;
        }
    }

    static String explain(int http) {
        switch (http) {
            case 401: return "401: টোকেন ভুল বা বন্ধ করা";
            case 403: return "403: ERP এই নেট থেকে নিচ্ছে না। MyNet WiFi-তে আছেন তো?";
            case 404: return "404: ERP ঠিকানা (URL) ভুল";
            case 422: return "422: ERP এই SMS-এর ধরন নিচ্ছে না";
            case 429: return "429: ERP ব্যস্ত, আবার চেষ্টা হবে";
            default: return "HTTP " + http + (http >= 300 && http < 400 ? ": URL অন্য জায়গায় পাঠাচ্ছে" : ": ERP-তে সমস্যা");
        }
    }

    static Reply post(Prefs p, String from, String text, String to, long at) throws IOException, JSONException {
        byte[] body = new JSONObject().put("from", from).put("text", text).put("to", to)
                .put("sentStamp", at).toString().getBytes(StandardCharsets.UTF_8);
        HttpURLConnection h = (HttpURLConnection) new URL(p.url()).openConnection();
        try {
            h.setInstanceFollowRedirects(false); // never carry the token to another address
            h.setConnectTimeout(15000);
            h.setReadTimeout(20000);
            h.setRequestMethod("POST");
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            h.setRequestProperty("Accept", "application/json");
            h.setRequestProperty("Authorization", "Bearer " + p.token());
            h.setFixedLengthStreamingMode(body.length);
            try (OutputStream o = h.getOutputStream()) { o.write(body); }
            int code = h.getResponseCode();
            String status = "", message = "";
            if (code >= 200 && code < 300) {
                try {
                    JSONObject j = new JSONObject(read(h.getInputStream()));
                    status = j.optString("status", "");
                    message = j.optString("message", "");
                } catch (JSONException ignored) { // accepted, but the answer is not JSON
                }
            }
            return new Reply(code, status, message);
        } finally {
            h.disconnect();
        }
    }

    private static String read(InputStream in) throws IOException {
        try (InputStream i = in) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = i.read(buf)) > 0 && b.size() < 65536) b.write(buf, 0, n);
            return b.toString("UTF-8");
        }
    }

    /** Runs as soon as there is a network, and again with growing gaps while SMS are waiting. */
    static void scheduleSend(Context c) {
        JobInfo.Builder b = new JobInfo.Builder(JOB_SEND, new ComponentName(c, SendJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(30000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .setPersisted(true);
        c.getSystemService(JobScheduler.class).schedule(b.build());
    }

    static void schedulePeriodic(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        for (JobInfo j : js.getAllPendingJobs()) if (j.getId() == JOB_PERIODIC) return;
        js.schedule(new JobInfo.Builder(JOB_PERIODIC, new ComponentName(c, SendJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(15 * 60 * 1000)
                .setPersisted(true).build());
    }

    static boolean isPeriodic(int jobId) { return jobId == JOB_PERIODIC; }
}
