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
        SamStatus kiosk = new SamStatus();
        kiosk.update(true, 1120, 1000, 0); kiosk.setDetails("m82", 180);
        check(!kiosk.m82(), "M82 without a lineup shows the normal screen");
        kiosk.setM82(new String[]{"Metroid", "Tetris"}, 1, true);
        check(kiosk.m82() && kiosk.m82Kiosk && kiosk.m82Slot == 1, "M82 lineup with the next slot");
        kiosk.setM82(new String[]{"Metroid"}, 5, false);
        check(kiosk.m82Slot == -1, "Out-of-range M82 slot is unknown");
        kiosk.clear();
        check(!kiosk.m82() && kiosk.m82Slots.length == 0 && !kiosk.m82Kiosk, "Clear drops the M82 lineup");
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
        sam.clear(); check(!sam.active && sam.volume == -1, "Disconnect/server switch clears state");
        System.out.println(count + " SAM timing checks passed.");
    }
}
