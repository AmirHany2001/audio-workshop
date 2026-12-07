package com.split.identity;

/** What a successful login produces: the JSON body for the client and the refresh token for the cookie. */
record LoginResult(TokenResponse body, IssuedRefresh refresh) {
}
