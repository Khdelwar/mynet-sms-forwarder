package com.mynetbd.smsforwarder;

import static org.junit.Assert.*;
import org.junit.Test;

public class SmsRulesTest {
    static final String IN = "You have received Tk 10.00 from 01711111111. Ref C-002. Fee Tk 0.00. Balance Tk 510.00. TrxID ABC123XY at 30/12/2026 21:23";

    @Test public void takesIncomingMoney() {
        assertTrue(SmsRules.isIncomingPayment(IN));
        assertTrue(SmsRules.isIncomingPayment("You have received payment Tk 1,500.00 from 01711111111. TrxID AB12"));
        assertTrue(SmsRules.isIncomingPayment("Cash In Tk 500.00 from 01711111111 successful. Fee Tk 0.00. TrxID AB12"));
        assertTrue(SmsRules.isIncomingPayment("Money Received.\nAmount: Tk 500.00\nSender: 01711111111\nRef: C-1\nTxnID: 7ABC"));
    }

    @Test public void leavesOtherSmsOnThePhone() {
        assertFalse(SmsRules.isIncomingPayment("Your bKash verification code is 123456. Never share it."));
        assertFalse(SmsRules.isIncomingPayment("Send Money Tk 500.00 to 01711111111 successful. Ref C-002. Fee Tk 5.00. TrxID AB12"));
        assertFalse(SmsRules.isIncomingPayment("Cash Out Tk 500.00 to 01711111111 successful. TrxID AB12"));
        assertFalse(SmsRules.isIncomingPayment("Cashback offer! Recharge now."));
        assertFalse(SmsRules.isIncomingPayment(null));
    }

    @Test public void senders() {
        assertTrue(SmsRules.senderAllowed("bKash", "bKash, NAGAD"));
        assertTrue(SmsRules.senderAllowed("Nagad", "bKash, NAGAD"));
        assertFalse(SmsRules.senderAllowed("+8801711111111", "bKash, NAGAD"));
        assertFalse(SmsRules.senderAllowed("bKash1", "bKash"));
        assertFalse(SmsRules.senderAllowed("", "bKash,"));
    }

    @Test public void sameSmsSameKey() {
        assertEquals(SmsRules.key(IN), SmsRules.key(" " + IN.replace(". Ref", ".  Ref") + "\n"));
        assertNotEquals(SmsRules.key(IN), SmsRules.key(IN.replace("ABC123XY", "ABC123XZ")));
    }

    @Test public void receiver() {
        assertEquals("A", SmsRules.receiverFor(-1, "A", ""));
        assertEquals("B", SmsRules.receiverFor(0, "", "B"));
        assertEquals("A", SmsRules.receiverFor(0, "A", "B"));
        assertEquals("B", SmsRules.receiverFor(1, "A", "B"));
        assertNull(SmsRules.receiverFor(-1, "A", "B"));
        assertNull(SmsRules.receiverFor(0, "", ""));
    }

    @Test public void parts() {
        assertEquals("ABC123XY", SmsRules.trxId(IN));
        assertEquals("10.00", SmsRules.amount(IN));
        assertTrue(SmsRules.retryable(503));
        assertTrue(SmsRules.retryable(403));
        assertFalse(SmsRules.retryable(401));
    }
}
