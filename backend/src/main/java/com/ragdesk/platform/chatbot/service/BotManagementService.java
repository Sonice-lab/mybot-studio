package com.ragdesk.platform.chatbot.service;

import com.ragdesk.platform.chatbot.dto.*;
import com.ragdesk.platform.chatbot.entity.Bot;
import com.ragdesk.platform.chatbot.entity.BotLifecycle;
import com.ragdesk.platform.chatbot.entity.BotOrigin;
import com.ragdesk.platform.chatbot.entity.BotSetting;
import com.ragdesk.platform.chatbot.repository.BotOriginRepository;
import com.ragdesk.platform.chatbot.repository.BotRepository;
import com.ragdesk.platform.chatbot.repository.BotSettingRepository;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BotManagementService {

    private final BotRepository botRepository;
    private final BotSettingRepository botSettingRepository;
    private final BotOriginRepository botOriginRepository;
    private final OriginNormalizer originNormalizer;
    private final Clock clock;

    public List<BotView> list(Long workspaceId) {
        return botRepository.findMyBotsByLifecycle(workspaceId, BotLifecycle.ISSUED).stream().map(bot -> BotView.from(bot, findSetting(bot))).toList();
    }

    // 활성 설정이 없으면(승인 전) null
    private BotSetting findSetting(Bot bot) {
        if (bot.getActiveSettingId() == null) {
            return null;
        }
        return botSettingRepository.findById(bot.getActiveSettingId()).orElse(null);
    }

    public BotView findById(Long botId, Long workspaceId) {
        Bot bot = botRepository.findByIdAndWorkspaceId(botId, workspaceId).filter(b -> b.getLifecycle() == BotLifecycle.ISSUED).orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        return BotView.from(bot, findSetting(bot));
    }

    public InstallationView getInstallation(Long botId, Long workspaceId) {
        Bot bot = botRepository.findByIdAndWorkspaceId(botId, workspaceId).orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        if (bot.getLifecycle() != BotLifecycle.ISSUED) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        List<String> origins = botOriginRepository.findByBotId(botId).stream().map(BotOrigin::getOrigin).toList();

        String scriptCode = "<script src=\"http://localhost:8080/widget.js\" data-bot-id=\"" + bot.getPublicId() + "\" async></script>";

        return new InstallationView(bot.getPublicId(), scriptCode, origins);
    }

    public List<OriginView> getOrigins(Long botId, Long workspaceId) {
        Bot bot = botRepository.findByIdAndWorkspaceId(botId, workspaceId).orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        return botOriginRepository.findByBotId(bot.getId()).stream().map(origin -> new OriginView(String.valueOf(origin.getId()), origin.getOrigin())).toList();
    }

    @Transactional
    public OriginView addOrigin(Long botId, Long workspaceId, OriginRequest request) {
        Bot bot = botRepository.findByIdAndWorkspaceId(botId, workspaceId).orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        String origin = originNormalizer.normalize(request.origin());
        if (botOriginRepository.existsByBotIdAndOrigin(bot.getId(), origin)) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        BotOrigin botOrigin = botOriginRepository.save(new BotOrigin(bot.getId(), origin, clock.instant()));
        return new OriginView(String.valueOf(botOrigin.getId()), botOrigin.getOrigin());
    }

    @Transactional
    public void deleteOrigin(Long botId, Long workspaceId, Long originId) {
        Bot bot = botRepository.findByIdAndWorkspaceId(botId, workspaceId).orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        BotOrigin origin = botOriginRepository.findById(originId).orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        if (!origin.getBotId().equals(bot.getId())) {
            throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
        }
        botOriginRepository.delete(origin);

    }

    @Transactional
    public BotView changeActivation(Long botId, Long workspaceId, ActivationRequest request) {
        botRepository.findByIdAndWorkspaceId(botId, workspaceId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        // 2. 잠그고 최신 상태로 다시 읽기
        Bot bot = botRepository.findByIdForUpdate(botId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        bot.changeManualEnabled(request.active());
        return BotView.from(bot, findSetting(bot));
    }
}
