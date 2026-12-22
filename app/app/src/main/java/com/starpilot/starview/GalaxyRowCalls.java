package com.starpilot.starview;

import java.util.List;
import org.json.JSONObject;

/** GalaxyRow's static Companion calls for Kotlin (Kotlin reads "GalaxyRow.Companion" as the nested class). */
final class GalaxyRowCalls {
    private GalaxyRowCalls() {
    }

    static List<GalaxyRow> parse(JSONObject page) {
        return GalaxyRow.Companion.parse(page);
    }

    static List<GalaxyRow> visible(String page, List<GalaxyRow> rows) {
        return GalaxyRow.Companion.visible(page, rows);
    }

    static String fmt(double v) {
        return GalaxyRow.Companion.fmt(v);
    }
}
