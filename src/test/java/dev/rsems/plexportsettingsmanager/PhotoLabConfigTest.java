package dev.rsems.plexportsettingsmanager;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PhotoLabConfigTest {

    @TempDir Path home;

    private void addConfig(String dxoDir, String version, long modified) throws IOException {
        Path dir = Files.createDirectories(
                home.resolve(dxoDir).resolve("DxO.PhotoLab.exe_StrongName_abc").resolve(version));
        Path file = Files.writeString(dir.resolve("user.config"), "");
        assertTrue(file.toFile().setLastModified(modified));
        Files.writeString(dir.resolve("user.config.20260101_000000"), "");
    }

    private List<String> labels(Map<String, String> env, boolean windows) {
        return PhotoLabConfig.findAll(home, env, windows, home.resolve("mounts")).stream().map(PhotoLabConfig::label).toList();
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)  // Linux paths and symbolic links
    void findsAllWinePrefixes() throws Exception {
        String local = "/drive_c/users/rob/AppData/Local/DxO";
        addConfig(".wine-dxo" + local, "10.4.0.569", 3_000_000);
        addConfig(".wine-dxo (Kopie)" + local, "10.4.0.569", 2_000_000);
        addConfig(".wine-dxo" + local, "9.12.1.778", 9_000_000);
        addConfig(".local/share/bottles/bottles/Photo" + local, "10.1.0.42", 1_000_000);
        addConfig("elsewhere" + local, "8.8.0.649", 1_000_000);
        Files.createDirectories(home.resolve(".wine/drive_c/users/rob"));
        Files.createSymbolicLink(home.resolve(".wine-link"), home.resolve(".wine-dxo"));

        assertEquals(List.of(
                "PhotoLab 10.4.0.569 (Wine: ~/.wine-dxo)",
                "PhotoLab 10.4.0.569 (Wine: ~/.wine-dxo (Kopie))",
                "PhotoLab 10.1.0.42 (Wine: ~/.local/share/bottles/bottles/Photo)",
                "PhotoLab 9.12.1.778 (Wine: ~/.wine-dxo)",
                "PhotoLab 8.8.0.649 (Wine: ~/elsewhere)"),
                labels(Map.of("WINEPREFIX", home.resolve("elsewhere").toString()), false));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)  // Linux paths and symbolic links
    void findsMountedWindowsPartitions() throws Exception {
        String local = "/AppData/Local/DxO";
        addConfig("mnt/my windows/Users/Rob" + local, "10.4.0.569", 1_000_000);
        addConfig("mnt/other/Users/Ann" + local, "9.12.1.778", 1_000_000);
        addConfig("mnt/other/Users/Rob" + local, "9.0.2.68", 1_000_000);
        addConfig("mnt/ext4/Users/Rob" + local, "10.4.0.569", 1_000_000);
        Files.createDirectories(home.resolve("mnt/data/Pictures"));
        Files.createSymbolicLink(home.resolve("mnt/again"), home.resolve("mnt/my windows"));
        Files.writeString(home.resolve("mounts"), String.join("\n",
                "/dev/nvme0n1p2 / btrfs rw 0 0",
                "/dev/nvme1n1p3 " + home + "/mnt/my\\040windows ntfs3 rw,uid=1000 0 0",
                "/dev/nvme1n1p3 " + home + "/mnt/again ntfs3 rw,uid=1000 0 0",
                "/dev/nvme1n1p4 " + home + "/mnt/data ntfs3 rw 0 0",
                "/dev/sdb1 " + home + "/mnt/other fuseblk ro 0 0",
                "/dev/sdc1 " + home + "/mnt/ext4 ext4 rw 0 0") + "\n");

        assertEquals(List.of(
                "PhotoLab 10.4.0.569 (Windows: " + home + "/mnt/my windows)",
                "PhotoLab 9.12.1.778 (Windows: " + home + "/mnt/other, Ann)",
                "PhotoLab 9.0.2.68 (Windows: " + home + "/mnt/other, Rob)"),
                labels(Map.of(), false));
    }

    @Test
    void findsWindowsInstallation() throws Exception {
        addConfig("AppData/Local/DxO", "9.9.1.721", 1_000_000);
        addConfig("AppData/Local/DxO", "10.4.0.569", 1_000_000);
        Files.createDirectories(home.resolve("AppData/Local/DxO/DxO PhotoLab 10/Logs"));
        List<String> expected = List.of("PhotoLab 10.4.0.569", "PhotoLab 9.9.1.721");
        assertEquals(expected, labels(Map.of(), true));
        assertEquals(expected, labels(Map.of("LOCALAPPDATA", home.resolve("AppData/Local").toString()), true));
    }

    @Test
    void findsNothing() {
        assertEquals(List.of(), labels(Map.of(), false));
        assertEquals(List.of(), labels(Map.of(), true));
    }
}
