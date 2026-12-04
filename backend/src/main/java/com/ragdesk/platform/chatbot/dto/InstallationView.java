package com.ragdesk.platform.chatbot.dto;

import java.util.List;

public record InstallationView(
    String publicId,
    String scriptCode,
    List<String> origins) {}
