package bo.lienzos.amigosecreto;

import android.content.Context;
import android.database.Cursor;
import android.provider.Telephony;

import java.util.ArrayList;
import java.util.List;

import bo.lienzos.amigosecreto.core.SmsCleanupMatcher;

public final class SmsHistoryCleaner {

    private static final class SentRecord {
        final String phone;
        final String body;
        final long minDateMs;

        SentRecord(String phone, String body, long minDateMs) {
            this.phone = phone;
            this.body = body;
            this.minDateMs = minDateMs;
        }
    }

    private static final SmsHistoryCleaner INSTANCE = new SmsHistoryCleaner();

    private final List<SentRecord> records = new ArrayList<SentRecord>();

    private SmsHistoryCleaner() {
    }

    public static SmsHistoryCleaner getInstance() {
        return INSTANCE;
    }

    public synchronized void recordSent(String phone, String body, long minDateMs) {
        records.add(new SentRecord(phone, body, minDateMs));
    }

    public synchronized void clearSession() {
        records.clear();
    }

    public synchronized int sweep(Context context) {
        if (!SmsRoleHelper.isDefaultSmsApp(context) || records.isEmpty()) {
            return 0;
        }
        long earliestMinDate = Long.MAX_VALUE;
        for (int i = 0; i < records.size(); i++) {
            long d = records.get(i).minDateMs;
            if (d < earliestMinDate) {
                earliestMinDate = d;
            }
        }

        int deletedCount = 0;
        List<Long> idsToDelete = new ArrayList<Long>();
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(
                    Telephony.Sms.CONTENT_URI,
                    new String[]{
                            Telephony.Sms._ID,
                            Telephony.Sms.TYPE,
                            Telephony.Sms.DATE,
                            Telephony.Sms.ADDRESS,
                            Telephony.Sms.BODY
                    },
                    Telephony.Sms.TYPE + " != ? AND " + Telephony.Sms.DATE + " >= ?",
                    new String[]{
                            String.valueOf(Telephony.Sms.MESSAGE_TYPE_INBOX),
                            String.valueOf(earliestMinDate)
                    },
                    null
            );
            if (cursor != null) {
                int idxId = cursor.getColumnIndex(Telephony.Sms._ID);
                int idxType = cursor.getColumnIndex(Telephony.Sms.TYPE);
                int idxDate = cursor.getColumnIndex(Telephony.Sms.DATE);
                int idxAddr = cursor.getColumnIndex(Telephony.Sms.ADDRESS);
                int idxBody = cursor.getColumnIndex(Telephony.Sms.BODY);

                while (cursor.moveToNext()) {
                    long id = cursor.getLong(idxId);
                    int type = cursor.getInt(idxType);
                    long date = cursor.getLong(idxDate);
                    String addr = cursor.getString(idxAddr);
                    String body = cursor.getString(idxBody);

                    for (int i = 0; i < records.size(); i++) {
                        SentRecord rec = records.get(i);
                        if (SmsCleanupMatcher.matchesSentRecord(
                                type, date, addr, body, rec.phone, rec.body, rec.minDateMs)) {
                            idsToDelete.add(Long.valueOf(id));
                            break;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            return 0;
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception ignored) {
                }
            }
        }

        for (int i = 0; i < idsToDelete.size(); i++) {
            try {
                int rows = context.getContentResolver().delete(
                        Telephony.Sms.CONTENT_URI,
                        Telephony.Sms._ID + " = ?",
                        new String[]{String.valueOf(idsToDelete.get(i))});
                deletedCount += rows;
            } catch (Exception ignored) {
            }
        }
        return deletedCount;
    }
}
