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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Clock;
import java.util.List;
import java.util.stream.Stream;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BotManagementService {

    private final BotRepository botRepository;
    private final BotSettingRepository botSettingRepository;
    private final BotOriginRepository botOriginRepository;
    private final OriginNormalizer originNormalizer;
    private final Clock clock;

    // 대표 색상: 위젯(WidgetFrame)이 받아들이는 #RRGGBB와 같은 형식
    private static final Pattern HEX_COLOR = Pattern.compile("^#[0-9a-fA-F]{6}$");

    // 고객 사이트가 loader.js를 받아 갈 서버 주소, 끝에 / 없이 (로컬 http://localhost:8080, 운영 WIDGET_BASE_URL)
    @Value("${app.widget.base-url}")
    private String installBaseUrl;

    // 운영 중인 챗봇 먼저, 그 뒤에 환불로 종료된 챗봇 (#359). 종료된 챗봇은 목록에만 나오고 상세·설치는 그대로 막힘
    public List<BotView> list(Long workspaceId) {
        return Stream.concat(
            botRepository.findMyBotsByLifecycle(workspaceId, BotLifecycle.ISSUED).stream(),
            botRepository.findMyEndedBots(workspaceId).stream()
        ).map(bot -> BotView.from(bot, findSetting(bot))).toList();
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

        // loader.js(API-06-11)가 읽는 모양 그대로: {서버 주소}/widget/loader.js + data-public-id
        String scriptCode = "<script src=\"" + installBaseUrl + "/widget/loader.js\" data-public-id=\"" + bot.getPublicId() + "\" async></script>";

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
        // 잠금 조회를 이 메서드의 첫 조회로 → 최신 값을 읽음
        Bot bot = botRepository.findByIdForUpdate(botId)
            .filter(b -> b.getWorkspaceId().equals(workspaceId))   // 남의 챗봇이면 404
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        bot.changeManualEnabled(request.active());
        return BotView.from(bot, findSetting(bot));
    }

    // 표시 설정 수정 (API-06-08, #83). 설정은 불변이라 새 revision을 만들어 활성 설정으로 교체한다.
    // 진행 중인 질문은 시작 때 고정한 설정 번호로 끝까지 처리되고, 다음 질문부터 새 설정이 적용된다.
    @Transactional
    public BotView updateSettings(Long botId, Long workspaceId, BotSettingsRequest request) {
        // 같은 챗봇의 동시 수정이 같은 revision 번호를 만들지 않도록 챗봇 행을 먼저 잠근다
        Bot bot = botRepository.findByIdForUpdate(botId)
            .filter(b -> b.getWorkspaceId().equals(workspaceId))   // 남의 챗봇이면 404
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        if (bot.getLifecycle() != BotLifecycle.ISSUED || bot.getActiveSettingId() == null) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        if (request.siteName() == null && request.contactText() == null && request.contactUrl() == null
            && request.botName() == null && request.color() == null && request.welcome() == null) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);   // 바꿀 항목이 하나도 없음
        }

        BotSetting current = botSettingRepository.findById(bot.getActiveSettingId())
            .orElseThrow(() -> new BusinessException(CommonErrorCode.INVALID_STATE));

        String siteName = required(request.siteName(), current.getSiteName());
        String botName = required(request.botName(), current.getBotName());
        String welcome = required(request.welcome(), current.getWelcome());
        String color = required(request.color(), current.getColor());
        if (!HEX_COLOR.matcher(color).matches()) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
        String contactText = optional(request.contactText(), current.getContactText());
        String contactUrl = optional(request.contactUrl(), current.getContactUrl());
        // 공식 문의처는 텍스트·URL 중 하나 이상 필요, URL은 절대 http/https 주소만
        if (contactText == null && contactUrl == null) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
        if (contactUrl != null && !isAbsoluteHttpUrl(contactUrl)) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        boolean unchanged = siteName.equals(current.getSiteName()) && botName.equals(current.getBotName())
            && welcome.equals(current.getWelcome()) && color.equals(current.getColor())
            && java.util.Objects.equals(contactText, current.getContactText())
            && java.util.Objects.equals(contactUrl, current.getContactUrl());
        if (unchanged) {
            return BotView.from(bot, current);   // 같은 값이면 새 revision을 만들지 않음
        }

        BotSetting next = botSettingRepository.save(current.nextRevision(
            botName, siteName, contactText, contactUrl, welcome, color,
            botSettingRepository.findMaxRevision(bot.getId()) + 1, clock.instant()));
        bot.changeActiveSetting(next.getId());
        return BotView.from(bot, next);
    }

    // 필수 항목: 안 보냈으면(null) 그대로, 보냈는데 공백뿐이면 400
    private static String required(String requested, String current) {
        if (requested == null) {
            return current;
        }
        if (!StringUtils.hasText(requested)) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
        return requested.trim();
    }

    // 문의처: 안 보냈으면(null) 그대로, 빈 문자열이면 지우기
    private static String optional(String requested, String current) {
        if (requested == null) {
            return current;
        }
        return StringUtils.hasText(requested) ? requested.trim() : null;
    }

    private static boolean isAbsoluteHttpUrl(String value) {
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                && StringUtils.hasText(uri.getHost());
        } catch (java.net.URISyntaxException e) {
            return false;
        }
    }
}
