package com.split.identity;

/** Which e-mail an outbox row stands for. The text and the link are built when the mail is sent. */
enum MailOutboxType {
    /** The link that confirms the address. */
    VERIFY_EMAIL,
    /** Sent to the owner of an address when someone tries to register with it. */
    ACCOUNT_EXISTS_NOTICE,
    /** The link that lets the owner choose a new password. */
    RESET_PASSWORD
}
