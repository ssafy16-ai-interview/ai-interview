package com.interviewcoach.api.vision;

import com.interviewcoach.api.media.AnalysisVideoSource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.core.io.InputStreamResource;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * vision 전용 내부 API. 응답은 계약(internal.yaml)대로 감싸지 않은 JSON 이고 오류는 {code, message} 다.
 * gateway(Caddy)는 /internal 을 밖으로 넘기지 않고, 여기서는 고정 Bearer 토큰을 상수 시간으로 비교한다.
 * 토큰이 설정되지 않았으면 모두 거절한다(설정 누락이 '인증 없음'이 되지 않게).
 */
@RestController
@RequestMapping("/internal/v1/rounds/{roundId}")
class InternalController {
    private final InternalIntake intake;
    private final byte[] token;
    private final AnalysisVideoSource originals;

    InternalController(InternalIntake intake, AnalysisVideoSource originals, @Value("${INTERNAL_API_TOKEN:}") String token) {
        this.intake = intake;
        this.token = token.getBytes(StandardCharsets.UTF_8);
        this.originals = originals;
    }

    @GetMapping("/originals/{media}")
    ResponseEntity<InputStreamResource> original(@RequestHeader(value = "Authorization", required = false) String auth,
                                                @PathVariable String roundId, @PathVariable String media,
                                                @RequestParam int revision,
                                                @RequestParam(required = false) Integer chunk) {
        authorize(auth);
        if (!Ids.valid(roundId) || !Ids.valid(media) || revision < 1) return ResponseEntity.notFound().build();
        return chunk == null ? originals.read(roundId, media, revision) : originals.staged(roundId, media, revision, chunk);
    }

    @PostMapping("/observations")
    ResponseEntity<InternalIntake.Accepted> observations(@RequestHeader(value = "Authorization", required = false) String auth,
                                                         @PathVariable String roundId, @RequestBody String body) {
        authorize(auth);
        return ResponseEntity.accepted().body(intake.observations(roundId, body));
    }

    @PostMapping("/transcripts")
    ResponseEntity<InternalIntake.Stored> transcripts(@RequestHeader(value = "Authorization", required = false) String auth,
                                                      @PathVariable String roundId, @RequestBody String body) {
        authorize(auth);
        return ResponseEntity.status(201).body(intake.transcript(roundId, body));
    }

    private void authorize(String header) {
        byte[] given = header != null && header.startsWith("Bearer ")
            ? header.substring(7).getBytes(StandardCharsets.UTF_8) : new byte[0];
        if (token.length < 32 || !MessageDigest.isEqual(token, given)) {
            throw new InternalIntake.Rejected(401, "UNAUTHORIZED", "서비스 토큰이 없거나 틀렸다");
        }
    }

    @ExceptionHandler(InternalIntake.Rejected.class)
    ResponseEntity<Map<String, String>> rejected(InternalIntake.Rejected e) {
        return ResponseEntity.status(e.status).body(Map.of("code", e.code, "message", e.getMessage()));
    }
}
