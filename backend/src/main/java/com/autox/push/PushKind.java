package com.autox.push;

/** What a notification is about, and so which Android channel shows it. */
public enum PushKind {

    /** A new message in a conversation; tapping opens it. Channel « Messages ». */
    MESSAGE("messages"),

    /** A favourite's price went down; tapping opens the listing. Channel « Baisses de prix ». */
    PRICE_DROP("price-drops");

    private final String channel;

    PushKind(String channel) {
        this.channel = channel;
    }

    /** The Android notification channel's id, as the app creates it. */
    public String channel() {
        return channel;
    }
}
