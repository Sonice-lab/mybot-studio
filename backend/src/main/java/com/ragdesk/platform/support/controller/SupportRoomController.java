package com.ragdesk.platform.support.controller;

import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.support.dto.SupportRoomResponse;
import com.ragdesk.platform.support.entity.SupportRoomStatus;
import com.ragdesk.platform.support.entity.SupportRoomType;
import com.ragdesk.platform.support.service.SupportRoomService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class SupportRoomController {

    private final SupportRoomService supportRoomService;

    // B. 채팅방 상세 조회
    @GetMapping("/api/v1/support-rooms/{roomId}")
    public ApiResponse<SupportRoomResponse.RoomView> getRoomDetail(
        @PathVariable("roomId") Long roomId, @AuthenticationPrincipal LoginUser loginUser) {
        return ApiResponse.of(supportRoomService.getRoomDetail(roomId, loginUser));
    }

    // C. 채팅방 메시지 조회
    @GetMapping("/api/v1/support-rooms/{roomId}/messages")
    public ApiResponse<SupportRoomResponse.MessageListDto> getRoomMessages(
        @PathVariable("roomId") Long roomId, @RequestParam("afterSeq") long afterSeq,
        @RequestParam(value = "limit", defaultValue = "50") int limit, @AuthenticationPrincipal LoginUser loginUser
    ) {
        return ApiResponse.of(supportRoomService.getRoomMessage(roomId, loginUser, afterSeq, limit));
    }

    // E. 채팅방 목록 조회
    @GetMapping("/api/v1/support-rooms")
    public ApiResponse<SupportRoomResponse.RoomListDto> getRoomList(
        @RequestParam(value = "type", required = false) SupportRoomType type,
        @RequestParam(value = "status", required = false) SupportRoomStatus status,
        @RequestParam(value = "cursor", required = false) String cursor,
        @RequestParam(value = "limit", required = false) Integer limit,
        @AuthenticationPrincipal LoginUser loginUser
    ) {
        return ApiResponse.of(
            supportRoomService.getRoomList(loginUser, type, status, cursor, limit)
        );
    }

}
