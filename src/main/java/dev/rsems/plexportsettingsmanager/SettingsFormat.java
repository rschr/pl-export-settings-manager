package dev.rsems.plexportsettingsmanager;

import org.w3c.dom.Element;

import java.util.List;

/**
 * The formats in which PhotoLab has stored its export settings, oldest first.
 * <p>
 * The format of a setting is recognized by the field that was new in it, not by the PhotoLab
 * version. Versions only serve as a fallback for lists without any entries.
 * See {@link SettingsConverter} for what changed from one format to the next.
 */
public enum SettingsFormat {

    V3   ("3",       "3.0",  null),
    V4_0 ("4.0–4.1", "4.0",  "WatermarkPreset"),
    V4_2 ("4.2–4.3", "4.2",  "ResizingMode"),
    V5   ("5–6.0",   "5.0",  "MetadataTypes"),
    V6_1 ("6.1–8",   "6.1",  "ProtectSaturatedColors"),
    V9_0 ("9.0–9.5", "9.0",  "DestinationSubfolder"),
    V9_6 ("9.6–9.x", "9.6",  "DngQuality"),
    V10  ("10",      "10.0", "AffinityIncludeOriginalLayer");

    private static final String NAMESPACE_BASE = "http://schemas.datacontract.org/2004/07/";

    private final String label;
    private final PhotoLabVersion since;
    private final String markerField;

    SettingsFormat(String label, String since, String markerField) {
        this.label = label;
        this.since = PhotoLabVersion.parse(since).orElseThrow();
        this.markerField = markerField;
    }

    /** The PhotoLab versions using this format, for display. */
    public String label() {
        return label;
    }

    /** XML namespace of the fields; PhotoLab 9.6 moved them to a new one. */
    public String namespace() {
        return NAMESPACE_BASE + (isBefore(V9_6)
                ? "DxO.OpticsPro.OutputSettings"
                : "DxO.PhotoLab.Common.OutputSettings");
    }

    public boolean isBefore(SettingsFormat other) {
        return compareTo(other) < 0;
    }

    /** Recognizes the format of a single {@code anyType} element. */
    public static SettingsFormat of(Element setting) {
        for (SettingsFormat f : List.of(values()).reversed()) {
            if (f.markerField != null
                    && setting.getElementsByTagNameNS("*", f.markerField).getLength() > 0) {
                return f;
            }
        }
        return V3;
    }

    /** The format that the given PhotoLab version writes. */
    public static SettingsFormat ofVersion(PhotoLabVersion version) {
        SettingsFormat result = V3;
        for (SettingsFormat f : values()) {
            if (f.since.compareTo(version) <= 0) result = f;
        }
        return result;
    }
}
