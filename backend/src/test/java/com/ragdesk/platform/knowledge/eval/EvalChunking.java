package com.ragdesk.platform.knowledge.eval;

import com.ragdesk.platform.knowledge.chunk.ChunkDraft;
import com.ragdesk.platform.knowledge.chunk.ChunkProperties;
import com.ragdesk.platform.knowledge.chunk.Chunker;
import com.ragdesk.platform.knowledge.pdf.PageText;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;

// #47 청크 자르는 방식 3가지 비교용 (PRD 445줄: 문단 / 조항 / 조항+제목 경로)
// 운영 Chunker는 고치지 않고, 그 결과를 방식에 맞게 바꿔서 씀
// 세 방식 모두 headingPath를 ""로 둠 → 임베딩 입력(ChunkEmbeddingService.inputOf)이 content만 쓰게 되어
// dense·sparse가 같은 글을 보고 비교됨 (sparse FULLTEXT는 content만 보기 때문)
final class EvalChunking {

    enum Mode {
        PARAGRAPH,        // 문단: 빈 줄로 나눈 문단을 조항 청크 평균 글자 수까지 묶음 (조항 구분 무시)
        ARTICLE,          // 조항: 운영 Chunker 그대로, 제목 경로는 안 씀
        ARTICLE_HEADING   // 조항+제목 경로: 운영 Chunker 결과 본문 앞에 제목 경로를 붙임
    }

    private EvalChunking() {
    }

    static List<ChunkDraft> chunks(Mode mode, List<PageText> pages, Chunker chunker, ChunkProperties config) {
        return switch (mode) {
            case PARAGRAPH -> paragraphs(pages, articleAverageLength(pages, chunker, config), config);
            case ARTICLE -> chunker.split(pages, config).stream()
                .map(c -> new ChunkDraft(c.ordinal(), "", c.pageStart(), c.pageEnd(), c.content()))
                .toList();
            case ARTICLE_HEADING -> chunker.split(pages, config).stream()
                .map(c -> new ChunkDraft(c.ordinal(), "", c.pageStart(), c.pageEnd(), withHeading(c)))
                .toList();
        };
    }

    // 제목 경로가 있으면 "제2장 > 제10조\n본문" 모양으로
    private static String withHeading(ChunkDraft chunk) {
        return chunk.headingPath().isBlank() ? chunk.content() : chunk.headingPath() + "\n" + chunk.content();
    }

    // 같은 문서를 조항 방식으로 잘랐을 때 청크 평균 글자 수 (반올림)
    // 문단 묶음을 이 크기에 맞춰야 "청크가 커서 상위 3개에 많이 들어가는" 이득 없이 공정하게 비교됨
    static int articleAverageLength(List<PageText> pages, Chunker chunker, ChunkProperties config) {
        return (int) Math.round(chunks(Mode.ARTICLE, pages, chunker, config).stream()
            .mapToInt(c -> c.content().length())
            .average()
            .orElse(config.size()));
    }

    // 쪽마다 빈 줄로 문단을 나눈 뒤, 앞에서부터 target 글자를 넘지 않게 묶음
    // - 문단 하나가 target보다 길면 그 문단만 한 청크 (묶지 않음)
    // - 문단 하나가 size(800)보다 길면 운영 Chunker처럼 size씩, overlap만큼 겹쳐 자름
    // 묶음이 여러 쪽에 걸치면 pageStart~pageEnd로 남김 (판정에 쪽 번호가 필요)
    private static List<ChunkDraft> paragraphs(List<PageText> pages, int target, ChunkProperties config) {
        List<ChunkDraft> chunks = new ArrayList<>();
        StringBuilder content = new StringBuilder();
        int pageStart = 0;
        int pageEnd = 0;
        for (PageText page : pages) {
            for (String paragraph : page.text().split("\\R\\s*\\R")) { // 빈 줄(공백만 있는 줄 포함) 기준
                paragraph = paragraph.strip();
                if (paragraph.isEmpty()) {
                    continue;
                }
                // 지금 묶음에 붙이면 target을 넘으면 → 묶음을 청크로 내보내고 새 묶음 시작
                if (!content.isEmpty() && content.length() + 2 + paragraph.length() > target) {
                    chunks.add(new ChunkDraft(chunks.size(), "", pageStart, pageEnd, content.toString()));
                    content.setLength(0);
                }
                // 800자보다 긴 문단: 묶지 않고 바로 잘라 내보냄 (한 문단은 한 쪽 안에 있음)
                if (paragraph.length() > config.size()) {
                    for (String piece : cut(paragraph, config)) {
                        chunks.add(new ChunkDraft(chunks.size(), "", page.pageNo(), page.pageNo(), piece));
                    }
                    continue;
                }
                if (content.isEmpty()) {
                    pageStart = page.pageNo();
                } else {
                    content.append("\n\n");
                }
                content.append(paragraph);
                pageEnd = page.pageNo();
            }
        }
        if (!content.isEmpty()) {
            chunks.add(new ChunkDraft(chunks.size(), "", pageStart, pageEnd, content.toString())); // 마지막 묶음
        }
        return chunks;
    }

    // size씩 자르고 다음 조각은 overlap만큼 뒤로 물러서 시작 (운영 Chunker와 같은 규칙)
    static List<String> cut(String text, ChunkProperties config) {
        List<String> pieces = new ArrayList<>();
        int from = 0;
        while (true) {
            int to = Math.min(from + config.size(), text.length());
            pieces.add(text.substring(from, to));
            if (to == text.length()) {
                return pieces;
            }
            from = to - config.overlap();
        }
    }

    // application.yml의 rag.chunk(size·overlap)를 Spring 없이 읽음 → 운영과 같은 값으로 자름
    // DB 단계(Spring 테스트)에서는 ChunkProperties 빈을 주입받아 씀
    static ChunkProperties defaultProperties() {
        try {
            var sources = new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"));
            return new Binder(ConfigurationPropertySources.from(sources))
                .bind("rag.chunk", ChunkProperties.class)
                .get();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
