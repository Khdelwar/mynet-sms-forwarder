package com.mynetbd.smsforwarder;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

final class Db extends SQLiteOpenHelper {
    static final String PENDING = "pending", FAILED = "failed", SENT = "sent";

    static final class Msg {
        long id, receivedAt;
        int slot, attempts;
        String sender, body, state, erpStatus, note;
    }

    private static Db instance;

    static synchronized Db get(Context c) {
        if (instance == null) instance = new Db(c.getApplicationContext());
        return instance;
    }

    private Db(Context c) { super(c, "sms.db", null, 1); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE msg(id INTEGER PRIMARY KEY AUTOINCREMENT, body_key TEXT NOT NULL UNIQUE,"
                + " sender TEXT NOT NULL, body TEXT NOT NULL, received_at INTEGER NOT NULL, slot INTEGER NOT NULL,"
                + " state TEXT NOT NULL, erp_status TEXT NOT NULL DEFAULT '', note TEXT NOT NULL DEFAULT '',"
                + " attempts INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE INDEX msg_state ON msg(state)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldV, int newV) { }

    /** @return true when this SMS was not known yet */
    boolean add(String sender, String body, long at, int slot) {
        ContentValues v = new ContentValues();
        v.put("body_key", SmsRules.key(body));
        v.put("sender", sender);
        v.put("body", body);
        v.put("received_at", at);
        v.put("slot", slot);
        v.put("state", PENDING);
        return getWritableDatabase().insertWithOnConflict("msg", null, v, SQLiteDatabase.CONFLICT_IGNORE) != -1;
    }

    List<Msg> pending() { return query("state='pending' ORDER BY id"); }
    List<Msg> recent() { return query("1 ORDER BY (state='failed') DESC, (state='pending') DESC, received_at DESC LIMIT 200"); }

    private List<Msg> query(String where) {
        List<Msg> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,sender,body,received_at,slot,state,erp_status,note,attempts FROM msg WHERE " + where, null)) {
            while (c.moveToNext()) {
                Msg m = new Msg();
                m.id = c.getLong(0); m.sender = c.getString(1); m.body = c.getString(2);
                m.receivedAt = c.getLong(3); m.slot = c.getInt(4); m.state = c.getString(5);
                m.erpStatus = c.getString(6); m.note = c.getString(7); m.attempts = c.getInt(8);
                out.add(m);
            }
        }
        return out;
    }

    int count(String state) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM msg WHERE state=?", new String[]{state})) {
            c.moveToFirst();
            return c.getInt(0);
        }
    }

    void result(long id, String state, String erpStatus, String note, int attempts) {
        ContentValues v = new ContentValues();
        v.put("state", state);
        v.put("erp_status", erpStatus);
        v.put("note", note);
        v.put("attempts", attempts);
        getWritableDatabase().update("msg", v, "id=?", new String[]{String.valueOf(id)});
    }

    void requeue(long id, int slot) {
        ContentValues v = new ContentValues();
        v.put("state", PENDING);
        v.put("attempts", 0);
        v.put("slot", slot);
        v.put("note", "");
        v.put("erp_status", "");
        getWritableDatabase().update("msg", v, "id=?", new String[]{String.valueOf(id)});
    }

    void requeueFailed() {
        getWritableDatabase().execSQL("UPDATE msg SET state='pending', attempts=0 WHERE state='failed'");
    }

    /** Sent rows only, and far older than any inbox scan, so nothing is picked up twice. */
    void prune(long before) {
        getWritableDatabase().delete("msg", "state='sent' AND received_at<?", new String[]{String.valueOf(before)});
    }
}
