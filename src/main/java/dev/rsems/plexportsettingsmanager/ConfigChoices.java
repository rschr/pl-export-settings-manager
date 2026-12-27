package dev.rsems.plexportsettingsmanager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The configs to choose from, grouped by where they come from, and named so that the user
 * recognizes the own PhotoLab in them.
 * <p>
 * PhotoLab leaves a config behind with every update. Only the one of the highest version is in use,
 * so of every major version (they are installed side by side) the others count as older. The same
 * goes for all but the latest backup.
 */
class ConfigChoices {

    /** Where a config comes from, in the order of display. */
    enum Group { SYSTEM, PARTITION, BACKUP }

    /**
     * @param name  for display within the group
     * @param older left behind by an update, or not the latest backup
     */
    record Entry(PhotoLabConfig config, Group group, String name, boolean older) {}

    private final List<Entry> entries = new ArrayList<>();
    private final Path open;

    /**
     * @param found highest version first within each installation, and latest backup first
     * @param open  the file that is already open, or null
     */
    ConfigChoices(List<PhotoLabConfig> found, Path open) {
        this.open = open;
        Set<List<Object>> seen = new HashSet<>();
        Map<List<Object>, Integer> shortNames = new HashMap<>();
        for (PhotoLabConfig c : found) {
            shortNames.merge(List.of(c.installationDir(), shortVersion(c), time(c)), 1, Integer::sum);
        }
        for (PhotoLabConfig c : found) {
            boolean older = !seen.add(List.of(c.installationDir(), major(c)));
            boolean unique = shortNames.get(List.of(c.installationDir(), shortVersion(c), time(c))) == 1;
            entries.add(new Entry(c, groupOf(c), name(c, unique || !older ? shortVersion(c) : c.versionLabel()), older));
        }
        // The installation of the open file comes first; otherwise the order stays as it is
        Path installation = openEntry().map(e -> e.config().installationDir()).orElse(null);
        entries.sort(Comparator.comparing(Entry::group)
                .thenComparing(e -> !e.config().installationDir().equals(installation)));
    }

    /** The entry of the open file, if it is one of those found. */
    Optional<Entry> openEntry() {
        return entries.stream().filter(e -> e.config().file().equals(open)).findFirst();
    }

    /** Those to choose from, so without the open file. */
    List<Entry> entries(boolean withOlder) {
        return entries.stream().filter(e -> !e.config().file().equals(open))
                .filter(e -> withOlder || !e.older()).toList();
    }

    boolean hasOlder() {
        return entries(true).size() > entries(false).size();
    }

    /** The most likely choice: the same PhotoLab on another system, else in another installation. */
    Optional<Entry> preferred() {
        List<Entry> current = entries(false);
        Optional<Entry> opened = openEntry();
        if (opened.isEmpty()) return current.stream().findFirst();
        PhotoLabConfig o = opened.get().config();
        Comparator<Entry> likely = Comparator
                .comparing((Entry e) -> !major(e.config()).equals(major(o)))
                .thenComparing(e -> e.group() == opened.get().group())
                .thenComparing(e -> e.config().installationDir().equals(o.installationDir()));
        return current.stream().min(likely);
    }

    /** True if nothing in this group can be changed, so that it can only be imported from. */
    boolean isImportOnly(Group group) {
        return group == Group.BACKUP || entries.stream().filter(e -> e.group() == group)
                .map(e -> e.config().file())
                .noneMatch(f -> Files.isWritable(f) && Files.isWritable(f.getParent()));
    }

    private static Group groupOf(PhotoLabConfig c) {
        return c.backupTime() != null ? Group.BACKUP : c.isLocal() ? Group.SYSTEM : Group.PARTITION;
    }

    private static String name(PhotoLabConfig c, String version) {
        String photoLab = "PhotoLab " + major(c) + " (" + version + ")";
        return switch (groupOf(c)) {
            case SYSTEM -> c.location().isEmpty() ? photoLab : photoLab + ", " + c.location();
            case PARTITION -> photoLab + ", " + c.location().replaceFirst("^Windows: ", "");
            case BACKUP -> c.location().replaceFirst("^Backup: ", "") + ": " + photoLab + ", " + c.formattedTime();
        };
    }

    private static Object time(PhotoLabConfig c) {
        return c.backupTime() == null ? "" : c.backupTime();
    }

    private static String major(PhotoLabConfig c) {
        return PhotoLabVersion.ofConfig(c.file()).map(v -> v.parts().getFirst().toString()).orElse("?");
    }

    /** As PhotoLab shows it, without the build number: 10.4.0 for 10.4.0.569. */
    private static String shortVersion(PhotoLabConfig c) {
        return PhotoLabVersion.ofConfig(c.file())
                .map(v -> new PhotoLabVersion(v.parts().subList(0, Math.min(3, v.parts().size()))).toString())
                .orElse(c.versionLabel());
    }
}
