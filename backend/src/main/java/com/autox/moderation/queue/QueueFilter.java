package com.autox.moderation.queue;

import com.autox.user.UserRole;

/**
 * The queue's filters, each optional.
 *
 * @param source     where a row comes from
 * @param reason     a report reason (a listing's or a message's), as its code
 * @param personRole the seller's, author's or appellant's role
 */
public record QueueFilter(QueueItem.Source source, String reason, UserRole personRole) {

    public static final QueueFilter NONE = new QueueFilter(null, null, null);
}
