import org.mistermonitor.echo.SamStatus;

public final class SamStatusTest {
    private static int count;
    private static void check(boolean value, String message) {
        count++; if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        SamStatus sam = new SamStatus();
        check(!sam.active && !sam.hasCountdown(), "Legacy starts hidden");
        SamStatus timed = new SamStatus();
        timed.update(true, 1120, 1000, 0); timed.setDetails("video", 240);
        check(timed.video(), "Video mode is a commercial");
        check(Math.abs(timed.progress(0) - 0.5f) < 0.01f, "Half the timer elapsed");
        timed.setDetails("attract", 0);
        check(!timed.video() && timed.progress(0) < 0, "Unknown total has no progress");
        timed.clear();
        check(timed.mode.isEmpty(), "Clear resets mode");
        sam.update(true, 1180, 1000, 10000);
        check(sam.remainingSeconds(10000) == 180, "Different local/server clocks");
        check(sam.remainingSeconds(11500) == 179, "Monotonic countdown rounds up");
        sam.update(true, 1180, 1000, 12000);
        check(sam.remainingSeconds(12000) == 178, "Duplicate sample cannot restart timer");
        sam.update(true, 1180, 1002, 12000);
        check(sam.remainingSeconds(15000) == 175, "Fresh snapshot preserves deadline");
        sam.update(true, 1300, 1005, 15000);
        check(sam.remainingSeconds(15000) == 295, "Extension without game change is authoritative");
        sam.update(true, 1004, 1005, 15000);
        check(sam.hasCountdown() && sam.remainingSeconds(20000) == 0 && sam.active, "Expired is zero, still active");
        sam.update(true, Double.NaN, 1005, 15000);
        check(sam.active && !sam.hasCountdown(), "Loading/infinite play logo only");
        sam.update(false, 1300, 1005, 15000);
        check(!sam.active && !sam.hasCountdown(), "Stopped hides all");
        sam.update(true, 1180, Double.NaN, 15000);
        check(sam.active && !sam.hasCountdown(), "Missing timestamp cannot fabricate countdown");
        sam.clear(); check(!sam.active, "Disconnect/server switch clears state");
        System.out.println(count + " SAM timing checks passed.");
    }
}
