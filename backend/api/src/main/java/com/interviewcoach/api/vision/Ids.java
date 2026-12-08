package com.interviewcoach.api.vision;

import java.util.UUID;

final class Ids {
    private Ids() {
    }

    /** 소문자 표준 표기 UUID 만 받는다(DB 의 CHAR(36) ascii_bin 과 그대로 비교되게). */
    static boolean valid(String id) {
        if (id == null || id.length() != 36) return false;
        try {
            return UUID.fromString(id).toString().equals(id);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
