package dev.rsems.plexportsettingsmanager;

import java.io.IOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The exchange folder: a folder that several PhotoLab installations save their settings to, so that
 * the app can pick them up elsewhere, e.g. on another computer or after booting another system.
 * <pre>
 * folder / installation / time / version / user.config
 *                              / Presets / own presets
 * </pre>
 * Every installation only writes to the directory named after it. So there are no conflicts, and
 * nothing has to be locked.
 */
class BackupStore {

    /** Number of backups to keep of each PhotoLab version of an installation. */
    static final int KEEP = 10;

    private static final String CONFIG = "user.config";
    private static final String PRESETS = "Presets";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");
    /** DxO marks the presets that come with PhotoLab. */
    private static final Pattern SYSTEM_PRESET = Pattern.compile("(?m)^\\s*IsSystem\\s*=\\s*true\\b");
    private static final Pattern ILLEGAL = Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]");

    private final Path root;
    private final String computer;
    private final String user;

    BackupStore(Path root) {
        this(root, computerName(), System.getProperty("user.name"));
    }

    BackupStore(Path root, String computer, String user) {
        this.root = root;
        this.computer = computer;
        this.user = user;
    }

    Path root() { return root; }

    /** False e.g. if the partition or the network share is not mounted. */
    boolean isAvailable() { return Files.isDirectory(root); }

    /** True for files in this backup. They must not be changed. */
    boolean contains(Path file) {
        try {
            return file.toRealPath().startsWith(root.toRealPath());
        } catch (IOException e) {
            return false;
        }
    }

    /** The name of an installation, also for its directory, e.g. "loq - Wine (.wine)". */
    String nameOf(PhotoLabConfig config) {
        String name = config.location().isEmpty()
                ? "Windows (" + user + ")"
                : config.location().replaceFirst("^(\\w+): (?:~/)?(.*)$", "$1 ($2)");
        return ILLEGAL.matcher(computer + " - " + name).replaceAll("_");
    }

    // ── Reading ───────────────────────────────────────────────────────────────

    /** The backups of all installations but {@code except}: most recently saved installation first. */
    List<PhotoLabConfig> list(Collection<String> except) {
        List<List<PhotoLabConfig>> installations = new ArrayList<>();
        for (Path dir : directories(root)) {
            if (except.contains(dir.getFileName().toString())) continue;
            List<PhotoLabConfig> backups = backupsIn(dir);
            if (!backups.isEmpty()) installations.add(backups);
        }
        installations.sort(Comparator.comparing((List<PhotoLabConfig> l) ->
                l.stream().map(PhotoLabConfig::backupTime).max(Comparator.naturalOrder()).orElseThrow()).reversed());
        return installations.stream().flatMap(List::stream).toList();
    }

    /** The backups of one installation: highest version first, and of the same version the latest first. */
    private static List<PhotoLabConfig> backupsIn(Path installation) {
        List<PhotoLabConfig> result = new ArrayList<>();
        for (Path dir : directories(installation)) {
            Optional<LocalDateTime> time = timeOf(dir);
            if (time.isEmpty()) continue;
            for (Path version : directories(dir)) {
                Path file = version.resolve(CONFIG);
                if (Files.isRegularFile(file)) {
                    result.add(new PhotoLabConfig(file, installation.getFileName().toString(), time.get()));
                }
            }
        }
        result.sort(Comparator.comparing(PhotoLabConfig::file, PhotoLabVersion.CONFIG_ORDER)
                .thenComparing(PhotoLabConfig::backupTime).reversed());
        return result;
    }

    private static Optional<LocalDateTime> timeOf(Path dir) {
        try {
            return Optional.of(LocalDateTime.parse(dir.getFileName().toString(), TIME));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    // ── Writing ───────────────────────────────────────────────────────────────

    /**
     * Saves the config and the user's own presets, unless the last backup of the same version has
     * the same export settings and presets. PhotoLab changes the rest of the config all the time.
     *
     * @return true if there is a new backup
     */
    boolean backup(PhotoLabConfig config) throws Exception {
        // Not created if missing: it would end up in the mount point of a missing partition
        if (!isAvailable()) throw new IOException(root.toString());

        List<OutputSetting> settings;
        try {
            settings = load(config.file());
        } catch (IllegalStateException e) {
            return false;  // no export settings yet
        }
        byte[] content = Files.readAllBytes(config.file());
        Map<String, Path> presets = ownPresets(presetsDir(config));
        Path installation = root.resolve(nameOf(config));
        List<PhotoLabConfig> previous = backupsIn(installation).stream()
                .filter(b -> b.versionLabel().equals(config.versionLabel())).toList();
        if (!previous.isEmpty() && isSame(settings, presets, previous.getFirst())) return false;

        LocalDateTime time = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        // Later than the last one, even if the clock was wrong or it was within the same second
        if (!previous.isEmpty() && !time.isAfter(previous.getFirst().backupTime())) {
            time = previous.getFirst().backupTime().plusSeconds(1);
        }
        while (Files.exists(installation.resolve(TIME.format(time)))) time = time.plusSeconds(1);
        Path target = installation.resolve(TIME.format(time));
        try {
            for (Map.Entry<String, Path> preset : presets.entrySet()) {
                write(target.resolve(PRESETS).resolve(preset.getKey()),
                        Files.readAllBytes(preset.getValue()), preset.getValue());
            }
            // The config comes last: a directory without one is not a complete backup
            write(target.resolve(config.versionLabel()).resolve(CONFIG), content, config.file());
        } catch (IOException e) {
            if (Files.exists(target)) delete(target);
            throw e;
        }

        for (PhotoLabConfig old : previous.subList(Math.min(KEEP - 1, previous.size()), previous.size())) {
            delete(old.file().getParent().getParent());
        }
        return true;
    }

    /** Without the attributes of the original, except for its time. */
    private static void write(Path file, byte[] content, Path original) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, content);
        try {
            Files.setLastModifiedTime(file, Files.getLastModifiedTime(original));
        } catch (IOException ignored) {
            // not possible on every network share, and not important
        }
    }

    private static void delete(Path dir) throws IOException {
        List<Path> files;
        try (Stream<Path> walk = Files.walk(dir)) {
            files = walk.sorted(Comparator.reverseOrder()).toList();
        }
        for (Path p : files) Files.delete(p);
    }

    private static boolean isSame(List<OutputSetting> current, Map<String, Path> presets, PhotoLabConfig backup)
            throws IOException {
        Map<String, Path> saved = ownPresets(backup.file().getParent().resolveSibling(PRESETS));
        if (!saved.keySet().equals(presets.keySet())) return false;
        for (String name : presets.keySet()) {
            if (Files.mismatch(presets.get(name), saved.get(name)) >= 0) return false;
        }
        List<OutputSetting> last;
        try {
            last = load(backup.file());
        } catch (Exception e) {
            return false;  // damaged, so a new one is needed
        }
        if (current.size() != last.size()) return false;
        for (int i = 0; i < current.size(); i++) {
            if (!String.valueOf(current.get(i).getId()).equals(String.valueOf(last.get(i).getId()))
                    || !OutputSetting.differences(current.get(i), last.get(i)).isEmpty()) return false;
        }
        return true;
    }

    private static List<OutputSetting> load(Path file) throws Exception {
        UserConfigService service = new UserConfigService();
        service.setConfigFile(file);
        return service.load();
    }

    // ── Presets ───────────────────────────────────────────────────────────────

    /** The presets are kept per major version, next to the directory with the configs. */
    private static Path presetsDir(PhotoLabConfig config) {
        return PhotoLabVersion.ofConfig(config.file())
                .map(v -> config.installationDir().resolve("DxO PhotoLab " + v.parts().getFirst()).resolve(PRESETS))
                .orElse(null);
    }

    /** The presets that don't come with PhotoLab, by their path relative to {@code dir} with slashes. */
    static Map<String, Path> ownPresets(Path dir) throws IOException {
        Map<String, Path> result = new HashMap<>();
        if (dir == null || !Files.isDirectory(dir)) return result;
        List<Path> files;
        try (Stream<Path> walk = Files.walk(dir)) {
            files = walk.filter(p -> p.getFileName().toString().endsWith(".preset"))
                    .filter(Files::isRegularFile).toList();
        }
        for (Path file : files) {
            String text = Files.readString(file, StandardCharsets.ISO_8859_1);  // accepts any content
            if (!SYSTEM_PRESET.matcher(text).find()) {
                result.put(dir.relativize(file).toString().replace('\\', '/'), file);
            }
        }
        return result;
    }

    // ── This computer ─────────────────────────────────────────────────────────

    /**
     * The configs to back up: that of the highest version of each installation that belongs to the
     * running system, and those in {@code changed}. PhotoLab on a mounted Windows partition is left
     * to the app running there.
     */
    static List<PhotoLabConfig> toBackUp(List<PhotoLabConfig> found, Set<Path> changed) {
        Set<Path> installations = new HashSet<>();
        return found.stream().filter(PhotoLabConfig::isLocal)
                .filter(c -> {
                    boolean highest = installations.add(c.installationDir());
                    return highest || changed.contains(c.file());
                }).toList();
    }

    private static String computerName() {
        String name = System.getenv("COMPUTERNAME");
        try {
            if (name == null) name = Files.readString(Path.of("/proc/sys/kernel/hostname")).strip();
        } catch (IOException ignored) {
            // e.g. on macOS
        }
        try {
            return name != null && !name.isEmpty() ? name : InetAddress.getLocalHost().getHostName();
        } catch (IOException e) {
            return "PC";
        }
    }

    private static List<Path> directories(Path dir) {
        try (Stream<Path> entries = Files.list(dir)) {
            return entries.filter(Files::isDirectory).toList();
        } catch (IOException | java.io.UncheckedIOException e) {
            return List.of();
        }
    }
}
