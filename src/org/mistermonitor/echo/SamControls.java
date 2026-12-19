package org.mistermonitor.echo;

import java.util.HashSet;
import java.util.Set;

/** Only commands explicitly advertised by the connected server may be sent. */
public final class SamControls {
    private final Set<String> supported = new HashSet<>();
    public static boolean known(String action) {
        return action.equals("next") || action.equals("prev") || action.equals("play") || action.equals("ignore")
                || action.equals("favorite") || action.equals("pause") || action.equals("resume")
                || action.equals("mute") || action.equals("unmute") || action.equals("volume_down") || action.equals("volume_up");
    }
    public void clear() { supported.clear(); }
    public void add(String action) { if (known(action)) supported.add(action); }
    public boolean allows(String action, boolean online, boolean active, boolean busy) {
        return online && active && !busy && supported.contains(action);
    }
    public boolean available() { return !supported.isEmpty(); }
}
