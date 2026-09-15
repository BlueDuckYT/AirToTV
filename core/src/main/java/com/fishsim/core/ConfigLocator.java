package com.fishsim.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Finds {@code configs/<name>} relative to the current working directory, searching upward a
 * few levels. Needed because the working directory at dev-time differs depending on how the
 * app is launched (plain {@code gradlew lwjgl3:run} vs. an IDE run configuration vs. the
 * packaged jar) while {@code configs/} always lives at the repo root, a sibling of
 * {@code sim}/{@code core}/{@code lwjgl3}.
 */
final class ConfigLocator {

    private static final int MAX_LEVELS_UP = 4;

    private ConfigLocator() {
    }

    static Path find(String fileName) {
        return findProjectRoot().resolve("configs").resolve(fileName);
    }

    /**
     * The repo root (the directory containing {@code configs/}), for resolving other
     * repo-root-relative paths a loaded config might reference (e.g.
     * {@code SimConfig.environment.mapImage}) — {@code sim} itself stays unaware of any
     * cwd-search logic; only {@code core} (and {@code headless}, via its fixed working
     * directory) is responsible for turning such a path into one that opens correctly.
     */
    static Path findProjectRoot() {
        Path dir = Path.of("").toAbsolutePath();
        for (int i = 0; i <= MAX_LEVELS_UP; i++) {
            if (Files.isDirectory(dir.resolve("configs"))) {
                return dir;
            }
            Path parent = dir.getParent();
            if (parent == null) {
                break;
            }
            dir = parent;
        }
        throw new UncheckedIOException(new IOException(
            "Could not find a configs/ directory searching upward from " + Path.of("").toAbsolutePath()));
    }
}
