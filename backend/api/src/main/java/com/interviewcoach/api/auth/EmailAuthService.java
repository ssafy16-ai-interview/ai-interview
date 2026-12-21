package com.interviewcoach.api.auth;

import com.interviewcoach.api.session.SessionDeletion;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class EmailAuthService {
    private static final Pattern EMAIL = Pattern.compile(
        "[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)+");
    private static final Pattern REFRESH = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String DEFAULT_SOCIAL_NAME = "면접 연습 사용자";
    private final AuthMapper mapper;
    private final PasswordEncoder passwords;
    private final SessionDeletion deletions;
    private final String dummyHash;

    EmailAuthService(AuthMapper mapper, PasswordEncoder passwords, SessionDeletion deletions) {
        this.mapper = mapper;
        this.passwords = passwords;
        this.deletions = deletions;
        this.dummyHash = passwords.encode(randomToken());
    }

    record Grant(String userId, String familyId, String refresh, Instant expires) {}
    record Rotation(Grant grant, boolean reused) {}
    record Signup(String display_name, String email, String password, boolean terms_accepted, boolean privacy_accepted) {}
    record Login(String email, String password) {}
    record ProfileUpdate(String display_name, String current_password, String new_password) {}
    record AccountRemoval(String current_password) {}

    @Transactional
    AuthMapper.Profile signup(Signup input) {
        String email = normalizeEmail(input.email());
        String name = input.display_name() == null ? "" : input.display_name().strip();
        String password = input.password();
        if (email == null || name.isBlank() || name.length() > 100 || !input.terms_accepted() || !input.privacy_accepted()
                || !validPassword(password)) {
            throw new AuthFailure(422, "INVALID_INPUT", "이름, 이메일, 비밀번호와 필수 동의를 확인해 주세요.");
        }
        String id = UUID.randomUUID().toString();
        mapper.insertUser(id, name);
        try {
            mapper.insertCredential(id, email, passwords.encode(password));
        } catch (DuplicateKeyException ex) {
            throw new AuthFailure(409, "EMAIL_ALREADY_REGISTERED", "이미 등록된 이메일이에요.");
        }
        return new AuthMapper.Profile(id, name, "ACTIVE", email);
    }

    @Transactional
    Grant login(Login input, String existingRefresh) {
        String email = normalizeEmail(input.email());
        String password = input.password();
        if (email == null || password == null || password.isEmpty() || password.length() > 128) throw badLogin();
        AuthMapper.Credential row = mapper.credential(email);
        boolean matched = passwords.matches(password, row == null ? dummyHash : row.passwordHash());
        if (!matched || row == null || !"ACTIVE".equals(row.status())) throw badLogin();
        if (mapper.lockAccount(row.userId()) == null || !row.passwordHash().equals(mapper.lockedPassword(row.userId()))) {
            throw badLogin();
        }

        return issueGrant(row.userId(), existingRefresh);
    }

    @Transactional
    Grant socialLogin(String provider, String subject, String name, String existingRefresh) {
        if (subject == null || subject.isBlank() || subject.length() > 255) {
            throw new AuthFailure(400, "AUTH_CALLBACK_INVALID", "소셜 계정을 확인하지 못했어요.");
        }
        String id = mapper.socialUser(provider, subject);
        if (id == null) {
            id = UUID.randomUUID().toString();
            mapper.insertSocialUser(id, name != null ? name : DEFAULT_SOCIAL_NAME);
            mapper.insertSocialIdentity(id, provider, subject);
        } else if (mapper.lockAccount(id) == null) {
            throw new AuthFailure(401, "AUTH_REQUIRED", "이 계정에 로그인할 수 없어요.");
        } else if ("KAKAO".equals(provider) && name != null) {
            mapper.replaceDefaultName(id, name, DEFAULT_SOCIAL_NAME);
        }
        return issueGrant(id, existingRefresh);
    }

    private Grant issueGrant(String user, String existingRefresh) {
        logout(existingRefresh);
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant expires = now.plus(7, ChronoUnit.DAYS);
        String family = UUID.randomUUID().toString();
        String token = randomToken();
        mapper.insertFamily(family, user, utc(now), utc(expires));
        mapper.insertRefresh(UUID.randomUUID().toString(), family, hash(token), utc(now), utc(expires));
        return new Grant(user, family, token, expires);
    }

    @Transactional
    AuthMapper.Profile updateProfile(String id, String family, ProfileUpdate input) {
        String name = input.display_name() == null ? "" : input.display_name().strip();
        String next = input.new_password();
        if (name.isBlank() || name.codePointCount(0, name.length()) > 100 || (next != null && !validPassword(next))) {
            throw new AuthFailure(422, "INVALID_INPUT", "이름과 새 비밀번호 형식을 확인해 주세요.");
        }
        if (mapper.lockAccount(id) == null) throw new AuthFailure(401, "AUTH_REQUIRED", "다시 로그인해 주세요.");
        if (next != null) {
            String current = input.current_password();
            String previous = mapper.lockedPassword(id);
            if (previous == null || current == null || current.length() > 128 || !passwords.matches(current, previous)) {
                throw new AuthFailure(422, "CURRENT_PASSWORD_INVALID", "현재 비밀번호를 확인해 주세요.");
            }
            mapper.changePassword(id, passwords.encode(next));
            mapper.revokeOtherSessions(id, family, utc(Instant.now()));
        }
        mapper.rename(id, name);
        return mapper.profile(id);
    }

    @Transactional
    SessionDeletion.Accepted removeAccount(String user, String family, String key, AccountRemoval input) {
        if (key == null || !key.matches("[A-Za-z0-9._:-]{1,128}")) {
            throw new AuthFailure(422, "INVALID_INPUT", "삭제 요청 키를 확인해 주세요.");
        }
        if (mapper.lockAccount(user) == null) throw new AuthFailure(401, "AUTH_REQUIRED", "다시 로그인해 주세요.");
        String hash = mapper.lockedPassword(user);
        String current = input.current_password();
        if (hash == null) {
            LocalDateTime now = utc(Instant.now());
            if (mapper.recentlyAuthenticated(user, family, now, now.minusMinutes(5)) == 0) {
                throw new AuthFailure(422, "RECENT_LOGIN_REQUIRED", "소셜 계정으로 다시 로그인한 뒤 삭제해 주세요.");
            }
        } else if (current == null || current.length() > 128 || !passwords.matches(current, hash)) {
            throw new AuthFailure(422, "CURRENT_PASSWORD_INVALID", "현재 비밀번호를 확인해 주세요.");
        }
        return deletions.requestAccount(user, key);
    }

    @Transactional
    Rotation rotate(String token) {
        if (!validRefresh(token)) return new Rotation(null, false);
        byte[] tokenHash = hash(token);
        String familyId = mapper.refreshFamily(tokenHash);
        if (familyId == null) return new Rotation(null, false);
        AuthMapper.Family family = mapper.lockFamily(familyId);
        AuthMapper.Refresh row = mapper.lockRefresh(tokenHash);
        LocalDateTime now = utc(Instant.now());
        if (family == null || row == null || family.revokedAt() != null || row.revokedAt() != null
                || !"ACTIVE".equals(family.status()) || !family.expiresAt().isAfter(now) || !row.expiresAt().isAfter(now)) {
            return new Rotation(null, false);
        }
        if (row.consumedAt() != null) {
            mapper.revoke(familyId, now);
            return new Rotation(null, true);
        }
        String successor = UUID.randomUUID().toString();
        String replacement = randomToken();
        mapper.insertRefresh(successor, familyId, hash(replacement), now, family.expiresAt());
        if (mapper.consume(row.id(), successor, now) != 1) throw new IllegalStateException("Refresh rotation failed");
        return new Rotation(new Grant(family.userId(), familyId, replacement, family.expiresAt().toInstant(ZoneOffset.UTC)), false);
    }

    @Transactional
    void logout(String token) {
        if (!validRefresh(token)) return;
        String family = mapper.refreshFamily(hash(token));
        if (family != null && mapper.lockFamily(family) != null) mapper.revoke(family, utc(Instant.now()));
    }

    private static AuthFailure badLogin() {
        return new AuthFailure(401, "INVALID_CREDENTIALS", "이메일과 비밀번호를 확인해 주세요.");
    }

    private static String normalizeEmail(String input) {
        if (input == null) return null;
        String email = input.strip().toLowerCase(Locale.ROOT);
        int separator = email.indexOf('@');
        return email.length() <= 254 && separator > 0 && separator <= 64 && !email.startsWith(".")
            && !email.substring(0, separator).endsWith(".") && !email.contains("..") && EMAIL.matcher(email).matches() ? email : null;
    }

    private static boolean validPassword(String value) {
        return value != null && value.length() >= 8 && value.length() <= 128
            && value.chars().anyMatch(c -> (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z'))
            && value.chars().anyMatch(c -> c >= '0' && c <= '9');
    }

    private static boolean validRefresh(String token) {
        return token != null && REFRESH.matcher(token).matches();
    }

    static String randomToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
