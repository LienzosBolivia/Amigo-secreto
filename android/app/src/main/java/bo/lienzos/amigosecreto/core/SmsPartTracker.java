package bo.lienzos.amigosecreto.core;

import java.util.HashMap;
import java.util.Map;

public final class SmsPartTracker {

    public static final class Outcome {
        private final boolean notify;
        private final boolean success;
        private final int resultCode;
        private final int radioErrorCode;
        private final int completedParts;
        private final int totalParts;

        public Outcome(
                boolean notify,
                boolean success,
                int resultCode,
                int radioErrorCode,
                int completedParts,
                int totalParts) {
            this.notify = notify;
            this.success = success;
            this.resultCode = resultCode;
            this.radioErrorCode = radioErrorCode;
            this.completedParts = completedParts;
            this.totalParts = totalParts;
        }

        public boolean shouldNotify() {
            return notify;
        }

        public boolean isSuccess() {
            return success;
        }

        public int getResultCode() {
            return resultCode;
        }

        public int getRadioErrorCode() {
            return radioErrorCode;
        }

        public int getCompletedParts() {
            return completedParts;
        }

        public int getTotalParts() {
            return totalParts;
        }
    }

    private static final class TrackState {
        final int partCount;
        int sentCompleted;
        boolean notifiedSent;

        TrackState(int partCount) {
            this.partCount = partCount;
        }
    }

    private final Map<String, TrackState> tracking = new HashMap<String, TrackState>();

    public synchronized void expect(String sendId, int partCount) {
        if (sendId == null) {
            return;
        }
        tracking.put(sendId, new TrackState(Math.max(1, partCount)));
    }

    public synchronized void markTimedOut(String sendId) {
        if (sendId == null) {
            return;
        }
        TrackState state = tracking.get(sendId);
        if (state == null) {
            state = new TrackState(1);
            tracking.put(sendId, state);
        }
        state.notifiedSent = true;
    }

    public synchronized void clear() {
        tracking.clear();
    }

    public synchronized Outcome recordSentPart(
            String sendId,
            int partCount,
            boolean ok,
            int resultCode,
            int radioErrorCode) {
        if (sendId == null) {
            return new Outcome(false, false, resultCode, radioErrorCode, 0, Math.max(1, partCount));
        }
        TrackState state = tracking.get(sendId);
        if (state == null) {
            state = new TrackState(Math.max(1, partCount));
            tracking.put(sendId, state);
        }
        if (state.notifiedSent) {
            return new Outcome(false, false, resultCode, radioErrorCode, state.sentCompleted, state.partCount);
        }

        state.sentCompleted++;
        if (!ok) {
            state.notifiedSent = true;
            return new Outcome(true, false, resultCode, radioErrorCode, state.sentCompleted, state.partCount);
        }
        if (state.sentCompleted >= state.partCount) {
            state.notifiedSent = true;
            return new Outcome(true, true, resultCode, radioErrorCode, state.sentCompleted, state.partCount);
        }
        return new Outcome(false, false, resultCode, radioErrorCode, state.sentCompleted, state.partCount);
    }
}
