-- AutoX V38: S2, copied photos (trust & safety M5, docs/trust-safety-plan.md §1.1).
--
-- One 64-bit perceptual hash (a difference hash) per photo, computed when the photo is processed.
-- Two photos within 6 bits of each other are the same picture, resized, re-encoded or a little
-- cropped. Detection compares a listing's photos with those of other sellers' listings: online,
-- sold, expired, or gone within the last 90 days, so that a scammer cannot delete and post again.
--
-- Kept apart from listing_image on purpose: a listing's photos are deleted with it (by its seller
-- after 30 days, or at once with the account), and the fingerprint must outlive them by 90 days.
-- No foreign key to the listing or the photo for that reason; the seller's account row stays, as
-- a tombstone, after its deletion.

CREATE TABLE photo_fingerprint (
    image_id        UUID         PRIMARY KEY,
    listing_id      UUID         NOT NULL,
    seller_id       UUID         NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    phash           BIGINT       NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    -- When the listing was deleted, or its rows purged: the fingerprint is kept 90 days from then.
    listing_gone_at TIMESTAMPTZ
);

CREATE INDEX ix_photo_fingerprint_listing ON photo_fingerprint (listing_id);
CREATE INDEX ix_photo_fingerprint_gone ON photo_fingerprint (listing_gone_at) WHERE listing_gone_at IS NOT NULL;

COMMENT ON TABLE photo_fingerprint IS
    'S2: a perceptual hash per listing photo, to find copies across sellers. Deleted with the photo; for a deleted listing, 90 days after it went.';
COMMENT ON COLUMN photo_fingerprint.phash IS
    '64-bit difference hash (9 x 8 grey cells, one bit per neighbour comparison). Same picture: bit_count(a # b) <= 6.';
