package mi.tiktokmi;

import org.json.JSONObject;

/** Legacy admin entry points fail locally; no device registration is performed. */
final class AdminDevice {
    private AdminDevice() {}
    static final class Refused extends Exception {
        final String why;
        Refused(String why) { super(why); this.why = why; }
    }
    static String register() throws Refused { throw new Refused("net"); }
    static JSONObject act(String op, JSONObject args) throws Refused { throw new Refused("net"); }
}
