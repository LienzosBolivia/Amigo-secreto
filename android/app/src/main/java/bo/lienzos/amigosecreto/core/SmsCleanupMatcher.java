package bo.lienzos.amigosecreto.core;

public final class SmsCleanupMatcher {

    // Coincide con android.provider.Telephony.Sms.MESSAGE_TYPE_INBOX
    public static final int TYPE_INBOX = 1;

    private SmsCleanupMatcher() {
    }

    public static boolean matchesSentRecord(
            int rowType,
            long rowDateMs,
            String rowAddress,
            String rowBody,
            String targetPhone,
            String expectedBody,
            long minDateMs) {
        if (rowType == TYPE_INBOX) {
            return false;
        }
        if (rowDateMs < minDateMs) {
            return false;
        }
        if (expectedBody == null || !expectedBody.equals(rowBody)) {
            return false;
        }
        return PhoneNormalizer.samePhone(rowAddress, targetPhone);
    }
}
