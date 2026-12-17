package com.researchagent.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

@Entity
@IdClass(RunProgressEventEntity.Key.class)
@Table(name = "run_progress_events", indexes = @Index(name = "idx_progress_created", columnList = "created_at"))
public class RunProgressEventEntity {
    public static class Key implements Serializable {
        public String runId;
        public long sequence;
        public Key() {}
        public Key(String runId, long sequence) { this.runId = runId; this.sequence = sequence; }
        @Override public boolean equals(Object other) {
            return other instanceof Key key && sequence == key.sequence && Objects.equals(runId, key.runId);
        }
        @Override public int hashCode() { return Objects.hash(runId, sequence); }
    }

    @Id @Column(name = "run_id", length = 64, nullable = false)
    private String runId;
    @Id @Column(name = "sequence", nullable = false)
    private long sequence;
    @Column(name = "payload_json", columnDefinition = "TEXT", nullable = false)
    private String payloadJson;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public RunProgressEventEntity() {}
    public RunProgressEventEntity(String runId, long sequence, String payloadJson, Instant createdAt) {
        this.runId = runId; this.sequence = sequence; this.payloadJson = payloadJson; this.createdAt = createdAt;
    }
    public String getRunId() { return runId; }
    public long getSequence() { return sequence; }
    public String getPayloadJson() { return payloadJson; }
    public Instant getCreatedAt() { return createdAt; }
}
