package riftmind;

import java.util.EnumSet;
import java.util.Set;

/** Shared lifecycle contract for local and Redis-backed review receipts. */
enum ReviewJobState {
    QUEUED("queued"),
    RUNNING("running"),
    DONE("done"),
    FAILED("failed"),
    CANCELLED("cancelled"),
    TIMEOUT("timeout");

    private final String value;
    ReviewJobState(String value) { this.value=value; }
    String value() { return value; }
    boolean terminal() { return this==DONE || this==FAILED || this==CANCELLED || this==TIMEOUT; }

    boolean canTransitionTo(ReviewJobState next) {
        if (this==next) return this==RUNNING;
        return switch (this) {
            case QUEUED -> EnumSet.of(RUNNING,CANCELLED,TIMEOUT).contains(next);
            case RUNNING -> EnumSet.of(DONE,FAILED,CANCELLED,TIMEOUT).contains(next);
            case DONE,FAILED,CANCELLED,TIMEOUT -> false;
        };
    }

    void requireTransitionTo(ReviewJobState next) {
        if (!canTransitionTo(next))
            throw new IllegalStateException("非法复盘任务状态转换: "+value+" -> "+next.value);
    }

    static ReviewJobState from(String value) {
        for (var state:values()) if (state.value.equals(value)) return state;
        throw new IllegalArgumentException("未知复盘任务状态");
    }
}
