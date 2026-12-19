import org.mistermonitor.echo.SamControls;
import org.mistermonitor.echo.SamStatus;

public final class SamControlsTest {
    private static int count;
    private static void check(boolean value) { count++; if (!value) throw new AssertionError("Check " + count); }
    public static void main(String[] args) {
        SamControls commands = new SamControls();
        check(!commands.allows("next", true, true, false));
        commands.add("next"); commands.add("delete");
        check(commands.allows("next", true, true, false));
        commands.add("mute"); commands.add("unmute");
        check(commands.allows("mute", true, true, false) && commands.allows("unmute", true, true, false));
        commands.add("volume_down"); commands.add("volume_up"); commands.add("favorite");
        check(commands.allows("volume_down", true, true, false) && commands.allows("volume_up", true, true, false) && commands.allows("favorite", true, true, false));
        check(!commands.allows("delete", true, true, false));
        check(!commands.allows("next", false, true, false));
        check(!commands.allows("next", true, false, false));
        check(!commands.allows("next", true, true, true));
        check(!commands.allows("prev", true, true, false));
        commands.add("prev"); check(commands.allows("prev", true, true, false));
        commands.clear(); check(!commands.available());
        SamStatus sam = new SamStatus(); sam.update(true, 1180, 1000, 10000);
        sam.setPaused(true, 150, 10000); check(sam.remainingSeconds(50000) == 150);
        sam.update(true, Double.NaN, 1005, 15000); sam.setPaused(true, 145, 15000);
        check(sam.active && sam.paused && sam.remainingSeconds(60000) == 145);
        sam.update(true, 1300, 1200, 60000); sam.setPaused(false, Double.NaN, 60000);
        check(!sam.paused && sam.remainingSeconds(61000) == 99);
        sam.clear(); check(!sam.paused && !sam.active);
        System.out.println(count + " SAM control/paused timing checks passed.");
    }
}
