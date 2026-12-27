package dev.rsems.plexportsettingsmanager;

import dev.rsems.plexportsettingsmanager.ConfigComparison.Plan;
import dev.rsems.plexportsettingsmanager.ConfigComparison.Row;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static dev.rsems.plexportsettingsmanager.ConfigComparison.Side.LEFT;
import static dev.rsems.plexportsettingsmanager.ConfigComparison.Side.RIGHT;
import static dev.rsems.plexportsettingsmanager.SettingsFormat.*;
import static org.junit.jupiter.api.Assertions.*;

class ConfigComparisonTest {

    @TempDir Path dir;

    private static String s(SettingsFormat format, String name, int id, String... overrides) throws Exception {
        Map<String, String> map = overrides.length == 0 ? Map.of() : Map.of(overrides[0], overrides[1]);
        return TestConfigs.setting(format, name, "00000000-0000-0000-0000-00000000000" + id, map);
    }

    private ConfigComparison compare(SettingsFormat left, List<String> l,
                                     SettingsFormat right, List<String> r) throws Exception {
        return compare(TestConfigs.write(dir, "left", left, l.toArray(String[]::new)),
                TestConfigs.write(dir, "right", right, r.toArray(String[]::new)));
    }

    private static ConfigComparison compare(Path left, Path right) throws Exception {
        ConfigComparison c = new ConfigComparison(left);
        c.open(RIGHT, right);
        return c;
    }

    private static String name(OutputSetting s) {
        return s == null ? "-" : s.getOutputName();
    }

    private static List<String> show(ConfigComparison c) {
        return c.rows().stream().map(r -> name(r.left())
                + (r.isIdentical() ? "=" : r.isComplete() ? "≠" : "|") + name(r.right())).toList();
    }

    private List<OutputSetting> read(String side) throws Exception {
        UserConfigService service = new UserConfigService();
        service.setConfigFile(dir.resolve(side).resolve("user.config"));
        return service.load();
    }

    private long backups(String side) throws Exception {
        try (Stream<Path> files = Files.list(dir.resolve(side))) {
            return files.count() - 1;
        }
    }

    /** Left: A B C D, right: C A* X B2 (renamed B) */
    private ConfigComparison example() throws Exception {
        return compare(V10, List.of(s(V10, "A", 1), s(V10, "B", 2), s(V10, "C", 3), s(V10, "D", 4)),
                V10, List.of(s(V10, "C", 7), s(V10, "A", 1, "JpegQuality", "50"), s(V10, "X", 8), s(V10, "B2", 2)));
    }

    @Test
    void matchesByIdThenByName() throws Exception {
        ConfigComparison c = example();
        assertEquals(List.of("A≠A", "-|X", "B≠B2", "C=C", "D|-"), show(c));
        assertEquals(new Plan(List.of("A", "B"), List.of("D"), List.of("X"), true), c.plan(RIGHT, true));
        assertEquals(new Plan(List.of("A", "B2"), List.of("X"), List.of("D"), true), c.plan(LEFT, true));
        assertFalse(c.isModified());
    }

    @Test
    void ignoresIdAndSelectionForExport() throws Exception {
        ConfigComparison c = compare(V10, List.of(s(V10, "A", 1, "Enabled", "true")), V10, List.of(s(V10, "A", 2)));
        assertEquals(List.of("A=A"), show(c));
        assertTrue(c.plan(RIGHT, true).isEmpty());
    }

    @Test
    void showsAllFieldsSideBySide() throws Exception {
        String id = "00000000-0000-0000-0000-000000000001";
        ConfigComparison c = new ConfigComparison(TestConfigs.write(dir.resolve("a"), "10.4.0.569", V10,
                TestConfigs.setting(V10, "Web", id, Map.of("VirtualCopySuffix", "", "Enabled", "true"))));
        c.open(RIGHT, TestConfigs.write(dir.resolve("b"), "8.8.0.649", V6_1,
                TestConfigs.setting(V6_1, "Web", id, Map.of("SuffixForSnaphot", "_ds", "Enabled", "false"))));
        Row row = c.rows().getFirst();
        List<OutputSetting.Field> fields = OutputSetting.sideBySide(row.left(), row.right());
        List<String> names = fields.stream().map(OutputSetting.Field::name).toList();
        assertEquals(names.stream().sorted().distinct().toList(), names);

        // Renamed: in one row, under its new name
        assertFalse(names.contains("SuffixForSnaphot"));
        OutputSetting.Field suffix = fields.get(names.indexOf("VirtualCopySuffix"));
        assertEquals(new OutputSetting.Field("VirtualCopySuffix", "", "_ds", "VirtualCopySuffix", "SuffixForSnaphot"),
                suffix);
        assertTrue(suffix.isDifferent());

        // New: missing on the older side, and marked
        OutputSetting.Field affinity = fields.get(names.indexOf("AffinityIncludeOriginalLayer"));
        assertNull(affinity.second());
        assertNull(affinity.secondName());
        assertTrue(affinity.isDifferent());
        assertFalse(fields.get(names.indexOf("Enabled")).isDifferent());
        assertFalse(fields.get(names.indexOf("OutputName")).isDifferent());

        // Between two old ones, the old name is the right one
        List<OutputSetting.Field> old = OutputSetting.sideBySide(row.right(), row.right());
        assertTrue(old.stream().anyMatch(f -> f.name().equals("SuffixForSnaphot")));
        assertTrue(old.stream().noneMatch(OutputSetting.Field::isDifferent));
    }

    @Test
    void copiesSingleSettingsBothWays() throws Exception {
        ConfigComparison c = example();
        c.copy(c.rows().get(0), RIGHT);
        c.copy(c.rows().get(1), LEFT);
        c.copy(c.rows().get(2), LEFT);
        c.copy(c.rows().get(4), RIGHT);
        assertEquals(List.of("A=A", "X=X", "B2=B2", "C=C", "D=D"), show(c));
        assertTrue(c.isModified(LEFT) && c.isModified(RIGHT));
        assertEquals(0, backups("left") + backups("right"));

        c.save();
        assertFalse(c.isModified());
        assertEquals(List.of("A", "X", "B2", "C", "D"), read("left").stream().map(OutputSetting::getOutputName).toList());
        assertEquals(List.of("C", "D", "A", "X", "B2"), read("right").stream().map(OutputSetting::getOutputName).toList());
        assertEquals(1, backups("left"));
        assertEquals(1, backups("right"));
    }

    @Test
    void copiesAllAndMirrors() throws Exception {
        ConfigComparison c = example();
        c.copyAll(RIGHT, true);
        assertEquals(List.of("A=A", "B=B", "C=C", "D=D"), show(c));
        assertFalse(c.isModified(LEFT));
        c.save();
        assertEquals(List.of("A", "B", "C", "D"), read("right").stream().map(OutputSetting::getOutputName).toList());
        assertEquals("false", read("right").getFirst().getField("JpegQuality"));  // as in TestConfigs
        assertEquals(0, backups("left"));
        assertEquals(1, backups("right"));
        assertTrue(compare(dir.resolve("left/user.config"), dir.resolve("right/user.config"))
                .plan(LEFT, true).isEmpty());
    }

    @Test
    void copiesAllWithoutRemoving() throws Exception {
        ConfigComparison c = example();
        assertEquals(new Plan(List.of("A", "B"), List.of("D"), List.of(), false), c.plan(RIGHT, false));
        c.copyAll(RIGHT, false);
        assertEquals(List.of("A=A", "-|X", "B=B", "C=C", "D=D"), show(c));
        c.save();
        assertEquals(List.of("C", "D", "A", "X", "B"), read("right").stream().map(OutputSetting::getOutputName).toList());
        assertTrue(c.plan(RIGHT, false).isEmpty());
        assertFalse(c.plan(RIGHT, true).isEmpty());
    }

    @Test
    void editsTheOpenFileAlone() throws Exception {
        ConfigComparison c = new ConfigComparison(TestConfigs.write(dir, "left", V10,
                s(V10, "A", 1), s(V10, "B", 2), s(V10, "C", 3)));
        assertFalse(c.isComparing() || c.canCopyTo(LEFT) || c.canCopyTo(RIGHT) || c.isModified());
        OutputSetting b = c.rows().get(1).left();
        assertTrue(c.canMove(b, -1) && c.canMove(b, 1));
        c.move(b, -1);
        assertFalse(c.canMove(b, -1));
        c.rename(b, "B2");
        assertTrue(b.isModified());
        c.remove(c.rows().get(1).left());
        assertEquals(List.of("B2|-", "C|-"), show(c));
        c.save();
        assertFalse(b.isModified() || c.isModified());
        assertEquals(List.of("B2", "C"), read("left").stream().map(OutputSetting::getOutputName).toList());

        try (Stream<Path> files = Files.list(dir.resolve("left"))) {
            Path backup = files.filter(f -> !f.endsWith("user.config")).findFirst().orElseThrow();
            Thread.sleep(1100);  // the names of backups contain the time in seconds
            c.restore(backup);
        }
        assertEquals(List.of("A|-", "B|-", "C|-"), show(c));
        assertEquals(2, backups("left"));
    }

    @Test
    void editsWhileComparing() throws Exception {
        ConfigComparison c = example();
        c.copy(c.rows().get(1), LEFT);                 // X, so left is A X B C D
        c.move(c.rows().get(1).left(), 1);
        c.rename(c.rows().get(1).left(), "B2");
        c.remove(c.rows().get(0).left());
        assertEquals(List.of("B2=B2", "X=X", "C=C", "-|A", "D|-"), show(c));
        assertTrue(c.isModified(LEFT));
        assertFalse(c.isModified(RIGHT));
        c.closeRight();
        assertEquals(List.of("B2|-", "X|-", "C|-", "D|-"), show(c));
    }

    @Test
    void failedOpenChangesNothing() throws Exception {
        ConfigComparison c = example();
        List<String> before = show(c);
        assertThrows(Exception.class, () -> c.open(RIGHT, dir.resolve("missing")));
        assertThrows(Exception.class, () -> c.open(LEFT, dir.resolve("missing")));
        assertEquals(before, show(c));
        assertEquals(dir.resolve("left/user.config"), c.file(LEFT));
    }

    @Test
    void overwritingKeepsIdAndSelectionForExport() throws Exception {
        ConfigComparison c = compare(V10, List.of(s(V10, "A", 1, "JpegQuality", "50")),
                V10, List.of(s(V10, "A", 2, "Enabled", "true")));
        c.copy(c.rows().getFirst(), RIGHT);
        c.save();
        OutputSetting a = read("right").getFirst();
        assertEquals("50", a.getField("JpegQuality"));
        assertEquals("true", a.getField("Enabled"));
        assertTrue(a.getId().endsWith("2"));
    }

    @Test
    void convertsOnlyToNewerFormat() throws Exception {
        ConfigComparison c = compare(V9_0, List.of(s(V9_0, "A", 1), s(V9_0, "B", 2, "FormatType", "Dng")),
                V10, List.of(s(V10, "A", 1, "DngQuality", "Uncompressed")));
        assertTrue(c.canCopyTo(RIGHT));
        assertFalse(c.canCopyTo(LEFT));
        assertThrows(IllegalStateException.class, () -> c.copyAll(LEFT, true));
        c.copyAll(RIGHT, true);
        c.save();
        List<OutputSetting> right = read("right");
        assertEquals("LinearDng", right.get(1).getField("FormatType"));
        assertEquals(V10, SettingsFormat.of(right.get(1).getElement()));
        assertTrue(c.rows().stream().allMatch(Row::isIdentical));
    }

    @Test
    void swappedNamesAndEmptySides() throws Exception {
        ConfigComparison c = compare(V10, List.of(s(V10, "A", 1), s(V10, "B", 2)),
                V10, List.of(s(V10, "B", 1), s(V10, "A", 2)));
        assertEquals(List.of("A≠B", "B≠A"), show(c));
        c.copyAll(LEFT, true);
        assertEquals(List.of("B=B", "A=A"), show(c));

        ConfigComparison empty = compare(V10, List.of(), V10, List.of(s(V10, "A", 1), s(V10, "B", 2)));
        assertEquals(List.of("-|A", "-|B"), show(empty));
        empty.copyAll(RIGHT, true);
        assertEquals(List.of(), show(empty));
    }

    @Test
    void idsStayUnique() throws Exception {
        // Right has two settings of the same name; the Id of the copied one is already in use there
        ConfigComparison c = compare(V10, List.of(s(V10, "A", 1), s(V10, "B", 2), s(V10, "B", 3)),
                V10, List.of(s(V10, "B", 1), s(V10, "B", 4)));
        c.copyAll(RIGHT, true);
        c.save();
        List<OutputSetting> right = read("right");
        assertEquals(List.of("A", "B", "B"), right.stream().map(OutputSetting::getOutputName).toList());
        assertEquals(3, new HashSet<>(right.stream().map(OutputSetting::getId).toList()).size());
    }

    @Test
    void reloadForgetsChanges() throws Exception {
        ConfigComparison c = example();
        List<String> before = show(c);
        c.copyAll(LEFT, true);
        c.reload();
        assertEquals(before, show(c));
        assertFalse(c.isModified());
    }
}
