package org.mistermonitor.echo;

/** Server-clock countdown anchored to a local monotonic clock; independent of game seq. */
public final class SamStatus {
    public boolean active;
    public boolean paused;
    /** samd holds the games silent (its "muted" status). */
    public boolean muted;
    /** MiSTer global volume level (0..7); -1 when unknown. */
    public int volume = -1;
    /** HTTP SAM mode: attract, m82, roulette or video (TV commercial playback). */
    public String mode = "";
    /** The TV commercial samd is playing (mode video): its title, the advertised system and the video file. */
    public String commercialTitle = "", commercialSystem = "", commercialPath = "";
    /** What a control command must name, as the server advertises it (a file, or samd:<start> without one). */
    public String target = "";
    /** M82 mode: the kiosk's 12 slot names, the playing slot (or, on the kiosk menu, the next one; -1 unknown). */
    public String[] m82Slots = new String[0];
    public int m82Slot = -1;
    /** True while the M82 kiosk menu ROM runs between games. */
    public boolean m82Kiosk;
    private int total;
    private double pausedRemaining;
    private double deadline = Double.NaN, serverTime = Double.NaN, remaining;
    private long receivedAt;

    public void clear() {
        active = false; paused = false; muted = false; volume = -1; mode = ""; commercialTitle = commercialSystem = commercialPath = target = ""; m82Slots = new String[0]; m82Slot = -1; m82Kiosk = false; total = 0; deadline = serverTime = Double.NaN; remaining = 0;
    }

    public void update(boolean enabled, double nextGameAt, double timestamp, long monotonicNow) {
        if (!enabled) { clear(); return; }
        boolean wasActive = active;
        active = true;
        if (!Double.isFinite(nextGameAt) || !Double.isFinite(timestamp) || nextGameAt <= 0 || timestamp <= 0) {
            deadline = serverTime = Double.NaN; remaining = 0; return;
        }
        // Repeated/cached samples with the same timestamp cannot restart a running timer.
        if (wasActive && nextGameAt == deadline && timestamp <= serverTime) return;
        deadline = nextGameAt; serverTime = timestamp;
        remaining = Math.max(0, nextGameAt - timestamp);
        receivedAt = monotonicNow;
    }

    public void setDetails(String value, int gametimer) {
        if (!active) return;
        mode = value == null ? "" : value;
        total = Math.max(0, gametimer);
    }

    public boolean video() { return active && "video".equals(mode); }

    /** M82 mode with a known lineup. */
    public boolean m82() { return active && "m82".equals(mode) && m82Slots.length > 0; }

    public void setM82(String[] slots, int slot, boolean kiosk) {
        m82Slots = slots == null ? new String[0] : slots;
        m82Slot = slot >= 0 && slot < m82Slots.length ? slot : -1;
        m82Kiosk = kiosk && m82Slots.length > 0;
    }

    /** Elapsed share of the current game's timer, 0..1; -1 when unknown. */
    public float progress(long monotonicNow) {
        if (!hasCountdown() || total <= 0) return -1;
        return (float) Math.max(0, Math.min(1, 1 - remainingSeconds(monotonicNow) / (double) total));
    }

    public boolean hasCountdown() { return active && Double.isFinite(deadline); }

    public void setPaused(boolean value, double seconds, long monotonicNow) {
        if (!active) { paused = false; return; }
        if (value) {
            if (Double.isFinite(seconds) && seconds >= 0) pausedRemaining = seconds;
            else if (!paused) pausedRemaining = remainingSeconds(monotonicNow);
        }
        paused = value;
    }

    public long remainingSeconds(long monotonicNow) {
        if (active && paused) return (long) Math.ceil(pausedRemaining);
        if (!hasCountdown()) return 0;
        return (long) Math.ceil(Math.max(0, remaining - Math.max(0, monotonicNow - receivedAt) / 1000.0));
    }
}
