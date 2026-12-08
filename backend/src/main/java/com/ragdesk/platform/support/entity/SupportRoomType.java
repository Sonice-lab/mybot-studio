package com.ragdesk.platform.support.entity;

public enum SupportRoomType {
    GENERAL("일반 문의"),
    PRODUCTION("제작 상담");

    private final String displayName;

    private SupportRoomType(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
