package com.mynetbd.smsforwarder;

import android.content.Context;
import android.content.SharedPreferences;

/** Settings live only in the app's private storage; backup is off. */
final class Prefs {
    final SharedPreferences sp;

    Prefs(Context c) { sp = c.getApplicationContext().getSharedPreferences("settings", Context.MODE_PRIVATE); }

    String url() { return sp.getString("url", ""); }
    String token() { return sp.getString("token", ""); }
    String sim1() { return sp.getString("sim1", ""); }
    String sim2() { return sp.getString("sim2", ""); }
    String senders() { return sp.getString("senders", "bKash, NAGAD"); }
    /** First save time: older inbox SMS are not sent by themselves. */
    long since() { return sp.getLong("since", 0); }

    boolean ready() {
        return url().startsWith("https://") && !token().isEmpty() && !(sim1().isEmpty() && sim2().isEmpty());
    }
}
