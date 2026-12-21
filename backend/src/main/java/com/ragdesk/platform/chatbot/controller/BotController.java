package com.ragdesk.platform.chatbot.controller;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.chatbot.dto.*;
import com.ragdesk.platform.chatbot.service.BotManagementService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.global.response.CursorPage;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1")
public class BotController {

    private final AccountService accountService;
    private final BotManagementService botManagementService;

    @GetMapping("/bots")
    public ApiResponse<CursorPage<BotView>> list(@AuthenticationPrincipal LoginUser loginUser){
        Long workspaceId = accountService.requireWorkspace(loginUser);
        return ApiResponse.of(CursorPage.of(botManagementService.list(workspaceId)));
    }

    @GetMapping("/bots/{botId}")
    public ApiResponse<BotView> getBot(@AuthenticationPrincipal LoginUser loginUser, @PathVariable(name = "botId") Long botId){
        Long workspaceId = accountService.requireWorkspace(loginUser);
        return ApiResponse.of(botManagementService.findById(botId, workspaceId));
    }

    @GetMapping("/bots/{botId}/installation")
    public ApiResponse<InstallationView> getInstallation(@AuthenticationPrincipal LoginUser loginUser, @PathVariable(name = "botId") Long botId){
        Long workspaceId = accountService.requireWorkspace(loginUser);
        return ApiResponse.of(botManagementService.getInstallation(botId, workspaceId));
    }

    @GetMapping("/bots/{botId}/origins")
    public ApiResponse<CursorPage<OriginView>> getOrigins(@AuthenticationPrincipal LoginUser loginUser, @PathVariable(name = "botId") Long botId){
        Long workspaceId = accountService.requireWorkspace(loginUser);
        return ApiResponse.of(CursorPage.of(botManagementService.getOrigins(botId, workspaceId)));
    }

    @PostMapping("/bots/{botId}/origins")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<OriginView> saveOrigin(@AuthenticationPrincipal LoginUser loginUser,
                                              @PathVariable(name = "botId") Long botId ,
                                              @Valid @RequestBody OriginRequest request) {
        Long workspaceId = accountService.requireWorkspace(loginUser);
        return ApiResponse.of(botManagementService.addOrigin(botId ,workspaceId, request));
    }

    @DeleteMapping("/bots/{botId}/origins/{originId}")
    public ResponseEntity<Void> deleteOrigin(@AuthenticationPrincipal LoginUser loginUser,
                                             @PathVariable(name = "botId") Long botId ,
                                             @PathVariable(name = "originId") Long originId) {
        Long workspaceId = accountService.requireWorkspace(loginUser);
        botManagementService.deleteOrigin(botId, workspaceId, originId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/bots/{botId}/activation")
    public ApiResponse<BotView> changeActivation(@AuthenticationPrincipal LoginUser loginUser,
                                                 @PathVariable(name = "botId") Long botId ,
                                                 @Valid @RequestBody ActivationRequest request){
        Long workspaceId = accountService.requireWorkspace(loginUser);
        return ApiResponse.of(botManagementService.changeActivation(botId, workspaceId, request));
    }

    @PatchMapping("/bots/{botId}/settings")
    public ApiResponse<BotView> updateSettings(@AuthenticationPrincipal LoginUser loginUser,
                                               @PathVariable(name = "botId") Long botId,
                                               @Valid @RequestBody BotSettingsRequest request){
        Long workspaceId = accountService.requireWorkspace(loginUser);
        return ApiResponse.of(botManagementService.updateSettings(botId, workspaceId, request));
    }
}
