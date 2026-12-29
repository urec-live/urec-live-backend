package com.ureclive.urec_live_backend.service;

import com.ureclive.urec_live_backend.entity.User;
import com.ureclive.urec_live_backend.rag.GymChatEvidence;
import com.ureclive.urec_live_backend.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.PageImpl;
import org.springframework.transaction.PlatformTransactionManager;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.assertj.core.api.Assertions.assertThat;

class AssistantContextServiceTest {
    @Test void failedPlanReadDoesNotEraseAvailableHistoryOrInventAnEmptyPlan() {
        var access = mock(GymAccessService.class);
        var plans = mock(WorkoutPlanRepository.class);
        var sessions = mock(WorkoutSessionRepository.class);
        var evidence = mock(GymChatEvidence.class);
        var user = new User("context-user", "private@example.com", "private-password");
        user.setId(1L);
        when(access.user()).thenReturn(user);
        when(plans.findByUserAndActiveTrue(user)).thenThrow(new DataAccessResourceFailureException("read failed"));
        when(sessions.findAssistantHistory(eq(user), any(), any(), isNull(), any())).thenReturn(new PageImpl<>(List.of()));
        when(sessions.summarizeAssistantHistory(eq(user), any(), any(), isNull()))
                .thenReturn(mock(WorkoutSessionRepository.AssistantSummary.class));
        when(evidence.find(anyString())).thenReturn(List.of());
        var service = new AssistantContextService(access, plans, sessions, mock(GymRepository.class),
                mock(ExerciseRepository.class), evidence, mock(PlatformTransactionManager.class));
        var result = service.context("");
        assertThat(result.plan().state()).isEqualTo("unavailable");
        assertThat(result.recentHistory().state()).isEqualTo("ready");
        assertThat(result.recentHistory().data().sessions()).isEmpty();
        assertThat(result.gym().state()).isEqualTo("missing");
    }
}
