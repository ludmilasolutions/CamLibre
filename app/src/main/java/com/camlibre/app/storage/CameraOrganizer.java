package com.camlibre.app.storage;

import com.camlibre.app.model.CameraProfile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-Java camera search, filtering, favorite prioritization, sorting, and location grouping.
 * Never inspects or matches password fields.
 */
public final class CameraOrganizer {

    public static final String FILTER_ALL = "__ALL__";
    public static final String FILTER_FAVORITES = "__FAVORITES__";

    private CameraOrganizer() {}

    /**
     * Filters cameras by search query (name, location, manufacturer, model, protocol)
     * and optional location/favorites filter, then sorts according to SortOrder.
     */
    public static List<CameraProfile> filterAndSort(List<CameraProfile> source,
                                                    String query,
                                                    String locationFilter,
                                                    AppPreferences.SortOrder sortOrder) {
        if (source == null || source.isEmpty()) {
            return Collections.emptyList();
        }
        String q = query != null ? query.trim().toLowerCase(Locale.ROOT) : "";
        String loc = locationFilter != null ? locationFilter.trim() : FILTER_ALL;

        List<CameraProfile> out = new ArrayList<>();
        for (CameraProfile p : source) {
            if (p == null) continue;
            if (FILTER_FAVORITES.equals(loc) && !p.favorite) {
                continue;
            }
            if (!FILTER_ALL.equals(loc) && !FILTER_FAVORITES.equals(loc) && !loc.isEmpty()) {
                String camLoc = p.location != null ? p.location.trim() : "";
                if (!camLoc.equalsIgnoreCase(loc)) {
                    continue;
                }
            }
            if (!q.isEmpty() && !matchesQuerySafe(p, q)) {
                continue;
            }
            out.add(p);
        }

        AppPreferences.SortOrder order = sortOrder != null ? sortOrder : AppPreferences.SortOrder.FAVORITES_FIRST;
        Collections.sort(out, comparatorFor(order));
        return out;
    }

    /**
     * Intentionally searches ONLY public non-secret metadata (never username/password/URL secrets).
     */
    public static boolean matchesQuerySafe(CameraProfile p, String lowerQuery) {
        if (p == null || lowerQuery == null || lowerQuery.isEmpty()) return true;
        return containsLower(p.name, lowerQuery)
                || containsLower(p.location, lowerQuery)
                || containsLower(p.manufacturer, lowerQuery)
                || containsLower(p.model, lowerQuery)
                || containsLower(p.protocol, lowerQuery);
    }

    private static boolean containsLower(String field, String lowerQuery) {
        return field != null && field.toLowerCase(Locale.ROOT).contains(lowerQuery);
    }

    public static Comparator<CameraProfile> comparatorFor(AppPreferences.SortOrder order) {
        if (order == AppPreferences.SortOrder.NAME_ASC) {
            return (a, b) -> safeName(a).compareToIgnoreCase(safeName(b));
        }
        if (order == AppPreferences.SortOrder.LOCATION) {
            return (a, b) -> {
                String la = safeLocation(a);
                String lb = safeLocation(b);
                if (la.isEmpty() && !lb.isEmpty()) return 1;
                if (!la.isEmpty() && lb.isEmpty()) return -1;
                int c = la.compareToIgnoreCase(lb);
                if (c != 0) return c;
                if (a.favorite != b.favorite) return a.favorite ? -1 : 1;
                return safeName(a).compareToIgnoreCase(safeName(b));
            };
        }
        // FAVORITES_FIRST (default)
        return (a, b) -> {
            if (a.favorite != b.favorite) return a.favorite ? -1 : 1;
            return safeName(a).compareToIgnoreCase(safeName(b));
        };
    }

    /**
     * Extracts unique non-empty locations from configured cameras in alphabetical order.
     */
    public static List<String> extractDistinctLocations(List<CameraProfile> cameras) {
        if (cameras == null) return Collections.emptyList();
        List<String> locs = new ArrayList<>();
        for (CameraProfile p : cameras) {
            if (p != null && p.location != null) {
                String trimmed = p.location.trim();
                if (!trimmed.isEmpty()) {
                    boolean exists = false;
                    for (String existing : locs) {
                        if (existing.equalsIgnoreCase(trimmed)) {
                            exists = true;
                            break;
                        }
                    }
                    if (!exists) locs.add(trimmed);
                }
            }
        }
        Collections.sort(locs, String.CASE_INSENSITIVE_ORDER);
        return locs;
    }

    /**
     * Groups sorted cameras by location label (unassigned grouped under fallbackLabel).
     */
    public static Map<String, List<CameraProfile>> groupByLocation(List<CameraProfile> cameras, String unassignedLabel) {
        Map<String, List<CameraProfile>> grouped = new LinkedHashMap<>();
        if (cameras == null) return grouped;
        for (CameraProfile p : cameras) {
            if (p == null) continue;
            String key = (p.location != null && !p.location.trim().isEmpty())
                    ? p.location.trim()
                    : unassignedLabel;
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(p);
        }
        return grouped;
    }

    private static String safeName(CameraProfile p) {
        return (p != null && p.name != null) ? p.name.trim() : "";
    }

    private static String safeLocation(CameraProfile p) {
        return (p != null && p.location != null) ? p.location.trim() : "";
    }
}
