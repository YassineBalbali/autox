-- AutoX V41: which key made each contact digest (trust & safety M5, S6).
--
-- A digest made with another AUTOX_CONTACT_KEY can never match one made with the current key. Without
-- knowing which key made a row, the backfill took an account with digests as done, so after a key
-- change S6 went blind, silently, for every account not re-scored since. key_id is a fingerprint of
-- the key (the first 8 bytes of an HMAC of a fixed text, in hex), never the key: the backfill hashes
-- again every account whose rows came from another key, and the retention sweep deletes the rows of
-- deleted accounts that no key can ever match again (their clear values are gone).
--
-- Null for rows written before this column: treated as another key's, so hashed again.

ALTER TABLE contact_fingerprint ADD COLUMN key_id CHAR(16);

COMMENT ON COLUMN contact_fingerprint.key_id IS
    'Which AUTOX_CONTACT_KEY made the digest: hex of the first 8 bytes of HMAC(key, a fixed text). Not the key.';
