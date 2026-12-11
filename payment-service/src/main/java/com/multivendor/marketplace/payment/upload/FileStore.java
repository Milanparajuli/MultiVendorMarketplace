package com.multivendor.marketplace.payment.upload;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;

/**
 * Uploaded files on disk, under {@code mvm.uploads.dir} (uploads/ in the project). Callers keep only the
 * relative path this returns; a path can never point outside the folder.
 */
@Component
public class FileStore {

    private static final Logger log = LoggerFactory.getLogger(FileStore.class);

    private final Path base;

    public FileStore(@Value("${mvm.uploads.dir}") String dir) {
        this.base = Path.of(dir).toAbsolutePath().normalize();
    }

    /** Writes the file (complete or not at all) and returns its path relative to the uploads folder, with / separators. */
    public String save(String folder, String fileName, byte[] bytes) {
        String relative = folder + "/" + fileName;
        Path target = resolve(relative);
        try {
            Files.createDirectories(target.getParent());
            Path temp = Files.createTempFile(target.getParent(), ".upload-", ".tmp");
            Files.write(temp, bytes);
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store " + relative, e);
        }
        return relative;
    }

    public Optional<byte[]> read(String relative) {
        Path file = resolve(relative);
        try {
            return Files.isRegularFile(file) ? Optional.of(Files.readAllBytes(file)) : Optional.empty();
        } catch (IOException e) {
            log.warn("Could not read upload {}", relative, e);
            return Optional.empty();
        }
    }

    /** Best effort: a file left behind is only wasted space. */
    public void delete(String relative) {
        try {
            Files.deleteIfExists(resolve(relative));
        } catch (IOException | IllegalArgumentException e) {
            log.warn("Could not delete upload {}", relative, e);
        }
    }

    private Path resolve(String relative) {
        Path file = base.resolve(relative).normalize();
        if (!file.startsWith(base) || file.equals(base)) {
            throw new IllegalArgumentException("Not an upload path: " + relative);
        }
        return file;
    }
}
