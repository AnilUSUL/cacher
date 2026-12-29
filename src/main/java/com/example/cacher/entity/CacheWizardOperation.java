package com.example.cacher.entity;

import com.example.cacher.agent.conversation.ConversationOwner;
import jakarta.persistence.*;
import org.hibernate.annotations.Nationalized;
import java.time.Instant;

/** A committed receipt prevents a lost HTTP response from creating the definitions twice. */
@Entity
@Table(name="cache_wizard_operation")
public class CacheWizardOperation {
    @Id @Column(length=36) private String id;
    @Column(nullable=false, length=512) private String issuer;
    @Column(nullable=false, length=255) private String subject;
    @Column(name="request_hash", nullable=false, length=64) private String requestHash;
    @Nationalized @Column(name="result_json", columnDefinition="nvarchar(max)") private String resultJson;
    @Column(name="created_at", nullable=false, columnDefinition="datetime2(6)") private Instant createdAt;
    protected CacheWizardOperation() {}
    public CacheWizardOperation(String id, ConversationOwner owner, String requestHash) {
        this.id=id; issuer=owner.issuer(); subject=owner.subject(); this.requestHash=requestHash; createdAt=Instant.now();
    }
    public boolean belongsTo(ConversationOwner owner) { return issuer.equals(owner.issuer()) && subject.equals(owner.subject()); }
    public String getRequestHash() { return requestHash; }
    public String getResultJson() { return resultJson; }
    public void complete(String json) { resultJson=json; }
}
