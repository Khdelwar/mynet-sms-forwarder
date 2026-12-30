package com.mynetbd.smsforwarder;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Plain-Java rules, so they can be unit tested without a phone. */
final class SmsRules {
    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern TRX = Pattern.compile(
            "(?:TrxID|TxnID|Transaction\\s*ID|ট্রান্সআইডি|ট্রানজেকশন\\s*আইডি)[:\\s#]*([A-Za-z0-9]+)", FLAGS);
    private static final Pattern INCOMING = Pattern.compile(
            "received|cash\\s*in\\b|পেয়েছ|পেয়েছ|জমা\\s*হয়েছ|জমা\\s*হয়েছ|ক্যাশ\\s*ইন", FLAGS);
    private static final Pattern AMOUNT = Pattern.compile(
            "(?:Tk|BDT|৳|টাকা)\\.?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)", FLAGS);

    private SmsRules() {}

    /**
     * Money that came IN, with a transaction ID. OTPs, offers and outgoing
     * payments come from the same sender and must never leave the phone.
     */
    static boolean isIncomingPayment(String body) {
        return body != null && INCOMING.matcher(body).find() && TRX.matcher(body).find();
    }

    static boolean senderAllowed(String sender, String allowedCsv) {
        String s = squeeze(sender);
        if (s.isEmpty() || allowedCsv == null) return false;
        for (String a : allowedCsv.split("[,\\n]")) {
            if (s.equals(squeeze(a))) return true;
        }
        return false;
    }

    private static String squeeze(String v) {
        return v == null ? "" : v.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "");
    }

    static String trxId(String body) {
        Matcher m = TRX.matcher(body == null ? "" : body);
        return m.find() ? m.group(1).toUpperCase(java.util.Locale.ROOT) : "";
    }

    static String amount(String body) {
        Matcher m = AMOUNT.matcher(body == null ? "" : body);
        return m.find() ? m.group(1) : "";
    }

    /** Same SMS from the live broadcast and from the inbox gives the same key. */
    static String key(String body) {
        try {
            String norm = body.trim().replaceAll("\\s+", " ");
            byte[] d = MessageDigest.getInstance("SHA-256").digest(norm.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Which of our numbers got the SMS. One number set: always that one.
     * Two set and SIM unknown: null, because guessing could credit the wrong account.
     */
    static String receiverFor(int slot, String sim1, String sim2) {
        boolean a = !sim1.isEmpty(), b = !sim2.isEmpty();
        if (a && !b) return sim1;
        if (b && !a) return sim2;
        if (!a) return null;
        return slot == 0 ? sim1 : slot == 1 ? sim2 : null;
    }

    /** 403 is retried: it usually means the phone is off the office WiFi (IP allowlist). */
    static boolean retryable(int http) {
        return http == 403 || http == 408 || http == 425 || http == 429 || http >= 500;
    }
}
