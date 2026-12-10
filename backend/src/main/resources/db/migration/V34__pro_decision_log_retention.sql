-- AutoX V34: the « Pro vérifié » decision log outlives the account by six months.
--
-- Until now a professional's decisions were erased with their account (V33). The DSA (Art. 30,
-- traceability of traders) asks a marketplace to keep what it checked about a trader for six
-- months after the relationship ends. So deleting the account no longer touches the log; the
-- daily retention job deletes a professional's rows once their account has been deleted for six
-- months. The bound is here as well as in the job: nothing else can remove a row earlier.

CREATE OR REPLACE FUNCTION pro_verification_decision_is_append_only() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    -- The account row itself gone (tests, and a hard delete that can't happen in the application),
    -- or deleted more than six months ago: the row may go.
    IF TG_OP = 'DELETE' AND NOT EXISTS (
           SELECT 1 FROM app_user
            WHERE id = OLD.pro_user_id
              AND (deleted_at IS NULL OR deleted_at >= now() - interval '6 months')) THEN
        RETURN OLD;
    END IF;
    -- An administrator who deletes their account: their address is cleared, as in admin_user_action (V26).
    IF TG_OP = 'UPDATE' AND NEW.admin_email IS NULL
       AND (NEW.id, NEW.pro_user_id, NEW.decision, NEW.created_at) = (OLD.id, OLD.pro_user_id, OLD.decision, OLD.created_at)
       AND NEW.admin_id IS NOT DISTINCT FROM OLD.admin_id
       AND NEW.reason IS NOT DISTINCT FROM OLD.reason
       AND NEW.company_name = OLD.company_name
       AND NEW.registration_number IS NOT DISTINCT FROM OLD.registration_number THEN
        RETURN NEW;
    END IF;
    RAISE EXCEPTION 'pro_verification_decision is append-only';
END;
$$;

COMMENT ON TABLE pro_verification_decision IS
    'Append-only log of « Pro vérifié » decisions, with the SIRET and company name decided on. Kept six months after the account is deleted (DSA Art. 30), then deleted by the retention job.';
