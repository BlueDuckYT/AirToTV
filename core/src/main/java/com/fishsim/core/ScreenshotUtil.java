package com.fishsim.core;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.ScreenUtils;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Screenshot key and frame export for timelapses (SPEC.md §7.4). Both write PNGs under the repo
 * root ({@code screenshots/}, {@code recordings/<session>/}, both gitignored — see
 * {@code .gitignore}) rather than assembling a video: encoding frames into an actual video file
 * needs a codec dependency (e.g. ffmpeg bindings) that's out of scope for this milestone: this
 * hands a content creator a numbered PNG sequence they can feed to any external encoder of their
 * choice.
 */
final class ScreenshotUtil {

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    private Path recordingSessionDir;
    private int recordingFrameIndex;

    void takeScreenshot() {
        Path dir = ConfigLocator.findProjectRoot().resolve("screenshots");
        dir.toFile().mkdirs();
        Path file = dir.resolve("screenshot_" + LocalDateTime.now().format(TIMESTAMP) + ".png");
        writePng(file);
    }

    /** @return true if a recording session was just started, false if it was just stopped. */
    boolean toggleRecording() {
        if (recordingSessionDir != null) {
            recordingSessionDir = null;
            return false;
        }
        recordingSessionDir = ConfigLocator.findProjectRoot().resolve("recordings")
            .resolve(LocalDateTime.now().format(TIMESTAMP));
        recordingSessionDir.toFile().mkdirs();
        recordingFrameIndex = 0;
        return true;
    }

    boolean isRecording() {
        return recordingSessionDir != null;
    }

    /** Call once per rendered frame while {@link #isRecording()}. */
    void captureRecordingFrame() {
        if (recordingSessionDir == null) {
            return;
        }
        Path file = recordingSessionDir.resolve(String.format("frame_%06d.png", recordingFrameIndex++));
        writePng(file);
    }

    private void writePng(Path file) {
        int width = Gdx.graphics.getBackBufferWidth();
        int height = Gdx.graphics.getBackBufferHeight();
        Pixmap pixmap = ScreenUtils.getFrameBufferPixmap(0, 0, width, height);
        FileHandle handle = Gdx.files.absolute(file.toString());
        PixmapIO.writePNG(handle, pixmap);
        pixmap.dispose();
    }
}
