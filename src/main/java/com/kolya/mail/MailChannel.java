package com.kolya.mail;

import java.util.List;

public interface MailChannel {

    List<Msg> fetchUnread();

    void reply(Msg msg, String replyText);
}
