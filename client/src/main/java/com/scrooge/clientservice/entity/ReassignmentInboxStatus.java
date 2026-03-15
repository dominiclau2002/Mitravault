package com.scrooge.clientservice.entity;

/** Lifecycle states for reassignment inbox event processing. */
public enum ReassignmentInboxStatus {
    PENDING,
    PROCESSED,
    FAILED,
    DEAD_LETTER
}
