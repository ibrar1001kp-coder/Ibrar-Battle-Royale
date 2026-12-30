package com.ibrar.ibrarai;

// Ibrar AI - generic phone-control accessibility service.
// Talks to the Python/Kivy side only through two small JSON files inside
// getFilesDir()/agent/ (cmd.json written by Python, result.json + screen.json
// written by this service). No network access, no other app's data is sent
// anywhere outside this device.

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.List;

public class IbrarAccessService extends AccessibilityService {
    private static final String TAG = "IbrarAccessService";
    private static final int POLL_MS = 300;
    private static final int MAX_NODES = 220;
    private static final int MAX_DEPTH = 40;

    private Handler handler;
    private File dir, cmdFile, resultFile, screenFile, screenTmp;
    private int lastSeq = -1;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        AccessibilityServiceInfo info = new AccessibilityServiceInfo();
        info.eventTypes = AccessibilityEvent.TYPES_ALL_MASK;
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
        info.flags = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        info.notificationTimeout = 100;
        setServiceInfo(info);

        dir = new File(getFilesDir(), "agent");
        dir.mkdirs();
        cmdFile = new File(dir, "cmd.json");
        resultFile = new File(dir, "result.json");
        screenFile = new File(dir, "screen.json");
        screenTmp = new File(dir, "screen.json.tmp");

        handler = new Handler(Looper.getMainLooper());
        handler.post(pollLoop);
        Log.i(TAG, "Ibrar AI accessibility service connected");
    }

    private final Runnable pollLoop = new Runnable() {
        @Override
        public void run() {
            try {
                checkCommand();
            } catch (Exception e) {
                Log.e(TAG, "poll error", e);
            }
            handler.postDelayed(this, POLL_MS);
        }
    };

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // The poll loop drives everything; nothing needed here.
    }

    @Override
    public void onInterrupt() {
    }

    // ---- command handling -------------------------------------------------

    private void checkCommand() {
        if (!cmdFile.exists()) return;
        JSONObject cmd = readJson(cmdFile);
        if (cmd == null) return;
        int seq = cmd.optInt("seq", -1);
        if (seq <= lastSeq) return;
        lastSeq = seq;

        JSONObject result = new JSONObject();
        try {
            result.put("seq", seq);
            String type = cmd.optString("type", "");
            switch (type) {
                case "dump":
                    writeScreenDump();
                    result.put("ok", true);
                    break;
                case "tap":
                    result.put("ok", tapNode(cmd.optJSONObject("node")));
                    break;
                case "type":
                    result.put("ok", typeIntoNode(cmd.optJSONObject("node"), cmd.optString("text", "")));
                    break;
                case "swipe":
                    doSwipe(cmd.optInt("x1"), cmd.optInt("y1"), cmd.optInt("x2"), cmd.optInt("y2"));
                    result.put("ok", true);
                    break;
                case "back":
                    result.put("ok", performGlobalAction(GLOBAL_ACTION_BACK));
                    break;
                case "home":
                    result.put("ok", performGlobalAction(GLOBAL_ACTION_HOME));
                    break;
                case "recents":
                    result.put("ok", performGlobalAction(GLOBAL_ACTION_RECENTS));
                    break;
                case "open_app":
                    result.put("ok", openApp(cmd.optString("package", "")));
                    break;
                default:
                    result.put("ok", false);
                    result.put("error", "unknown command: " + type);
            }
        } catch (Exception e) {
            try {
                result.put("ok", false);
                result.put("error", String.valueOf(e.getMessage()));
            } catch (JSONException ignored) {
            }
        }
        writeJson(resultFile, result);
    }

    // ---- screen dump --------------------------------------------------

    private void writeScreenDump() {
        JSONObject out = new JSONObject();
        JSONArray nodes = new JSONArray();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        try {
            if (root == null) {
                put(out, "error", "no active window");
            } else {
                put(out, "app", String.valueOf(root.getPackageName()));
                int[] count = {0};
                collect(root, nodes, count, 0);
            }
        } catch (Exception e) {
            put(out, "error", String.valueOf(e.getMessage()));
        }
        put(out, "nodes", nodes);
        try {
            FileOutputStream fos = new FileOutputStream(screenTmp);
            fos.write(out.toString().getBytes("UTF-8"));
            fos.close();
            screenTmp.renameTo(screenFile);
        } catch (Exception e) {
            Log.e(TAG, "write screen dump failed", e);
        }
    }

    private void collect(AccessibilityNodeInfo node, JSONArray nodes, int[] count, int depth) {
        if (node == null || count[0] >= MAX_NODES || depth >= MAX_DEPTH) return;
        boolean interesting = node.isClickable() || node.isEditable() || node.isCheckable()
                || (node.getText() != null && node.getText().length() > 0)
                || (node.getContentDescription() != null && node.getContentDescription().length() > 0);
        if (interesting) {
            JSONObject n = new JSONObject();
            Rect r = new Rect();
            node.getBoundsInScreen(r);
            put(n, "i", count[0]);
            put(n, "text", node.getText() == null ? "" : node.getText().toString());
            put(n, "desc", node.getContentDescription() == null ? "" : node.getContentDescription().toString());
            put(n, "cls", node.getClassName() == null ? "" : node.getClassName().toString());
            put(n, "clickable", node.isClickable());
            put(n, "editable", node.isEditable());
            put(n, "checked", node.isChecked());
            put(n, "bounds", r.left + "," + r.top + "," + r.right + "," + r.bottom);
            nodes.put(n);
            count[0]++;
        }
        int childCount = node.getChildCount();
        for (int i = 0; i < childCount; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            collect(child, nodes, count, depth + 1);
        }
    }

    // ---- finding a node again from a dump record -----------------------

    // Re-walks the current tree and returns the node whose text/desc/class and
    // rounded bounds match the descriptor the Python side sent back. This is
    // more robust than caching AccessibilityNodeInfo objects, which Android
    // invalidates as soon as the screen changes.
    private AccessibilityNodeInfo findNode(JSONObject wanted) {
        if (wanted == null) return null;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        String text = wanted.optString("text", "");
        String desc = wanted.optString("desc", "");
        String cls = wanted.optString("cls", "");
        String bounds = wanted.optString("bounds", "");
        List<AccessibilityNodeInfo> stack = new ArrayList<>();
        stack.add(root);
        while (!stack.isEmpty()) {
            AccessibilityNodeInfo n = stack.remove(stack.size() - 1);
            if (n == null) continue;
            String nt = n.getText() == null ? "" : n.getText().toString();
            String nd = n.getContentDescription() == null ? "" : n.getContentDescription().toString();
            String nc = n.getClassName() == null ? "" : n.getClassName().toString();
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            String nb = r.left + "," + r.top + "," + r.right + "," + r.bottom;
            if (nt.equals(text) && nd.equals(desc) && nc.equals(cls) && nb.equals(bounds)) {
                return n;
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                stack.add(n.getChild(i));
            }
        }
        return null;
    }

    private boolean tapNode(JSONObject wanted) {
        AccessibilityNodeInfo n = findNode(wanted);
        if (n != null && n.isClickable() && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true;
        }
        // fall back to a tap gesture in the middle of the remembered bounds,
        // for nodes whose click target isn't the matched element itself.
        if (wanted != null) {
            String[] b = wanted.optString("bounds", "").split(",");
            if (b.length == 4) {
                try {
                    int x = (Integer.parseInt(b[0]) + Integer.parseInt(b[2])) / 2;
                    int y = (Integer.parseInt(b[1]) + Integer.parseInt(b[3])) / 2;
                    return tapPoint(x, y);
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return false;
    }

    private boolean typeIntoNode(JSONObject wanted, String text) {
        AccessibilityNodeInfo n = findNode(wanted);
        if (n == null) return false;
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
    }

    private boolean tapPoint(int x, int y) {
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription.StrokeDescription stroke =
                new GestureDescription.StrokeDescription(path, 0, 60);
        GestureDescription gesture = new GestureDescription.Builder().addStroke(stroke).build();
        return dispatchGesture(gesture, null, null);
    }

    private void doSwipe(int x1, int y1, int x2, int y2) {
        Path path = new Path();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        GestureDescription.StrokeDescription stroke =
                new GestureDescription.StrokeDescription(path, 0, 300);
        GestureDescription gesture = new GestureDescription.Builder().addStroke(stroke).build();
        dispatchGesture(gesture, null, null);
    }

    private boolean openApp(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        PackageManager pm = getPackageManager();
        Intent launch = pm.getLaunchIntentForPackage(pkg);
        if (launch == null) return false;
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(launch);
        return true;
    }

    // ---- tiny json file helpers ----------------------------------------

    private static void put(JSONObject o, String k, Object v) {
        try {
            o.put(k, v);
        } catch (JSONException ignored) {
        }
    }

    private JSONObject readJson(File f) {
        try {
            FileInputStream fis = new FileInputStream(f);
            byte[] buf = new byte[(int) f.length()];
            int off = 0, n;
            while (off < buf.length && (n = fis.read(buf, off, buf.length - off)) > 0) off += n;
            fis.close();
            return new JSONObject(new String(buf, "UTF-8"));
        } catch (Exception e) {
            return null;
        }
    }

    private void writeJson(File f, JSONObject obj) {
        try {
            File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
            FileOutputStream fos = new FileOutputStream(tmp);
            fos.write(obj.toString().getBytes("UTF-8"));
            fos.close();
            tmp.renameTo(f);
        } catch (Exception e) {
            Log.e(TAG, "write result failed", e);
        }
    }
}
