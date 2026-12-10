package com.split.support;

import com.split.mail.MailMessage;
import com.split.mail.MailSendException;
import com.split.mail.MailSender;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Test double for the mail port: remembers what would have been sent and can be told to fail. */
public class RecordingMailSender implements MailSender {

    private final List<MailMessage> sent = new CopyOnWriteArrayList<>();
    private volatile MailSendException failure;

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public void send(MailMessage message) {
        if (failure != null) {
            throw failure;
        }
        sent.add(message);
    }

    public List<MailMessage> sent() {
        return List.copyOf(sent);
    }

    public void failWith(MailSendException exception) {
        this.failure = exception;
    }

    public void reset() {
        sent.clear();
        failure = null;
    }
}
