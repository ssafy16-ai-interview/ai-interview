package com.interviewcoach.api.auth;

import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
interface AuthMapper {
    record Credential(String userId, String status, String passwordHash) {}
    record Profile(String id, String displayName, String status, String email) {}
    record Family(String id, String userId, LocalDateTime expiresAt, LocalDateTime revokedAt, String status) {}
    record Refresh(String id, String familyId, LocalDateTime expiresAt, LocalDateTime consumedAt, LocalDateTime revokedAt) {}

    @Insert("INSERT INTO users (id, provider, provider_subject, display_name) VALUES (#{id}, 'EMAIL', #{id}, #{name})")
    void insertUser(@Param("id") String id, @Param("name") String name);

    @Insert("INSERT INTO users (id, provider, provider_subject, display_name) VALUES (#{id}, 'SOCIAL', #{id}, #{name})")
    void insertSocialUser(@Param("id") String id, @Param("name") String name);

    @Select("SELECT user_id FROM auth_social_identities WHERE provider=#{provider} AND provider_subject=#{subject}")
    String socialUser(@Param("provider") String provider, @Param("subject") String subject);

    @Insert("INSERT INTO auth_social_identities (user_id, provider, provider_subject) VALUES (#{id}, #{provider}, #{subject})")
    void insertSocialIdentity(@Param("id") String id, @Param("provider") String provider,
        @Param("subject") String subject);

    @Select("SELECT provider FROM auth_social_identities WHERE user_id=#{id} ORDER BY provider")
    java.util.List<String> socialProviders(@Param("id") String id);

    @Select("""
        SELECT COUNT(*) FROM auth_token_families f
        WHERE id=#{family} AND user_id=#{user} AND revoked_at IS NULL AND expires_at>#{now}
          AND created_at>=#{since}
        """)
    int recentlyAuthenticated(@Param("user") String user, @Param("family") String family,
        @Param("now") LocalDateTime now, @Param("since") LocalDateTime since);

    @Insert("INSERT INTO auth_email_credentials (user_id, email, password_hash) VALUES (#{id}, #{email}, #{hash})")
    void insertCredential(@Param("id") String id, @Param("email") String email, @Param("hash") String hash);

    @Select("SELECT id FROM users WHERE id=#{user} AND status='ACTIVE' FOR UPDATE")
    String lockAccount(String user);

    @Select("SELECT password_hash FROM auth_email_credentials WHERE user_id=#{user} FOR UPDATE")
    String lockedPassword(String user);

    @Update("UPDATE users SET display_name=#{name} WHERE id=#{user}")
    void rename(@Param("user") String user, @Param("name") String name);

    @Update("UPDATE users SET display_name=#{name} WHERE id=#{user} AND (display_name IS NULL OR display_name=#{fallback})")
    void replaceDefaultName(@Param("user") String user, @Param("name") String name, @Param("fallback") String fallback);

    @Update("UPDATE auth_email_credentials SET password_hash=#{hash} WHERE user_id=#{user}")
    void changePassword(@Param("user") String user, @Param("hash") String hash);

    @Update("""
        UPDATE auth_token_families SET revoked_at=#{now}
        WHERE user_id=#{user} AND id<>#{keep} AND revoked_at IS NULL
        """)
    void revokeOtherSessions(@Param("user") String user, @Param("keep") String keep, @Param("now") LocalDateTime now);

    @Select("""
        SELECT u.id, u.status, e.password_hash FROM auth_email_credentials e
        JOIN users u ON u.id = e.user_id WHERE e.email = #{email}
        """)
    Credential credential(@Param("email") String email);

    @Select("""
        SELECT u.id, u.display_name, u.status, e.email FROM users u
        LEFT JOIN auth_email_credentials e ON u.id = e.user_id WHERE u.id = #{id} AND u.status = 'ACTIVE'
        """)
    Profile profile(@Param("id") String id);

    @Insert("""
        INSERT INTO auth_token_families (id, user_id, created_at, expires_at)
        VALUES (#{id}, #{userId}, #{created}, #{expires})
        """)
    void insertFamily(@Param("id") String id, @Param("userId") String userId,
        @Param("created") LocalDateTime created, @Param("expires") LocalDateTime expires);

    @Insert("""
        INSERT INTO auth_refresh_tokens (id, family_id, token_hash, issued_at, expires_at)
        VALUES (#{id}, #{family}, #{hash}, #{issued}, #{expires})
        """)
    void insertRefresh(@Param("id") String id, @Param("family") String family, @Param("hash") byte[] hash,
        @Param("issued") LocalDateTime issued, @Param("expires") LocalDateTime expires);

    @Select("SELECT family_id FROM auth_refresh_tokens WHERE token_hash = #{hash}")
    String refreshFamily(@Param("hash") byte[] hash);

    @Select("""
        SELECT f.id, f.user_id, f.expires_at, f.revoked_at, u.status FROM auth_token_families f
        JOIN users u ON u.id = f.user_id WHERE f.id = #{id} FOR UPDATE
        """)
    Family lockFamily(@Param("id") String id);

    @Select("""
        SELECT id, family_id, expires_at, consumed_at, revoked_at FROM auth_refresh_tokens
        WHERE token_hash = #{hash} FOR UPDATE
        """)
    Refresh lockRefresh(@Param("hash") byte[] hash);

    @Update("""
        UPDATE auth_refresh_tokens SET consumed_at = #{now}, replaced_by_id = #{successor}
        WHERE id = #{id} AND consumed_at IS NULL
        """)
    int consume(@Param("id") String id, @Param("successor") String successor, @Param("now") LocalDateTime now);

    @Update("UPDATE auth_token_families SET revoked_at = #{now} WHERE id = #{id} AND revoked_at IS NULL")
    void revoke(@Param("id") String id, @Param("now") LocalDateTime now);

    @Select("""
        SELECT COUNT(*) FROM auth_token_families f JOIN users u ON u.id = f.user_id
        WHERE f.id = #{id} AND f.user_id = #{userId} AND f.revoked_at IS NULL
            AND f.expires_at > #{now} AND u.status = 'ACTIVE'
        """)
    int activeFamily(@Param("id") String id, @Param("userId") String userId, @Param("now") LocalDateTime now);
}
