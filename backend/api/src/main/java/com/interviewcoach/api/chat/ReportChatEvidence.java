package com.interviewcoach.api.chat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class ReportChatEvidence {
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]{2,}");
    private static final Pattern KOREAN_ENDING = Pattern.compile(
        "(?<=[가-힣]{2})(에서는|으로|에서|이랑|하고|에게|이나|처럼|을|를|은|는|이|가|와|과|에|도|만)$");
    private static final Set<String> QUERY_FILLER_WORDS = Set.of(
        "주세요", "해줘", "해주세요", "말해", "설명해", "알려", "알려줘", "알려주세요", "부탁해",
        "어떻게", "무엇", "무엇인가요", "뭐예요", "하나요", "있나요", "있을까요");
    private static final String SEARCH_VERSION = "lexical-v2";
    private final JdbcTemplate db;

    ReportChatEvidence(JdbcTemplate db) {
        this.db = db;
    }

    record Source(String type, String id, String title, String excerpt) {}
    record Answer(String text, String mode, String version, List<Source> sources) {}

    Answer find(String report, String summary, String question) {
        var words = WORD.matcher(question.toLowerCase(Locale.ROOT)).results()
            .map(match -> KOREAN_ENDING.matcher(match.group()).replaceFirst(""))
            .filter(word -> !QUERY_FILLER_WORDS.contains(word))
            .distinct().limit(20).toList();
        var knowledge = db.query("""
            SELECT k.id, k.section_title, k.content
            FROM knowledge_chunks k JOIN knowledge_versions v ON v.id=k.version_id AND v.status='READY'
            JOIN knowledge_documents d ON d.active_version_id=v.id AND d.status='PUBLISHED'
            WHERE v.collection_name='report-chat-seed-v1'
            ORDER BY d.id,k.ordinal_no
            """, (row, n) -> new Source("KNOWLEDGE", row.getString(1), row.getString(2), row.getString(3)));
        var feedback = db.query("""
            SELECT id, observation, suggestion FROM feedback_items WHERE report_id=? ORDER BY priority,id
            """, (row, n) -> new Source("FEEDBACK", row.getString(1), row.getString(2), row.getString(3)), report);
        var context = new ArrayList<>(feedback);
        if (!summary.isBlank()) context.add(new Source("REPORT", report, "보고서 요약", summary));
        var sources = new ArrayList<Source>();
        sources.addAll(relevant(context, words, 1));
        sources.addAll(relevant(knowledge, words, 2));
        if (sources.isEmpty() && !summary.isBlank() && words.stream()
            .anyMatch(word -> List.of("보고서", "요약", "총평").contains(word))) {
            sources.add(context.getLast());
        }
        if (sources.isEmpty()) {
            return new Answer("질문과 관련된 근거를 찾지 못했어요. 보고서의 피드백 항목이나 연습할 주제를 적어 주세요.",
                "NO_EVIDENCE", SEARCH_VERSION, List.of());
        }
        var cited = sources.stream().map(source -> new Source(source.type(), source.id(), source.title(),
            excerpt(source.excerpt(), words))).toList();
        var text = String.join("\n\n", cited.stream().map(source -> source.title() + "\n" + source.excerpt()).toList());
        String mode = cited.stream().anyMatch(source -> source.type().equals("KNOWLEDGE")) ? "GROUNDED" : "REPORT_ONLY";
        return new Answer(text, mode, SEARCH_VERSION, cited);
    }

    private static List<Source> relevant(List<Source> sources, List<String> words, int max) {
        return sources.stream().filter(source -> score(source, words) > 0)
            .sorted(Comparator.<Source>comparingInt(source -> score(source, words)).reversed())
            .limit(max).toList();
    }

    private static int score(Source source, List<String> words) {
        var title = source.title().toLowerCase(Locale.ROOT);
        var passage = source.excerpt().toLowerCase(Locale.ROOT);
        return (int) (3 * words.stream().filter(title::contains).count() + words.stream().filter(passage::contains).count());
    }

    static String excerpt(String passage, List<String> words) {
        var sentences = passage.strip().split("(?<=[.!?。])\\s+");
        String best = sentences[0];
        long bestScore = -1;
        for (String sentence : sentences) {
            var normalized = sentence.toLowerCase(Locale.ROOT);
            long score = words.stream().filter(normalized::contains).count();
            if (score > bestScore) {
                best = sentence;
                bestScore = score;
            }
        }
        return best.substring(0, best.offsetByCodePoints(0, Math.min(240, best.codePointCount(0, best.length()))));
    }
}
