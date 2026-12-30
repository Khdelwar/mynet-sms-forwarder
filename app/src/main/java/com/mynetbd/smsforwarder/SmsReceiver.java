package com.mynetbd.smsforwarder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;

public class SmsReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(i.getAction())) return;
        SmsMessage[] parts = Telephony.Sms.Intents.getMessagesFromIntent(i);
        if (parts == null || parts.length == 0 || parts[0] == null) return;
        StringBuilder body = new StringBuilder();
        for (SmsMessage m : parts) if (m != null && m.getMessageBody() != null) body.append(m.getMessageBody());

        int slot = i.getIntExtra("android.telephony.extra.SLOT_INDEX", -1);
        if (slot < 0) slot = Forwarder.slotOf(i.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", i.getIntExtra("subscription", -1)));
        if (slot < 0) slot = i.getIntExtra("slot", -1);

        // Saved before anything else: from here on it survives no network, a crash or a restart.
        if (Forwarder.offer(c, parts[0].getDisplayOriginatingAddress(), body.toString(), System.currentTimeMillis(), slot)) {
            Forwarder.scheduleSend(c);
            KeepAliveService.start(c);
        }
    }
}
