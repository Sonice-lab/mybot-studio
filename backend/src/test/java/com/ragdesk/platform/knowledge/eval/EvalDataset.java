package com.ragdesk.platform.knowledge.eval;

import com.ragdesk.platform.knowledge.pdf.PageText;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// #47 검색 품질 평가 자료 읽기 (AI·DB 없이 파일만 읽음)
// 자료 위치: src/test/resources/eval/ (질문 CSV 2개 + 문서 md 3개)
final class EvalDataset {

    // 위젯 연속 질문(A-C02 등)은 앞 질문 문맥이 있어야 풀리므로 평가에서 뺌
    private static final String FOLLOW_UP_MARK = "[시연-위젯] 연속 질문 2/2";

    // md에서 쪽이 시작되는 표시: <!-- page 3 --> → 3쪽 (PDF 쪽 번호와 같음)
    private static final Pattern PAGE_MARK = Pattern.compile("<!-- page (\\d+) -->");

    private EvalDataset() {
    }

    // 평가 질문 1개
    // expectedPages: 정답이 있는 쪽 번호들 (OUTSIDE는 빈 목록). 이 중 하나라도 상위 3개에 나오면 PASS
    record EvalQuestion(String id, String shop, Kind kind, String question,
                        List<Integer> expectedPages, String note) {
    }

    enum Kind {
        CUSTOMER, // 문서에 답이 있음 → Recall@3로 채점
        OUTSIDE   // 문서에 답이 없음 → 거절(FALLBACK)했는지로 채점
    }

    // eval-questions.csv를 읽어 평가에 쓸 질문만 돌려줌 (연속 질문 2/2는 제외)
    static List<EvalQuestion> questions() {
        return questions("eval-questions.csv");
    }

    // #230 어려운 질문 30개. 기준선 60문항과 점수가 섞이지 않게 파일을 따로 둠
    static List<EvalQuestion> hardQuestions() {
        return questions("eval-questions-hard.csv");
    }

    private static List<EvalQuestion> questions(String fileName) {
        List<String> lines = read(fileName).lines().toList();
        List<EvalQuestion> result = new ArrayList<>();
        for (String line : lines.subList(1, lines.size())) { // 첫 줄은 열 이름
            if (line.isBlank()) {
                continue;
            }
            EvalQuestion question = parseLine(line);
            if (!question.note().contains(FOLLOW_UP_MARK)) {
                result.add(question);
            }
        }
        return result;
    }

    // CSV 한 줄 → 질문. 열: id,shop,kind,question,expected_pages,note
    static EvalQuestion parseLine(String line) {
        List<String> cells = splitCsvLine(line);
        if (cells.size() != 6) {
            throw new IllegalArgumentException("평가 CSV 형식이 다름: " + line);
        }
        return new EvalQuestion(cells.get(0), cells.get(1), Kind.valueOf(cells.get(2)), cells.get(3),
            parsePages(cells.get(4)), cells.get(5));
    }

    // 쉼표로 칸을 나누되, "..."로 감싼 칸 안의 쉼표는 글자로 둠 ("" 는 따옴표 한 글자)
    // shortcut: 한 칸 안의 줄바꿈은 지원하지 않음. 지금 CSV에는 없음
    static List<String> splitCsvLine(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"' && inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                cell.append('"'); // "" → "
                i++;
            } else if (c == '"') {
                inQuotes = !inQuotes; // 따옴표 시작·끝 (글자로는 넣지 않음)
            } else if (c == ',' && !inQuotes) {
                cells.add(cell.toString()); // 칸 하나 끝
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        cells.add(cell.toString()); // 마지막 칸
        return cells;
    }

    // "3;4" → [3, 4], "" → []
    static List<Integer> parsePages(String value) {
        if (value.isBlank()) {
            return List.of();
        }
        return Arrays.stream(value.split(";"))
            .map(String::trim)
            .map(Integer::parseInt)
            .toList();
    }

    // shop 문서(md)를 쪽 단위로 나눔. shop: "A" → shop-a-policy.md
    // #35 PDF 추출 결과와 같은 모양(PageText)으로 돌려줘서 다음 단계에서 Chunker에 그대로 넣음
    static List<PageText> pages(String shop) {
        return splitPages(read("shop-" + shop.toLowerCase() + "-policy.md"));
    }

    // md 제목 표시 "## " (줄 맨 앞의 # 들과 뒤 공백). PDF 글에는 없으므로 지워서 모양을 맞춤
    // 안 지우면 Chunker가 "## 제1조"를 제목으로 못 알아봄 (줄 맨 앞이 "제"·"Q"여야 함)
    private static final Pattern MD_HEADING_MARK = Pattern.compile("(?m)^#+[ \\t]*");

    // <!-- page N --> 표시부터 다음 표시 전까지가 N쪽 본문
    static List<PageText> splitPages(String markdown) {
        markdown = MD_HEADING_MARK.matcher(markdown).replaceAll("");
        Matcher matcher = PAGE_MARK.matcher(markdown);
        List<PageText> pages = new ArrayList<>();
        int pageNo = -1;
        int bodyStart = -1;
        while (matcher.find()) {
            if (pageNo != -1) {
                pages.add(new PageText(pageNo, markdown.substring(bodyStart, matcher.start()).strip(), false));
            }
            pageNo = Integer.parseInt(matcher.group(1));
            bodyStart = matcher.end();
        }
        if (pageNo != -1) {
            pages.add(new PageText(pageNo, markdown.substring(bodyStart).strip(), false)); // 마지막 쪽
        }
        return pages;
    }

    private static String read(String fileName) {
        try (InputStream in = EvalDataset.class.getResourceAsStream("/eval/" + fileName)) {
            if (in == null) {
                throw new IllegalStateException("평가 자료 없음: eval/" + fileName);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
