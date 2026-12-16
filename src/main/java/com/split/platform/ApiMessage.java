package com.split.platform;

/** A success answer that carries a message for the user, in the language of the request: {code, message}. */
public record ApiMessage(String code, String message) {
}
