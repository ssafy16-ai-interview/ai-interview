package com.interviewcoach.api.auth;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
interface ConsentMapper {
    record Entry(String purpose, String policyVersion, Boolean accepted, LocalDateTime recordedAt) {}

    @Select("""
        SELECT purpose,policy_version,accepted,recorded_at FROM (
            SELECT purpose,policy_version,accepted,recorded_at,
              ROW_NUMBER() OVER(PARTITION BY purpose ORDER BY recorded_at DESC,id DESC) AS latest
            FROM consent_records WHERE user_id=#{user}
        ) ordered WHERE latest=1
        """)
    List<Entry> latest(String user);

    @Insert("""
        INSERT INTO consent_records(id,user_id,purpose,policy_version,accepted,recorded_at)
        VALUES(#{id},#{user},#{purpose},#{version},#{accepted},UTC_TIMESTAMP(6))
        """)
    void record(@Param("id") String id, @Param("user") String user, @Param("purpose") String purpose,
                @Param("version") String version, @Param("accepted") boolean accepted);
}
