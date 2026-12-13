package bo.lienzos.amigosecreto.core;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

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
        final Set<Integer> succeededParts = new HashSet<Integer>();
        boolean notifiedFinal;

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

    public synchronized void cancel(String sendId) {
        if (sendId == null) {
            return;
        }
        TrackState state = tracking.get(sendId);
        if (state == null) {
            state = new TrackState(1);
            tracking.put(sendId, state);
        }
        state.notifiedFinal = true;
    }

    public synchronized void clear() {
        tracking.clear();
    }

    public synchronized Outcome recordSentPart(
            String sendId,
            int partIndex,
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
        if (state.notifiedFinal) {
            return new Outcome(false, false, resultCode, radioErrorCode, state.succeededParts.size(), state.partCount);
        }

        if (!ok) {
            state.notifiedFinal = true;
            return new Outcome(true, false, resultCode, radioErrorCode, state.succeededParts.size(), state.partCount);
        }

        int idx = partIndex >= 0 ? partIndex : state.succeededParts.size();
        if (!state.succeededParts.add(Integer.valueOf(idx))) {
            return new Outcome(false, false, resultCode, radioErrorCode, state.succeededParts.size(), state.partCount);
        }
        if (state.succeededParts.size() >= state.partCount) {
            state.notifiedFinal = true;
            return new Outcome(true, true, resultCode, radioErrorCode, state.succeededParts.size(), state.partCount);
        }
        return new Outcome(false, false, resultCode, radioErrorCode, state.succeededParts.size(), state.partCount);
    }
}
