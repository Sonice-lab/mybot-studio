package com.ragdesk.platform.application.service;

import com.ragdesk.platform.application.entity.ProductionJobStatus;

record UploadedPdf(
    Long jobId,
    ProductionJobStatus expectedStatus,
    Long expectedCurrentSubmissionId,
    String objectKey,
    String fileName,
    long sizeBytes,
    int pageCount,
    byte[] sha256
) {}
