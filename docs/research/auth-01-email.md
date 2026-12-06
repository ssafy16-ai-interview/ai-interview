# AUTH-01 이메일 인증

2026-12-06에 Spring Boot 4.1.3, Spring Security 7.1.3 및 잠금 파일의 Nimbus JOSE JWT 10.9.1에 맞춰 적용했다.

- [Spring Boot Build Systems](https://docs.spring.io/spring-boot/4.0/reference/using/build-systems.html), [Spring Security JWT](https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html), [NimbusJwtEncoder](https://docs.spring.io/spring-security/reference/api/java/org/springframework/security/oauth2/jwt/NimbusJwtEncoder.html): Spring Boot Resource Server Starter, Nimbus 인코더·디코더와 `HS256`을 사용한다. 검증 시 사용자와 토큰 family 상태도 확인한다.
- [Spring Security CSRF](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html): `CookieCsrfTokenRepository`를 적용하고 API가 반환한 값을 `X-CSRF-Token` 헤더로 전달한다. 이메일 인증 POST에서 같은 출처의 `Origin`을 확인한다.
- [Spring Security PBKDF2](https://docs.spring.io/spring-security/reference/api/java/org/springframework/security/crypto/password/Pbkdf2PasswordEncoder.html): `defaultsForSpringSecurity_v5_8()`을 사용한다. 비밀번호와 refresh 토큰은 해시로 저장한다.

가입 성공은 `201`과 사용자 정보, 로그인·갱신 성공은 `200`과 JWT 응답을 반환한다. `GET /me` 요청은 `Authorization: Bearer`를 사용한다. 메일 소유 확인과 정식 약관의 버전별 수집은 후속이다. 공개 환경의 가입·로그인 요청 제한도 후속이다.
