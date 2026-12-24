package dev.rsems.plexportsettingsmanager;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/** Builds small user.config files in any format. */
final class TestConfigs {

    private static final Map<String, String> VALUES = Map.ofEntries(
            Map.entry("CustomResolution", "300"),
            Map.entry("DestinationFolder", ".\\JPEG"),
            Map.entry("DestinationIsOriginalFolder", "false"),
            Map.entry("FormatType", "Jpeg"),
            Map.entry("OutputHeight", "2000"),
            Map.entry("OutputWidth", "3000"),
            Map.entry("OutputSizeUnit", "Pixels"),
            Map.entry("SavedExifFields", "All"),
            Map.entry("Suffix", ""),
            Map.entry("SuffixForSnaphot", "_ds"),
            Map.entry("VirtualCopySuffix", "_ds"));

    private TestConfigs() {}

    static List<String> fields(SettingsFormat format) throws IOException {
        Properties p = new Properties();
        try (InputStream in = TestConfigs.class.getResourceAsStream("fields.properties")) {
            p.load(in);
        }
        return List.of(p.getProperty(format.name()).split(" "));
    }

    /** One export setting; {@code overrides} are field values that differ from the defaults. */
    static String setting(SettingsFormat format, String name, String id,
                          Map<String, String> overrides) throws IOException {
        Map<String, String> values = new HashMap<>(VALUES);
        values.putAll(overrides);
        values.put("OutputName", name);
        values.put("Id", id);
        StringBuilder sb = new StringBuilder("<anyType xmlns:a=\"" + format.namespace()
                + "\" i:type=\"a:FileOutputSettings\">");
        for (String f : fields(format)) {
            if (f.equals("Sharpness")) {
                sb.append("<a:Sharpness i:nil=\"true\"/>");
            } else if (f.equals("Watermark")) {
                sb.append("<a:Watermark><a:Active>").append(values.getOrDefault(f, "false"))
                        .append("</a:Active></a:Watermark>");
            } else {
                sb.append("<a:").append(f).append(">").append(values.getOrDefault(f, "false"))
                        .append("</a:").append(f).append(">");
            }
        }
        return sb.append("</anyType>").toString();
    }

    static Path write(Path dir, String version, SettingsFormat format, String... settings)
            throws IOException {
        String inner = "<ArrayOfanyType xmlns=\"http://schemas.microsoft.com/2003/10/Serialization/Arrays\""
                + " xmlns:i=\"http://www.w3.org/2001/XMLSchema-instance\">"
                + String.join("", settings) + "</ArrayOfanyType>";
        String settingName = format.isBefore(SettingsFormat.V9_6) ? "OutputSettings" : "FileExportSettings";
        Path file = Files.createDirectories(dir.resolve(version)).resolve("user.config");
        return Files.writeString(file, "<?xml version=\"1.0\" encoding=\"utf-8\"?>\r\n"
                + "<configuration><userSettings><DxO.PhotoLab.Properties.Settings>"
                + "<setting name=\"Other\" serializeAs=\"String\"><value>ä</value></setting>"
                + "<setting name=\"" + settingName + "\" serializeAs=\"String\"><value>"
                + inner.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                + "</value></setting></DxO.PhotoLab.Properties.Settings></userSettings></configuration>");
    }
}
