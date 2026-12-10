package com.split.identity;

/** An outbox row a worker has taken (leased). The worker works with this copy, outside any transaction. */
record ClaimedMail(Long id, Long userId, MailOutboxType type) {
}
