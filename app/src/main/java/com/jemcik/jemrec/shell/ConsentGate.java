package com.jemcik.jemrec.shell;

/** Owned by the bridge looper. Decisions are scoped to one detected call. */
public final class ConsentGate {
    private enum Phase { IDLE, CALL_DETECTED, RECORDING, FINISHED }
    private Phase phase = Phase.IDLE;
    private long call;
    public void detect(long id) {
        if (phase != Phase.IDLE || id <= 0) throw new IllegalStateException();
        call = id;
        phase = Phase.CALL_DETECTED;
    }
    /** The operator attests that they gave the notice and heard explicit consent. */
    public boolean confirmConsent(long id) {
        if (call != id || phase != Phase.CALL_DETECTED) return false;
        phase = Phase.RECORDING;
        return true;
    }
    public boolean finish(long id) {
        if (id != call || phase == Phase.IDLE || phase == Phase.FINISHED) return false;
        phase = Phase.FINISHED;
        return true;
    }
    public void end() { phase = Phase.IDLE; call = 0; }
    public long id() { return call; }
}
