package com.ragdesk.platform.knowledge.chunk;

import com.ragdesk.platform.knowledge.pdf.PageText;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// PDF 페이지별 텍스트 → 검색용 청크 (#43)
@Component
@EnableConfigurationProperties(ChunkProperties.class) // rag.chunk 설정을 ChunkProperties 빈으로 등록
public class Chunker {
    public List<ChunkDraft> split(List<PageText> pages, ChunkProperties config) {
        Joined joined = join(pages);
        if (joined.starts().isEmpty()) {              // 모든 페이지 실패 → 청크없음
            return List.of();
        }
        List<ChunkDraft> chunks = new ArrayList<>();
        String chapter = null;                        // 포스트잇: 지금 어느 장안인지
        for (Section s : sections(joined.text())) {
            String path;
            if (s.heading() == null) {                // 제목 없는 머리글
                path = "";
            } else {
                String name = label(s.heading());
                if (name.matches("제\\d+장")) {        // 장: 포스트잇만 바꾸고넘어감
                    // shortcut: 장 구간은 청크로 안 만듦, 장 아래 바로 본문이있는 PDF면 바꾸기
                    chapter = name;
                    continue;
                }
                path = (chapter == null) ? name : chapter + " > " + name;
            }
            // 4-④: 구간을 size씩 자르고, 다음 조각은 overlap만큼 뒤로 물러서 시작
            int from = s.start();
            while (true) {
                int to = Math.min(from + config.size(), s.end());
                String content = joined.text().substring(from, to).strip();
                if (!content.isEmpty()) {
                    chunks.add(new ChunkDraft(chunks.size(), path,
                        pageAt(joined.starts(), from), pageAt(joined.starts(), to - 1), content));
                }
                if (to == s.end()) {
                    break;
                }
                from = to - config.overlap();
            }
        }
        return chunks;
    }

    private record PageStart(int offset, int pageNo) {
    }            // 쪽 표 한 칸

    private record Joined(String text, List<PageStart> starts) {
    }   // join 결과

    private record Section(int start, int end, String heading) {
    }  // 글자 위치start~end, 그 구간의 제목

    private static final Pattern HEADING =
        // 제N조 뒤에 공백·(·줄 끝이 올 때만 제목 → 본문 줄 맨 앞의 "제3조에 따라"는 제외
        Pattern.compile("^[ \\t]*(제\\s*\\d+\\s*[장조](?=[\\s(]|$)|Q\\d*\\.).*$",
            Pattern.MULTILINE);
    private static final Pattern LABEL = Pattern.compile("제\\s*\\d+\\s*[장조]");

    // 실패 페이지를 빼고 이어 붙이면서, 각 페이지가 몇 번째 글자부터 시작하는지 기록
    private static Joined join(List<PageText> pages) {
        StringBuilder sb = new StringBuilder();
        List<PageStart> starts = new ArrayList<>();
        for (PageText page : pages) {
            if (page.failed()) {
                continue;
            }
            if (!sb.isEmpty()) {
                sb.append('\n');
            }
            starts.add(new PageStart(sb.length(), page.pageNo()));
            sb.append(page.text());
        }
        return new Joined(sb.toString(), starts);
    }

    private static int pageAt(List<PageStart> starts, int pos) {
        int page = 0;
        for (PageStart s : starts) {
            if (s.offset() > pos) {
                break;
            }
            page = s.pageNo();
        }
        return page;
    }

    private static List<Section> sections(String text) {
        List<Section> result = new ArrayList<>();
        Matcher m = HEADING.matcher(text);
        int start = 0;
        String heading = null;
        while (m.find()) {
            if (m.start() > start) {
                result.add(new Section(start, m.start(), heading));
            }
            start = m.start();
            heading = m.group().strip();
        }
        result.add(new Section(start, text.length(), heading));
        return result;
    }

    // 제목 줄 → 꼬리표에 쓸 이름. "제 2 장 총칙" → "제2장", Q는 질문 줄 그대로
    private static String label(String heading) {
        Matcher m = LABEL.matcher(heading);
        return m.lookingAt() ? m.group().replaceAll("\\s", "") : heading;
    }
}
