package dev.rsems.plexportsettingsmanager;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * Checks real user.config files, if there are any in {@code data} or {@code target/configs},
 * inside directories named after their PhotoLab version. The files are only read.
 */
class RealConfigsTest {

    private static final List<Path> CONFIGS = new ArrayList<>();

    @BeforeAll
    static void find() throws Exception {
        for (Path base : List.of(Path.of("data"), Path.of("target", "configs"))) {
            if (!Files.isDirectory(base)) continue;
            try (Stream<Path> files = Files.walk(base)) {
                files.filter(p -> p.getFileName().toString().equals("user.config")
                        && PhotoLabVersion.ofConfig(p).isPresent()).forEach(CONFIGS::add);
            }
        }
        CONFIGS.sort(PhotoLabVersion.CONFIG_ORDER);
        assumeFalse(CONFIGS.isEmpty(), "no real configs");
    }

    private static UserConfigService open(Path p) throws Exception {
        UserConfigService service = new UserConfigService();
        service.setConfigFile(p);
        service.load();
        return service;
    }

    private static List<String> fields(OutputSetting s) {
        return s.getAllProperties().stream().map(p -> p[0]).toList();
    }

    @Test
    void formatMatchesVersion() throws Exception {
        for (Path p : CONFIGS) {
            assertEquals(SettingsFormat.ofVersion(PhotoLabVersion.ofConfig(p).orElseThrow()),
                    open(p).getFormat(), p.toString());
        }
    }

    @Test
    void importsMatchTheFormatPhotoLabWrites() throws Exception {
        Map<SettingsFormat, Path> targets = new EnumMap<>(SettingsFormat.class);  // one per format
        for (Path p : CONFIGS) targets.put(open(p).getFormat(), p);
        for (Path target : targets.values()) {
            UserConfigService service = open(target);
            Set<List<String>> expected = new HashSet<>();
            service.load().forEach(s -> expected.add(fields(s)));
            for (Path source : CONFIGS) {
                if (service.getFormat().isBefore(open(source).getFormat())) continue;
                Set<List<String>> actual = new HashSet<>();
                open(source).load().forEach(s -> actual.add(fields(service.convert(s, null))));
                assertEquals(expected, actual, source + " -> " + target);
            }
        }
    }
}
