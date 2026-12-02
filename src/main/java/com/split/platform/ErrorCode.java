package com.split.platform;

import org.springframework.http.HttpStatus;

/**
 * A stable error the API can return. Each feature has its own enum that implements this.
 * The code string is a contract with the frontend: never reword it.
 */
public interface ErrorCode {

    /** Stable text such as CLIP_NOT_FOUND. The frontend switches on it. */
    String code();

    HttpStatus status();

    /** Key in messages.properties and messages_ar.properties. */
    String messageKey();
}
