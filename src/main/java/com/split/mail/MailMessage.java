package com.split.mail;

/** One plain-text e-mail. The text can contain a one-time link, so toString never prints it. */
public record MailMessage(String to, String subject, String text) {

    @Override
    public String toString() {
        return "MailMessage[to=***, subject=" + subject + ", text=***]";
    }
}
