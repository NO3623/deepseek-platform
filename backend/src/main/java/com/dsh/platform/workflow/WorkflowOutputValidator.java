package com.dsh.platform.workflow;

import com.dsh.platform.common.ApiException;
import com.dsh.platform.domain.WorkflowStage;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.HashSet;
import java.util.Set;

public final class WorkflowOutputValidator {
    private WorkflowOutputValidator() {
    }

    public static void validate(WorkflowStage stage, JsonNode content) {
        if (content == null || !content.isObject() || content.path("schemaVersion").asInt(-1) != 1) {
            throw ApiException.badRequest("Agent 输出缺少有效的 schemaVersion");
        }
        if (stage == WorkflowStage.TEST_POINTS) {
            validateStringObjects(content.path("assumptions"), "assumptions", 50);
            JsonNode points = content.path("testPoints");
            if (!points.isArray() || points.isEmpty() || points.size() > 100) {
                throw ApiException.badRequest("测试要点应为 1 到 100 项");
            }
            Set<String> ids = new HashSet<>();
            for (JsonNode point : points) {
                String id = requiredText(point, "id", 80);
                requiredText(point, "description", 2000);
                String risk = requiredText(point, "risk", 16);
                if (!WorkflowPolicy.validRisk(risk)) {
                    throw ApiException.badRequest("测试要点 risk 必须是 LOW / MEDIUM / HIGH");
                }
                if (!ids.add(id)) {
                    throw ApiException.badRequest("测试要点 id 不能重复");
                }
                validateStringArray(point.path("targetFields"), "targetFields", 100, 255);
                if (!point.path("profileRiskIds").isArray()) {
                    throw ApiException.badRequest("profileRiskIds 必须是数组");
                }
            }
            validateStringObjects(content.path("unresolvedQuestions"), "unresolvedQuestions", 50);
            return;
        }
        if (stage == WorkflowStage.ASSERTIONS) {
            JsonNode assertions = content.path("assertions");
            if (!assertions.isArray() || assertions.isEmpty() || assertions.size() > 100) {
                throw ApiException.badRequest("断言草案应为 1 到 100 项");
            }
            Set<String> ids = new HashSet<>();
            for (JsonNode assertion : assertions) {
                String id = requiredText(assertion, "id", 80);
                requiredText(assertion, "description", 2000);
                requiredText(assertion, "sql", 50_000);
                String risk = requiredText(assertion, "risk", 16);
                if (!WorkflowPolicy.validRisk(risk)) {
                    throw ApiException.badRequest("断言 risk 必须是 LOW / MEDIUM / HIGH");
                }
                if (!ids.add(id)) {
                    throw ApiException.badRequest("断言 id 不能重复");
                }
                JsonNode testPointIds = assertion.path("testPointIds");
                validateStringArray(testPointIds, "testPointIds", 100, 80);
                if (testPointIds.isEmpty()) {
                    throw ApiException.badRequest("每条断言至少要映射一个测试要点");
                }
            }
            return;
        }
        throw ApiException.badRequest("当前版本不支持该工作流阶段");
    }

    public static void validateAssertionReferences(JsonNode assertions, JsonNode approvedPoints) {
        Set<String> pointIds = new HashSet<>();
        JsonNode points = approvedPoints == null ? null : approvedPoints.path("testPoints");
        if (points != null && points.isArray()) {
            points.forEach(point -> {
                if (point.path("id").isTextual()) pointIds.add(point.path("id").asText());
            });
        }
        if (pointIds.isEmpty()) {
            throw ApiException.badRequest("找不到已确认的测试要点，无法校验断言映射");
        }
        for (JsonNode assertion : assertions.path("assertions")) {
            for (JsonNode pointId : assertion.path("testPointIds")) {
                if (!pointIds.contains(pointId.asText())) {
                    throw ApiException.badRequest("断言引用了不存在的测试要点：" + pointId.asText());
                }
            }
        }
    }

    public static void validateTestPointsForApproval(JsonNode content) {
        for (String field : new String[]{"assumptions", "unresolvedQuestions"}) {
            JsonNode items = content.path(field);
            if (!items.isArray()) {
                throw ApiException.badRequest(field + " 必须是数组");
            }
            for (JsonNode item : items) {
                if (!"CONFIRMED".equals(item.path("status").asText())) {
                    throw ApiException.conflict("请先确认或修订所有业务假设和待确认问题");
                }
            }
        }
    }

    private static void validateStringObjects(JsonNode node, String name, int maxItems) {
        if (!node.isArray() || node.size() > maxItems) {
            throw ApiException.badRequest(name + " 必须是长度不超过 " + maxItems + " 的数组");
        }
        for (JsonNode item : node) {
            requiredText(item, "id", 80);
            requiredText(item, "statement", 2000);
            String status = requiredText(item, "status", 32);
            if (!"NEEDS_CONFIRMATION".equals(status) && !"CONFIRMED".equals(status)) {
                throw ApiException.badRequest(name + " 的 status 无效");
            }
        }
    }

    private static void validateStringArray(JsonNode node, String name, int maxItems, int maxLength) {
        if (!node.isArray() || node.size() > maxItems) {
            throw ApiException.badRequest(name + " 必须是长度不超过 " + maxItems + " 的数组");
        }
        for (JsonNode item : node) {
            if (!item.isTextual() || item.asText().isBlank() || item.asText().length() > maxLength) {
                throw ApiException.badRequest(name + " 包含无效值");
            }
        }
    }

    private static String requiredText(JsonNode object, String field, int maxLength) {
        JsonNode value = object.path(field);
        if (!value.isTextual() || value.asText().isBlank() || value.asText().length() > maxLength) {
            throw ApiException.badRequest(field + " 必填且长度不能超过 " + maxLength);
        }
        return value.asText();
    }
}
