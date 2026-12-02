package com.ureclive.urec_live_backend.controller;

import com.ureclive.urec_live_backend.entity.Equipment;
import com.ureclive.urec_live_backend.entity.EquipmentStatuses;
import com.ureclive.urec_live_backend.entity.Gym;
import com.ureclive.urec_live_backend.rag.GroqGateway;
import com.ureclive.urec_live_backend.rag.TavilyGateway;
import com.ureclive.urec_live_backend.rag.UrecChatService;
import com.ureclive.urec_live_backend.rag.UrecLivePages;
import com.ureclive.urec_live_backend.repository.GymRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GymChatApiIntegrationTest extends ApiIntegrationTestSupport {
    @Autowired private GymRepository gyms;
    @Autowired private com.ureclive.urec_live_backend.repository.UserRepository users;
    @MockBean private UrecLivePages pages;
    @MockBean private TavilyGateway search;
    @MockBean private GroqGateway groq;

    @Test
    void usesFreshMemberGymStatusAndCatalogWithoutOtherGymsOrDeletedEquipment() throws Exception {
        var token = tokenFor("ai-gym-member", "USER");
        var rack = machine("AI-TEST-RACK", "Preview Squat Rack", false);
        machine("AI-TEST-DELETED", "Deleted Preview Squat Rack", true);
        var otherGym = new Gym();
        otherGym.setName("Chat Test Other Gym");
        gyms.save(otherGym);
        var otherRack = new Equipment("AI-TEST-OTHER", "Other Gym Squat Rack", "Available", null);
        otherRack.setGymId(otherGym.getId());
        equipmentRepository.save(otherRack);

        when(search.discover(anyString(), anyLong())).thenThrow(new IOException());
        when(pages.fetch(anyString(), anyLong())).thenThrow(new IOException());
        when(groq.assess(anyList(), anyLong())).thenAnswer(invocation -> {
            List<UrecChatService.Message> messages = invocation.getArgument(0);
            String prompt = messages.getFirst().content();
            assertThat(prompt).contains("Exercise catalog", "Connected gym equipment", "Squat")
                    .doesNotContain("Deleted Preview Squat Rack", "Other Gym Squat Rack");
            String machineStatus = prompt.contains("Preview Squat Rack | In Use") ? "In Use" : "Available";
            assertThat(prompt).contains("Preview Squat Rack | " + machineStatus);
            return objectMapper.valueToTree(fields(
                    "answerability", "full",
                    "reply", "The Preview Squat Rack is " + machineStatus + ".",
                    "evidence", List.of(fields("sourceId", 2, "passageIds", List.of("2.1")))));
        });

        assertThat(ask(token)).contains("Preview Squat Rack is Available");
        rack.setStatus(EquipmentStatuses.IN_USE);
        equipmentRepository.save(rack);
        assertThat(ask(token)).contains("Preview Squat Rack is In Use");
    }

    @Test
    void givesCatalogGuidanceWithoutFacilityInventoryForIndependentMembers() throws Exception {
        var token = tokenFor("ai-independent-member", "USER");
        var member = users.findByUsername("ai-independent-member").orElseThrow();
        member.setConnectedGymId(null);
        users.save(member);
        when(search.discover(anyString(), anyLong())).thenThrow(new IOException());
        when(pages.fetch(anyString(), anyLong())).thenThrow(new IOException());
        when(groq.assess(anyList(), anyLong())).thenAnswer(invocation -> {
            List<UrecChatService.Message> messages = invocation.getArgument(0);
            assertThat(messages.getFirst().content()).contains("Exercise catalog")
                    .doesNotContain("Connected gym equipment");
            return objectMapper.valueToTree(fields(
                    "answerability", "partial", "reply", "Here are squat exercises from the catalog.",
                    "missing", "Facility rack availability is unknown.",
                    "evidence", List.of(fields("sourceId", 1, "passageIds", List.of("1.1")))));
        });
        assertThat(ask(token)).contains("squat exercises");
    }

    private String ask(String token) throws Exception {
        var body = Map.of("messages", List.of(fields("role", "user", "content",
                "What squat exercises can I do and is the Preview Squat Rack available?")));
        var response = mvc.perform(json(post("/api/chat").header(HttpHeaders.AUTHORIZATION, bearer(token)), body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).path("reply").asText();
    }
}
