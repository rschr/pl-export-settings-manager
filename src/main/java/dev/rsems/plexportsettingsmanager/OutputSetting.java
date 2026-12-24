package dev.rsems.plexportsettingsmanager;

import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    /**
     * The fields in which two settings of the same format differ, as {name, first value, second
     * value}. The Id and whether it is selected for export don't count: an overwritten setting
     * keeps these two.
     */
    public static List<String[]> differences(OutputSetting first, OutputSetting second) {
        Map<String, String> a = first.fields();
        Map<String, String> b = second.fields();
        Set<String> names = new LinkedHashSet<>(a.keySet());
        names.addAll(b.keySet());
        names.removeAll(Set.of("Id", "Enabled"));
        List<String[]> result = new ArrayList<>();
        for (String name : names) {
            String x = a.getOrDefault(name, "");
            String y = b.getOrDefault(name, "");
            if (!x.equals(y)) result.add(new String[] {name, x, y});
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
