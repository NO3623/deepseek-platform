package com.dsh.platform.workflow;

import com.dsh.platform.domain.WorkflowStage;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WorkflowOutputValidatorTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void acceptsWellFormedTestPoints() throws Exception {
        var content = mapper.readTree("""
                {"schemaVersion":1,
                 "assumptions":[{"id":"a1","statement":"日期按 dt 解释","status":"NEEDS_CONFIRMATION"}],
                 "testPoints":[{"id":"p1","description":"检查空金额","risk":"MEDIUM",
                   "targetFields":["amount"],"profileRiskIds":[],"assertionIds":[]}],
                 "unresolvedQuestions":[]}
                """);
        assertDoesNotThrow(() -> WorkflowOutputValidator.validate(WorkflowStage.TEST_POINTS, content));
    }

    @Test
    void rejectsDuplicateTestPointIds() throws Exception {
        var content = mapper.readTree("""
                {"schemaVersion":1,"assumptions":[],"testPoints":[
                  {"id":"p1","description":"one","risk":"LOW","targetFields":[],"profileRiskIds":[],"assertionIds":[]},
                  {"id":"p1","description":"two","risk":"LOW","targetFields":[],"profileRiskIds":[],"assertionIds":[]}],
                 "unresolvedQuestions":[]}
                """);
        assertThrows(RuntimeException.class,
                () -> WorkflowOutputValidator.validate(WorkflowStage.TEST_POINTS, content));
    }

    @Test
    void rejectsUnsupportedRiskAndMalformedAssertion() throws Exception {
        var content = mapper.readTree("""
                {"schemaVersion":1,"assertions":[
                  {"id":"a1","description":"check","sql":"select 1","risk":"CRITICAL","testPointIds":["p1"]}]}
                """);
        assertThrows(RuntimeException.class,
                () -> WorkflowOutputValidator.validate(WorkflowStage.ASSERTIONS, content));
    }

    @Test
    void rejectsAssertionsThatReferenceUnknownTestPoints() throws Exception {
        var assertions = mapper.readTree("""
                {"schemaVersion":1,"assertions":[
                  {"id":"a1","description":"check","sql":"select 1","risk":"LOW","testPointIds":["missing"]}]}
                """);
        var points = mapper.readTree("""
                {"schemaVersion":1,"testPoints":[{"id":"known"}]}
                """);
        assertThrows(RuntimeException.class,
                () -> WorkflowOutputValidator.validateAssertionReferences(assertions, points));
    }

    @Test
    void requiresAssumptionsToBeConfirmedBeforeApproval() throws Exception {
        var content = mapper.readTree("""
                {"schemaVersion":1,
                 "assumptions":[{"id":"a1","statement":"date rule","status":"NEEDS_CONFIRMATION"}],
                 "unresolvedQuestions":[]}
                """);
        assertThrows(RuntimeException.class,
                () -> WorkflowOutputValidator.validateTestPointsForApproval(content));
        ((com.fasterxml.jackson.databind.node.ObjectNode) content.path("assumptions").get(0))
                .put("status", "CONFIRMED");
        assertDoesNotThrow(() -> WorkflowOutputValidator.validateTestPointsForApproval(content));
    }
}
