package com.gathin.tvhome;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Named rows of apps, from {@code config.json} key {@code rows}:
 *
 * <pre>
 * "rows": [
 *   { "title": "Agents", "apps": ["com.termux", "su.happ.proxyutility"] },
 *   { "title": "Cloud",  "apps": ["com.redphx.betterxc"] }
 * ]
 * </pre>
 *
 * The same contract as every other key in the overlay: absent, wrongly typed or out of range is
 * ignored rather than fatal, because a theme written for a later build must not blank the home
 * screen. A row without a title gets an empty one; a row without apps is dropped, since an empty
 * row is a gap nobody asked for. Limits: {@link #MAX_ROWS} rows of {@link #MAX_APPS} apps.
 *
 * Pure data, no Android types: this is the class the JVM tests exercise.
 */
final class Rows {
    static final int MAX_ROWS = 6;
    static final int MAX_APPS = 12;

    /** One row: its heading and the packages in it, in order. */
    static final class Row {
        final String title;
        final List<String> apps;

        Row(String title, List<String> apps) {
            this.title = title;
            this.apps = Collections.unmodifiableList(apps);
        }
    }

    static final Rows EMPTY = new Rows(Collections.emptyList());

    private final List<Row> rows;

    private Rows(List<Row> rows) {
        this.rows = Collections.unmodifiableList(rows);
    }

    /** True when the theme asked for named rows; false keeps the dock-and-grid home of 3.4-attune.3. */
    boolean isEmpty() {
        return rows.isEmpty();
    }

    int count() {
        return rows.size();
    }

    Row row(int index) {
        return index >= 0 && index < rows.size() ? rows.get(index) : null;
    }

    List<Row> all() {
        return rows;
    }

    /** Parses the {@code rows} key; anything unreadable yields {@link #EMPTY}, never an exception. */
    static Rows parse(JSONObject json) {
        if (json == null) return EMPTY;
        Object raw = json.opt("rows");
        if (!(raw instanceof JSONArray)) return EMPTY;
        JSONArray list = (JSONArray) raw;
        List<Row> out = new ArrayList<>();
        for (int i = 0; i < list.length() && out.size() < MAX_ROWS; i++) {
            JSONObject item = list.optJSONObject(i);
            if (item == null) continue;
            String title = item.optString("title", "").trim();
            Object appsRaw = item.opt("apps");
            if (!(appsRaw instanceof JSONArray)) continue;
            JSONArray appsList = (JSONArray) appsRaw;
            List<String> apps = new ArrayList<>();
            for (int j = 0; j < appsList.length() && apps.size() < MAX_APPS; j++) {
                Object a = appsList.opt(j);
                if (!(a instanceof String)) continue;
                String pkg = ((String) a).trim();
                if (!pkg.isEmpty() && !apps.contains(pkg)) apps.add(pkg);
            }
            if (!apps.isEmpty()) out.add(new Row(title, apps));
        }
        return out.isEmpty() ? EMPTY : new Rows(out);
    }

    /** True when a package appears in any row; the grid must not repeat it when rows are shown. */
    boolean contains(String pkg) {
        for (Row r : rows) {
            if (r.apps.contains(pkg)) return true;
        }
        return false;
    }

    /** Index of the row holding {@code pkg}, or -1. */
    int indexOfPackage(String pkg) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).apps.contains(pkg)) return i;
        }
        return -1;
    }

    /**
     * Packages the owner added to Home from the App library that no configured row names. With {@code rows}
     * in use the row list is the whole home screen, so an added app would otherwise vanish on the next
     * reload: AppAdapter shows these under an "Added" heading instead.
     */
    List<String> extras(java.util.Collection<String> added) {
        List<String> out = new ArrayList<>();
        if (added == null) return out;
        for (String pkg : added) {
            if (pkg != null && !pkg.isEmpty() && !contains(pkg)) out.add(pkg);
        }
        return out;
    }

    /** Index of the row whose package matches {@code key} (package, or package/class), or -1. */
    int indexOfKey(String key) {
        if (key == null) return -1;
        int slash = key.indexOf('/');
        return indexOfPackage(slash > 0 ? key.substring(0, slash) : key);
    }
}
