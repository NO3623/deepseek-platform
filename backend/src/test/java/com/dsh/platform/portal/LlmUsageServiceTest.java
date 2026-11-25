package com.dsh.platform.portal;

import com.dsh.platform.domain.LlmUsageEventEntity;
import com.dsh.platform.domain.UserEntity;
import com.dsh.platform.common.ApiException;
import com.dsh.platform.repo.LlmUsageEventRepository;
import com.dsh.platform.repo.UserRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class LlmUsageServiceTest {

    @Test
    void trendFillsMissingDaysAndIncludesCachedTokensInTotal() {
        LlmUsageEventRepository usageRepository = mock(LlmUsageEventRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        LlmUsageService service = new LlmUsageService(usageRepository, userRepository);
        UUID userId = UUID.randomUUID();
        LocalDate today = LocalDate.now(LlmUsageService.USAGE_ZONE);
        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setDisplayName("test-user");
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(usageRepository.aggregateByUserAndDate(userId, today.minusDays(29), today))
                .thenReturn(List.<Object[]>of(new Object[]{today, 10L, 7L, 3L, 2L, 4L}));

        LlmUsageDtos.UserUsageTrend result = service.trend(userId, 30);

        assertEquals(30, result.points().size());
        assertEquals(today.minusDays(29), result.from());
        assertEquals(today, result.to());
        assertEquals(22L, result.totalTokens());
        assertEquals(4, result.requests());
        assertEquals(0L, result.points().get(0).totalTokens());
        assertEquals(22L, result.points().get(29).totalTokens());
        verify(usageRepository).aggregateByUserAndDate(userId, today.minusDays(29), today);
    }

    @Test
    void recordsOnlyCountsAndDoesNotDuplicateRequestIds() {
        LlmUsageEventRepository usageRepository = mock(LlmUsageEventRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        LlmUsageService service = new LlmUsageService(usageRepository, userRepository);
        UUID userId = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();
        when(usageRepository.existsById(requestId)).thenReturn(false, true);
        when(userRepository.existsById(userId)).thenReturn(true);

        LlmUsageDtos.UsageReport report =
                new LlmUsageDtos.UsageReport(requestId, userId, 20L, 10L, 4L, 2L);
        service.record(report);
        service.record(report);

        var captor = org.mockito.ArgumentCaptor.forClass(LlmUsageEventEntity.class);
        verify(usageRepository).save(captor.capture());
        assertEquals(requestId, captor.getValue().getRequestId());
        assertEquals(userId, captor.getValue().getUserId());
        assertEquals(20, captor.getValue().getInputTokens());
        assertEquals(10, captor.getValue().getOutputTokens());
        assertEquals(4, captor.getValue().getCacheReadInputTokens());
        assertEquals(2, captor.getValue().getCacheCreationInputTokens());
        verify(userRepository, times(1)).existsById(userId);
    }

    @Test
    void rejectsUnsupportedTrendRanges() {
        LlmUsageEventRepository usageRepository = mock(LlmUsageEventRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        LlmUsageService service = new LlmUsageService(usageRepository, userRepository);

        assertThrows(ApiException.class, () -> service.trend(UUID.randomUUID(), 90));
        verifyNoInteractions(usageRepository, userRepository);
    }
}
