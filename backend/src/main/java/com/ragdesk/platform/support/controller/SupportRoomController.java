package com.ragdesk.platform.support.controller;

import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.support.dto.SupportRoomResponse;
import com.ragdesk.platform.support.service.SupportRoomService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class SupportRoomController {

    private final SupportRoomService supportRoomService;

    // C. 채팅방 상세 조회
    @GetMapping("/api/v1/support-rooms/{roomId}")
    public ApiResponse<SupportRoomResponse.RoomView> getRoomDetail(
        @PathVariable("roomId") Long roomId, @AuthenticationPrincipal LoginUser loginUser) {
        return ApiResponse.of(supportRoomService.getRoomDetail(roomId, loginUser));
    }

    // TODO - {roomId}/messages 설계

}
