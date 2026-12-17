package com.multivendor.marketplace.catalog.media;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Uploaded pictures, kept under {@code uploads/<marketplace>/<category>/}: profile photos and store logos (anyone signed
 * in), product pictures (store teams and administrators). The answer's {@code url} is what the profile, store and
 * product APIs store. Pictures are public; their names are random.
 */
@RestController
@RequestMapping("/api/v1/files")
public class MediaController {

    static final int MAX_BYTES = 1536 * 1024;
    private static final Set<String> CATEGORIES = Set.of("profiles", "stores", "products");
    private static final Set<String> SELLING = Set.of("ROLE_ADMIN", "ROLE_VENDOR_OWNER", "ROLE_VENDOR_STAFF");

    private final Path base;

    public MediaController(@Value("${mvm.uploads.dir}") String dir) {
        this.base = Path.of(dir).toAbsolutePath().normalize();
    }

    public record Uploaded(String url) {
    }

    /** PNG, JPEG or WebP, at most 1.5 MB (multipart: {@code file}). */
    @PostMapping(path = "/{category}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<Uploaded>> upload(@PathVariable String category, @RequestPart("file") MultipartFile file) {
        CurrentUser.require();
        if (!CATEGORIES.contains(category)) {
            throw new BusinessException(CommonErrorCode.NOT_FOUND);
        }
        // Logos too: a store applicant has no store role until approved, and is asked to describe their store.
        if (category.equals("products") && SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
                .noneMatch(a -> SELLING.contains(a.getAuthority()))) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }
        UUID tenant = TenantContext.requireTenantId();
        byte[] bytes = bytes(file);
        String name = UUID.randomUUID() + "." + extension(bytes);
        Path target = base.resolve(tenant.toString()).resolve(category).resolve(name);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, bytes);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store " + name, e);
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(new Uploaded("/api/gw/files/" + tenant + "/" + category + "/" + name), "Uploaded."));
    }

    @GetMapping("/{tenant}/{category}/{name:[0-9a-f-]{36}\\.(?:png|jpg|webp)}")
    @SecurityRequirements
    public ResponseEntity<byte[]> read(@PathVariable String tenant, @PathVariable String category, @PathVariable String name) {
        // Only this marketplace's own folder is ever read.
        if (!CATEGORIES.contains(category) || !tenant.equals(TenantContext.requireTenantId().toString())) {
            return ResponseEntity.notFound().build();
        }
        Path file = base.resolve(tenant).resolve(category).resolve(name);
        if (!Files.isRegularFile(file)) {
            return ResponseEntity.notFound().build();
        }
        MediaType type = name.endsWith(".png") ? MediaType.IMAGE_PNG
                : name.endsWith(".jpg") ? MediaType.IMAGE_JPEG : MediaType.parseMediaType("image/webp");
        try {
            return ResponseEntity.ok().contentType(type).cacheControl(CacheControl.maxAge(Duration.ofDays(30)).cachePublic())
                    .header("X-Content-Type-Options", "nosniff").body(Files.readAllBytes(file));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + name, e);
        }
    }

    private static byte[] bytes(MultipartFile file) {
        if (file.isEmpty() || file.getSize() > MAX_BYTES) {
            throw invalid();
        }
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw invalid();
        }
    }

    /** By the file's first bytes, not its name or the browser's claim. */
    static String extension(byte[] b) {
        if (b.length >= 12) {
            if ((b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
                return "png";
            }
            if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
                return "jpg";
            }
            if (b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
                return "webp";
            }
        }
        throw invalid();
    }

    private static BusinessException invalid() {
        return BusinessException.invalidField("file", "Image", "must be a PNG, JPEG or WebP picture of at most 1.5 MB");
    }
}
