package com.ureclive.urec_live_backend.service;

import com.ureclive.urec_live_backend.dto.AdminEquipmentResponse;
import com.ureclive.urec_live_backend.entity.Equipment;
import com.ureclive.urec_live_backend.repository.EquipmentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The picture staff give a machine, shown in the member app's map. Every copy of a machine on the
 * floor maps shares it. Stored next to chat photos (see {@link MediaStorage}), but not private: it's
 * served without sign-in from a lasting address, {@code /api/machines/{id}/photo?v=<version>}, kept
 * in the machine's imageUrl. Each upload gets a new version, so apps can cache a picture for good.
 */
@Service
public class EquipmentPhotoService {

    private static final Logger logger = LoggerFactory.getLogger(EquipmentPhotoService.class);

    static final String KEY_PREFIX = "equipment-photos/";
    /** An imageUrl this service wrote; any other (an outside link, a seed placeholder) has no stored file. */
    private static final Pattern OWN_URL = Pattern.compile("/api/machines/\\d+/photo\\?v=([0-9a-f-]{36})");

    private final EquipmentRepository equipment;
    private final MediaStorage storage;
    private final ChatImageProcessor processor;
    private final UrecAdminScope facility;

    public EquipmentPhotoService(EquipmentRepository equipment, MediaStorage storage,
                                 ChatImageProcessor processor, UrecAdminScope facility) {
        this.equipment = equipment;
        this.storage = storage;
        this.processor = processor;
        this.facility = facility;
    }

    /** Checks and stores a picture (a JPEG of at most 5 MB) and makes it the machine's, replacing any before it. */
    public AdminEquipmentResponse upload(Long id, MultipartFile file) {
        Equipment machine = own(id);
        byte[] bytes = ChatMediaService.readJpeg(file, "Pick a picture to upload");
        ChatImageProcessor.ProcessedImage image;
        try {
            image = processor.process(bytes);
        } catch (ChatImageProcessor.InvalidImageException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Couldn't read that picture", e);
        }
        String version = UUID.randomUUID().toString();
        try {
            storage.put(key(version), image.jpeg(), ChatMediaService.CONTENT_TYPE);
        } catch (RuntimeException e) {
            logger.error("[Media] storing the picture of machine {} failed", id, e);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Couldn't save the picture. Try again.", e);
        }
        return replace(machine, "/api/machines/" + id + "/photo?v=" + version);
    }

    /** Takes the machine's picture away; members see the app's drawing again. */
    public AdminEquipmentResponse remove(Long id) {
        return replace(own(id), null);
    }

    /** The picture's bytes, or empty when the machine has none (or was deleted). */
    public Optional<byte[]> read(Long id) {
        return equipment.findById(id)
                .filter(e -> !e.isDeleted())
                .flatMap(e -> version(e.getImageUrl()))
                .flatMap(v -> storage.read(key(v)));
    }

    private Equipment own(Long id) {
        return equipment.findById(id)
                .filter(e -> !e.isDeleted() && facility.includes(e.getGymId()))
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Equipment not found with id: " + id));
    }

    private AdminEquipmentResponse replace(Equipment machine, String url) {
        Optional<String> old = version(machine.getImageUrl());
        machine.setImageUrl(url);
        AdminEquipmentResponse saved = AdminEquipmentResponse.from(equipment.save(machine));
        old.ifPresent(v -> {
            try {
                storage.delete(key(v));
            } catch (RuntimeException e) {
                // The machine already points at its new picture; a leftover file only takes up space
                logger.warn("[Media] couldn't delete machine {}'s old picture", machine.getId(), e);
            }
        });
        return saved;
    }

    private static Optional<String> version(String url) {
        if (url == null) return Optional.empty();
        Matcher m = OWN_URL.matcher(url);
        return m.matches() ? Optional.of(m.group(1)) : Optional.empty();
    }

    private static String key(String version) {
        return KEY_PREFIX + version + ".jpg";
    }
}
