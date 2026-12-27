package dev.rsems.plexportsettingsmanager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static dev.rsems.plexportsettingsmanager.ConfigComparison.Side.LEFT;
import static dev.rsems.plexportsettingsmanager.ConfigComparison.Side.RIGHT;
import static dev.rsems.plexportsettingsmanager.SettingsFormat.*;
import static org.junit.jupiter.api.Assertions.*;

class BackupStoreTest {

    private static final String STRONG_NAME = "DxO.PhotoLab.exe_StrongName_x";
    private static final String WINE = "loq - Wine (.wine-dxo)";

    @TempDir Path dir;
    private Path dxo;
    private Path root;
    private BackupStore linux;
    private BackupStore windows;

    @BeforeEach
    void setUp() throws IOException {
        dxo = dir.resolve("Local/DxO");
        root = Files.createDirectories(dir.resolve("common"));
        linux = new BackupStore(root, "loq", "rob");
        windows = new BackupStore(root, "LOQ", "Rob");
    }

    private static String s(String name, int id, Map<String, String> overrides) throws Exception {
        return TestConfigs.setting(V10, name, "00000000-0000-0000-0000-00000000000" + id, overrides);
    }

    private PhotoLabConfig wine(String version, String... settings) throws Exception {
        return new PhotoLabConfig(TestConfigs.write(dxo.resolve(STRONG_NAME), version, V10, settings),
                "Wine: ~/.wine-dxo");
    }

    private void preset(String name, String content) throws IOException {
        Path file = dxo.resolve("DxO PhotoLab 10/Presets").resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    @Test
    void isPickedUpElsewhere() throws Exception {
        PhotoLabConfig config = wine("10.4.0.569", s("Web", 1, Map.of()));
        assertTrue(linux.backup(config));

        List<PhotoLabConfig> found = windows.list(Set.of());
        assertEquals(1, found.size());
        PhotoLabConfig backup = found.getFirst();
        assertEquals("Backup: " + WINE, backup.location());
        assertEquals("10.4.0.569", backup.versionLabel());
        assertEquals(root.resolve(WINE), backup.installationDir());
        assertFalse(backup.isLocal());
        assertEquals(-1, Files.mismatch(config.file(), backup.file()));
        assertTrue(windows.contains(backup.file()));
        assertFalse(windows.contains(config.file()));

        assertEquals(List.of(), linux.list(List.of(linux.nameOf(config))), "own backups are left out");
    }

    @Test
    void savesOnlyWhatIsNew() throws Exception {
        assertTrue(linux.backup(wine("10.4.0.569", s("Web", 1, Map.of()))));
        assertFalse(linux.backup(wine("10.4.0.569", s("Web", 1, Map.of()))));
        assertFalse(linux.backup(wine("10.4.0.569", s("Web", 1, Map.of("Enabled", "true")))),
                "whether it is selected for export doesn't count");
        assertTrue(linux.backup(wine("10.4.0.569", s("Web", 1, Map.of("OutputWidth", "99")))));
        assertTrue(linux.backup(wine("10.4.0.569", s("Web 2", 1, Map.of("OutputWidth", "99")))));
        String second = s("Print", 2, Map.of());
        assertTrue(linux.backup(wine("10.4.0.569", s("Web 2", 1, Map.of("OutputWidth", "99")), second)));
        assertTrue(linux.backup(wine("10.4.0.569", second, s("Web 2", 1, Map.of("OutputWidth", "99")))), "order");
        assertEquals(5, windows.list(Set.of()).size());
    }

    @Test
    void includesOwnPresets() throws Exception {
        PhotoLabConfig config = wine("10.4.0.569", s("Web", 1, Map.of()));
        preset("4 - Neutral.preset", "Preset = {\n  IsSystem = true,\n}\n");
        preset("0 - Mine.preset", "Preset = {\nVersion = \"11.0\",\n}\n");
        preset("Lenses/85 – D.preset", "Preset = {\nVersion = \"11.0\",\n}\n");
        assertTrue(linux.backup(config));
        Path saved = windows.list(Set.of()).getFirst().file().getParent().resolveSibling("Presets");
        assertEquals(Set.of("0 - Mine.preset", "Lenses/85 – D.preset"), BackupStore.ownPresets(saved).keySet());
        try (Stream<Path> files = Files.walk(saved)) {
            assertEquals(2, files.filter(Files::isRegularFile).count());
        }

        assertFalse(linux.backup(config));
        preset("0 - Mine.preset", "Preset = {\nVersion = \"11.1\",\n}\n");
        assertTrue(linux.backup(config));
        Files.delete(dxo.resolve("DxO PhotoLab 10/Presets/Lenses/85 – D.preset"));
        assertTrue(linux.backup(config));
    }

    @Test
    void keepsTheLastOnesOfEachVersion() throws Exception {
        linux.backup(wine("9.12.1.778", s("Old", 1, Map.of())));
        for (int i = 0; i < BackupStore.KEEP + 3; i++) {
            assertTrue(linux.backup(wine("10.4.0.569", s("Web " + i, 1, Map.of()))));
        }
        Files.createDirectories(root.resolve(WINE).resolve("something else"));
        List<PhotoLabConfig> found = windows.list(Set.of());
        assertEquals(BackupStore.KEEP + 1, found.size());
        assertEquals("Web " + (BackupStore.KEEP + 2), new ConfigComparison(found.getFirst().file())
                .rows().getFirst().left().getOutputName(), "latest first");
        assertEquals("9.12.1.778", found.getLast().versionLabel());
        assertTrue(Files.exists(root.resolve(WINE).resolve("something else")));
    }

    @Test
    void latestInstallationComesFirst() throws Exception {
        PhotoLabConfig config = wine("10.4.0.569", s("Web", 1, Map.of()));
        linux.backup(config);
        windows.backup(new PhotoLabConfig(config.file(), ""));
        // As if it had been saved much later
        Path dir = windows.list(Set.of(WINE)).getFirst().file().getParent().getParent();
        Files.move(dir, dir.resolveSibling("29991231_120000"));
        assertEquals(List.of("Backup: LOQ - Windows (Rob)", "Backup: " + WINE),
                linux.list(Set.of()).stream().map(PhotoLabConfig::location).toList());
    }

    @Test
    void savesOnlyUsableConfigs() throws Exception {
        PhotoLabConfig config = wine("10.4.0.569", s("Web", 1, Map.of()));
        Files.writeString(config.file(), "<configuration/>");
        assertFalse(linux.backup(config), "no export settings yet");
        Files.writeString(config.file(), "<configuration>");
        assertThrows(Exception.class, () -> linux.backup(config), "half written");
        assertEquals(List.of(), windows.list(Set.of()));
    }

    @Test
    void repairsDamagedBackup() throws Exception {
        PhotoLabConfig config = wine("10.4.0.569", s("Web", 1, Map.of()));
        linux.backup(config);
        Files.writeString(windows.list(Set.of()).getFirst().file(), "<configuration>");
        assertTrue(linux.backup(config));
        assertFalse(linux.backup(config));
    }

    @Test
    void doesNotCreateMissingFolder() throws Exception {
        Path missing = dir.resolve("not mounted");
        BackupStore store = new BackupStore(missing, "loq", "rob");
        PhotoLabConfig config = wine("10.4.0.569", s("Web", 1, Map.of()));
        assertFalse(store.isAvailable());
        assertThrows(IOException.class, () -> store.backup(config));
        assertFalse(Files.exists(missing));
        assertEquals(List.of(), store.list(Set.of()));
    }

    @Test
    void namesAreValidOnAllSystems() {
        assertEquals("loq - Wine (_opt_wine, rob)", linux.nameOf(
                new PhotoLabConfig(dir.resolve("user.config"), "Wine: /opt/wine, rob")));
    }

    @Test
    void choosesWhatToBackUp() throws Exception {
        PhotoLabConfig current = wine("10.4.0.569", s("Web", 1, Map.of()));
        PhotoLabConfig older = wine("10.3.2.545", s("Web", 1, Map.of()));
        PhotoLabConfig oldest = wine("9.12.1.778", s("Web", 1, Map.of()));
        PhotoLabConfig mounted = new PhotoLabConfig(TestConfigs.write(dir.resolve("mnt").resolve(STRONG_NAME),
                "10.4.0.569", V10), "Windows: /mnt/windows");
        List<PhotoLabConfig> found = List.of(current, mounted, older, oldest);
        assertEquals(List.of(current), BackupStore.toBackUp(found, Set.of()));
        assertEquals(List.of(current, oldest),
                BackupStore.toBackUp(found, Set.of(oldest.file(), mounted.file())));
    }

    @Test
    void backupIsNotChangedByComparing() throws Exception {
        PhotoLabConfig config = wine("10.4.0.569", s("Web", 1, Map.of()));
        linux.backup(config);
        Path backup = windows.list(Set.of()).getFirst().file();
        Path own = TestConfigs.write(dir.resolve("other"), "10.4.0.569", V10, s("Print", 2, Map.of()));
        ConfigComparison c = new ConfigComparison(own, windows.contains(own));
        c.open(RIGHT, backup, windows.contains(backup));
        assertTrue(c.canCopyTo(LEFT));
        assertFalse(c.canCopyTo(RIGHT));
        c.copyAll(LEFT, true);
        c.save();
        try (Stream<Path> files = Files.list(backup.getParent())) {
            assertEquals(1, files.count());
        }
        assertEquals(-1, Files.mismatch(config.file(), backup));
    }

    @Test
    void remembersTheFolder() throws Exception {
        Path file = AppSettings.defaultFile(dir, Map.of(), false);
        assertEquals(dir.resolve(".config/pl-export-settings-manager/settings.properties"), file);
        assertTrue(new AppSettings(file).backupFolder().isEmpty());
        Path folder = dir.resolve("Bücher & Ähnliches").toAbsolutePath();
        new AppSettings(file).setBackupFolder(folder);
        assertEquals(folder, new AppSettings(file).backupFolder().orElseThrow());
        new AppSettings(file).setBackupFolder(null);
        assertTrue(new AppSettings(file).backupFolder().isEmpty());
        assertEquals(dir.resolve("roaming/pl-export-settings-manager/settings.properties"),
                AppSettings.defaultFile(dir, Map.of("APPDATA", dir.resolve("roaming").toString()), true));
    }
}
