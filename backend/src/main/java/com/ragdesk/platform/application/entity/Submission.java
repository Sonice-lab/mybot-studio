package com.ragdesk.platform.application.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.generator.EventType;
import org.hibernate.type.SqlTypes;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "submissions")
public class Submission {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "job_id", nullable = false)
    private Long jobId;

    @Column(nullable = false)
    private int version;

    @Column(name = "object_key", nullable = false, length = 512)
    private String objectKey;

    @Column(nullable = false, length = 255)
    private String filename;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "page_count", nullable = false)
    private int pageCount;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(nullable = false, length = 32)
    private byte[] sha256;

    @Column(name = "site_name", nullable = false, length = 200)
    private String siteName;

    @Column(name = "contact_text", length = 500)
    private String contactText;

    @Column(name = "contact_url", length = 2048)
    private String contactUrl;

    @Column(name = "submitted_by", nullable = false)
    private Long submittedBy;

    @Column(name = "question_revision", nullable = false)
    private int questionRevision;

    @Generated(event = EventType.INSERT)
    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
    private Instant updatedAt;

    public static Submission create(
        Long jobId,
        int version,
        String objectKey,
        String filename,
        long sizeBytes,
        int pageCount,
        byte[] sha256,
        String siteName,
        String contactText,
        String contactUrl,
        Long submittedBy
    ) {
        Submission submission = new Submission();
        submission.jobId = Objects.requireNonNull(jobId, "jobId");
        submission.version = version;
        submission.objectKey = Objects.requireNonNull(objectKey, "objectKey");
        submission.filename = Objects.requireNonNull(filename, "filename");
        submission.sizeBytes = sizeBytes;
        submission.pageCount = pageCount;
        submission.sha256 = Objects.requireNonNull(sha256, "sha256").clone();
        submission.siteName = Objects.requireNonNull(siteName, "siteName");
        submission.contactText = normalizeContact(contactText);
        submission.contactUrl = normalizeContact(contactUrl);
        submission.submittedBy = Objects.requireNonNull(submittedBy, "submittedBy");
        submission.questionRevision = 0;
        return submission;
    }

    public void increaseQuestionRevision() {
        this.questionRevision++;
    }

    private static String normalizeContact(String value) {
        if (value == null) {
            return null;
        }

        String stripped = value.strip();
        return stripped.isEmpty() ? null : stripped;
    }
}
