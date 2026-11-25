package com.dsh.platform.domain;

public enum WorkflowStatus {
    DRAFT,
    RUNNING,
    WAITING_REVIEW,
    NEEDS_REVISION,
    READY,
    FAILED,
    CANCELLED
}
