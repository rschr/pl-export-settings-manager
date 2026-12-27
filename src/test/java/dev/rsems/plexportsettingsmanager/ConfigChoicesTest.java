package dev.rsems.plexportsettingsmanager;

import dev.rsems.plexportsettingsmanager.ConfigChoices.Entry;
import dev.rsems.plexportsettingsmanager.ConfigChoices.Group;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ConfigChoicesTest {

    @TempDir Path dir;

    private PhotoLabConfig config(String installation, String version, String location) {
        return new PhotoLabConfig(dir.resolve(installation).resolve("DxO.PhotoLab.exe_x").resolve(version)
                .resolve("user.config"), location);
    }

    private PhotoLabConfig backup(String version, int day) {
        return new PhotoLabConfig(dir.resolve("common/loq - Wine (.wine)/2026120" + day).resolve(version)
                .resolve("user.config"), "Backup: loq - Wine (.wine)", LocalDateTime.of(2026, 12, day, 20, 7));
    }

    private static List<String> names(List<Entry> entries) { return entries.stream().map(Entry::name).toList(); }

    @Test
    void ownSystemFirstThenBackups() {
        PhotoLabConfig open = config("win", "10.4.0.569", "");
        PhotoLabConfig latest = backup("10.4.0.569", 3);
        ConfigChoices c = new ConfigChoices(List.of(open, config("win", "10.3.2.545", ""),
                config("win", "9.12.1.778", ""), config("win", "9.11.0.758", ""), config("win", "8.8.0.649", ""),
                latest, backup("10.4.0.569", 2)), open.file());

        String backup = "loq - Wine (.wine): PhotoLab 10 (10.4.0), ";
        assertEquals("PhotoLab 10 (10.4.0)", c.openEntry().orElseThrow().name());
        assertEquals(List.of("PhotoLab 9 (9.12.1)", "PhotoLab 8 (8.8.0)", backup + latest.formattedTime()),
                names(c.entries(false)));
        assertEquals(List.of("PhotoLab 10 (10.3.2)", "PhotoLab 9 (9.12.1)", "PhotoLab 9 (9.11.0)",
                "PhotoLab 8 (8.8.0)", backup + latest.formattedTime(),
                backup + backup("10.4.0.569", 2).formattedTime()), names(c.entries(true)));
        assertTrue(c.hasOlder());
        assertSame(latest, c.preferred().orElseThrow().config());
        assertTrue(c.isImportOnly(Group.BACKUP));
    }

    @Test
    void prefersTheSamePhotoLabElsewhere() {
        PhotoLabConfig copy = config("copy", "10.4.0.569", "Wine: ~/.wine (Kopie)");
        PhotoLabConfig windows = config("mnt", "10.4.0.569", "Windows: /mnt/windows");
        PhotoLabConfig open = config("wine", "10.4.0.569", "Wine: ~/.wine");
        PhotoLabConfig nine = config("wine", "9.12.1.778", "Wine: ~/.wine");
        List<PhotoLabConfig> found = List.of(copy, windows, open, nine, backup("9.12.1.778", 1));
        ConfigChoices c = new ConfigChoices(found, open.file());
        assertEquals(List.of("PhotoLab 9 (9.12.1), Wine: ~/.wine", "PhotoLab 10 (10.4.0), Wine: ~/.wine (Kopie)",
                "PhotoLab 10 (10.4.0), /mnt/windows"), names(c.entries(false)).subList(0, 3));
        assertSame(windows, c.preferred().orElseThrow().config());

        assertEquals(Group.BACKUP, new ConfigChoices(found, nine.file()).preferred().orElseThrow().group());
        assertSame(copy, new ConfigChoices(List.of(copy, open, nine), open.file()).preferred().orElseThrow().config());
        assertSame(nine, new ConfigChoices(List.of(open, nine), open.file()).preferred().orElseThrow().config());
    }

    @Test
    void anOlderOpenFileDoesNotHideTheCurrentOne() {
        PhotoLabConfig current = config("win", "10.4.0.569", "");
        PhotoLabConfig older = config("win", "10.3.2.545", "");
        ConfigChoices c = new ConfigChoices(List.of(current, older), older.file());
        assertEquals(List.of("PhotoLab 10 (10.4.0)"), names(c.entries(false)));
        assertFalse(c.hasOlder());
    }

    @Test
    void olderOneOfTheSameVersionGetsItsFullName() {
        ConfigChoices c = new ConfigChoices(List.of(config("wine", "10.4.0.569", "Wine: ~/.wine"),
                config("wine", "10.4.0.569_", "Wine: ~/.wine")), null);
        assertEquals(List.of("PhotoLab 10 (10.4.0), Wine: ~/.wine", "PhotoLab 10 (10.4.0.569_), Wine: ~/.wine"),
                names(c.entries(true)));
        assertEquals(1, c.entries(false).size());
    }

    @Test
    void somethingElseIsOpen() {
        PhotoLabConfig first = config("win", "10.4.0.569", "");
        ConfigChoices c = new ConfigChoices(List.of(first, config("win", "9.12.1.778", "")), dir.resolve("other"));
        assertTrue(c.openEntry().isEmpty());
        assertSame(first, c.preferred().orElseThrow().config());
        assertTrue(new ConfigChoices(List.of(), null).preferred().isEmpty());
    }

    @Test
    void writablePartitionIsNotImportOnly() throws Exception {
        PhotoLabConfig windows = config("mnt", "10.4.0.569", "Windows: /mnt/windows");
        ConfigChoices c = new ConfigChoices(List.of(windows), null);
        assertTrue(c.isImportOnly(Group.PARTITION), "not writable, here because it doesn't exist");
        Files.createDirectories(windows.file().getParent());
        Files.writeString(windows.file(), "");
        assertFalse(c.isImportOnly(Group.PARTITION));
    }
}
