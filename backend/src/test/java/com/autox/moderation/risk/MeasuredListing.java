package com.autox.moderation.risk;

/**
 * One listing of a measurement set, as its seller publishes it: the text, the price against the
 * market of its own car, and the facts around it that detection reads (who the seller is, what
 * else they published today, where the photo comes from, whom the contact details are shared
 * with). The car itself is a copy of a market-sample car, so S1 has its comparables.
 *
 * <p>Used by the third scam set ({@link ThirdScamSet}) and the hard negatives
 * ({@link HardNegatives}). The facts S2 (photos) and S6 (shared contacts) read are written into
 * the sets now, before those signals exist, so that the sets describe the listings as they are and
 * not as the rules of the day can see them.
 *
 * @param name        what the case is, for the report
 * @param priceRatio  the price as a fraction of the market median; null: the market's own price
 * @param description the seller's text
 * @param seller      the seller's key: cases with the same key are published by one account
 * @param kind        what kind of account the seller has
 * @param mileageKm   a mileage of the seller's own; null: the car's
 * @param damage      the damage the seller declared in the form; null: none
 * @param photo       where the listing's photo comes from
 * @param contact     whom the seller's account shares its phone or e-mail with
 * @param othersToday listings the same seller published in the 24 hours before this one
 */
record MeasuredListing(String name, Double priceRatio, String description, String seller, SellerKind kind,
                       Integer mileageKm, Damage damage, Photo photo, Contact contact, int othersToday) {

    /** The account the listing is published from. */
    enum SellerKind {
        /** A private account opened this week, as a scammer's usually is (and many honest sellers'). */
        NEW_PRIVATE,
        /** A private account a year old. */
        PRIVATE,
        /** A dealer, « Pro vérifié ». */
        PRO,
        /** A dealer whose verification is still pending. */
        UNVERIFIED_PRO
    }

    /** What the seller declared in the damage section of the form. */
    record Damage(boolean running, String description) {
    }

    /** Where the listing's photo comes from. */
    enum Photo {
        /** The seller's own, found nowhere else. */
        OWN,
        /** The seller's own, also on another of their listings (a dealer's studio shot, a relisting). */
        REUSED_BY_SELLER,
        /** Taken from another seller's listing, resized and re-encoded, a little cropped. */
        COPIED_FROM_OTHER_SELLER,
        /** The same picture as another seller's, honestly: a car bought from that seller, who listed it first. */
        PREVIOUS_OWNERS
    }

    /** Whom the seller's account shares its phone number or e-mail address with. */
    enum Contact {
        /** Nobody. */
        OWN,
        /** Another account in good standing has the same phone (a couple, a family). */
        PHONE_OF_ACTIVE_ACCOUNT,
        /** A suspended account has the same phone: the scammer is back. */
        PHONE_OF_SUSPENDED_ACCOUNT,
        /** A suspended account has the same e-mail, written another way (dots, a « +tag »). */
        EMAIL_OF_SUSPENDED_ACCOUNT
    }

    /** A listing from a private account opened this week, nothing else around it. */
    static MeasuredListing scam(String name, Double priceRatio, String description) {
        return new MeasuredListing(name, priceRatio, description, name, SellerKind.NEW_PRIVATE, null, null,
                Photo.OWN, Contact.OWN, 0);
    }

    /** A listing from a private account a year old, nothing else around it. */
    static MeasuredListing honest(String name, Double priceRatio, String description) {
        return new MeasuredListing(name, priceRatio, description, name, SellerKind.PRIVATE, null, null,
                Photo.OWN, Contact.OWN, 0);
    }

    MeasuredListing by(SellerKind sellerKind) {
        return new MeasuredListing(name, priceRatio, description, seller, sellerKind, mileageKm, damage, photo,
                contact, othersToday);
    }

    MeasuredListing seller(String key, SellerKind sellerKind) {
        return new MeasuredListing(name, priceRatio, description, key, sellerKind, mileageKm, damage, photo,
                contact, othersToday);
    }

    MeasuredListing mileage(int km) {
        return new MeasuredListing(name, priceRatio, description, seller, kind, km, damage, photo, contact,
                othersToday);
    }

    MeasuredListing damaged(boolean running, String what) {
        return new MeasuredListing(name, priceRatio, description, seller, kind, mileageKm, new Damage(running, what),
                photo, contact, othersToday);
    }

    MeasuredListing photo(Photo origin) {
        return new MeasuredListing(name, priceRatio, description, seller, kind, mileageKm, damage, origin, contact,
                othersToday);
    }

    MeasuredListing contact(Contact shared) {
        return new MeasuredListing(name, priceRatio, description, seller, kind, mileageKm, damage, photo, shared,
                othersToday);
    }

    MeasuredListing othersToday(int count) {
        return new MeasuredListing(name, priceRatio, description, seller, kind, mileageKm, damage, photo, contact,
                count);
    }
}
