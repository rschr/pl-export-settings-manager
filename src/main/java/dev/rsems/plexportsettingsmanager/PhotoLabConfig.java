package dev.rsems.plexportsettingsmanager;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A user.config found on this computer.
 *
 * @param file       the user.config, in a directory named after its PhotoLab version
 * @param location   where that PhotoLab is installed, e.g. "Wine: ~/.wine"; empty when running on Windows
 * @param backupTime when it was saved, for a config in the common backup; else null
 */
public record PhotoLabConfig(Path file, String location, LocalDateTime backupTime) {

    private static final String WINE = "Wine: ";

    public PhotoLabConfig(Path file, String location) {
        this(file, location, null);
    }

    /** Directories in the home directory whose subdirectories are Wine prefixes. */
    private static final List<String> PREFIX_PARENTS = List.of(
            ".local/share/wineprefixes",                                    // winetricks
            ".local/share/bottles/bottles",                                 // Bottles
            ".var/app/com.usebottles.bottles/data/bottles/bottles",         // Bottles (Flatpak)
            "Games",                                                        // Lutris
            ".PlayOnLinux/wineprefix",
            ".cxoffice");                                                   // CrossOver

    /** The NTFS driver of the kernel, and ntfs-3g. */
    private static final Set<String> NTFS_TYPES = Set.of("ntfs3", "ntfs", "fuseblk");

    private static final Pattern OCTAL = Pattern.compile("\\\\([0-3][0-7]{2})");

    /** The PhotoLab version as in the name of the directory. */
    public String versionLabel() {
        return file.getParent().getFileName().toString();
    }

    /** The directory with the configs of all versions of the same installation. */
    public Path installationDir() {
        return file.getParent().getParent().getParent();
    }

    /** True for PhotoLab of the running system, false for a mounted Windows partition or a backup. */
    public boolean isLocal() {
        return backupTime == null && (location.isEmpty() || location.startsWith(WINE));
    }

    /** What distinguishes it from the others of the same installation: the version, and the time of a backup. */
    public String choiceLabel() {
        return backupTime == null ? versionLabel() : versionLabel() + " \u2013 " + formattedTime();
    }

    /** For display: the version, and the location if there is one; for a backup the location and time. */
    public String label() {
        if (backupTime != null) return location + ", " + formattedTime();
        String name = "PhotoLab " + versionLabel();
        return location.isEmpty() ? name : name + " (" + location + ")";
    }

    private String formattedTime() {
        return backupTime.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT));
    }

    /**
     * Finds the user.config files of all PhotoLab versions, most recent version first,
     * and within the same version the most recently used one first.
     * <p>
     * Windows: {@code %LOCALAPPDATA%\DxO}<br>
     * Linux: {@code AppData/Local/DxO} of all users in all Wine prefixes found in the usual
     * places, and on all mounted Windows partitions
     */
    public static List<PhotoLabConfig> findAll() {
        return findAll(Path.of(System.getProperty("user.home")), System.getenv(),
                System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win"),
                Path.of("/proc/self/mounts"));
    }

    static List<PhotoLabConfig> findAll(Path home, Map<String, String> env, boolean windows, Path mounts) {
        List<PhotoLabConfig> result = new ArrayList<>();
        if (windows) {
            String localAppData = env.get("LOCALAPPDATA");
            Path base = localAppData != null ? Path.of(localAppData) : home.resolve("AppData/Local");
            addConfigs(base.resolve("DxO"), "", result);
        } else {
            for (Path prefix : winePrefixes(home, env)) {
                addUsers(prefix.resolve("drive_c/users"), WINE + shorten(prefix, home), result);
            }
            for (Path partition : windowsPartitions(mounts)) {
                addUsers(partition.resolve("Users"), "Windows: " + partition, result);
            }
        }
        result.sort(Comparator
                .comparing(PhotoLabConfig::file, PhotoLabVersion.CONFIG_ORDER)
                .thenComparing(c -> c.file.toFile().lastModified())
                .reversed());
        return result;
    }

    /** The Wine prefixes in the usual places, each only once even if there are links to it. */
    private static Set<Path> winePrefixes(Path home, Map<String, String> env) {
        List<Path> candidates = new ArrayList<>();
        String current = env.get("WINEPREFIX");
        if (current != null && !current.isBlank()) candidates.add(Path.of(current));
        for (Path p : list(home)) {
            if (p.getFileName().toString().startsWith(".wine")) candidates.add(p);
        }
        for (String parent : PREFIX_PARENTS) candidates.addAll(list(home.resolve(parent)));

        Set<Path> result = new LinkedHashSet<>();
        for (Path p : candidates) {
            try {
                if (Files.isDirectory(p.resolve("drive_c"))) result.add(p.toRealPath());
            } catch (IOException ignored) {
                // not accessible, so there is nothing to find in it
            }
        }
        return result;
    }

    /** Mount points of all mounted NTFS partitions, each partition only once. */
    private static Collection<Path> windowsPartitions(Path mounts) {
        Map<String, Path> byDevice = new LinkedHashMap<>();
        try {
            for (String line : Files.readAllLines(mounts)) {
                String[] fields = line.split(" ");  // device, mount point, file system, ...
                if (fields.length > 2 && NTFS_TYPES.contains(fields[2])) {
                    Path mountPoint = Path.of(unescape(fields[1]));
                    if (Files.isDirectory(mountPoint.resolve("Users"))) {
                        byDevice.putIfAbsent(fields[0], mountPoint);
                    }
                }
            }
        } catch (IOException ignored) {
            // no list of mounted partitions, e.g. on macOS
        }
        return byDevice.values();
    }

    /** Spaces and some other characters appear as octal codes such as {@code \040} in the mount list. */
    private static String unescape(String text) {
        return OCTAL.matcher(text).replaceAll(m -> Matcher.quoteReplacement(
                String.valueOf((char) Integer.parseInt(m.group(1), 8))));
    }

    /** Adds the configs of all users; their names are only shown if several users have PhotoLab. */
    private static void addUsers(Path usersDir, String location, List<PhotoLabConfig> result) {
        Map<String, Path> dirs = new LinkedHashMap<>();
        for (Path user : list(usersDir)) {
            Path dxoDir = user.resolve("AppData/Local/DxO");
            List<PhotoLabConfig> found = new ArrayList<>();
            addConfigs(dxoDir, "", found);
            if (!found.isEmpty()) dirs.put(user.getFileName().toString(), dxoDir);
        }
        dirs.forEach((user, dir) ->
                addConfigs(dir, dirs.size() > 1 ? location + ", " + user : location, result));
    }

    private static void addConfigs(Path dxoDir, String location, List<PhotoLabConfig> result) {
        for (Path strongName : list(dxoDir)) {
            if (!strongName.getFileName().toString().startsWith("DxO.PhotoLab.exe_StrongName_")) continue;
            for (Path version : list(strongName)) {
                Path file = version.resolve("user.config");
                if (Files.isRegularFile(file)) result.add(new PhotoLabConfig(file, location));
            }
        }
    }

    /** The entries of a directory in alphabetical order; none if it cannot be read. */
    private static List<Path> list(Path dir) {
        List<Path> result = new ArrayList<>();
        if (!Files.isDirectory(dir)) return result;
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(dir)) {
            entries.forEach(result::add);
        } catch (IOException | java.nio.file.DirectoryIteratorException ignored) {
            // not accessible, so there is nothing to find in it
        }
        result.sort(Comparator.naturalOrder());
        return result;
    }

    private static String shorten(Path path, Path home) {
        for (Path h : List.of(home, realPath(home))) {
            if (path.startsWith(h)) return "~/" + h.relativize(path);
        }
        return path.toString();
    }

    private static Path realPath(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException e) {
            return path;
        }
    }
}
