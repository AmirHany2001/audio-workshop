package com.split.identity;

/** What the pending-signup cookie carries: who Google said this is. Nothing else is trusted from the browser. */
record GoogleSignup(String googleSub, String email) {

    @Override
    public String toString() {
        return "GoogleSignup[googleSub=***, email=***]";
    }
}
