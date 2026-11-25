package com.dsh.platform.portal;

import com.dsh.platform.domain.RegressionPlanEntity;
import com.dsh.platform.repo.RegressionPlanRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class RegressionScheduler {

    private final RegressionPlanRepository planRepository;
    private final RegressionService regressionService;

    @Scheduled(fixedDelay = 30_000, initialDelay = 30_000)
    public void tick() {
        for (RegressionPlanEntity plan : planRepository.findByEnabledTrue()) {
            try {
                regressionService.triggerScheduled(plan.getId());
            } catch (Exception e) {
                log.warn("Failed to evaluate regression plan {}: {}", plan.getId(), e.getMessage());
            }
        }
    }
}
