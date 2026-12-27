package dev.rsems.plexportsettingsmanager;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class UserConfigService {

    private static final String XPATH_SETTINGS_BASE =
            "/configuration/userSettings/DxO.PhotoLab.Properties.Settings/setting[@name='%s']/value";
    /** Setting name used in PhotoLab 9.6 and later. */
    private static final String SETTING_NAME_96  = "FileExportSettings";
    /** Setting name used in PhotoLab 9.5 and earlier. */
    private static final String SETTING_NAME_95  = "OutputSettings";

    private static final String EMPTY_LIST =
            "<ArrayOfanyType xmlns=\"http://schemas.microsoft.com/2003/10/Serialization/Arrays\""
            + " xmlns:i=\"http://www.w3.org/2001/XMLSchema-instance\"/>";

    private static final DateTimeFormatter BACKUP_TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    private Path configFile;
    private Document outerDoc;
    private Document innerDoc;
    private Element valueElement;
    private SettingsFormat format;

    public void setConfigFile(Path path) {
        this.configFile = path;
    }

    public Path getConfigFile() {
        return configFile;
    }

    /** False e.g. for a file on a partition that is mounted read-only. */
    public boolean isWritable() {
        return Files.isWritable(configFile) && Files.isWritable(configFile.toAbsolutePath().getParent());
    }

    public List<OutputSetting> load() throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        DocumentBuilder db = dbf.newDocumentBuilder();
        db.setErrorHandler(new DefaultHandler());  // throws, but doesn't print to the console
        outerDoc = db.parse(configFile.toFile());

        String settingName = SETTING_NAME_96;
        XPath xp = XPathFactory.newInstance().newXPath();
        valueElement = (Element) xp.evaluate(
                XPATH_SETTINGS_BASE.formatted(settingName), outerDoc, XPathConstants.NODE);
        if (valueElement == null) {
            settingName = SETTING_NAME_95;
            valueElement = (Element) xp.evaluate(
                    XPATH_SETTINGS_BASE.formatted(settingName), outerDoc, XPathConstants.NODE);
        }
        if (valueElement == null) {
            throw new IllegalStateException(
                    "Neither FileExportSettings nor OutputSettings found in " + configFile);
        }

        String embeddedXml = valueElement.getTextContent();
        if (embeddedXml.isBlank()) embeddedXml = EMPTY_LIST;
        try (InputStream is = new ByteArrayInputStream(embeddedXml.getBytes(StandardCharsets.UTF_8))) {
            innerDoc = db.parse(is);
        }

        NodeList anyTypes = innerDoc.getDocumentElement().getChildNodes();
        List<OutputSetting> result = new ArrayList<>();
        for (int i = 0; i < anyTypes.getLength(); i++) {
            Node n = anyTypes.item(i);
            if (n.getNodeType() == Node.ELEMENT_NODE) {
                result.add(new OutputSetting((Element) n));
            }
        }
        format = detectFormat(result, settingName);
        return result;
    }

    /** The format of the loaded file, which imported settings are converted to. */
    public SettingsFormat getFormat() {
        return format;
    }

    private SettingsFormat detectFormat(List<OutputSetting> settings, String settingName) {
        SettingsFormat byName = settingName.equals(SETTING_NAME_96)
                ? SettingsFormat.V10 : SettingsFormat.V9_0;
        return settings.stream()
                .map(s -> SettingsFormat.of(s.getElement()))
                .max(Comparator.naturalOrder())
                .or(() -> PhotoLabVersion.ofConfig(configFile).map(SettingsFormat::ofVersion))
                .orElse(byName);
    }

    public void save(List<OutputSetting> settings) throws Exception {
        backup();

        // Rebuild ArrayOfanyType from current settings order
        Element root = innerDoc.getDocumentElement();
        while (root.hasChildNodes()) {
            root.removeChild(root.getFirstChild());
        }
        for (OutputSetting s : settings) {
            root.appendChild(s.getElement());
        }

        // Serialize inner doc to string
        String serialized = serializeInner(innerDoc);

        // Update the value element in the outer doc
        valueElement.setTextContent(serialized);

        // Write outer doc back to file
        Transformer t = TransformerFactory.newInstance().newTransformer();
        t.setOutputProperty(OutputKeys.ENCODING, "utf-8");
        t.setOutputProperty(OutputKeys.INDENT, "no");
        t.transform(new DOMSource(outerDoc), new StreamResult(configFile.toFile()));
    }

    public void backup() throws Exception {
        String timestamp = LocalDateTime.now().format(BACKUP_TIMESTAMP);
        Path backup = configFile.resolveSibling(configFile.getFileName() + "." + timestamp);
        Files.copy(configFile, backup, StandardCopyOption.REPLACE_EXISTING);
    }

    public List<Path> listBackups() throws Exception {
        Path dir = configFile.getParent();
        String prefix = configFile.getFileName() + ".";
        try (var stream = Files.list(dir)) {
            return stream
                    .filter(p -> p.getFileName().toString().startsWith(prefix))
                    .sorted(Comparator.comparing(Path::getFileName).reversed())
                    .toList();
        }
    }

    public void restore(Path backup) throws Exception {
        Files.copy(backup, configFile, StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * Returns a copy of a setting from another file, converted to the format of the loaded one,
     * for use in {@link #overwriteSetting} or {@link #adoptSetting}.
     *
     * @param notes if not null, the name of the setting is added for everything that was lost
     */
    public OutputSetting convert(OutputSetting setting,
                                 Map<SettingsConverter.Note, List<String>> notes) {
        SettingsConverter.Result r = SettingsConverter.convert(setting.getElement(), format, innerDoc);
        if (notes != null) {
            for (SettingsConverter.Note note : r.notes()) {
                notes.computeIfAbsent(note, n -> new ArrayList<>()).add(setting.getOutputName());
            }
        }
        return new OutputSetting(r.element());
    }

    /**
     * Replaces the content of {@code target} with a copy of {@code source}, which must come
     * from {@link #convert}. The target keeps its Id, and stays selected for export or not.
     */
    public void overwriteSetting(OutputSetting target, OutputSetting source) {
        String id = target.getId();
        String enabled = target.getField("Enabled");
        Element targetEl = target.getElement();
        Element sourceEl = source.getElement();
        while (targetEl.hasChildNodes()) {
            targetEl.removeChild(targetEl.getFirstChild());
        }
        NodeList children = sourceEl.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            targetEl.appendChild(innerDoc.importNode(children.item(i), true));
        }
        if (id != null) target.setId(id);
        if (enabled != null) target.setField("Enabled", enabled);
        target.setOutputName(source.getOutputName());
    }

    /**
     * Copies {@code source}, which must come from {@link #convert}, into a new
     * {@link OutputSetting}. It gets a new Id if one of the {@code existing} settings already
     * uses the same. The caller is responsible for adding it to the settings list; {@link #save} will append it to the DOM root automatically.
     */
    public OutputSetting adoptSetting(OutputSetting source, List<OutputSetting> existing) {
        OutputSetting adopted = new OutputSetting(
                (Element) innerDoc.importNode(source.getElement(), true));
        String id = adopted.getId();
        if (id != null && existing.stream().anyMatch(s -> id.equalsIgnoreCase(s.getId()))) {
            adopted.setId(UUID.randomUUID().toString());
        }
        return adopted;
    }

    private String serializeInner(Document doc) throws Exception {
        Transformer t = TransformerFactory.newInstance().newTransformer();
        t.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
        t.setOutputProperty(OutputKeys.ENCODING, "utf-8");
        t.setOutputProperty(OutputKeys.INDENT, "no");
        StringWriter sw = new StringWriter();
        t.transform(new DOMSource(doc), new StreamResult(sw));
        return sw.toString();
    }
}
