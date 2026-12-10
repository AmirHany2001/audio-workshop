package com.split.identity;

/** Published inside the transaction that wrote an outbox row. After the commit it wakes the dispatcher. */
record MailQueued() {
}
