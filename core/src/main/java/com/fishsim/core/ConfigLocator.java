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
        Path dir = Path.of("").toAbsolutePath();
        for (int i = 0; i <= MAX_LEVELS_UP; i++) {
            Path candidate = dir.resolve("configs").resolve(fileName);
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
            Path parent = dir.getParent();
            if (parent == null) {
                break;
            }
            dir = parent;
        }
        throw new UncheckedIOException(new IOException(
            "Could not find configs/" + fileName + " searching upward from "
                + Path.of("").toAbsolutePath()));
    }
}
