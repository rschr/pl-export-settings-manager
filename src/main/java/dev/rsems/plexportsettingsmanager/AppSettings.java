package dev.rsems.plexportsettingsmanager;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

/** The settings of this app for the current user of this computer. */
class AppSettings {

    private static final String BACKUP_FOLDER = "backup.folder";

    private final Path file;
    private final Properties properties = new Properties();

    AppSettings(Path file) {
        this.file = file;
        try (Reader in = Files.newBufferedReader(file)) {
            properties.load(in);
        } catch (IOException | IllegalArgumentException ignored) {
            // nothing saved yet, or not readable: start with the defaults
        }
    }

    /** {@code %APPDATA%} on Windows, else {@code $XDG_CONFIG_HOME} or {@code ~/.config}. */
    static Path defaultFile() {
        return defaultFile(Path.of(System.getProperty("user.home")), System.getenv(),
                System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win"));
    }

    static Path defaultFile(Path home, Map<String, String> env, boolean windows) {
        String base = env.get(windows ? "APPDATA" : "XDG_CONFIG_HOME");
        Path dir = base != null && !base.isBlank() ? Path.of(base)
                : home.resolve(windows ? "AppData/Roaming" : ".config");
        return dir.resolve("pl-export-settings-manager").resolve("settings.properties");
    }

    /** The folder for the common backup, if there should be one. */
    Optional<Path> backupFolder() {
        return Optional.ofNullable(properties.getProperty(BACKUP_FOLDER))
                .filter(s -> !s.isBlank()).map(Path::of);
    }

    /** @param folder the new folder, or null for no common backup */
    void setBackupFolder(Path folder) throws IOException {
        if (folder == null) {
            properties.remove(BACKUP_FOLDER);
        } else {
            properties.setProperty(BACKUP_FOLDER, folder.toAbsolutePath().toString());
        }
        Files.createDirectories(file.getParent());
        try (Writer out = Files.newBufferedWriter(file)) {
            properties.store(out, null);
        }
    }
}
