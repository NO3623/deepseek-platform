package com.dsh.platform.portal;

import com.dsh.platform.common.ApiException;
import com.dsh.platform.domain.TestArchiveEntity;
import com.dsh.platform.domain.WorkflowArtifactEntity;
import com.dsh.platform.domain.WorkflowRunEntity;
import com.dsh.platform.domain.WorkflowStage;
import com.dsh.platform.repo.RegressionPlanRepository;
import com.dsh.platform.repo.TestArchiveRepository;
import com.dsh.platform.repo.WorkflowArtifactRepository;
import com.dsh.platform.repo.WorkflowRunRepository;
import com.dsh.platform.workflow.WorkflowOutputValidator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ArchiveService {

    private final TestArchiveRepository archiveRepository;
    private final RegressionPlanRepository planRepository;
    private final WorkflowRunRepository workflowRepository;
    private final WorkflowArtifactRepository artifactRepository;
    private final ObjectMapper mapper;

    @Transactional
    public PortalDtos.ArchiveDetail create(UUID userId, PortalDtos.ArchiveCreateRequest request) {
        if (request == null || request.workflowId() == null) {
            throw ApiException.badRequest("workflowId 必填");
        }
        WorkflowRunEntity workflow = workflowRepository.findByIdAndUserId(request.workflowId(), userId)
                .orElseThrow(() -> ApiException.notFound("工作流不存在"));

        String name = trimToNull(request.name());
        if (name == null || name.length() > 120) {
            throw ApiException.badRequest("归档名称必填且不能超过 120 个字符");
        }
        if (archiveRepository.existsByUserIdAndName(userId, name)) {
            throw ApiException.conflict("归档名称已存在");
        }
        String description = request.description() == null ? "" : request.description().trim();
        if (description.length() > 2000) {
            throw ApiException.badRequest("归档说明不能超过 2000 个字符");
        }

        WorkflowArtifactEntity points = latestApproved(workflow.getId(), WorkflowStage.TEST_POINTS);
        if (points == null) {
            throw ApiException.conflict("请先确认测试要点产物，再创建归档");
        }
        WorkflowArtifactEntity assertions = latestApproved(workflow.getId(), WorkflowStage.ASSERTIONS);
        if (assertions == null) {
            throw ApiException.conflict("请先确认断言产物，再创建归档");
        }

        JsonNode pointsContent = readJson(points.getContentJson());
        JsonNode assertionsContent = readJson(assertions.getContentJson());
        try {
            WorkflowOutputValidator.validate(WorkflowStage.TEST_POINTS, pointsContent);
            WorkflowOutputValidator.validate(WorkflowStage.ASSERTIONS, assertionsContent);
            WorkflowOutputValidator.validateAssertionReferences(assertionsContent, pointsContent);
        } catch (ApiException e) {
            throw ApiException.conflict("归档校验失败：" + e.getMessage());
        }

        int pointCount = pointsContent.path("testPoints").size();
        int assertionCount = assertionsContent.path("assertions").size();

        ObjectNode snapshot = mapper.createObjectNode();
        snapshot.put("schemaVersion", 1);
        snapshot.put("name", name);
        snapshot.put("description", description);
        snapshot.put("targetTable", workflow.getTargetTable());
        snapshot.set("targetFields", readJson(workflow.getTargetFieldsJson()));
        snapshot.put("sqlDialect", workflow.getSqlDialect());
        snapshot.put("archivedAt", Instant.now().toString());
        ObjectNode source = snapshot.putObject("source");
        source.put("workflowId", workflow.getId().toString());
        source.put("sessionId", workflow.getSessionId().toString());
        putArtifact(snapshot.putObject("testPoints"), points, pointsContent);
        putArtifact(snapshot.putObject("assertions"), assertions, assertionsContent);

        TestArchiveEntity entity = new TestArchiveEntity();
        entity.setUserId(userId);
        entity.setWorkflowRunId(workflow.getId());
        entity.setSessionId(workflow.getSessionId());
        entity.setName(name);
        entity.setDescription(description);
        entity.setTargetTable(workflow.getTargetTable());
        entity.setTargetFieldsJson(workflow.getTargetFieldsJson());
        entity.setSqlDialect(workflow.getSqlDialect());
        entity.setPointsArtifactId(points.getId());
        entity.setPointsVersion(points.getVersion());
        entity.setPointsHash(points.getContentHash());
        entity.setAssertionsArtifactId(assertions.getId());
        entity.setAssertionsVersion(assertions.getVersion());
        entity.setAssertionsHash(assertions.getContentHash());
        entity.setPointCount(pointCount);
        entity.setAssertionCount(assertionCount);
        entity.setSnapshotJson(writeJson(snapshot));
        entity = archiveRepository.save(entity);
        return new PortalDtos.ArchiveDetail(summary(entity), snapshot);
    }

    @Transactional(readOnly = true)
    public List<PortalDtos.ArchiveSummary> list(UUID userId, UUID workflowId) {
        List<TestArchiveEntity> archives = workflowId == null
                ? archiveRepository.findByUserIdOrderByCreatedAtDesc(userId)
                : archiveRepository.findByUserIdAndWorkflowRunIdOrderByCreatedAtDesc(userId, workflowId);
        return archives.stream().map(this::summary).toList();
    }

    @Transactional(readOnly = true)
    public PortalDtos.ArchiveDetail get(UUID userId, UUID id) {
        TestArchiveEntity entity = archiveRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> ApiException.notFound("归档不存在"));
        return new PortalDtos.ArchiveDetail(summary(entity), readJson(entity.getSnapshotJson()));
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        TestArchiveEntity entity = archiveRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> ApiException.notFound("归档不存在"));
        if (planRepository.existsByArchiveId(id)) {
            throw ApiException.conflict("该归档已被回归计划引用，请先删除或修改计划");
        }
        archiveRepository.delete(entity);
    }

    private WorkflowArtifactEntity latestApproved(UUID workflowId, WorkflowStage stage) {
        return artifactRepository.findTop20ByWorkflowRunIdAndStageOrderByVersionDesc(workflowId, stage)
                .stream()
                .filter(artifact -> artifact.getReviewStatus() == com.dsh.platform.domain.ArtifactReviewStatus.APPROVED)
                .findFirst()
                .orElse(null);
    }

    private void putArtifact(ObjectNode node, WorkflowArtifactEntity artifact, JsonNode content) {
        node.put("artifactId", artifact.getId().toString());
        node.put("version", artifact.getVersion());
        node.put("hash", artifact.getContentHash());
        node.set("content", content);
    }

    private PortalDtos.ArchiveSummary summary(TestArchiveEntity entity) {
        return new PortalDtos.ArchiveSummary(entity.getId(), entity.getName(), entity.getDescription(),
                entity.getTargetTable(), entity.getSqlDialect(), entity.getWorkflowRunId(),
                entity.getSessionId(), entity.getPointCount(), entity.getAssertionCount(),
                entity.getCreatedAt());
    }

    private JsonNode readJson(String value) {
        try {
            return mapper.readTree(value);
        } catch (Exception e) {
            throw new IllegalStateException("Stored snapshot is invalid", e);
        }
    }

    private String writeJson(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot serialize snapshot", e);
        }
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
