# AUTH-01 Google·네이버·카카오 로그인

2026-12-10에 Spring Boot 4.1.3과 Spring Security 7.1.3을 기준으로 OAuth 로그인을 연결했다. 세 제공사는 `openid`로 ID 토큰을 요청하고 서명과 발급자·대상·nonce를 검증한다. Google·카카오는 ID 토큰의 `sub`로 식별한다. 네이버는 사용자 정보 API의 `response.id`를 `sub`에 매핑하고 ID 토큰의 `sub`와 일치하는지 확인해 기존 식별자를 유지한다. 인가 요청에는 `state`와 S256 PKCE를 적용한다. [Spring Security 7.1 OAuth 로그인](https://docs.spring.io/spring-security/reference/7.1/servlet/oauth2/login/advanced.html) · [Google OIDC](https://developers.google.com/identity/openid-connect/openid-connect) · [네이버 OIDC 웹 연동](https://developers.naver.com/docs/login/web/web.md) · [카카오 로그인과 OIDC](https://developers.kakao.com/docs/ko/kakaologin/rest-api)

## 콘솔 설정

1. 브라우저로 서비스의 HTTPS 주소와 `/healthz`가 열리는지 확인한다. `AUTH_OAUTH_BASE_URL`에는 출처만 넣는다. 로컬에서는 프론트 기준 `http://localhost:5173`을 사용할 수 있으며 `AUTH_COOKIE_SECURE=false`를 로컬 API에서만 설정한다.
2. 각 콘솔에서 앱과 로그인 설정을 준비하고, 아래 콜백 주소를 등록한다. 로컬도 시험할 때는 같은 경로에 로컬 출처를 붙인 콜백도 콘솔에 각각 등록한다.

| 제공사 | 콘솔 설정 | 운영 콜백 | API 환경 변수 |
| --- | --- | --- | --- |
| Google | Google Auth Platform에서 웹 애플리케이션 클라이언트를 만들고, 테스트 중이면 테스트 사용자를 등록한다. | `https://myunbbo.p-e.kr/api/v1/auth/google/callback` | `OIDC_CLIENT_ID`, `OIDC_CLIENT_SECRET` |
| 네이버 | 네이버 로그인 웹 애플리케이션을 등록하고 서비스 URL과 Callback URL을 넣는다. 개발 중에는 테스터 계정을 등록한다. | `https://myunbbo.p-e.kr/api/v1/auth/naver/callback` | `NAVER_OAUTH_CLIENT_ID`, `NAVER_OAUTH_CLIENT_SECRET` |
| 카카오 | 카카오 로그인과 OpenID Connect를 활성화한다. 동의항목에서 닉네임 제공을 설정하고 해당 REST API 키에 리다이렉트 URI를 등록한다. | `https://myunbbo.p-e.kr/api/v1/auth/kakao/callback` | `KAKAO_OAUTH_CLIENT_ID`(REST API 키), `KAKAO_OAUTH_CLIENT_SECRET` |

콘솔 안내는 [Google 웹 클라이언트](https://developers.google.com/identity/protocols/oauth2/web-server) · [네이버 애플리케이션 관리](https://developers.naver.com/docs/common/openapiguide/appconf.md) · [카카오 로그인 설정](https://developers.kakao.com/docs/ko/kakaologin/prerequisite)을 참고한다.

3. 설정 값은 로컬 API 환경 또는 운영 VM의 Git에서 제외된 `.env`에 넣는다. 필요한 제공사의 ID와 비밀키를 한 쌍으로 설정한다. 두 값을 모두 비우면 해당 제공사는 꺼지고, 모든 제공사를 꺼도 이메일 로그인과 API health는 사용할 수 있다.
4. 기존 GCE Compose 파일과 운영 오버라이드를 사용해 API와 프론트를 배포한다. 운영 쿠키는 `Secure`를 사용한다. `GET /api/v1/auth/providers`에 준비된 세 제공사가 나오는지 확인한다.
5. 제공사별 테스트 계정으로 첫 로그인, 로그아웃 후 재로그인, 새로고침, 동의 취소를 확인한다. 첫 로그인과 재로그인에서 같은 서비스 사용자를 사용하고, 이메일 계정에서 자동 병합이 발생하지 않아야 한다.

## 운영에서 발견한 인증 흐름 수정

- 네이버 OIDC 요청에 필수 `openid`를 추가하고 사용자 정보 응답을 Spring OIDC에서 검증할 수 있도록 매핑한다. 네이버의 일반 `access_denied`는 로그인 실패 안내로 표시한다.
- 카카오는 `scope=openid,profile_nickname`으로 닉네임 동의를 요청한다. 마이페이지의 **다른 카카오 계정으로 로그인** 버튼은 재인증부터 시작한다. 새로 확인한 닉네임은 기본 이름이 저장된 계정에 반영한다. 사용자가 변경한 이름은 유지한다. [카카오 추가 동의와 재인증](https://developers.kakao.com/docs/ko/kakaologin/rest-api#request-code-extra)

로컬 MySQL 8.4·RabbitMQ 환경에서 API 테스트 33건을 통과했다. 이 중 `SocialLoginIntegrationTest` 6건에서 세 제공사 로그인과 재로그인, 콜백 오류와 재사용, 외부 이동 경로 차단, 소셜 계정 삭제 전 최근 로그인 확인을 검증했다. Vue 타입 검사·테스트 17건·빌드와 GCE Compose 설정 검사도 통과했다. 실제 제공사 계정의 운영 로그인은 미검증이다.

## 네이버·카카오 계정 확인(C-42)

- 콜백에서 검증한 계정은 기존 `INTERVIEW_OAUTH` 세션에 5분 동안 보관한다. 확인 화면에는 제공사와 제공된 이름 또는 닉네임만 보여 준다. 계정 확인 응답은 `no-store`로 제공하며, 변경 요청에는 기존 CSRF 헤더와 같은 출처 검증을 적용한다. 사용자가 승인한 경우에 가입·세션 발급을 진행한다. 거절하면 후보를 폐기하고 재인증 주소를 반환한다.
- 2026-12-22 공식 REST API 문서 확인 기준으로 네이버 재인증은 OIDC 인가 경로에 `auth_type=reauthenticate`를 보낸다. 카카오는 첫 로그인에 `prompt=select_account`, 다른 계정 요청에는 `prompt=login`을 쓴다. 카카오 문서는 카카오톡 인앱 브라우저에서 `prompt=login`을 지원하지 않는다고 안내한다. [네이버 로그인 가이드 4.2](https://developers.naver.com/docs/login/devguide/devguide.md) · [카카오 로그인 REST API](https://developers.kakao.com/docs/ko/kakaologin/rest-api)
- `SocialLoginIntegrationTest` 12건으로 확인 전 계정·세션 발급 차단, 기존 로그인 보존, 다른 계정 승인, 확인 만료·동시 요청, 구글 콜백을 검증했다. 로컬 모의 브라우저에서 두 제공사의 거절·재인증·승인 동선을 확인했다. 실제 제공사로 재인증하는 운영 동선은 미검증이다.

## 2026-12-23 운영·문서 확인

네이버 사전검수 반려에 따라 #105의 896c62e에서 로그인·회원가입의 공개 네이버 버튼을 숨겼다(C-57). Google·카카오는 공개 진입이 있고 기존 네이버 OAuth 서버 경로는 남아 있다. 운영 저장소 소스와 컨테이너 실행을 확인했다. 제공사 실제 계정의 승인·거절·재인증·다른 계정 로그인 전체 흐름은 추가 검증이 필요하다. [배포 확인 기록](../deploy-gce.md#현재-운영-확인-2026-12-23)
