package com.camlibre.app.multicam;

/**
 * Multi-Camera Command Center display layouts (Fase D1).
 * Represents visual display slots (1, 2, 4, 6, 9, 16) — NOT a hard guarantee of
 * simultaneous hardware decoding; active streams are governed by ResourceBudgetManager.
 */
public enum MonitoringLayout {
    GRID_1(1, 1, 1, 1, 1, "1"),
    GRID_2(2, 1, 2, 2, 1, "2"),
    GRID_4(4, 2, 2, 2, 2, "4"),
    GRID_6(6, 2, 3, 3, 2, "6"),
    GRID_9(9, 3, 3, 3, 3, "9"),
    GRID_16(16, 4, 4, 4, 4, "16");

    public final int slotCount;
    public final int portraitCols;
    public final int portraitRows;
    public final int landscapeCols;
    public final int landscapeRows;
    public final String shortLabel;

    MonitoringLayout(int slotCount, int portraitCols, int portraitRows,
                     int landscapeCols, int landscapeRows, String shortLabel) {
        this.slotCount = slotCount;
        this.portraitCols = portraitCols;
        this.portraitRows = portraitRows;
        this.landscapeCols = landscapeCols;
        this.landscapeRows = landscapeRows;
        this.shortLabel = shortLabel;
    }

    public int columnsFor(boolean landscape) {
        return landscape ? landscapeCols : portraitCols;
    }

    public int rowsFor(boolean landscape) {
        return landscape ? landscapeRows : portraitRows;
    }

    public static MonitoringLayout fromId(String id) {
        if (id == null) return GRID_4;
        for (MonitoringLayout l : values()) {
            if (l.name().equalsIgnoreCase(id) || l.shortLabel.equals(id)) return l;
        }
        return GRID_4;
    }
}
