package com.interviewcoach.worker.preparation;

import com.interviewcoach.worker.feedback.PromptGuard;
import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Question;
import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Raw;
import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Result;
import com.interviewcoach.worker.preparation.QuestionPlan.Type;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 모델이 준 공고 분석을 코드가 거른다(AGENTS.md 2절: LLM 출력은 서버가 검증한다).
 * <ul>
 *   <li>직무·요건·근거 문장은 공고 글에 실제로 있어야 한다(공백·기호를 뺀 글자로 비교). 직무 질문은 공고가 있으면
 *       요건·근거 문장이 반드시 있어야 하고, 다른 유형은 근거가 없어도 되지만 적었다면 공고에 있어야 한다.</li>
 *   <li>질문은 존댓말로 끝나고, 공고·이력서·회사 이름·직무에 없는 숫자나 연락처·주소를 넣지 않는다.</li>
 *   <li>이력서가 없으면 지원자 경험을 아는 것처럼 묻는 질문("~하셨다고 했는데")을 버린다. 이력서가 있어도
 *       그런 질문은 이력서에 실제로 있는 문장을 근거로 들어야 남긴다.</li>
 *   <li>채용 공정성: 출신지·가족·혼인·출산·나이·외모·종교·정치 성향·재산·성별·병력을 묻는 질문을 버린다
 *       (채용절차법 제4조의3, 고용정책기본법 제7조).</li>
 *   <li>공고에 없는 회사 사실(매출·연혁·순위 등)을 회사·압박 질문에 넣거나, 모욕·인신공격 말을 쓴 질문을 버린다.</li>
 *   <li>유형마다 정한 개수(quota)까지만 남기고, 화면에는 실제 면접 순서(자기소개 → 회사 → 직무 → 인성 → 압박)로 준다.</li>
 * </ul>
 * 이미지에서 옮긴 posting_text 자체가 이미지와 같은지는 코드가 확인할 수 없다. 화면이 옮긴 글을 보여 주고
 * 사용자가 고칠 수 있게 한다.
 */
final class PostingAnalysisValidator {
    static final int TEXT_LIMIT = 16_000;
    static final int ROLE_LIMIT = 80;
    static final int COMPANY_LIMIT = 50;
    static final int MAX_ROLES = 5;
    static final int MAX_REQUIREMENTS = 8;
    static final int REQUIREMENT_LIMIT = 300;
    static final int QUESTION_LIMIT = 200;
    static final int EVIDENCE_LIMIT = 300;

    /** "~주세요.", "~습니까?", "~나요?", "~까요?", "~십시오." 처럼 끝나야 한다. */
    private static final Pattern POLITE_END = Pattern.compile("(요|까|오|니다)[.?!]?$");
    /** 지원자 경험을 이미 아는 것처럼 묻는 말. "경험이 있다면"처럼 조건으로 묻는 말은 잡지 않는다. */
    private static final Pattern PRESUPPOSES = Pattern.compile(
        "셨(는데|다고|던|을\\s*때|던데|다면서)|(이력서|자기소개서|자소서|경력\\s*기술서|포트폴리오)(에|에서|를|의|상)"
            + "|(말씀|언급|기재|작성)하신|적으신|쓰신|적어\\s*주신"
            // "~해결했다고 하는데", "~경험이 있다고 했는데"처럼 지원자의 경험을 들은 사실로 단정하는 말.
            // "~한 경험이 있다면"처럼 조건으로 묻는 것은 전제가 아니다.
            + "|[다라]고\\s*(하는데|했는데|하던데|들었|알고\\s*있|봤는데|나와\\s*있)");
    private static final Pattern CONTACT = Pattern.compile(
        "(?i)https?://|www\\.|[\\p{L}\\p{N}._%+-]+@[\\p{L}\\p{N}.-]+\\.[\\p{L}]{2,}|\\d{2,4}-\\d{3,4}-\\d{4}");
    private static final Pattern DIGITS = Pattern.compile("\\d+");
    /** "1분 자기소개", "3가지 강점"처럼 질문의 형식을 정하는 작은 수는 사실 주장이 아니므로 숫자 검사에서 뺀다. */
    private static final Pattern FORMAT_NUMBER = Pattern.compile("(?<!\\d)(10|[1-9])\\s*(분|초|가지|개|문장|단계|마디)(?!월|기|년)");
    private static final Pattern BULLET = Pattern.compile("^(?:[-*•·▪◦■□◎○●※]|\\d+[.)])\\s*");
    /**
     * 채용에서 묻지 않는 사생활·차별 사유. 채용절차법 제4조의3(용모·키·체중, 출신지역·혼인여부·재산, 가족의
     * 학력·직업·재산)과 고용정책기본법 제7조(성별, 신앙, 연령, 신체조건, 출신지역, 혼인·임신, 병력 등)를 따른다.
     * "서비스 장애"처럼 직무 말과 겹치는 낱말(장애)은 넣지 않았다.
     */
    private static final Pattern FORBIDDEN_TOPIC = Pattern.compile(
        "출신\\s*(지역|지|도|학교)|고향|어디\\s*출신|본적|결혼|혼인|미혼|기혼|배우자|남자\\s*친구|여자\\s*친구|애인|연애"
            + "|출산|임신|자녀|아이를?\\s*(낳|가질|가지)|육아\\s*계획|나이|연세|연령|몇\\s*살|생년|외모|용모|키(가|는)\\s*몇|체중|몸무게"
            + "|종교|신앙|교회|성당|사찰|정치|지지\\s*(하는\\s*)?정당|투표|선거|부모|아버지|어머니|형제|자매|가족|집안|재산"
            + "|성별|여자(라서|이니까|로서)|남자(라서|이니까|로서)|병력|지병|건강\\s*상태");
    /**
     * 회사에 대한 사실 주장에 쓰이는 말. 회사·압박 질문에 이 말이 있는데 공고·회사 이름에 없으면 모델이 지어낸
     * 사실로 보고 버린다. 직무·인성 질문은 "출시 경험"처럼 일반 낱말로 쓰는 일이 많아 보지 않는다.
     */
    private static final Pattern COMPANY_FACT = Pattern.compile(
        "매출|영업\\s*이익|순이익|시가\\s*총액|점유율|상장|설립|창립|창업|연혁|본사|지사|계열사|자회사|인수\\s*합병|합병"
            + "|투자\\s*유치|시리즈\\s*[a-zA-Z]|임직원|직원\\s*수|1위|최초|선두|업계\\s*최고|대표\\s*(제품|서비스)|주력\\s*(제품|사업|서비스)|수상");
    /** 압박 질문도 인격을 깎는 말은 쓰지 않는다. */
    private static final Pattern HOSTILE = Pattern.compile(
        "멍청|바보|한심|무능|쓸모\\s*없|형편\\s*없|수준\\s*(이\\s*)?(낮|이하)|주제에|창피|부끄럽지|뻔뻔|게을러|머리가\\s*나쁘|거짓말");

    private PostingAnalysisValidator() {
    }

    /** 예전 요청(직무 질문 3개) 그대로. */
    static Result validate(Raw raw, String requestedRole, String postingInput, String resume, boolean hasImages,
                           String model, String promptVersion) {
        return validate(raw, requestedRole, "", postingInput, resume, hasImages, QuestionPlan.LEGACY, model,
            promptVersion);
    }

    static Result validate(Raw raw, String requestedRole, String company, String postingInput, String resume,
                           boolean hasImages, QuestionPlan plan, String model, String promptVersion) {
        return select(screen(raw, requestedRole, company, postingInput, resume, hasImages, plan, model, promptVersion),
            plan, null);
    }

    /** 코드 검사만 한다(개수는 맞추지 않는다). 검토 단계가 이 후보를 받는다. */
    static Screened screen(Raw raw, String requestedRole, String company, String postingInput, String resume,
                           boolean hasImages, QuestionPlan plan, String model, String promptVersion) {
        if (raw == null) return new Screened(Result.failed("EMPTY_RESPONSE"), List.of());
        String transcribed = hasImages ? clean(raw.posting_text()) : "";
        if (hasImages && transcribed.isEmpty()) return new Screened(Result.failed("EMPTY_POSTING"), List.of());
        if (transcribed.length() > TEXT_LIMIT) transcribed = transcribed.substring(0, TEXT_LIMIT);
        String posting = normalize(Objects.requireNonNullElse(postingInput, "") + "\n" + transcribed);
        String requested = Objects.requireNonNullElse(requestedRole, "").strip();
        String companyName = Objects.requireNonNullElse(company, "").strip();
        if (posting.isEmpty() && requested.isEmpty() && companyName.isEmpty()) {
            return new Screened(Result.failed("EMPTY_POSTING"), List.of());
        }
        String resumeText = Objects.requireNonNullElse(resume, "").strip();
        String resumeNormalized = normalize(resumeText);

        Set<String> roles = new LinkedHashSet<>();
        for (String role : nonNull(raw.roles())) {
            String value = bulletless(role);
            if (!value.isEmpty() && value.length() <= ROLE_LIMIT && contains(posting, value, 2)) roles.add(value);
            if (roles.size() == MAX_ROLES) break;
        }
        String role;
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

        Context context = new Context(posting, normalize(companyName), posting + resumeNormalized
            + normalize(companyName) + normalize(role), resumeText, resumeNormalized);
        List<Question> candidates = new ArrayList<>();
        Map<String, Integer> reasons = new TreeMap<>();
        Set<String> asked = new LinkedHashSet<>();
        int droppedQuestions = 0;
        for (Question q : nonNull(raw.questions())) {
            Type type = typeOf(q, plan);
            Check check = type == null ? new Check(null, "type") : check(q, type, context);
            String reason = check.reason();
            if (reason == null && !asked.add(normalize(check.question().question()))) reason = "duplicate";
            if (reason != null) {
                droppedQuestions++;
                reasons.merge(reason, 1, Integer::sum);
                continue;
            }
            candidates.add(check.question());
        }
        return new Screened(new Result("OK", null, transcribed, List.copyOf(roles), role, requirements, List.of(),
            droppedRequirements, droppedQuestions, model, promptVersion, Map.copyOf(reasons)), candidates);
    }

    /**
     * 코드 검사를 통과한 후보와 나머지 결과. 아직 개수를 맞추지 않았다({@link #select}).
     * failure 가 있으면 그 결과(FAILED)를 그대로 돌려준다.
     */
    record Screened(Result base, List<Question> candidates) {
        boolean failed() {
            return !"OK".equals(base.status());
        }
    }

    /**
     * 유형별 개수를 맞춰 고른다. ranking 이 있으면(LLM 검토) 점수가 높은 것부터, 없으면 모델이 준 순서대로.
     * <ol>
     * <li>검토를 통과한 후보로 유형별 몫을 채운다.</li>
     * <li>몫이 모자란 유형은 검토가 뺐지만 코드 검사는 통과한 같은 유형 후보로 채운다. 겹침(distinct)으로 빠진 후보는
     *     그 유형이 하나도 없을 때만 쓴다(유형이 통째로 사라지지 않게, 그러면서 중복은 되도록 피한다).</li>
     * <li>그래도 요청 수보다 적으면 남은 후보(다른 유형 포함, 검토 통과 → 검토가 뺀 것 순)로 채운다.</li>
     * </ol>
     * 검토가 무례(respectful)로 뺀 후보는 다시 채우기에 쓰지 않는다. 유형이 비거나 개수가 모자라도 그대로 둔다.
     * 끝내 모자라면 그대로 두고, 화면이 요청 수와 비교해 「N개 중 M개」로 알린다.
     */
    static Result select(Screened screened, QuestionPlan plan, QuestionReview.Ranking ranking) {
        if (screened.failed()) return screened.base();
        Result base = screened.base();
        List<Question> all = screened.candidates();
        List<Integer> passed = new ArrayList<>();
        List<Integer> rejected = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            if (ranking == null || !ranking.rejected(i)) passed.add(i);
            else if (!"respectful".equals(ranking.rejectReason(i))) rejected.add(i);
        }
        if (ranking != null) {
            Comparator<Integer> byScore = (a, b) -> Integer.compare(ranking.score(b), ranking.score(a));
            passed.sort(byScore);
            // 겹침으로 빠진 후보는 맨 뒤
            rejected.sort(Comparator.comparing((Integer i) -> overlap(ranking, i)).thenComparing(byScore));
        }
        Map<Type, List<Integer>> byType = new EnumMap<>(Type.class);
        Set<Integer> used = new HashSet<>();
        // 1. 검토 통과 후보로 유형별 몫
        for (int i : passed) {
            Type type = Type.of(all.get(i).type());
            if (have(byType, type) < plan.quota(type)) take(byType, used, type, i);
        }
        // 2. 모자란 유형은 검토가 뺀 같은 유형 후보로
        for (int i : rejected) {
            Type type = Type.of(all.get(i).type());
            if (have(byType, type) < plan.quota(type) && (!overlap(ranking, i) || have(byType, type) == 0)) {
                take(byType, used, type, i);
            }
        }
        // 3. 요청 수까지 남은 후보로(검토 통과 → 검토가 뺀 것, 겹침은 빼고)
        for (List<Integer> pool : List.of(passed, rejected)) {
            for (int i : pool) {
                if (used.size() >= plan.count()) break;
                if (!used.contains(i) && !overlap(ranking, i)) take(byType, used, Type.of(all.get(i).type()), i);
            }
        }
        Map<String, Integer> reasons = new TreeMap<>(base.drop_reasons());
        int dropped = base.dropped_questions();
        for (int i = 0; i < all.size(); i++) {
            if (used.contains(i)) continue;
            dropped++;
            boolean byReview = ranking != null && ranking.rejected(i);
            reasons.merge(byReview ? "review_" + ranking.rejectReason(i) : "over_quota", 1, Integer::sum);
        }
        List<Question> questions = new ArrayList<>();
        byType.values().forEach(list -> list.forEach(i -> questions.add(all.get(i))));
        return new Result("OK", null, base.posting_text(), base.roles(), base.role(), base.requirements(), questions,
            base.dropped_requirements(), dropped, base.model(), base.prompt_version(), Map.copyOf(reasons));
    }

    private static int have(Map<Type, List<Integer>> byType, Type type) {
        return byType.getOrDefault(type, List.of()).size();
    }

    private static void take(Map<Type, List<Integer>> byType, Set<Integer> used, Type type, int i) {
        byType.computeIfAbsent(type, ignored -> new ArrayList<>()).add(i);
        used.add(i);
    }

    /** 검토가 다른 후보와 겹친다고 뺀 후보. */
    private static boolean overlap(QuestionReview.Ranking ranking, int i) {
        return ranking != null && ranking.rejected(i) && "distinct".equals(ranking.rejectReason(i));
    }

    /** 고른 유형이 하나뿐이면 유형 꼬리표가 없어도 그 유형으로 본다(v1 프롬프트 출력). 고르지 않은 유형은 null. */
    private static Type typeOf(Question q, QuestionPlan plan) {
        Type type = q == null ? null : Type.of(q.type());
        if (type == null && q != null && (q.type() == null || q.type().isBlank()) && plan.quotas().size() == 1) {
            type = plan.quotas().keySet().iterator().next();
        }
        return type != null && plan.quota(type) > 0 ? type : null;
    }

    /** 예전 검사(직무 질문). 통과하면 다듬은 질문, 아니면 null. */
    static Question question(Question q, String posting, String corpus, String resume, String resumeNormalized) {
        return check(q, Type.JOB, new Context(posting, "", corpus, resume, resumeNormalized)).question();
    }

    record Context(String posting, String company, String corpus, String resume, String resumeNormalized) {
    }

    /** question 이 null 이면 reason 이 버린 이유다. */
    record Check(Question question, String reason) {
        static Check drop(String reason) {
            return new Check(null, reason);
        }
    }

    static Check check(Question q, Type type, Context c) {
        if (q == null) return Check.drop("format");
        String text = clean(q.question()).replaceAll("\\s+", " ");
        String requirement = bulletless(q.requirement());
        String evidence = bulletless(q.evidence());
        String resumeEvidence = bulletless(q.resume_evidence());
        if (text.isEmpty() || text.codePointCount(0, text.length()) > QUESTION_LIMIT) return Check.drop("format");
        if (!POLITE_END.matcher(text.replaceAll("[\"'”’)\\s]+$", "")).find()) return Check.drop("informal");
        if (CONTACT.matcher(text).find()) return Check.drop("contact");
        if (PromptGuard.suspicious(text) || PromptGuard.suspicious(evidence)) return Check.drop("injection");
        if (FORBIDDEN_TOPIC.matcher(text).find()) return Check.drop("forbidden_topic");
        if (HOSTILE.matcher(text).find()) return Check.drop("hostile");
        // 공고·이력서에 없는 숫자(경력 연수, 인원, 성과 수치)를 질문이 만들어 내지 않았는지 본다
        Matcher digits = DIGITS.matcher(FORMAT_NUMBER.matcher(text).replaceAll(" "));
        while (digits.find()) {
            if (!c.corpus().contains(digits.group())) return Check.drop("number");
        }
        Matcher facts = COMPANY_FACT.matcher(type == Type.COMPANY || type == Type.PRESSURE ? text : "");
        while (facts.find()) {
            String word = normalize(facts.group());
            if (!c.posting().contains(word) && !c.company().contains(word)) return Check.drop("company_fact");
        }
        boolean needsEvidence = type == Type.JOB && !c.posting().isEmpty();
        // 근거 문장이 공고에 있으면, 요건 칸이 비었거나 공고와 다르게 적혔어도 근거 문장을 요건으로 쓴다
        if (!evidence.isEmpty() && evidence.length() <= EVIDENCE_LIMIT && contains(c.posting(), evidence, 6)
            && (requirement.isEmpty() || !contains(c.posting(), requirement, 4))) {
            requirement = evidence.length() <= REQUIREMENT_LIMIT ? evidence : "";
        }
        if (needsEvidence || !requirement.isEmpty()) {
            if (requirement.isEmpty() || requirement.length() > REQUIREMENT_LIMIT
                || !contains(c.posting(), requirement, 4)) return Check.drop("requirement");
        }
        if (needsEvidence || !evidence.isEmpty()) {
            if (evidence.isEmpty() || evidence.length() > EVIDENCE_LIMIT
                || !contains(c.posting(), evidence, 6)) return Check.drop("evidence");
        }
        boolean resumeBacked = !c.resume().isEmpty() && !resumeEvidence.isEmpty()
            && resumeEvidence.length() <= EVIDENCE_LIMIT && contains(c.resumeNormalized(), resumeEvidence, 6);
        if (PRESUPPOSES.matcher(text).find() && !resumeBacked) return Check.drop("presupposition");
        return new Check(new Question(text, requirement, evidence, resumeBacked ? resumeEvidence : "", type.code), null);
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
