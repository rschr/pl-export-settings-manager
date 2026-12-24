package dev.rsems.plexportsettingsmanager;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A PhotoLab version such as 10.4.0.569, ordered numerically (9.9 &lt; 9.12 &lt; 10.1).
 */
public record PhotoLabVersion(List<Integer> parts) implements Comparable<PhotoLabVersion> {

    private static final Pattern LEADING_VERSION = Pattern.compile("^\\d{1,9}(\\.\\d{1,9})+");

    /** Orders user.config paths by version, oldest first; paths without a version come first. */
    public static final Comparator<Path> CONFIG_ORDER = Comparator.comparing(
            (Path p) -> ofConfig(p).orElse(null), Comparator.nullsFirst(Comparator.naturalOrder()));

    public PhotoLabVersion {
        parts = List.copyOf(parts);
    }

    /** Reads the version at the start of {@code text}; anything after it is ignored. */
    public static Optional<PhotoLabVersion> parse(String text) {
        Matcher m = LEADING_VERSION.matcher(text);
        if (!m.find()) return Optional.empty();
        return Optional.of(new PhotoLabVersion(
                Arrays.stream(m.group().split("\\.")).map(Integer::valueOf).toList()));
    }

    /** PhotoLab keeps each user.config in a directory named after its version. */
    public static Optional<PhotoLabVersion> ofConfig(Path configFile) {
        Path dir = configFile.getParent();
        return dir == null || dir.getFileName() == null
                ? Optional.empty()
                : parse(dir.getFileName().toString());
    }

    @Override
    public int compareTo(PhotoLabVersion other) {
        int n = Math.max(parts.size(), other.parts.size());
        for (int i = 0; i < n; i++) {
            int a = i < parts.size() ? parts.get(i) : 0;
            int b = i < other.parts.size() ? other.parts.get(i) : 0;
            if (a != b) return Integer.compare(a, b);
        }
        return 0;
    }

    @Override
    public String toString() {
        return parts.stream().map(String::valueOf).collect(Collectors.joining("."));
    }
}
