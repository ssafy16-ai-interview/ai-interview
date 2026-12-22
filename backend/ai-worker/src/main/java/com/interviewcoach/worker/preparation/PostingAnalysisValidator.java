package com.interviewcoach.worker.preparation;

import com.interviewcoach.worker.feedback.PromptGuard;
import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Question;
import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Raw;
import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Result;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 모델이 준 공고 분석을 코드가 거른다(AGENTS.md 2절: LLM 출력은 서버가 검증한다).
 * <ul>
 *   <li>직무·요건·근거 문장은 공고 글에 실제로 있어야 한다(공백·기호를 뺀 글자로 비교).</li>
 *   <li>질문은 존댓말로 끝나고, 공고·이력서에 없는 숫자나 연락처·주소를 넣지 않는다.</li>
 *   <li>이력서가 없으면 지원자 경험을 아는 것처럼 묻는 질문("~하셨다고 했는데")을 버린다. 이력서가 있어도
 *       그런 질문은 이력서에 실제로 있는 문장을 근거로 들어야 남긴다.</li>
 * </ul>
 * 이미지에서 옮긴 posting_text 자체가 이미지와 같은지는 코드가 확인할 수 없다. 화면이 옮긴 글을 보여 주고
 * 사용자가 고칠 수 있게 한다.
 */
final class PostingAnalysisValidator {
    static final int TEXT_LIMIT = 16_000;
    static final int ROLE_LIMIT = 80;
    static final int MAX_ROLES = 5;
    static final int MAX_REQUIREMENTS = 8;
    static final int REQUIREMENT_LIMIT = 300;
    static final int QUESTIONS = 3;
    static final int QUESTION_LIMIT = 200;
    static final int EVIDENCE_LIMIT = 300;

    /** "~주세요.", "~습니까?", "~나요?", "~까요?", "~십시오." 처럼 끝나야 한다. */
    private static final Pattern POLITE_END = Pattern.compile("(요|까|오|니다)[.?!]?$");
    /** 지원자 경험을 이미 아는 것처럼 묻는 말. "경험이 있다면"처럼 조건으로 묻는 말은 잡지 않는다. */
    private static final Pattern PRESUPPOSES = Pattern.compile(
        "셨(는데|다고|던|을\\s*때|던데|다면서)|(이력서|자기소개서|자소서|경력\\s*기술서|포트폴리오)(에|에서|를|의|상)"
            + "|(말씀|언급|기재|작성)하신|적으신|쓰신|적어\\s*주신");
    private static final Pattern CONTACT = Pattern.compile(
        "(?i)https?://|www\\.|[\\p{L}\\p{N}._%+-]+@[\\p{L}\\p{N}.-]+\\.[\\p{L}]{2,}|\\d{2,4}-\\d{3,4}-\\d{4}");
    private static final Pattern DIGITS = Pattern.compile("\\d+");
    private static final Pattern BULLET = Pattern.compile("^(?:[-*•·▪◦■□◎○●※]|\\d+[.)])\\s*");

    private PostingAnalysisValidator() {
    }

    static Result validate(Raw raw, String requestedRole, String postingInput, String resume, boolean hasImages,
                           String model, String promptVersion) {
        if (raw == null) return Result.failed("EMPTY_RESPONSE");
        String transcribed = hasImages ? clean(raw.posting_text()) : "";
        if (hasImages && transcribed.isEmpty()) return Result.failed("EMPTY_POSTING");
        if (transcribed.length() > TEXT_LIMIT) transcribed = transcribed.substring(0, TEXT_LIMIT);
        String posting = normalize(Objects.requireNonNullElse(postingInput, "") + "\n" + transcribed);
        if (posting.isEmpty()) return Result.failed("EMPTY_POSTING");
        String resumeText = Objects.requireNonNullElse(resume, "").strip();
        String resumeNormalized = normalize(resumeText);

        Set<String> roles = new LinkedHashSet<>();
        for (String role : nonNull(raw.roles())) {
            String value = bulletless(role);
            if (!value.isEmpty() && value.length() <= ROLE_LIMIT && contains(posting, value, 2)) roles.add(value);
            if (roles.size() == MAX_ROLES) break;
        }
        String role;
        String requested = Objects.requireNonNullElse(requestedRole, "").strip();
        if (!requested.isEmpty()) {
            role = requested.length() <= ROLE_LIMIT ? requested : requested.substring(0, ROLE_LIMIT);
        } else {
            String suggested = bulletless(raw.role());
            role = !suggested.isEmpty() && suggested.length() <= ROLE_LIMIT && contains(posting, suggested, 2)
                ? suggested : roles.stream().findFirst().orElse("");
        }

        List<String> requirements = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        int droppedRequirements = 0;
        for (String line : nonNull(raw.requirements())) {
            String value = bulletless(line);
            if (value.isEmpty() || value.length() > REQUIREMENT_LIMIT || !contains(posting, value, 4)
                || requirements.size() == MAX_REQUIREMENTS) {
                droppedRequirements++;
                continue;
            }
            if (seen.add(normalize(value))) requirements.add(value);
        }

        String corpus = posting + resumeNormalized;
        List<Question> questions = new ArrayList<>();
        Set<String> asked = new LinkedHashSet<>();
        int droppedQuestions = 0;
        for (Question q : nonNull(raw.questions())) {
            Question checked = question(q, posting, corpus, resumeText, resumeNormalized);
            if (checked == null || questions.size() == QUESTIONS || !asked.add(normalize(checked.question()))) {
                droppedQuestions++;
                continue;
            }
            questions.add(checked);
        }
        return new Result("OK", null, transcribed, List.copyOf(roles), role, requirements, questions,
            droppedRequirements, droppedQuestions, model, promptVersion);
    }

    /** 통과하면 다듬은 질문, 아니면 null. */
    static Question question(Question q, String posting, String corpus, String resume, String resumeNormalized) {
        if (q == null) return null;
        String text = clean(q.question()).replaceAll("\\s+", " ");
        String requirement = bulletless(q.requirement());
        String evidence = bulletless(q.evidence());
        String resumeEvidence = bulletless(q.resume_evidence());
        if (text.isEmpty() || text.codePointCount(0, text.length()) > QUESTION_LIMIT) return null;
        if (!POLITE_END.matcher(text.replaceAll("[\"'”’)\\s]+$", "")).find()) return null;
        if (CONTACT.matcher(text).find() || PromptGuard.suspicious(text) || PromptGuard.suspicious(evidence)) return null;
        // 공고·이력서에 없는 숫자(경력 연수, 인원, 성과 수치)를 질문이 만들어 내지 않았는지 본다
        Matcher digits = DIGITS.matcher(text);
        while (digits.find()) {
            if (!corpus.contains(digits.group())) return null;
        }
        if (requirement.isEmpty() || requirement.length() > REQUIREMENT_LIMIT || !contains(posting, requirement, 4)) return null;
        if (evidence.isEmpty() || evidence.length() > EVIDENCE_LIMIT || !contains(posting, evidence, 6)) return null;
        boolean resumeBacked = !resume.isEmpty() && !resumeEvidence.isEmpty()
            && resumeEvidence.length() <= EVIDENCE_LIMIT && contains(resumeNormalized, resumeEvidence, 6);
        if (PRESUPPOSES.matcher(text).find() && !resumeBacked) return null;
        return new Question(text, requirement, evidence, resumeBacked ? resumeEvidence : "");
    }

    /** 공백·기호를 빼고 소문자로 만든 글자. 줄바꿈·글머리표·띄어쓰기가 달라도 같은 문장으로 본다. */
    static String normalize(String text) {
        if (text == null) return "";
        String nfkc = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        StringBuilder out = new StringBuilder(nfkc.length());
        nfkc.codePoints().filter(Character::isLetterOrDigit).forEach(out::appendCodePoint);
        return out.toString();
    }

    private static boolean contains(String normalizedHaystack, String needle, int minLength) {
        String n = normalize(needle);
        return n.length() >= minLength && normalizedHaystack.contains(n);
    }

    private static String bulletless(String text) {
        return BULLET.matcher(clean(text)).replaceFirst("").replaceAll("\\s+", " ").strip();
    }

    private static String clean(String text) {
        return text == null ? "" : text.replace("\u0000", "").strip();
    }

    private static <T> List<T> nonNull(List<T> list) {
        return list == null ? List.of() : list.stream().filter(Objects::nonNull).toList();
    }
}
