package com.interviewcoach.api.vision;

import com.interviewcoach.api.ApiResponses;
import com.interviewcoach.api.auth.ConsentVersions;
import com.interviewcoach.api.media.AnalysisVideoSource;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

/**
 * 촬영 중인 라운드에 vision {@code /ws/video} 입장권을 발급한다.
 * 형식은 vision/app/service/ticket.py 와 같다: base64url(JSON) + "." + base64url(HMAC-SHA256(JSON 부분)).
 * 브라우저가 주소가 아니라 첫 메시지로 보내므로 접근 로그에 남지 않는다.
 * <p>
 * 계정의 외부 전사 처리(EXTERNAL_STT) 동의가 지금 정책 버전이면 {@code external_stt: true} 를 싣는다. vision 은 이 값과
 * 자기 기능 플래그(STT_GEMINI_FIX)가 모두 켜졌을 때만 답변 음성을 외부 AI 로 보내 전사 글을 고친다. 동의는 발급 시점 값이다.
 */
@RestController
@RequestMapping("/api/v1/rounds")
class VisionTickets {
    static final long TTL_SECONDS = 600;

    record Ticket(String ticket, String stream_id, int input_revision, Instant expires_at, String ws_path) {}

    private final VisionMapper store;
    private final JsonMapper json;
    private final byte[] secret;
    private final AnalysisVideoSource originals;

    VisionTickets(VisionMapper store, JsonMapper json, AnalysisVideoSource originals,
                  @Value("${VISION_TICKET_SECRET:}") String secret) {
        this.store = store;
        this.json = json;
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.originals = originals;
    }

    @PostMapping("/{id}/vision-ticket")
    ResponseEntity<?> issue(@AuthenticationPrincipal Jwt jwt, @PathVariable String id,
                            @RequestParam(name = "media_id", required = false) String media,
                            @RequestParam(name = "upload_bytes", required = false) Long uploadBytes,
                            @RequestParam(name = "chunk_bytes", required = false) Integer chunkBytes) {
        if (secret.length == 0) {
            return error(503, "VISION_UNAVAILABLE", "실시간 분석을 지금 사용할 수 없어요.");
        }
        var round = Ids.valid(id) ? store.ownedRound(id, jwt.getSubject()) : null;
        if (round == null) return error(404, "NOT_FOUND", "면접 질문을 찾을 수 없어요.");
        if (media == null && !"RECORDING".equals(round.status())) {
            return error(409, "INVALID_STATE", "촬영 중일 때만 연결할 수 있어요.");
        }
        boolean progressive = uploadBytes != null && chunkBytes != null;
        if ((uploadBytes != null || chunkBytes != null) && (!progressive || media == null)) {
            return error(422, "INVALID_UPLOAD_PLAN", "MP4 업로드 계획을 확인해 주세요.");
        }
        if (media != null && (!Ids.valid(media) || !(progressive
            ? originals.canPreload(id, media, round.revision(), uploadBytes, chunkBytes)
            : originals.available(id, media, round.revision())))) {
            return error(404, "NOT_FOUND", "분석할 MP4 영상을 찾을 수 없어요.");
        }
        String stream = media == null ? UUID.randomUUID().toString()
            : UUID.nameUUIDFromBytes(("mp4:" + id + ":" + media + ":" + round.revision())
                .getBytes(StandardCharsets.UTF_8)).toString();
        long exp = Instant.now().getEpochSecond() + TTL_SECONDS;
        var claims = json.createObjectNode()
            .put("exp", exp).put("input_revision", round.revision()).put("round_id", id).put("stream_id", stream);
        if (media != null) claims.put("media_id", media);
        if (progressive) claims.put("upload_bytes", uploadBytes).put("chunk_bytes", chunkBytes);
        if (Boolean.TRUE.equals(store.externalSttAccepted(jwt.getSubject(), ConsentVersions.EXTERNAL_STT))) {
            claims.put("external_stt", true);
        }
        return ApiResponses.success(200, new Ticket(sign(json.writeValueAsBytes(claims)), stream, round.revision(),
            Instant.ofEpochSecond(exp), "/ws/video"));
    }

    String sign(byte[] claims) {
        var b64 = Base64.getUrlEncoder().withoutPadding();
        String body = b64.encodeToString(claims);
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return body + "." + b64.encodeToString(mac.doFinal(body.getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }

    private static ResponseEntity<ApiResponses.Failure> error(int status, String code, String message) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
            .body(ApiResponses.failure(status, code, message));
    }
}
