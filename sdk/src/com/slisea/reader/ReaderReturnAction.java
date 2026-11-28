package com.slisea.reader;

import com.amazon.kindle.util.lipc.*;
import org.json.simple.*;
import org.json.simple.parser.JSONParser;
import javax.swing.SwingUtilities;

/** Session-scoped chrome action: event driven, no polling, no firmware patch. */
final class ReaderReturnAction implements LipcEventListener {
    private static final String SOURCE = "com.slisea.reader.return";
    private static final String ACTION = "inknestReturnToShelf";
    private final LipcSource source;
    private volatile boolean armed;
    private volatile boolean updating;
    ReaderReturnAction() throws LipcException {
        source = LipcService.getInstance().createSource(SOURCE);
        source.exportStringProperty("invokeAction", new LipcPropertyAdapter() {
            @Override public void setProperty(String key, String value) throws LipcException {
                if (armed && ACTION.equals(value)) {
                    armed = false;
                    source.getTarget("com.lab126.appmgrd").setProperty("start", "app://com.slisea.reader");
                }
            }
        }, LipcSource.ACCESS_WRITE_ONLY);
        source.getTarget("com.lab126.winmgr").addLipcEventListener("chromeVisiblityChange", this);
        source.getTarget("com.lab126.appmgrd").addLipcEventListener("historyChange", this);
    }
    void arm() { armed = true; }
    void disarm() { armed = false; }
    @Override public void onLipcEvent(LipcEvent event) {
        if (!armed || updating) return;
        SwingUtilities.invokeLater(() -> update());
    }
    @SuppressWarnings("unchecked") private void update() {
        if (!armed || updating) return;
        updating = true;
        try {
            String active = source.getTarget("com.lab126.appmgrd").getStringProperty("activeApp");
            if (!"com.lab126.booklet.reader".equals(active)) return;
            LipcTarget chrome = source.getTarget("com.lab126.chromebar");
            JSONObject current = (JSONObject) new JSONParser().parse(chrome.getStringProperty("lastChromeConfig"));
            JSONObject nav = (JSONObject) current.get("navBarConfig");
            if (nav == null || !"inBook".equals(nav.get("template"))) return;
            JSONArray old = (JSONArray) nav.get("buttonsConfig");
            if (old == null) return;
            JSONArray buttons = new JSONArray(); boolean found = false;
            for (Object value : old) {
                JSONObject b = (JSONObject) value;
                if (ACTION.equals(b.get("id"))) return;
                JSONObject copy = new JSONObject();
                copy.put("id", b.get("id")); copy.put("label", b.get("label"));
                copy.put("state", Boolean.FALSE.equals(b.get("enabled")) ? "disabled" : "enabled");
                copy.put("alignment", b.get("alignment"));
                JSONObject image = (JSONObject) b.get("imageSrc"); copy.put("uri", image == null ? "" : image.get("uri"));
                copy.put("handling", Boolean.TRUE.equals(b.get("notifyLegacyApp")) ? "notifyApp" : "system");
                if ("KPP_EXIT_BOOK".equals(b.get("id"))) {
                    copy.put("id", ACTION); copy.put("label", "返回书架"); copy.put("handling", "notifyApp"); found = true;
                }
                buttons.add(copy);
            }
            if (!found) return;
            JSONObject top = new JSONObject(); top.put("template", "inBook"); top.put("buttons", buttons);
            top.put("bookTitle", nav.get("bookTitle")); top.put("bookTitleWritingDirection", nav.get("bookTitleWritingDirection"));
            JSONObject config = new JSONObject(); config.put("appId", "com.lab126.booklet.reader"); config.put("source", SOURCE); config.put("topNavBar", top);
            chrome.setProperty("configureChrome", config.toJSONString());
        } catch (Exception e) { System.err.println("InkNest return action: " + e); }
        finally { updating = false; }
    }
    void close() {
        armed = false;
        try { source.getTarget("com.lab126.winmgr").removeLipcEventListener("chromeVisiblityChange", this); } catch (Exception ignored) { }
        try { source.getTarget("com.lab126.appmgrd").removeLipcEventListener("historyChange", this); } catch (Exception ignored) { }
        try { source.close(); } catch (Exception ignored) { }
    }
}
