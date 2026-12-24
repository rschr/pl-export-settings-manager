package dev.rsems.plexportsettingsmanager;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PhotoLabVersionTest {

    @Test
    void sortsNumerically() {
        List<String> sorted = Stream.of("9.9.1.721", "10.4.0.569", "9.12.1.778", "10.1.0.42", "9.2.0.524", "other")
                .map(v -> Path.of("x", v, "user.config"))
                .sorted(PhotoLabVersion.CONFIG_ORDER)
                .map(p -> p.getParent().getFileName().toString())
                .toList();
        assertEquals(List.of("other", "9.2.0.524", "9.9.1.721", "9.12.1.778", "10.1.0.42", "10.4.0.569"), sorted);
    }

    @Test
    void ignoresWhatFollowsTheVersion() {
        assertEquals("9.5.0.610", PhotoLabVersion.parse("9.5.0.610 - Kopie").orElseThrow().toString());
        assertTrue(PhotoLabVersion.parse("PhotoLab 10").isEmpty());
        assertTrue(PhotoLabVersion.ofConfig(Path.of("user.config")).isEmpty());
    }
}
