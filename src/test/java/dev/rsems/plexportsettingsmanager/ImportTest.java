package dev.rsems.plexportsettingsmanager;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.w3c.dom.Element;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static dev.rsems.plexportsettingsmanager.SettingsFormat.*;
import static org.junit.jupiter.api.Assertions.*;

class ImportTest {

    private static final String ID1 = "11111111-1111-1111-1111-111111111111";
    private static final String ID2 = "22222222-2222-2222-2222-222222222222";

    @TempDir Path dir;

    private UserConfigService open(Path file) throws Exception {
        UserConfigService service = new UserConfigService();
        service.setConfigFile(file);
        service.load();
        return service;
    }

    /** The settings of another file, converted for use in the one that {@code target} has open. */
    private List<OutputSetting> convertAll(UserConfigService target, Path from) throws Exception {
        UserConfigService source = new UserConfigService();
        source.setConfigFile(from);
        return source.load().stream().map(s -> target.convert(s, null)).toList();
    }

    private static Map<String, String> values(OutputSetting s) {
        Map<String, String> map = new HashMap<>();
        for (String[] p : s.getAllProperties()) map.put(p[0], p[1]);
        return map;
    }

    /** Imports one setting into a file that has another one, saves, and reads it back. */
    private OutputSetting importInto(SettingsFormat target, SettingsFormat source,
                                     Map<String, String> overrides) throws Exception {
        Path to = TestConfigs.write(dir, "to", target, TestConfigs.setting(target, "Old", ID1, Map.of()));
        Path from = TestConfigs.write(dir, "from", source, TestConfigs.setting(source, "New", ID2, overrides));
        UserConfigService service = open(to);
        List<OutputSetting> items = new ArrayList<>(service.load());
        items.add(service.adoptSetting(convertAll(service, from).getFirst(), items));
        service.save(items);
        List<OutputSetting> reloaded = service.load();
        assertEquals(List.of("Old", "New"), reloaded.stream().map(OutputSetting::getOutputName).toList());
        return reloaded.get(1);
    }

    @ParameterizedTest
    @EnumSource
    void detectsFormat(SettingsFormat format) throws Exception {
        Path file = TestConfigs.write(dir, "x", format, TestConfigs.setting(format, "A", ID1, Map.of()));
        assertEquals(format, open(file).getFormat());
    }

    @ParameterizedTest
    @EnumSource
    void convertsToEveryNewerFormat(SettingsFormat source) throws Exception {
        for (SettingsFormat target : SettingsFormat.values()) {
            if (target.isBefore(source)) continue;
            Element e = importInto(target, source, Map.of()).getElement();
            List<String> names = new ArrayList<>();
            for (var n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
                names.add(n.getLocalName());
                assertEquals(target.namespace(), n.getNamespaceURI());
            }
            assertEquals(TestConfigs.fields(target), names, source + " -> " + target);
            String type = e.getAttributeNS("http://www.w3.org/2001/XMLSchema-instance", "type");
            assertEquals("a:FileOutputSettings", type);
            assertEquals(target.namespace(), e.lookupNamespaceURI("a"));
        }
    }

    @Test
    void refusesNewerFormat() throws Exception {
        Path v95 = TestConfigs.write(dir, "9.5.0.610", V9_0, TestConfigs.setting(V9_0, "A", ID1, Map.of()));
        Path v10 = TestConfigs.write(dir, "10.4.0.569", V10, TestConfigs.setting(V10, "A", ID1, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> convertAll(open(v95), v10));
    }

    @Test
    void convertsRenamedFieldsAndValues() throws Exception {
        Map<String, String> v = values(importInto(V10, V9_0, Map.of("FormatType", "Dng")));
        assertEquals("LinearDng", v.get("FormatType"));
        assertEquals("_ds", v.get("VirtualCopySuffix"));
        assertEquals("Uncompressed", v.get("DngQuality"));
        assertEquals("false", v.get("AffinityIncludeOriginalLayer"));
    }

    @Test
    void movesRelativeFolderToSubfolder() throws Exception {
        Map<String, String> v = values(importInto(V10, V6_1, Map.of("DestinationFolder", "./2400")));
        assertEquals("./2400", v.get("DestinationSubfolder"));
        assertEquals("", v.get("DestinationFolder"));
        assertEquals("true", v.get("DestinationIsOriginalFolder"));
    }

    @Test
    void keepsAbsoluteFolder() throws Exception {
        for (String folder : List.of("D:\\Export", "\\\\nas\\photos")) {
            Map<String, String> v = values(importInto(V10, V6_1, Map.of("DestinationFolder", folder)));
            assertEquals("", v.get("DestinationSubfolder"));
            assertEquals(folder, v.get("DestinationFolder"));
            assertEquals("false", v.get("DestinationIsOriginalFolder"));
        }
    }

    @Test
    void derivesSizeAndRenaming() throws Exception {
        Map<String, String> v = values(importInto(V10, V3, Map.of("Suffix", "_DxO")));
        assertEquals("3000", v.get("OutputSize"));
        assertEquals("Pixels", v.get("OutputPreviousSizeUnit"));
        assertEquals("true", v.get("AllowRenaming"));
        assertEquals("All", v.get("MetadataTypes"));
    }

    private static Map<SettingsConverter.Note, List<String>> notesOf(Path to, Path from) throws Exception {
        ConfigComparison c = new ConfigComparison(to);
        c.open(ConfigComparison.Side.RIGHT, from);
        return c.conversionNotes();
    }

    @Test
    void reportsWhatIsLost() throws Exception {
        Path to = TestConfigs.write(dir, "to", V10, TestConfigs.setting(V10, "A", ID1, Map.of()));
        Path from = TestConfigs.write(dir, "from", V3,
                TestConfigs.setting(V3, "B", ID2, Map.of("Watermark", "true", "SavedExifFields", "Camera")),
                TestConfigs.setting(V3, "C", ID1, Map.of()));
        assertEquals(Map.of(SettingsConverter.Note.WATERMARK, List.of("B"),
                        SettingsConverter.Note.METADATA, List.of("B")),
                notesOf(to, from));
    }

    @Test
    void formatDifferencesAreNoDifferences() throws Exception {
        Path to = TestConfigs.write(dir, "to", V9_6, TestConfigs.setting(V9_6, "A", ID1, Map.of(
                "DngQuality", "Uncompressed")));
        Path from = TestConfigs.write(dir, "from", V9_0, TestConfigs.setting(V9_0, "A", ID2, Map.of()));
        UserConfigService service = open(to);
        OutputSetting current = service.load().getFirst();
        OutputSetting converted = convertAll(service, from).getFirst();
        assertEquals(List.of(), OutputSetting.differences(converted, current).stream().map(d -> d[0]).toList());
    }

    @Test
    void idsStayUnique() throws Exception {
        Path to = TestConfigs.write(dir, "to", V10, TestConfigs.setting(V10, "Renamed", ID1, Map.of()));
        Path from = TestConfigs.write(dir, "from", V10,
                TestConfigs.setting(V10, "Original", ID1, Map.of("OutputWidth", "5")),
                TestConfigs.setting(V10, "Free", ID2, Map.of()));
        UserConfigService service = open(to);
        List<OutputSetting> items = service.load();
        List<OutputSetting> imported = convertAll(service, from);
        assertNotEquals(ID1, service.adoptSetting(imported.get(0), items).getId());
        assertEquals(ID2, service.adoptSetting(imported.get(1), items).getId());

        service.overwriteSetting(items.getFirst(), imported.get(1));
        assertEquals(ID1, items.getFirst().getId());
    }

    @Test
    void savesAndFillsEmptyList() throws Exception {
        Path to = TestConfigs.write(dir, "10.4.0.569", V10, TestConfigs.setting(V10, "A", ID1, Map.of()));
        UserConfigService service = open(to);
        service.save(List.of());
        assertEquals(List.of(), service.load());
        assertEquals(V10, service.getFormat());
        assertEquals(1, service.listBackups().size());

        Path from = TestConfigs.write(dir, "9.5.0.610", V9_0, TestConfigs.setting(V9_0, "B", ID2, Map.of()));
        service.save(List.of(service.adoptSetting(convertAll(service, from).getFirst(), List.of())));
        assertEquals("B", service.load().getFirst().getOutputName());
        assertEquals(V10, service.getFormat());
    }

    @Test
    void savingUnchangedKeepsEverythingElse() throws Exception {
        Path file = TestConfigs.write(dir, "x", V10,
                TestConfigs.setting(V10, "Ä B", ID1, Map.of()), TestConfigs.setting(V10, "C", ID2, Map.of()));
        UserConfigService service = open(file);
        List<Map<String, String>> before = service.load().stream().map(ImportTest::values).toList();
        service.save(service.load());
        assertEquals(before, service.load().stream().map(ImportTest::values).toList());
        assertTrue(Files.readString(file).contains("<value>ä</value>"));
    }
}
