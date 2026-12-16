package com.coldchain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

@Entity
@Table(name = "incident_logs")
public class IncidentLog {

    @Id
    private String id;

    @Column(unique = true, nullable = false)
    private String idempotencyKey;

    @Lob
    @Column(columnDefinition = "TEXT")
    private String rawMessage;

    private String status;

    @Lob
    @Column(columnDefinition = "TEXT")
    private String parsedJson;

    @Lob
    @Column(columnDefinition = "TEXT")
    private String rerouteJson;

    private String createdAt;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public void setIdempotencyKey(String idempotencyKey) {
        this.idempotencyKey = idempotencyKey;
    }

    public String getRawMessage() {
        return rawMessage;
    }

    public void setRawMessage(String rawMessage) {
        this.rawMessage = rawMessage;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getParsedJson() {
        return parsedJson;
    }

    public void setParsedJson(String parsedJson) {
        this.parsedJson = parsedJson;
    }

    public String getRerouteJson() {
        return rerouteJson;
    }

    public void setRerouteJson(String rerouteJson) {
        this.rerouteJson = rerouteJson;
    }

    public String getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(String createdAt) {
        this.createdAt = createdAt;
    }
}
