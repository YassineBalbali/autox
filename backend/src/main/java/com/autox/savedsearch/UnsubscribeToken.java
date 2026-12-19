package com.autox.savedsearch;

import com.autox.config.AuthProperties;
import com.autox.config.SignedIds;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The token in an e-mail's unsubscribe link: a search's id, signed. It needs no sign-in and nothing
 * stored, and it does not expire, since an old e-mail's link still has to work.
 *
 * <p>The key is derived from the JWT secret under its own label, so a token here can never be taken
 * for anything else. Rotating that secret therefore ends the links in e-mails already sent: anyone
 * clicking one is told so and can pause the search from "Mes recherches".
 */
@Component
public class UnsubscribeToken {

    private final SignedIds ids;

    public UnsubscribeToken(AuthProperties auth) {
        this.ids = new SignedIds(auth, "autox.saved-search.unsubscribe.v1");
    }

    public String sign(UUID savedSearchId) {
        return ids.sign(savedSearchId);
    }

    /** The search this token was signed for, or empty if it was not signed here. */
    public Optional<UUID> verify(String token) {
        return ids.verify(token);
    }
}
