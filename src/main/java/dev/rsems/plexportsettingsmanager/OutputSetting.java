package dev.rsems.plexportsettingsmanager;

import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

public class OutputSetting {

    private final Element element;
    private final StringProperty outputName = new SimpleStringProperty();
    private String originalName;

    public OutputSetting(Element element) {
        this.element = element;
        // Use wildcard namespace so both 9.5 (DxO.OpticsPro.OutputSettings) and
        // 9.6+ (DxO.PhotoLab.Common.OutputSettings) are handled transparently.
        NodeList nodes = element.getElementsByTagNameNS("*", "OutputName");
        if (nodes.getLength() > 0) {
            outputName.set(nodes.item(0).getTextContent());
        }
        originalName = outputName.get();
        outputName.addListener((obs, oldVal, newVal) -> {
            NodeList nameNodes = element.getElementsByTagNameNS("*", "OutputName");
            if (nameNodes.getLength() > 0) {
                nameNodes.item(0).setTextContent(newVal);
            }
        });
    }

    public Element getElement() {
        return element;
    }

    public String getOutputName() {
        return outputName.get();
    }

    public void setOutputName(String name) {
        outputName.set(name);
    }

    public StringProperty outputNameProperty() {
        return outputName;
    }

    public String getId() {
        return getField("Id");
    }

    public void setId(String id) {
        setField("Id", id);
    }

    /** The value of a field, or null if there is no such field. */
    public String getField(String name) {
        NodeList nodes = element.getElementsByTagNameNS("*", name);
        return nodes.getLength() > 0 ? nodes.item(0).getTextContent() : null;
    }

    /** Changes a field if there is one of that name. For the name, use {@link #setOutputName}. */
    public void setField(String name, String value) {
        NodeList nodes = element.getElementsByTagNameNS("*", name);
        if (nodes.getLength() > 0) nodes.item(0).setTextContent(value);
    }

    public boolean isModified() {
        String current = outputName.get();
        return current != null ? !current.equals(originalName) : originalName != null;
    }

    public void resetModified() {
        originalName = outputName.get();
    }

    public List<String[]> getAllProperties() {
        List<String[]> props = new ArrayList<>();
        NodeList children = element.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.ELEMENT_NODE) {
                // getLocalName() is null when the parser is not namespace-aware;
                // fall back to stripping the prefix from getNodeName().
                String name = child.getLocalName();
                if (name == null) {
                    String nodeName = child.getNodeName();
                    int colon = nodeName.indexOf(':');
                    name = colon >= 0 ? nodeName.substring(colon + 1) : nodeName;
                }
                props.add(new String[]{name, child.getTextContent().trim()});
            }
        }
        return props;
    }

    /** Fields that an overwritten setting keeps, so they don't count as differences. */
    private static final Set<String> KEPT = Set.of("Id", "Enabled");

    /**
     * A field of two settings. If one of them is in an older format where the field had another
     * name, {@code name} is the new one.
     *
     * @param first      the value in the first setting, or null if there is no such field
     * @param second     the value in the second setting, or null if there is no such field
     * @param firstName  the name in the first setting, or null if there is no such field
     * @param secondName the name in the second setting, or null if there is no such field
     */
    public record Field(String name, String first, String second, String firstName, String secondName) {

        /** True also if only one of the settings has this field. The Id and "Enabled" don't count. */
        public boolean isDifferent() {
            return !KEPT.contains(name) && !Objects.equals(first, second);
        }
    }

    /**
     * The fields in which two settings of the same format differ, as {name, first value, second
     * value}. The Id and whether it is selected for export don't count: an overwritten setting
     * keeps these two.
     */
    public static List<String[]> differences(OutputSetting first, OutputSetting second) {
        return sideBySide(first, second).stream()
                .map(f -> new String[] {f.name(), Objects.toString(f.first(), ""), Objects.toString(f.second(), "")})
                .filter(f -> !KEPT.contains(f[0]) && !f[1].equals(f[2])).toList();
    }

    /** All fields of two settings, also of different formats, in alphabetical order as in the file. */
    public static List<Field> sideBySide(OutputSetting first, OutputSetting second) {
        Map<String, String> a = first.fields();
        Map<String, String> b = second.fields();
        Map<String, String> namesInA = commonNames(a, b);
        Map<String, String> namesInB = commonNames(b, a);
        Set<String> names = new TreeSet<>(namesInA.keySet());
        names.addAll(namesInB.keySet());
        return names.stream().map(n -> new Field(n, a.get(namesInA.get(n)), b.get(namesInB.get(n)),
                namesInA.get(n), namesInB.get(n))).toList();
    }

    /** The names of the fields by the name to show: the new one if a field was renamed and {@code other} has that. */
    private static Map<String, String> commonNames(Map<String, String> fields, Map<String, String> other) {
        Map<String, String> result = new HashMap<>();
        for (String name : fields.keySet()) {
            String newName = SettingsConverter.RENAMED.get(name);
            result.put(newName != null && other.containsKey(newName) ? newName : name, name);
        }
        return result;
    }

    private Map<String, String> fields() {
        Map<String, String> result = new LinkedHashMap<>();
        for (String[] p : getAllProperties()) result.put(p[0], p[1]);
        return result;
    }

    @Override
    public String toString() {
        return getOutputName();
    }
}
