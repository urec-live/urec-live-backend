package com.ureclive.urec_live_backend.controller;

import static com.ureclive.urec_live_backend.service.ChatPhotoFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.ureclive.urec_live_backend.entity.Equipment;
import com.ureclive.urec_live_backend.entity.Gym;
import com.ureclive.urec_live_backend.repository.GymRepository;
import com.ureclive.urec_live_backend.service.ChatMediaService;
import com.ureclive.urec_live_backend.service.MediaStorage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import java.awt.Color;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The picture staff give a machine: uploading, serving, replacing and removing it, and who may. */
class EquipmentPhotoApiIntegrationTest extends ApiIntegrationTestSupport {

    private static final Pattern SAVED = Pattern.compile("/api/machines/(\\d+)/photo\\?v=([0-9a-f-]{36})");

    @Autowired private MediaStorage storage;
    @Autowired private GymRepository gyms;

    private String admin;
    private String member;
    private Equipment bench;

    @BeforeEach
    void setUp() {
        admin = tokenFor("picture_admin", "ROLE_ADMIN");
        member = tokenFor("picture_member", "ROLE_USER");
        bench = machine("PIC-1", "Picture Bench", false);
        bench.setImageUrl(null);
        bench = equipmentRepository.save(bench);
    }

    private ResultActions upload(String token, long id, byte[] bytes) throws Exception {
        var request = multipart("/api/admin/equipment/{id}/photo", id)
                .file(new MockMultipartFile("file", "p.jpg", "image/jpeg", bytes));
        return mvc.perform(token == null ? request : request.header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private String savedUrl() {
        return equipmentRepository.findById(bench.getId()).orElseThrow().getImageUrl();
    }

    private static String key(String url) {
        Matcher m = SAVED.matcher(url);
        assertTrue(m.matches(), url);
        return "equipment-photos/" + m.group(2) + ".jpg";
    }

    @Test
    void anUploadedPictureIsServedWithoutSignInAndWithoutItsMetadata() throws Exception {
        byte[] photo = withExif(jpeg(320, 240, Color.MAGENTA), 6);
        JsonNode body = objectMapper.readTree(upload(admin, bench.getId(), photo)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        // Relative for the app, which knows its backend; absolute for the dashboard, on another origin
        String url = savedUrl();
        assertEquals("http://localhost" + url, body.get("imageUrl").asText());
        assertEquals(bench.getId().toString(), url.replaceAll("\\D*(\\d+)/photo.*", "$1"));

        byte[] served = mvc.perform(get(url))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=31536000, public, immutable"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn().getResponse().getContentAsByteArray();
        assertFalse(hasExif(served));
        assertFalse(contains(served, GPS_MARKER));
        assertEquals(240, decode(served).getWidth()); // turned upright
    }

    @Test
    void theAppGetsThePictureWithTheMachine() throws Exception {
        upload(admin, bench.getId(), jpeg(40, 30, Color.RED)).andExpect(status().isOk());
        mvc.perform(get("/api/machines/{id}", bench.getId()).header(HttpHeaders.AUTHORIZATION, bearer(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.imageUrl").value(savedUrl()));
    }

    @Test
    void replacingGivesANewAddressAndDropsTheOldFile() throws Exception {
        upload(admin, bench.getId(), jpeg(40, 30, Color.RED)).andExpect(status().isOk());
        String first = savedUrl();
        upload(admin, bench.getId(), jpeg(60, 30, Color.BLUE)).andExpect(status().isOk());
        String second = savedUrl();

        assertNotEquals(first, second);
        assertTrue(storage.read(key(first)).isEmpty());
        byte[] served = mvc.perform(get(second)).andReturn().getResponse().getContentAsByteArray();
        assertEquals(60, decode(served).getWidth());
    }

    @Test
    void removingItDeletesTheFile() throws Exception {
        upload(admin, bench.getId(), jpeg(40, 30, Color.RED)).andExpect(status().isOk());
        String url = savedUrl();

        mvc.perform(delete("/api/admin/equipment/{id}/photo", bench.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.imageUrl").doesNotExist());

        assertNull(savedUrl());
        assertTrue(storage.read(key(url)).isEmpty());
        mvc.perform(get(url)).andExpect(status().isNotFound());
        // Removing nothing is fine
        mvc.perform(delete("/api/admin/equipment/{id}/photo", bench.getId())
                .header(HttpHeaders.AUTHORIZATION, bearer(admin))).andExpect(status().isOk());
    }

    @Test
    void aBadUploadIsRefusedAndKeepsThePictureThatWasThere() throws Exception {
        upload(admin, bench.getId(), jpeg(40, 30, Color.RED)).andExpect(status().isOk());
        String before = savedUrl();

        upload(admin, bench.getId(), png(20, 20)).andExpect(status().isUnsupportedMediaType());
        upload(admin, bench.getId(), new byte[0]).andExpect(status().isBadRequest());
        byte[] tooBig = new byte[(int) ChatMediaService.MAX_UPLOAD_BYTES + 1];
        System.arraycopy(jpeg(8, 8, Color.RED), 0, tooBig, 0, 3);
        upload(admin, bench.getId(), tooBig).andExpect(status().isPayloadTooLarge());
        upload(admin, bench.getId(), new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0, 0})
                .andExpect(status().isBadRequest());

        assertEquals(before, savedUrl());
        mvc.perform(get(before)).andExpect(status().isOk());
    }

    @Test
    void onlyThisGymsAdminsCanChangeIt() throws Exception {
        byte[] photo = jpeg(40, 30, Color.RED);
        upload(member, bench.getId(), photo).andExpect(status().isForbidden());
        upload(null, bench.getId(), photo).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/admin/equipment/{id}/photo", bench.getId())
                .header(HttpHeaders.AUTHORIZATION, bearer(member))).andExpect(status().isForbidden());
        assertNull(savedUrl());

        Gym other = gyms.findByName("Other picture gym").orElseGet(() -> {
            Gym g = new Gym();
            g.setName("Other picture gym");
            return gyms.save(g);
        });
        Equipment theirs = machine("PIC-2", "Their Bench", false);
        theirs.setGymId(other.getId());
        equipmentRepository.save(theirs);
        upload(admin, theirs.getId(), photo).andExpect(status().isNotFound());
        upload(admin, machine("PIC-3", "Gone Bench", true).getId(), photo).andExpect(status().isNotFound());
        upload(admin, 987654321L, photo).andExpect(status().isNotFound());
    }

    @Test
    void onlyAPictureThisBackendStoredIsServed() throws Exception {
        mvc.perform(get("/api/machines/{id}/photo", bench.getId())).andExpect(status().isNotFound());
        for (String url : new String[] {
                "https://via.placeholder.com/100x100?text=TB1",
                "/api/machines/1/photo?v=../../chat-media/secret",
        }) {
            bench.setImageUrl(url);
            bench = equipmentRepository.save(bench);
            mvc.perform(get("/api/machines/{id}/photo", bench.getId())).andExpect(status().isNotFound());
        }
        // A deleted machine's picture goes with it
        upload(admin, bench.getId(), jpeg(40, 30, Color.RED)).andExpect(status().isOk());
        String url = savedUrl();
        machine("PIC-1", "Picture Bench", true);
        mvc.perform(get(url)).andExpect(status().isNotFound());
    }

    @Test
    void theRestOfTheMachineApiStillNeedsSignIn() throws Exception {
        mvc.perform(get("/api/machines/{id}", bench.getId())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/machines")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/machines/code/photo")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/machines/{id}/photo", bench.getId())).andExpect(status().isUnauthorized());
    }
}
