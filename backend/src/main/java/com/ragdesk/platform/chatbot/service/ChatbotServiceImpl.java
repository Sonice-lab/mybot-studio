package com.ragdesk.platform.chatbot.service;

import com.ragdesk.platform.chatbot.ChatbotErrorCode;
import com.ragdesk.platform.chatbot.dto.QuestionSnapshot;
import com.ragdesk.platform.chatbot.dto.WidgetBotView;
import com.ragdesk.platform.chatbot.entity.Bot;
import com.ragdesk.platform.chatbot.entity.BotLifecycle;
import com.ragdesk.platform.chatbot.entity.BotOrigin;
import com.ragdesk.platform.chatbot.entity.BotSetting;
import com.ragdesk.platform.chatbot.repository.BotOriginRepository;
import com.ragdesk.platform.chatbot.repository.BotRepository;
import com.ragdesk.platform.chatbot.repository.BotSettingRepository;
import com.ragdesk.platform.chatbot.widget.WidgetErrorCode;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional
public class ChatbotServiceImpl implements ChatbotService {

    private final BotRepository botRepository;
    private final BotOriginRepository botOriginRepository;
    private final BotSettingRepository botSettingRepository;
    private final Clock clock;

    @Override
    public Long createCandidateBot(Long workspaceId) {
        String publicId = UUID.randomUUID().toString();
        Bot bot = Bot.createCandidate(workspaceId, publicId, clock.instant());
        return botRepository.save(bot).getId();
    }

    @Override
    public void activateVersion(Long botId, Long versionId, Long settingId) {
        Bot bot = botRepository.findByIdForUpdate(botId).orElseThrow(() ->
            new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        bot.activate(versionId, settingId);
    }

    @Override
    public void setRefundBlock(Long botId, boolean on) {
        Bot bot = botRepository.findByIdForUpdate(botId).orElseThrow(() ->
            new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        bot.changeRefundBlock(on);
    }

    @Override
    public void revoke(Long botId) {
        Bot bot = botRepository.findByIdForUpdate(botId).orElseThrow(() ->
            new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        bot.revoke();
    }

    @Override
    public Long findWorkspaceId(Long botId) {
        return botRepository.findWorkspaceIdById(botId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    @Override
    public void deactivateAllForWithdrawal(Long workspaceId) {
        // 여러 챗봇을 항상 같은 순서(ID 오름차순)로 잠가야 다른 트랜잭션과 서로 기다리는 교착이 안 생김
        List<Long> botIds = botRepository.findIdsByWorkspaceId(workspaceId).stream().sorted().toList();
        for (Long botId : botIds) {
            Bot bot = botRepository.findByIdForUpdate(botId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
            if (bot.getLifecycle() == BotLifecycle.REVOKED || bot.getLifecycle() == BotLifecycle.WITHDRAWN) {
                continue;
            }
            bot.withdraw();
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    @Override
    public void lockBot(Long botId) {
        botRepository.findByIdForUpdate(botId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    @Override
    public QuestionSnapshot snapshotForQuestion(Long botId) {
        // lockBot이 같은 트랜잭션에서 잠그며 읽은 행이라 다시 잠그지 않음
        Bot bot = botRepository.findById(botId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        if (!bot.isServiceAvailable() || bot.getActiveVersionId() == null || bot.getActiveSettingId() == null) {
            throw new BusinessException(WidgetErrorCode.BOT_UNAVAILABLE);
        }
        BotSetting setting = botSettingRepository.findById(bot.getActiveSettingId()).orElseThrow();
        return new QuestionSnapshot(bot.getActiveVersionId(), setting.getId(), setting.getContactText(), setting.getContactUrl());
    }

    @Transactional(readOnly = true)
    @Override
    public void requireOwnedBot(Long botId, Long workspaceId) {
        botRepository.findByIdAndWorkspaceId(botId, workspaceId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    // #39에서 결제 정렬과 페이지 제한을 적용하기 전에 사용할 소유 범위를 읽는다.
    @Transactional(readOnly = true)
    @Override
    public List<Long> findOwnedBotIds(Long workspaceId) {
        return botRepository.findIdsByWorkspaceId(workspaceId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    @Override
    public void lockChargeableBot(Long botId, Long workspaceId) {
        Bot bot = botRepository.findByIdForUpdate(botId)
            .filter(candidate -> workspaceId.equals(candidate.getWorkspaceId()))
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        if (bot.getLifecycle() != BotLifecycle.ISSUED) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        if (bot.isRefundBlock()) {
            throw new BusinessException(ChatbotErrorCode.REFUND_BLOCKED);
        }
    }

    @Transactional(readOnly = true)
    @Override
    public WidgetBotView findWidgetBot(String publicId) {
        Bot bot = botRepository.findByPublicId(publicId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        List<BotOrigin> botOrigin = botOriginRepository.findByBotId(bot.getId());
        BotSetting botSetting = bot.getActiveSettingId() == null ? null : botSettingRepository.findById(bot.getActiveSettingId()).orElse(null);
        return WidgetBotView.from(bot, botOrigin, botSetting);
    }
}
