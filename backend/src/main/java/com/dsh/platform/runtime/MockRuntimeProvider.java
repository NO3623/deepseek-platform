package com.dsh.platform.runtime;

import com.dsh.platform.domain.ChatSession;
import com.dsh.platform.domain.SessionEventEntity;
import com.dsh.platform.repo.SessionEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "platform.runtime.mode", havingValue = "mock")
public class MockRuntimeProvider implements AgentRuntimeProvider {

    private final SessionEventRepository eventRepository;

    @Override
    public AgentRuntime start(ChatSession session, RuntimeListener listener) {
        SessionEventEntity last = eventRepository.findFirstBySessionIdOrderBySeqDesc(session.getId());
        long initialSeq = last == null ? 0 : last.getSeq();
        log.info("Starting mock harness for session {} from seq {}", session.getId(), initialSeq);
        return new MockAgentRuntime(session.getId(), session.getDshSessionId(), listener, initialSeq);
    }
}
