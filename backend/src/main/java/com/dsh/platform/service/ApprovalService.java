package com.dsh.platform.service;

import com.dsh.platform.common.ApiException;
import com.dsh.platform.domain.ApprovalEntity;
import com.dsh.platform.domain.ChatSession;
import com.dsh.platform.repo.ApprovalRepository;
import com.dsh.platform.runtime.RuntimeRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ApprovalService {

    private final ApprovalRepository approvalRepository;
    private final RuntimeRegistry runtimeRegistry;

    @Transactional
    public void decide(ChatSession session, String requestId, Decision decision) {
        ApprovalEntity approval = approvalRepository
                .findFirstBySessionIdAndRequestIdAndDecisionIsNull(session.getId(), requestId)
                .orElseThrow(() -> ApiException.notFound("审批请求不存在或已处理"));

        Object result;
        if ("user-question/ask".equals(approval.getKind())) {
            if (Boolean.TRUE.equals(decision.cancelled())) {
                result = Map.of("cancelled", true);
            } else {
                if (decision.answers() == null || decision.answers().isEmpty()) {
                    throw ApiException.badRequest("请提供问题答案");
                }
                result = Map.of("answers", decision.answers().stream()
                        .map(a -> {
                            Map<String, Object> item = new java.util.LinkedHashMap<>();
                            item.put("id", a.id());
                            item.put("selected", a.selected() == null ? List.of() : a.selected());
                            if (a.custom() != null) {
                                item.put("custom", a.custom());
                            }
                            return item;
                        })
                        .toList());
            }
        } else {
            String outcome = decision.outcome();
            if (outcome == null || !List.of("allowed-once", "rejected", "cancelled").contains(outcome)) {
                throw ApiException.badRequest("审批结果必须是 allowed-once / rejected / cancelled");
            }
            result = Map.of("outcome", outcome);
        }

        runtimeRegistry.respondToServerRequest(session, requestId, result);
        approval.setDecision(decision.cancelled() != null && decision.cancelled() ? "cancelled"
                : decision.outcome() != null ? decision.outcome() : "answered");
        approval.setDecidedAt(Instant.now());
    }

    public List<ApprovalEntity> pending(UUID sessionId) {
        return approvalRepository.findBySessionIdOrderByCreatedAtDesc(sessionId).stream()
                .filter(a -> a.getDecision() == null)
                .toList();
    }

    public record Answer(String id, List<String> selected, String custom) {
    }

    public record Decision(String outcome, List<Answer> answers, Boolean cancelled) {
    }
}
