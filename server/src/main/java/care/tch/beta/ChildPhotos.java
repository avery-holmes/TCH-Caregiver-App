package care.tch.beta;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Iterator;
import java.util.UUID;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;
import care.tch.beta.AccountStore.Caregiver;

@RestController
@RequestMapping("/api/children/{id}/photo")
public class ChildPhotos {
    private final CareCircleAccess access;
    private final JdbcTemplate jdbc;

    public ChildPhotos(CareCircleAccess access, JdbcTemplate jdbc) { this.access = access; this.jdbc = jdbc; }

    @GetMapping(produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> read(@AuthenticationPrincipal Caregiver owner, @PathVariable UUID id) {
        var rows = jdbc.query("SELECT photo FROM child_profile c JOIN care_circle_membership m ON m.child_id = c.id WHERE c.id = ? AND m.caregiver_id = ?",
                (rs, row) -> rs.getBytes("photo"), id, owner.id());
        byte[] photo = rows.isEmpty() ? null : rows.get(0);
        if (photo == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_PNG).body(photo);
    }

    @PutMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void replace(@AuthenticationPrincipal Caregiver owner, @PathVariable UUID id,
                        @RequestParam("photo") MultipartFile photo) throws IOException {
        access.lockAndRequireOwner(owner.id(), id);
        byte[] cleaned = sanitize(photo.getBytes());
        jdbc.update("UPDATE child_profile SET photo = ?, revision = revision + 1, updated_at = ? WHERE id = ?",
                cleaned, OffsetDateTime.now(ZoneOffset.UTC), id);
    }

    @DeleteMapping
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@AuthenticationPrincipal Caregiver owner, @PathVariable UUID id) {
        access.lockAndRequireOwner(owner.id(), id);
        jdbc.update("UPDATE child_profile SET photo = NULL, revision = revision + 1, updated_at = ? WHERE id = ?",
                OffsetDateTime.now(ZoneOffset.UTC), id);
    }

    static byte[] sanitize(byte[] upload) throws IOException {
        if (upload.length == 0 || upload.length > 3 * 1024 * 1024) throw new IllegalArgumentException("Invalid photo size");
        try (ImageInputStream stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(upload))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IllegalArgumentException("Invalid photo format");
            ImageReader reader = readers.next();
            try {
                reader.setInput(stream, true, true);
                String format = reader.getFormatName();
                if (!format.equalsIgnoreCase("JPEG") && !format.equalsIgnoreCase("PNG")) {
                    throw new IllegalArgumentException("Use JPEG or PNG");
                }
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > 4096 || height > 4096 || (long) width * height > 8_000_000) {
                    throw new IllegalArgumentException("Photo dimensions are too large");
                }
                BufferedImage decoded = reader.read(0);
                // Re-encode pixels, removing original metadata (including location/EXIF).
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                ImageIO.write(decoded, "png", output);
                if (output.size() > 3 * 1024 * 1024) throw new IllegalArgumentException("Photo is too large");
                return output.toByteArray();
            } finally { reader.dispose(); }
        } catch (javax.imageio.IIOException error) {
            throw new IllegalArgumentException("Invalid image contents");
        }
    }
}
