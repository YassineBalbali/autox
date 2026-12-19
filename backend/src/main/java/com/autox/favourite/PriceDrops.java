package com.autox.favourite;

import com.autox.config.AuthProperties;
import com.autox.config.SignedIds;
import com.autox.demo.DemoAccounts;
import com.autox.mail.EmailOutbox;
import com.autox.mail.EmailTemplates;
import com.autox.mail.EmailType;
import com.autox.mail.MailProperties;
import com.autox.push.NotificationSettings;
import com.autox.push.PushKind;
import com.autox.push.PushOutbox;
import com.autox.push.PushProperties;
import com.autox.search.ListingLabel;
import com.autox.search.ListingSearchRepository;
import java.text.NumberFormat;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Price drops on favourites (docs/features-plan.md, section 5). A drop counts when the listing's
 * price is at least 2 % and at least 100 (of its currency) below the reference: the price when
 * saved, or the last price already told if lower. So each drop is told once, and a price raised
 * then lowered back tells nothing. Only listings online, for sale (a leasing offer's cash price is
 * not what its buyers watch), in the currency saved, and not the person's own.
 *
 * <p>Each drop becomes a notification on the phone, if the person keeps them on (on by default),
 * and a line in one e-mail, if they asked for it (off by default, D11). The « Prix en baisse » badge
 * is the client's: it compares the saved price with the current one.
 */
@Service
public class PriceDrops {

    /** At most this many notifications per person per run; more drops make one summary instead. */
    static final int PUSHES_PER_RUN = 2;

    /**
     * The favourites whose listing dropped enough, aliased {@code f} and {@code l} (and the listing's
     * make and model, {@code mk} and {@code mo}), ending in its WHERE clause. The reference is the
     * lower of the saved and the last told price; the threshold the larger of 2 % of it, rounded up,
     * and 100 in the currency's major unit.
     */
    private static final String DROPS = """
            favourite f
              JOIN listing l ON l.id = f.listing_id
              JOIN currency c ON c.code = l.price_currency_code
              LEFT JOIN vehicle_make mk ON mk.id = l.make_id
              LEFT JOIN vehicle_model mo ON mo.id = l.model_id
             WHERE %s
               AND l.seller_id <> f.user_id
               AND l.offer_type <> 'LEASING'
               AND f.saved_currency_code = l.price_currency_code
               AND LEAST(f.saved_price_amount, COALESCE(f.alerted_price_amount, f.saved_price_amount)) - l.price_amount
                   >= GREATEST((LEAST(f.saved_price_amount, COALESCE(f.alerted_price_amount, f.saved_price_amount)) * 2 + 99) / 100,
                               100 * (10 ^ c.minor_unit)::bigint)""".formatted(ListingSearchRepository.visible("l"));

    private final NamedParameterJdbcTemplate jdbc;
    private final NotificationSettings settings;
    private final PushOutbox pushes;
    private final PushProperties push;
    private final EmailOutbox emails;
    private final DemoAccounts demo;
    private final SignedIds unsubscribe;
    private final String site;

    public PriceDrops(NamedParameterJdbcTemplate jdbc, NotificationSettings settings, PushOutbox pushes,
                      PushProperties push, EmailOutbox emails, DemoAccounts demo, AuthProperties auth,
                      MailProperties mail) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.pushes = pushes;
        this.push = push;
        this.emails = emails;
        this.demo = demo;
        this.unsubscribe = unsubscriptions(auth);
        this.site = mail.siteUrl();
    }

    /** The signer of the e-mail's unsubscribe link; its label is its own. */
    static SignedIds unsubscriptions(AuthProperties auth) {
        return new SignedIds(auth, "autox.price-drop.unsubscribe.v1");
    }

    record Drop(UUID listingId, String label, long was, long now, String currencyCode) {
    }

    /** The accounts with at least one drop to tell. */
    @Transactional(readOnly = true)
    public List<UUID> accountsWithDrops() {
        return jdbc.queryForList("SELECT DISTINCT f.user_id FROM " + DROPS + " ORDER BY f.user_id",
                new MapSqlParameterSource(), UUID.class);
    }

    /**
     * Tells this account its drops, and records them as told. The account's row is locked, so two
     * runs never tell the same drop twice.
     *
     * @return how many drops were told
     */
    @Transactional
    public int notify(UUID userId) {
        Optional<String> email = jdbc.query("""
                SELECT email, (email_verified_at IS NOT NULL OR NOT email_verification_required) AS verified FROM app_user
                 WHERE id = :user AND deleted_at IS NULL AND status NOT IN ('SUSPENDED', 'DELETED') FOR UPDATE""",
                new MapSqlParameterSource("user", userId),
                (rs, row) -> rs.getBoolean("verified") ? rs.getString("email") : "").stream().findFirst();
        if (email.isEmpty()) {
            return 0;
        }
        List<Drop> drops = jdbc.query("""
                SELECT f.listing_id, l.title, l.version_text, l.price_amount, l.price_currency_code,
                       COALESCE(mk.name, l.make_text) AS make_name, COALESCE(mo.name, l.model_text) AS model_name,
                       LEAST(f.saved_price_amount, COALESCE(f.alerted_price_amount, f.saved_price_amount)) AS reference
                  FROM %s
                   AND f.user_id = :user
                 ORDER BY (LEAST(f.saved_price_amount, COALESCE(f.alerted_price_amount, f.saved_price_amount))
                           - l.price_amount) DESC, f.listing_id""".formatted(DROPS),
                new MapSqlParameterSource("user", userId),
                (rs, row) -> new Drop(rs.getObject("listing_id", UUID.class),
                        ListingLabel.of(rs.getString("make_name"), rs.getString("model_name"),
                                rs.getString("version_text"), rs.getString("title")),
                        rs.getLong("reference"), rs.getLong("price_amount"), rs.getString("price_currency_code")));
        if (drops.isEmpty()) {
            return 0;
        }
        for (Drop drop : drops) {
            jdbc.update("""
                    UPDATE favourite SET alerted_price_amount = :price, alerted_at = now()
                     WHERE user_id = :user AND listing_id = :listing""",
                    new MapSqlParameterSource("user", userId).addValue("listing", drop.listingId())
                            .addValue("price", drop.now()));
        }

        NotificationSettings.Settings chosen = settings.of(userId);
        if (push.enabled() && chosen.priceDropPush()) {
            pushes(userId, drops);
        }
        if (chosen.priceDropEmail() && !email.get().isEmpty() && !demo.isDemoAccount(userId)) {
            List<EmailTemplates.PriceDropItem> items = drops.stream().map(drop -> new EmailTemplates.PriceDropItem(
                    drop.label(), money(drop.was(), drop.currencyCode()), money(drop.now(), drop.currencyCode()),
                    money(drop.was() - drop.now(), drop.currencyCode()), site + "/annonces/" + drop.listingId())).toList();
            emails.enqueue(new EmailOutbox.Draft(email.get(), EmailType.PRICE_DROP_DIGEST,
                    EmailTemplates.priceDropDigest(items, drops.size(), site + "/favoris",
                            site + "/favoris/desabonnement?token=" + unsubscribe.sign(userId))));
        }
        return drops.size();
    }

    /**
     * Turns the e-mail off, from its link: the signed token is the authority.
     *
     * @return false if the token was not signed here
     */
    @Transactional
    public boolean unsubscribe(String token) {
        Optional<UUID> userId = unsubscribe.verify(token);
        userId.ifPresent(settings::stopPriceDropEmail);
        return userId.isPresent();
    }

    private void pushes(UUID userId, List<Drop> drops) {
        if (drops.size() > PUSHES_PER_RUN) {
            pushes.enqueue(new PushOutbox.Draft(userId, PushKind.PRICE_DROP, "price-drops", "Prix en baisse",
                    drops.size() + " de vos favoris ont baissé de prix", Map.of("kind", "PRICE_DROP")));
            return;
        }
        for (Drop drop : drops) {
            String fall = money(drop.was() - drop.now(), drop.currencyCode());
            pushes.enqueue(new PushOutbox.Draft(userId, PushKind.PRICE_DROP, "listing:" + drop.listingId(),
                    "Prix en baisse : " + drop.label(),
                    money(drop.was(), drop.currencyCode()) + " → " + money(drop.now(), drop.currencyCode())
                            + " (−" + fall + ")",
                    Map.of("kind", "PRICE_DROP", "listingId", drop.listingId().toString())));
        }
    }

    static String money(long minorUnits, String currencyCode) {
        Currency currency = Currency.getInstance(currencyCode);
        NumberFormat format = NumberFormat.getCurrencyInstance(Locale.FRANCE);
        format.setCurrency(currency);
        int digits = Math.max(currency.getDefaultFractionDigits(), 0);
        long unit = (long) Math.pow(10, digits);
        format.setMaximumFractionDigits(minorUnits % unit == 0 ? 0 : digits);
        format.setMinimumFractionDigits(format.getMaximumFractionDigits());
        return format.format(minorUnits / (double) unit);
    }
}
