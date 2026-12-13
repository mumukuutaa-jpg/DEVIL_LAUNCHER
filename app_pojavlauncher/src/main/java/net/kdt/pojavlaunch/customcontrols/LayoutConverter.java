package net.kdt.pojavlaunch.customcontrols;

import com.google.gson.JsonSyntaxException;

import net.kdt.pojavlaunch.LwjglGlfwKeycode;
import net.kdt.pojavlaunch.Tools;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.lwjgl.glfw.CallbackBridge;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Locale;

public class LayoutConverter {
    /** Oldest JSON schema still accepted directly (v1-v6 go through their own converters). */
    private static final int MIN_DIRECT_IMPORT_VERSION = 7;

    public static CustomControls loadAndConvertIfNecessary(String jsonPath) throws IOException, JsonSyntaxException {

        String jsonLayoutData = Tools.read(jsonPath);
        try {
            JSONObject layoutJobj = new JSONObject(jsonLayoutData);

            if (!layoutJobj.has("version")) { //v1 layout
                CustomControls layout = LayoutConverter.convertV1Layout(layoutJobj);
                layout.save(jsonPath);
                return layout;
            } else {
                int version = layoutJobj.optInt("version", -1);
                if (version == 2) {
                    CustomControls layout = LayoutConverter.convertV2Layout(layoutJobj);
                    layout.save(jsonPath);
                    return layout;
                }
                if (version == 3 || version == 4 || version == 5) {
                    return LayoutConverter.convertV3_4Layout(layoutJobj);
                }
                if (version >= 6 && version < MIN_DIRECT_IMPORT_VERSION) {
                    return convertV6_7Layout(layoutJobj);
                }
                // v7 (legacy) and v8/v9 (current MJ / Pojav / Mojo) are all
                // parsed with the v9 fallback pipeline. Unknown future versions
                // are treated leniently too, so importing a newer layout never
                // crashes the launcher.
                if (version >= MIN_DIRECT_IMPORT_VERSION) {
                    return convertToV9Layout(layoutJobj);
                }
            }
            return null;
        } catch (JSONException e) {
            throw new JsonSyntaxException("Failed to load", e);
        }
    }


    /**
     * Normalize the layout to v9 from v6/7. An issue from the joystick height and position has to be fixed.
     * @param oldLayoutJson The old layout
     * @return The new layout with the fixed joystick height
     */
    public static CustomControls convertV6_7Layout(JSONObject oldLayoutJson) {
        return convertToV9Layout(oldLayoutJson);
    }

    /**
     * Parse any v7+ layout, filling in the v9 defaults for every optional
     * button, drawer, joystick and dynamic position/scale property before Gson
     * sees it. This keeps v7/v8 files loading exactly like they used to while
     * making MJ v9 files (which may omit optional keys) import cleanly.
     */
    private static CustomControls convertToV9Layout(JSONObject oldLayoutJson) {
        applyJsonDefaults(oldLayoutJson);

        CustomControls layout = Tools.GLOBAL_GSON.fromJson(oldLayoutJson.toString(), CustomControls.class);
        if (layout == null) layout = new CustomControls();
        layout.applyDefaults();

        // v6/v7 joysticks could be taller than wide; square them without moving
        // the rendered joystick and keep the dynamic position math in sync.
        for (ControlJoystickData data : layout.mJoystickDataList) {
            if (data == null || data.getWidth() <= 0f) continue;
            if (data.getHeight() > data.getWidth()) {
                float ratio = data.getHeight() / data.getWidth();

                data.dynamicX = data.dynamicX.replace("${height}", "(" + ratio + " * ${height})");
                data.dynamicY = data.dynamicY.replace("${height}", "(" + ratio + " * ${height})") +  " + (" + (ratio-1) + " * ${height})";

                data.setHeight(data.getWidth());
            }
        }
        layout.version = CustomControls.CURRENT_VERSION;
        return layout;
    }

    /**
     * Normalize the layout to v9 from v3/4: The stroke width is no longer dependant on the button size
     */
    private static CustomControls convertV3_4Layout(JSONObject oldLayoutJson) {
        applyJsonDefaults(oldLayoutJson);
        CustomControls layout = Tools.GLOBAL_GSON.fromJson(oldLayoutJson.toString(), CustomControls.class);
        if (layout == null) layout = new CustomControls();
        layout.applyDefaults();
        convertStrokeWidth(layout);
        layout.version = CustomControls.CURRENT_VERSION;
        return layout;
    }


    private static CustomControls convertV2Layout(JSONObject oldLayoutJson) throws JSONException {
        applyJsonDefaults(oldLayoutJson);
        CustomControls layout = Tools.GLOBAL_GSON.fromJson(oldLayoutJson.toString(), CustomControls.class);
        if (layout == null) layout = new CustomControls();
        layout.applyDefaults();
        JSONArray layoutMainArray = oldLayoutJson.getJSONArray("mControlDataList");
        layout.mControlDataList = new ArrayList<>(layoutMainArray.length());
        for (int i = 0; i < layoutMainArray.length(); i++) {
            JSONObject button = layoutMainArray.optJSONObject(i);
            if (button == null) continue;
            ControlData n_button = Tools.GLOBAL_GSON.fromJson(button.toString(), ControlData.class);
            if (n_button == null) continue;
            n_button.applyDefaults();
            if (!Tools.isValidString(n_button.dynamicX) && button.has("x")) {
                double buttonC = button.getDouble("x");
                double ratio = buttonC / CallbackBridge.physicalWidth;
                n_button.dynamicX = ratio + " * ${screen_width}";
            }
            if (!Tools.isValidString(n_button.dynamicY) && button.has("y")) {
                double buttonC = button.getDouble("y");
                double ratio = buttonC / CallbackBridge.physicalHeight;
                n_button.dynamicY = ratio + " * ${screen_height}";
            }
            layout.mControlDataList.add(n_button);
        }
        JSONArray layoutDrawerArray = oldLayoutJson.getJSONArray("mDrawerDataList");
        layout.mDrawerDataList = new ArrayList<>();
        for (int i = 0; i < layoutDrawerArray.length(); i++) {
            JSONObject button = layoutDrawerArray.optJSONObject(i);
            if (button == null) continue;
            JSONObject buttonProperties = button.optJSONObject("properties");
            if (buttonProperties == null) buttonProperties = new JSONObject();
            ControlDrawerData n_button = Tools.GLOBAL_GSON.fromJson(button.toString(), ControlDrawerData.class);
            if (n_button == null) continue;
            n_button.applyDefaults();
            if (!Tools.isValidString(n_button.properties.dynamicX) && buttonProperties.has("x")) {
                double buttonC = buttonProperties.getDouble("x");
                double ratio = buttonC / CallbackBridge.physicalWidth;
                n_button.properties.dynamicX = ratio + " * ${screen_width}";
            }
            if (!Tools.isValidString(n_button.properties.dynamicY) && buttonProperties.has("y")) {
                double buttonC = buttonProperties.getDouble("y");
                double ratio = buttonC / CallbackBridge.physicalHeight;
                n_button.properties.dynamicY = ratio + " * ${screen_height}";
            }
            layout.mDrawerDataList.add(n_button);
        }
        convertStrokeWidth(layout);

        layout.version = CustomControls.CURRENT_VERSION;
        return layout;
    }

    private static CustomControls convertV1Layout(JSONObject oldLayoutJson) throws JSONException {
        CustomControls empty = new CustomControls();
        JSONArray layoutMainArray = oldLayoutJson.optJSONArray("mControlDataList");
        if (layoutMainArray == null) layoutMainArray = new JSONArray();
        for (int i = 0; i < layoutMainArray.length(); i++) {
            JSONObject button = layoutMainArray.optJSONObject(i);
            if (button == null) continue;
            ControlData n_button = new ControlData();
            int[] keycodes = new int[]{LwjglGlfwKeycode.GLFW_KEY_UNKNOWN,
                    LwjglGlfwKeycode.GLFW_KEY_UNKNOWN,
                    LwjglGlfwKeycode.GLFW_KEY_UNKNOWN,
                    LwjglGlfwKeycode.GLFW_KEY_UNKNOWN};
            n_button.dynamicX = button.optString("dynamicX", "");
            n_button.dynamicY = button.optString("dynamicY", "");
            if (!Tools.isValidString(n_button.dynamicX) && button.has("x")) {
                double buttonC = button.getDouble("x");
                double ratio = buttonC / CallbackBridge.physicalWidth;
                n_button.dynamicX = ratio + " * ${screen_width}";
            }
            if (!Tools.isValidString(n_button.dynamicY) && button.has("y")) {
                double buttonC = button.getDouble("y");
                double ratio = buttonC / CallbackBridge.physicalHeight;
                n_button.dynamicY = ratio + " * ${screen_height}";
            }
            n_button.name = button.optString("name", "button");
            n_button.opacity = ((float) ((button.optInt("transparency", 0) - 100) * -1)) / 100f;
            n_button.passThruEnabled = button.optBoolean("passThruEnabled", false);
            n_button.isToggle = button.optBoolean("isToggle", false);
            n_button.setHeight(button.optInt("height", 50));
            n_button.setWidth(button.optInt("width", 50));
            n_button.bgColor = 0x4d000000;
            n_button.strokeWidth = 0;
            if (button.optBoolean("isRound", false)) {
                n_button.cornerRadius = 35f;
            }
            int next_idx = 0;
            if (button.optBoolean("holdShift", false)) {
                keycodes[next_idx] = LwjglGlfwKeycode.GLFW_KEY_LEFT_SHIFT;
                next_idx++;
            }
            if (button.optBoolean("holdCtrl", false)) {
                keycodes[next_idx] = LwjglGlfwKeycode.GLFW_KEY_LEFT_CONTROL;
                next_idx++;
            }
            if (button.optBoolean("holdAlt", false)) {
                keycodes[next_idx] = LwjglGlfwKeycode.GLFW_KEY_LEFT_ALT;
                next_idx++;
            }
            keycodes[next_idx] = button.optInt("keycode", LwjglGlfwKeycode.GLFW_KEY_UNKNOWN);
            n_button.keycodes = keycodes;
            n_button.applyDefaults();
            empty.mControlDataList.add(n_button);
        }
        empty.scaledAt = (float) oldLayoutJson.optDouble("scaledAt", 100d);
        empty.applyDefaults();
        empty.version = CustomControls.CURRENT_VERSION;
        return empty;
    }

    /* ── v9 JSON fallbacks ───────────────────────────────────────────────
       These helpers use opt* everywhere and only write a value when the key
       is missing or unusable, so imported layouts keep their exact
       coordinates, sizes, keycodes, colours and scaling. */

    private static void applyJsonDefaults(JSONObject layout) {
        double scaledAt = layout.optDouble("scaledAt", 100d);
        if (Double.isNaN(scaledAt) || Double.isInfinite(scaledAt) || scaledAt <= 0d) {
            layout.remove("scaledAt");
            safePut(layout, "scaledAt", 100d);
        } else if (!layout.has("scaledAt")) {
            safePut(layout, "scaledAt", scaledAt);
        }
        normalizeControlArray(layout, "mControlDataList", false);
        normalizeControlArray(layout, "mDrawerDataList", true);
        normalizeControlArray(layout, "mJoystickDataList", false);
    }

    private static void normalizeControlArray(JSONObject layout, String key, boolean drawerList) {
        JSONArray source = layout.optJSONArray(key);
        JSONArray normalized = new JSONArray();
        if (source != null) {
            for (int i = 0; i < source.length(); i++) {
                JSONObject entry = source.optJSONObject(i);
                if (entry == null) continue;
                if (drawerList) applyDrawerDefaults(entry);
                else applyControlDefaults(entry);
                safeArrayPut(normalized, entry);
            }
        }
        safePut(layout, key, normalized);
    }

    private static void applyDrawerDefaults(JSONObject drawer) {
        JSONObject properties = drawer.optJSONObject("properties");
        if (properties == null) {
            properties = new JSONObject();
            safePut(drawer, "properties", properties);
        }
        applyControlDefaults(properties);

        JSONArray source = drawer.optJSONArray("buttonProperties");
        JSONArray normalized = new JSONArray();
        if (source != null) {
            for (int i = 0; i < source.length(); i++) {
                JSONObject subButton = source.optJSONObject(i);
                if (subButton == null) continue;
                applyControlDefaults(subButton);
                safeArrayPut(normalized, subButton);
            }
        }
        safePut(drawer, "buttonProperties", normalized);
        safePut(drawer, "orientation", parseOrientation(drawer.optString("orientation", "LEFT")));
    }

    private static String parseOrientation(String raw) {
        if (raw == null) return "LEFT";
        switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "DOWN": return "DOWN";
            case "UP": return "UP";
            case "RIGHT": return "RIGHT";
            case "FREE": return "FREE";
            case "LEFT":
            default: return "LEFT";
        }
    }

    private static void applyControlDefaults(JSONObject control) {
        String dynamicX = control.optString("dynamicX", "");
        if (!Tools.isValidString(dynamicX)) {
            double fixedX = control.optDouble("x", Double.NaN);
            if (!Double.isNaN(fixedX) && CallbackBridge.physicalWidth > 0) {
                dynamicX = (fixedX / CallbackBridge.physicalWidth) + " * ${screen_width}";
            } else {
                dynamicX = "${margin}";
            }
        }
        safePut(control, "dynamicX", dynamicX);

        String dynamicY = control.optString("dynamicY", "");
        if (!Tools.isValidString(dynamicY)) {
            double fixedY = control.optDouble("y", Double.NaN);
            if (!Double.isNaN(fixedY) && CallbackBridge.physicalHeight > 0) {
                dynamicY = (fixedY / CallbackBridge.physicalHeight) + " * ${screen_height}";
            } else {
                dynamicY = "${margin}";
            }
        }
        safePut(control, "dynamicY", dynamicY);

        safePut(control, "name", control.optString("name", "button"));
        safePut(control, "width", optPositive(control, "width", optPositive(control, "size", 50f)));
        safePut(control, "height", optPositive(control, "height", optPositive(control, "size", 50f)));
        safePut(control, "opacity", optRange(control, "opacity", 1f, 0f, 1f));
        safePut(control, "bgColor", control.optInt("bgColor", 0x4D000000));
        safePut(control, "strokeColor", control.optInt("strokeColor", 0xFFFFFFFF));
        safePut(control, "strokeWidth", optPositiveOrZero(control, "strokeWidth", 0f));
        safePut(control, "cornerRadius", optPositiveOrZero(control, "cornerRadius", 0f));
        safePut(control, "isToggle", control.optBoolean("isToggle", false));
        safePut(control, "passThruEnabled", control.optBoolean("passThruEnabled", false));
        safePut(control, "isSwipeable", control.optBoolean("isSwipeable", false));
        safePut(control, "displayInGame", control.optBoolean("displayInGame", true));
        safePut(control, "displayInMenu", control.optBoolean("displayInMenu", true));

        JSONArray keycodes = control.optJSONArray("keycodes");
        if (keycodes == null || keycodes.length() == 0) {
            keycodes = new JSONArray();
            for (int i = 0; i < 4; i++) safeArrayPut(keycodes, LwjglGlfwKeycode.GLFW_KEY_UNKNOWN);
            safePut(control, "keycodes", keycodes);
        }

        safePut(control, "iconType", control.optInt("iconType", ControlData.ICON_NONE));
        safePut(control, "iconTint", control.optInt("iconTint", 0));
        safePut(control, "fpsTextSize", optPositiveOrZero(control, "fpsTextSize", 0f));
        safePut(control, "fpsShowUnit", control.optBoolean("fpsShowUnit", true));

        JSONArray atlasRect = control.optJSONArray("atlasRect");
        if (atlasRect != null && atlasRect.length() != 4) control.remove("atlasRect");
    }

    private static float optPositive(JSONObject object, String key, float fallback) {
        double value = object.optDouble(key, fallback);
        if (Double.isNaN(value) || Double.isInfinite(value) || value <= 0d) return fallback;
        return (float) value;
    }

    private static float optPositiveOrZero(JSONObject object, String key, float fallback) {
        double value = object.optDouble(key, fallback);
        if (Double.isNaN(value) || Double.isInfinite(value) || value < 0d) return fallback;
        return (float) value;
    }

    private static float optRange(JSONObject object, String key, float fallback, float min, float max) {
        double value = object.optDouble(key, fallback);
        if (Double.isNaN(value) || Double.isInfinite(value)) return fallback;
        return (float) Math.max(min, Math.min(max, value));
    }

    private static void safeArrayPut(JSONArray array, Object value) {
        try {
            array.put(value);
        } catch (JSONException ignored) {
            // Constant values only; never abort an import because of a default.
        }
    }

    private static void safePut(JSONObject object, String key, Object value) {
        try {
            object.put(key, value);
        } catch (JSONException ignored) {
            // Keys are constant, so this is unreachable; never let a default
            // value abort the import of an otherwise valid layout.
        }
    }


    /**
     * Convert the layout stroke width to the V5 form
     */
    private static void convertStrokeWidth(CustomControls layout) {
        for (ControlData data : layout.mControlDataList) {
            if (data == null) continue;
            data.strokeWidth = Tools.pxToDp(computeStrokeWidth(data.strokeWidth, data.getWidth(), data.getHeight()));
        }

        for (ControlDrawerData data : layout.mDrawerDataList) {
            if (data == null || data.properties == null) continue;
            data.properties.strokeWidth = Tools.pxToDp(computeStrokeWidth(data.properties.strokeWidth, data.properties.getWidth(), data.properties.getHeight()));
            if (data.buttonProperties == null) continue;
            for (ControlData subButtonData : data.buttonProperties) {
                if (subButtonData == null) continue;
                subButtonData.strokeWidth = Tools.pxToDp(computeStrokeWidth(subButtonData.strokeWidth, data.properties.getWidth(), data.properties.getWidth()));
            }
        }
    }

    /**
     * Convert a size percentage into a px size, used by older layout versions
     */
    static int computeStrokeWidth(float widthInPercent, float width, float height) {
        float maxSize = Math.max(width, height);
        return (int) ((maxSize / 2) * (widthInPercent / 100));
    }
}
