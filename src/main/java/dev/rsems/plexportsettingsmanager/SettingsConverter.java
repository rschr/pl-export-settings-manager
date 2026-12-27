package dev.rsems.plexportsettingsmanager;

import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Converts a single export setting from an older {@link SettingsFormat} to a newer one.
 * <p>
 * The rules follow what PhotoLab itself did to existing settings when it was updated.
 * Converting to an older format is not supported.
 */
public final class SettingsConverter {

    /** Something that could not be carried over; the names are keys in the message bundle. */
    public enum Note {
        WATERMARK("note.watermark"),
        METADATA("note.metadata");

        private final String messageKey;

        Note(String messageKey) { this.messageKey = messageKey; }

        public String messageKey() { return messageKey; }
    }

    public record Result(Element element, List<Note> notes) {}

    /** Fields that only got another name, old to new. */
    static final Map<String, String> RENAMED = Map.of("SuffixForSnaphot", "VirtualCopySuffix");  // sic

    private static final String ARRAYS_NS =
            "http://schemas.microsoft.com/2003/10/Serialization/Arrays";
    private static final String PREFIX = "a";
    private static final String NO_WATERMARK = "00000000-0000-0000-0000-000000000000";
    private static final String KEEP_FILE_NAME =
            "[{\"configuration\":{\"options\":{},\"type\":0},\"type\":\"file_name\"}]";
    private static final Pattern GUID =
            Pattern.compile("\\p{XDigit}{8}(-\\p{XDigit}{4}){3}-\\p{XDigit}{12}");
    private static final Pattern ABSOLUTE_PATH = Pattern.compile("^([A-Za-z]:|[\\\\/]).*");

    private final Document doc;
    private final String namespace;
    // PhotoLab reads and writes the fields in ordinal order, which is the String order
    private final Map<String, Element> fields = new TreeMap<>();
    private final List<Note> notes = new ArrayList<>();

    private SettingsConverter(Document doc, String namespace) {
        this.doc = doc;
        this.namespace = namespace;
    }

    /**
     * Returns a converted copy of {@code source}, owned by {@code targetDoc} but not inserted.
     *
     * @throws IllegalArgumentException if {@code source} is in a newer format than {@code target}
     */
    public static Result convert(Element source, SettingsFormat target, Document targetDoc) {
        SettingsFormat from = SettingsFormat.of(source);
        if (target.isBefore(from)) {
            throw new IllegalArgumentException("Cannot convert from " + from + " to " + target);
        }
        SettingsConverter c = new SettingsConverter(targetDoc, target.namespace());
        c.readFields(source);
        for (SettingsFormat step : SettingsFormat.values()) {
            if (from.isBefore(step) && !target.isBefore(step)) c.upgradeTo(step);
        }
        return new Result(c.build(source), List.copyOf(c.notes));
    }

    private void upgradeTo(SettingsFormat step) {
        switch (step) {
            case V3 -> { }
            case V4_0 -> {
                // The watermark moved from the setting itself to a preset it refers to
                Element watermark = fields.remove("Watermark");
                if (watermark != null && isWatermarkActive(watermark)) notes.add(Note.WATERMARK);
                set("OverrideWatermark", "false");
                set("WatermarkPreset", "");
            }
            case V4_2 -> {
                set("OutputPixelsCount", "2");
                set("OutputPreviousSizeUnit", get("OutputSizeUnit"));
                set("OutputScaleFactor", "100");
                set("OutputSize", larger(get("OutputWidth"), get("OutputHeight")));
                set("ResizingMode", "LongestSide");
            }
            case V5 -> {
                if (!get("SavedExifFields").equals("All")) notes.add(Note.METADATA);
                fields.remove("SavedExifFields");
                set("MetadataTypes", "All");
                String preset = get("WatermarkPreset");
                if (!GUID.matcher(preset).matches()) {
                    if (!preset.isBlank()) notes.add(Note.WATERMARK);
                    set("WatermarkPreset", NO_WATERMARK);
                }
            }
            case V6_1 -> set("ProtectSaturatedColors", "false");
            case V9_0 -> {
                set("AdvancedRenamePattern", KEEP_FILE_NAME);
                set("AllowRenaming", String.valueOf(!get("Suffix").isEmpty()));
                set("BatchRenamingType", "Suffix");
                set("FindString", "");
                set("IsFindAndReplaceCaseSensitive", "false");
                set("ReplaceString", "");
                // A folder relative to the original image is now a subfolder of the original folder
                String folder = get("DestinationFolder");
                boolean relative = get("DestinationIsOriginalFolder").equals("false")
                        && !folder.isBlank() && !ABSOLUTE_PATH.matcher(folder).matches();
                set("DestinationSubfolder", relative ? folder : "");
                if (relative) {
                    set("DestinationFolder", "");
                    set("DestinationIsOriginalFolder", "true");
                }
            }
            case V9_6 -> {
                set("DngQuality", "Uncompressed");
                RENAMED.forEach((oldName, newName) -> {
                    set(newName, get(oldName));
                    fields.remove(oldName);
                });
                if (get("FormatType").equals("Dng")) set("FormatType", "LinearDng");
            }
            case V10 -> set("AffinityIncludeOriginalLayer", "false");
        }
    }

    // ── Fields ────────────────────────────────────────────────────────────────

    private void readFields(Element source) {
        for (Element child : childElements(source)) {
            fields.put(child.getLocalName(), copy(child, child.getNamespaceURI()));
        }
    }

    private String get(String name) {
        Element e = fields.get(name);
        return e == null ? "" : e.getTextContent();
    }

    private void set(String name, String value) {
        Element e = doc.createElementNS(namespace, PREFIX + ":" + name);
        if (!value.isEmpty()) e.setTextContent(value);
        fields.put(name, e);
    }

    // ── XML ───────────────────────────────────────────────────────────────────

    private Element build(Element source) {
        Element result = doc.createElementNS(ARRAYS_NS, "anyType");
        result.setAttributeNS(XMLConstants.XMLNS_ATTRIBUTE_NS_URI, "xmlns:" + PREFIX, namespace);
        String type = source.getAttributeNS(XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI, "type");
        String typeName = type.isEmpty() ? "FileOutputSettings" : type.substring(type.indexOf(':') + 1);
        result.setAttributeNS(XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI, "i:type",
                PREFIX + ":" + typeName);
        fields.values().forEach(result::appendChild);
        return result;
    }

    /** Deep copy that moves elements from {@code sourceNamespace} to the target namespace. */
    private Element copy(Element source, String sourceNamespace) {
        boolean move = sourceNamespace != null && sourceNamespace.equals(source.getNamespaceURI());
        Element result = move
                ? doc.createElementNS(namespace, PREFIX + ":" + source.getLocalName())
                : doc.createElementNS(source.getNamespaceURI(), source.getNodeName());
        NamedNodeMap attributes = source.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            Attr a = (Attr) attributes.item(i);
            boolean ownPrefix = a.getName().equals("xmlns:" + PREFIX);
            if (!ownPrefix) result.setAttributeNS(a.getNamespaceURI(), a.getName(), a.getValue());
        }
        NodeList children = source.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            result.appendChild(child instanceof Element e
                    ? copy(e, sourceNamespace)
                    : doc.importNode(child, true));
        }
        return result;
    }

    private static List<Element> childElements(Element parent) {
        List<Element> result = new ArrayList<>();
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element e) result.add(e);
        }
        return result;
    }

    private static boolean isWatermarkActive(Element watermark) {
        return childElements(watermark).stream()
                .anyMatch(e -> e.getLocalName().equals("Active") && e.getTextContent().equals("true"));
    }

    private static String larger(String a, String b) {
        try {
            return Double.parseDouble(b) > Double.parseDouble(a) ? b : a;
        } catch (NumberFormatException e) {
            return a;
        }
    }
}
