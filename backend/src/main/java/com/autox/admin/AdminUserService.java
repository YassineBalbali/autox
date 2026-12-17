package com.autox.admin;

import com.autox.admin.AdminUsers.AdminUserActionEntry;
import com.autox.admin.AdminUsers.AdminUserActionResult;
import com.autox.admin.AdminUsers.AdminUserDetail;
import com.autox.admin.AdminUsers.AdminUserRow;
import com.autox.api.error.ApiException;
import com.autox.auth.RefreshTokenService;
import com.autox.config.AuthProperties;
import com.autox.mail.EmailOutbox;
import com.autox.mail.EmailTemplates;
import com.autox.mail.EmailType;
import com.autox.mail.MailProperties;
import com.autox.moderation.Restriction;
import com.autox.moderation.Statements;
import com.autox.user.AppUser;
import com.autox.user.AppUserRepository;
import com.autox.user.ProProfile;
import com.autox.user.ProProfileRepository;
import com.autox.user.ProVerificationLog;
import com.autox.user.ProVerificationStatus;
import com.autox.user.TokenRevocationReason;
import com.autox.user.UserRole;
import com.autox.user.UserStatus;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What administrators can see and do about accounts.
 *
 * <p>Who may call this is decided in {@code CurrentAdminAuthenticationConverter}, on every request.
 *
 * <h2>There is always an administrator left</h2>
 *
 * <p>Every action takes a lock on all the administrators' rows and the target's. Without it, two
 * administrators demoting each other at the same moment would each see the other still in
 * place, and both would succeed.
 */
@Service
public class AdminUserService {

    /** How many listings and history lines a detail page carries. Newest first. */
    static final int HISTORY_LIMIT = 50;

    private static final Logger log = LoggerFactory.getLogger(AdminUserService.class);

    private final AppUserRepository users;
    private final ProProfileRepository proProfiles;
    private final AdminUserRepository reads;
    private final AdminUserActionRepository actions;
    private final RefreshTokenService refreshTokens;
    private final long accessTokenTtlSeconds;
    private final AdminProRepository pros;
    private final ProVerificationLog verificationLog;
    private final EmailOutbox outbox;
    private final String companyLink;

    private final Statements statements;
    private final com.autox.moderation.risk.ContactFingerprints contacts;

    AdminUserService(AppUserRepository users, ProProfileRepository proProfiles, AdminUserRepository reads,
                     AdminUserActionRepository actions, RefreshTokenService refreshTokens,
                     AuthProperties authProperties, AdminProRepository pros, ProVerificationLog verificationLog,
                     EmailOutbox outbox, MailProperties mail, Statements statements,
                     com.autox.moderation.risk.ContactFingerprints contacts) {
        this.users = users;
        this.proProfiles = proProfiles;
        this.reads = reads;
        this.actions = actions;
        this.refreshTokens = refreshTokens;
        this.accessTokenTtlSeconds = authProperties.accessTokenTtl().toSeconds();
        this.pros = pros;
        this.verificationLog = verificationLog;
        this.outbox = outbox;
        this.companyLink = mail.siteUrl() + "/mon-compte/entreprise";
        this.statements = statements;
        this.contacts = contacts;
    }

    @Transactional(readOnly = true)
    public Page<AdminUserRow> list(AdminUserRepository.Filter filter, PageRequest page) {
        return reads.list(filter, page);
    }

    @Transactional(readOnly = true)
    public AdminUserDetail detail(UUID userId) {
        return detailOf(requireAccount(userId));
    }

    /**
     * Suspends an account: it can no longer sign in or refresh, its sessions end now, and its
     * listings leave the public site through {@code ListingSearchRepository.visible}. Nothing
     * else about the account or its listings changes, so reactivation has nothing to rebuild.
     */
    @Transactional
    public AdminUserActionResult suspend(UUID actorId, UUID userId, String reason) {
        return suspend(actorId, userId, reason,
                (actor, target, now) -> statements.suspension(actor.getId(), target.getId(), reason.trim(), now));
    }

    /**
     * A suspension the repeat-offender ladder suggested (decision D11), decided by an administrator: for
     * 30 days when {@code endsAt} is set, otherwise definitive. {@code facts}: what the person reads.
     */
    @Transactional
    public AdminUserActionResult suspendForRepeatedRemovals(UUID actorId, UUID userId, String facts,
                                                            java.time.Duration length) {
        return suspend(actorId, userId, facts, (actor, target, now) -> statements.ladderSuspension(actor.getId(),
                target.getId(), facts, length == null ? null : now.plus(length), now));
    }

    private interface SuspensionStatement {
        void issue(AppUser actor, AppUser target, Instant now);
    }

    private AdminUserActionResult suspend(UUID actorId, UUID userId, String reason, SuspensionStatement statement) {
        List<AppUser> locked = users.lockAdministratorsAnd(userId);
        AppUser target = targetIn(locked, userId);
        AppUser actor = requirePermitted(actorId, target, locked, true);
        if (target.getStatus() == UserStatus.SUSPENDED) {
            throw ApiException.conflict("This account is already suspended.");
        }

        UserStatus previous = target.getStatus();
        target.setStatus(UserStatus.SUSPENDED);
        // S6: its phone and e-mail, as they are now, to recognise them on a new account.
        contacts.refresh(target.getId());
        int revoked = refreshTokens.revokeAllSessions(target.getId(), TokenRevocationReason.ADMIN_REVOKED);
        record(actor, target, AdminUserAction.Type.SUSPEND, truncated(reason.trim()), previous.name(),
                UserStatus.SUSPENDED.name());
        // The reason is the statement's facts: the account holder reads it as written.
        statement.issue(actor, target, Instant.now());
        log.warn("Admin {} suspended user {}; {} session(s) revoked", actor.getId(), target.getId(), revoked);
        return result(target, revoked);
    }

    /**
     * A 30-day suspension has run its course: the account is back to the status it had. Logged in the
     * administration log under the administrator who decided the suspension, since its end was part of
     * that decision; the statement is not reversed, the decision stood.
     *
     * @return false when there was nothing to end (reactivated meanwhile, or suspended again without an end)
     */
    @Transactional
    public boolean endSuspension(UUID userId, Instant now) {
        List<AppUser> locked = users.lockAdministratorsAnd(userId);
        AppUser target = locked.stream().filter(user -> user.getId().equals(userId)).findFirst().orElse(null);
        if (target == null || target.getStatus() != UserStatus.SUSPENDED || target.getDeletedAt() != null) {
            return false;
        }
        Optional<UUID> decidedBy = reads.endedSuspensionDecidedBy(userId, now);
        if (decidedBy.isEmpty()) {
            return false;
        }
        AppUser actor = users.findById(decidedBy.get()).orElseThrow();
        UserStatus restored = actions.findLatestSuspension(target.getId())
                .map(suspension -> UserStatus.valueOf(suspension.getPreviousValue()))
                .orElse(target.isEmailVerified() ? UserStatus.ACTIVE : UserStatus.PENDING_VERIFICATION);
        if (restored == UserStatus.PENDING_VERIFICATION && target.isEmailVerified()) {
            restored = UserStatus.ACTIVE;
        }
        target.setStatus(restored);
        record(actor, target, AdminUserAction.Type.REACTIVATE, "Fin de la suspension de 30 jours.",
                UserStatus.SUSPENDED.name(), restored.name());
        log.info("The 30-day suspension of user {} ended", target.getId());
        return true;
    }

    /**
     * Makes an account a trusted flagger (DSA Art. 22), or no longer one: its reports go first in the
     * queue, with a badge. Readiness only: no such organisation reports to AutoX today.
     */
    @Transactional
    public AdminUserActionResult setTrustedFlagger(UUID actorId, UUID userId, boolean trustedFlagger, String note) {
        List<AppUser> locked = users.lockAdministratorsAnd(userId);
        AppUser target = targetIn(locked, userId);
        AppUser actor = requirePermitted(actorId, target, locked, false);
        if (target.isTrustedFlagger() == trustedFlagger) {
            throw ApiException.conflict(trustedFlagger ? "This account is already a trusted flagger."
                    : "This account is not a trusted flagger.");
        }
        target.setTrustedFlagger(trustedFlagger);
        record(actor, target, trustedFlagger ? AdminUserAction.Type.GRANT_TRUSTED_FLAGGER
                        : AdminUserAction.Type.REVOKE_TRUSTED_FLAGGER, blankToNull(note),
                Boolean.toString(!trustedFlagger), Boolean.toString(trustedFlagger));
        log.warn("Admin {} {} user {} as a trusted flagger", actor.getId(), trustedFlagger ? "marked" : "unmarked",
                target.getId());
        return result(target, 0);
    }

    /** The administration log's reason column holds 2 000 characters. */
    private static String truncated(String text) {
        return text.length() <= 2000 ? text : text.substring(0, 1999) + "…";
    }

    /**
     * Lifts a suspension, back to the status it replaced. Not simply to ACTIVE: an account whose
     * address was never verified was not active before, and a suspension must not verify it.
     */
    @Transactional
    public AdminUserActionResult reactivate(UUID actorId, UUID userId, String note) {
        List<AppUser> locked = users.lockAdministratorsAnd(userId);
        AppUser target = targetIn(locked, userId);
        AppUser actor = requirePermitted(actorId, target, locked, false);
        if (target.getStatus() != UserStatus.SUSPENDED) {
            throw ApiException.conflict("This account is not suspended.");
        }

        UserStatus restored = actions.findLatestSuspension(target.getId())
                .map(suspension -> UserStatus.valueOf(suspension.getPreviousValue()))
                // Suspended by hand in the database: no record to go by.
                .orElse(target.isEmailVerified() ? UserStatus.ACTIVE : UserStatus.PENDING_VERIFICATION);
        // The address was verified during the suspension.
        if (restored == UserStatus.PENDING_VERIFICATION && target.isEmailVerified()) {
            restored = UserStatus.ACTIVE;
        }
        target.setStatus(restored);
        record(actor, target, AdminUserAction.Type.REACTIVATE, blankToNull(note),
                UserStatus.SUSPENDED.name(), restored.name());
        statements.reversed(target.getId(), EnumSet.of(Restriction.ACCOUNT_SUSPENDED), Instant.now());
        log.warn("Admin {} reactivated user {}", actor.getId(), target.getId());
        return result(target, 0);
    }

    /**
     * Hides a dealer's public page: the directory leaves them out and the page answers 404 to the
     * public. The account, its listings and its conversations are not touched; the dealer still
     * sees their page, with the reason.
     */
    @Transactional
    public AdminUserActionResult hideDealerPage(UUID actorId, UUID userId, String reason) {
        List<AppUser> locked = users.lockAdministratorsAnd(userId);
        AppUser target = targetIn(locked, userId);
        AppUser actor = requirePermitted(actorId, target, locked, false);
        ProProfile profile = dealerPageOf(target);
        if (profile.getHiddenAt() != null) {
            throw ApiException.conflict("This dealer's page is already hidden.");
        }
        profile.hide(reason.trim(), java.time.Instant.now());
        record(actor, target, AdminUserAction.Type.HIDE_DEALER_PAGE, reason.trim(), "VISIBLE", "HIDDEN");
        statements.dealerPage(actor.getId(), target.getId(), reason.trim(), Instant.now());
        log.warn("Admin {} hid the dealer page of user {}", actor.getId(), target.getId());
        proProfiles.flush();
        return result(target, 0);
    }

    @Transactional
    public AdminUserActionResult showDealerPage(UUID actorId, UUID userId, String note) {
        List<AppUser> locked = users.lockAdministratorsAnd(userId);
        AppUser target = targetIn(locked, userId);
        AppUser actor = requirePermitted(actorId, target, locked, false);
        ProProfile profile = dealerPageOf(target);
        if (profile.getHiddenAt() == null) {
            throw ApiException.conflict("This dealer's page is not hidden.");
        }
        profile.show();
        record(actor, target, AdminUserAction.Type.SHOW_DEALER_PAGE, blankToNull(note), "HIDDEN", "VISIBLE");
        statements.reversed(target.getId(), EnumSet.of(Restriction.DEALER_PAGE_HIDDEN), Instant.now());
        log.warn("Admin {} put back the dealer page of user {}", actor.getId(), target.getId());
        proProfiles.flush();
        return result(target, 0);
    }

    @Transactional(readOnly = true)
    public Page<AdminPros.AdminProRow> pros(ProVerificationStatus status, PageRequest page) {
        return pros.list(status, page);
    }

    /**
     * « Pro vérifié par AutoX »: the administrator found the company in the public register under
     * this SIRET and name. The badge shows from now on, until either changes. The professional is
     * told by e-mail; a demo dealer, whose address nobody reads, is not.
     */
    @Transactional
    public AdminUserActionResult approvePro(UUID actorId, UUID userId) {
        List<AppUser> locked = users.lockAdministratorsAnd(userId);
        AppUser target = targetIn(locked, userId);
        AppUser actor = requirePermitted(actorId, target, locked, false);
        ProProfile profile = dealerPageOf(target);
        if (profile.getVerificationStatus() == ProVerificationStatus.APPROVED) {
            throw ApiException.conflict("This professional is already verified.");
        }
        if (profile.getRegistrationNumber() == null) {
            throw ApiException.conflict("This professional has given no SIRET to verify.");
        }
        Instant now = Instant.now();
        profile.approve(now);
        verificationLog.decided(profile, actor, ProVerificationStatus.APPROVED, null, now);
        if (!reads.isDemoAccount(target.getId())) {
            outbox.enqueue(new EmailOutbox.Draft(target.getEmail(), EmailType.PRO_APPROVED,
                    EmailTemplates.proApproved(profile.getCompanyName(), companyLink)));
        }
        log.warn("Admin {} verified professional {}", actor.getId(), target.getId());
        proProfiles.flush();
        return result(target, 0);
    }

    /**
     * The administrator could not match the company. The account and its listings stay as they are,
     * without the badge; the reason goes to the professional by e-mail, and correcting the SIRET or
     * the name puts them back in the queue.
     */
    @Transactional
    public AdminUserActionResult rejectPro(UUID actorId, UUID userId, String reason) {
        List<AppUser> locked = users.lockAdministratorsAnd(userId);
        AppUser target = targetIn(locked, userId);
        AppUser actor = requirePermitted(actorId, target, locked, false);
        ProProfile profile = dealerPageOf(target);
        if (profile.getVerificationStatus() == ProVerificationStatus.REJECTED) {
            throw ApiException.conflict("This professional's verification is already rejected.");
        }
        Instant now = Instant.now();
        String why = reason.trim();
        profile.reject(why, now);
        verificationLog.decided(profile, actor, ProVerificationStatus.REJECTED, why, now);
        if (!reads.isDemoAccount(target.getId())) {
            outbox.enqueue(new EmailOutbox.Draft(target.getEmail(), EmailType.PRO_REJECTED,
                    EmailTemplates.proRejected(profile.getCompanyName(), why, companyLink)));
        }
        log.warn("Admin {} rejected the verification of professional {}", actor.getId(), target.getId());
        proProfiles.flush();
        return result(target, 0);
    }

    /** A professional's company profile, which is their page. Anyone else has none to hide. */
    private ProProfile dealerPageOf(AppUser target) {
        if (target.getRole() != UserRole.PROFESSIONNEL) {
            throw ApiException.conflict("Only a professional account has a public page.");
        }
        return proProfiles.findByUserId(target.getId()).orElseThrow(() -> ApiException.notFound("Company profile"));
    }

    /**
     * Changes an account's role. Takes effect at the account's next token: at the latest when
     * its current access token runs out and is refreshed.
     */
    @Transactional
    public AdminUserActionResult changeRole(UUID actorId, UUID userId, UserRole role, String note) {
        List<AppUser> locked = users.lockAdministratorsAnd(userId);
        AppUser target = targetIn(locked, userId);
        AppUser actor = requirePermitted(actorId, target, locked, role != UserRole.ADMIN);
        if (target.getRole() == role) {
            throw ApiException.conflict("This account already has this role.");
        }
        if (role == UserRole.ADMIN && reads.isDemoAccount(target.getId())) {
            // Nobody can sign in to it, so it would count as an administrator nobody can be.
            throw ApiException.demoAccountCannotBeAdmin();
        }

        UserRole previous = target.getRole();
        target.setRole(role);
        // A dealer's listing page and company screen expect a company. Their display name stands
        // in until they correct it, and a profile from an earlier time as a dealer is kept.
        if (role == UserRole.PROFESSIONNEL && proProfiles.findByUserId(target.getId()).isEmpty()) {
            proProfiles.save(ProProfile.forUser(target, target.getDisplayName(), null));
        }
        record(actor, target, AdminUserAction.Type.CHANGE_ROLE, blankToNull(note), previous.name(), role.name());
        log.warn("Admin {} changed user {} from {} to {}", actor.getId(), target.getId(), previous, role);
        return result(target, 0);
    }

    /**
     * The rules, on the rows as locked. The caller's rights were checked as the request came in,
     * but a colleague can take them away between then and getting the lock, which is exactly how two
     * administrators demoting each other arrive here: so they are read again under it. In this
     * order so that the last-administrator rule holds whoever is asking.
     *
     * @param removesAdministrator whether the action can take the target out of the
     *                             administrators able to sign in
     * @return the caller's account
     */
    private AppUser requirePermitted(UUID actorId, AppUser target, List<AppUser> locked, boolean removesAdministrator) {
        if (target.getId().equals(actorId)) {
            throw ApiException.adminSelfAction();
        }
        if (removesAdministrator && canAdminister(target)
                && locked.stream().noneMatch(user -> !user.getId().equals(target.getId()) && canAdminister(user))) {
            throw ApiException.lastAdmin();
        }
        return requireCurrentAdmin(actorId);
    }

    private AppUser requireCurrentAdmin(UUID actorId) {
        return users.findActiveById(actorId)
                .filter(AdminUserService::canAdminister)
                .orElseThrow(() -> ApiException.forbidden("Administrator rights have been withdrawn from this account."));
    }

    private static boolean canAdminister(AppUser user) {
        return user.getRole() == UserRole.ADMIN
                && user.getDeletedAt() == null
                && user.getStatus() != UserStatus.SUSPENDED
                && user.getStatus() != UserStatus.DELETED;
    }

    private static AppUser targetIn(List<AppUser> locked, UUID userId) {
        return locked.stream()
                .filter(user -> user.getId().equals(userId))
                .filter(user -> user.getDeletedAt() == null && user.getStatus() != UserStatus.DELETED)
                .findFirst()
                .orElseThrow(() -> ApiException.notFound("User"));
    }

    private AppUser requireAccount(UUID userId) {
        return users.findActiveById(userId)
                .filter(user -> user.getStatus() != UserStatus.DELETED)
                .orElseThrow(() -> ApiException.notFound("User"));
    }

    private void record(AppUser actor, AppUser target, AdminUserAction.Type type, String reason,
                        String previousValue, String newValue) {
        actions.save(AdminUserAction.of(actor, target, type, reason, previousValue, newValue));
    }

    private AdminUserActionResult result(AppUser target, int revokedSessions) {
        // The detail is read with plain SQL, which must see what this transaction has just done.
        users.flush();
        return new AdminUserActionResult(detailOf(target), revokedSessions, accessTokenTtlSeconds);
    }

    private AdminUserDetail detailOf(AppUser user) {
        ProProfile profile = proProfiles.findByUserId(user.getId()).orElse(null);
        return new AdminUserDetail(
                user.getId(),
                user.getEmail(),
                user.getDisplayName(),
                user.getFirstName(),
                user.getLastName(),
                user.getPhoneE164(),
                user.getPhoneVerifiedAt(),
                user.getRole(),
                user.getStatus(),
                user.getEmailVerifiedAt(),
                user.getCountry().getCode(),
                user.getLocale(),
                user.getCreatedAt(),
                user.getLastLoginAt(),
                reads.isDemoAccount(user.getId()),
                profile == null ? null : profile.getCompanyName(),
                profile == null ? null : profile.getRegistrationNumber(),
                reads.activity(user.getId()),
                reads.listings(user.getId(), HISTORY_LIMIT),
                reads.moderationHistory(user.getId(), HISTORY_LIMIT),
                actions.findLatestForTarget(user.getId(), Limit.of(HISTORY_LIMIT)).stream()
                        .map(AdminUserActionEntry::from)
                        .toList(),
                accessTokenTtlSeconds,
                profile == null || user.getRole() != UserRole.PROFESSIONNEL ? null
                        : new AdminUsers.DealerPageState(reads.dealerSlug(user.getId()), profile.getHiddenAt(),
                                profile.getHiddenReason()),
                profile == null || user.getRole() != UserRole.PROFESSIONNEL ? null
                        : new AdminPros.ProVerificationState(profile.getVerificationStatus(),
                                profile.getVerificationRequestedAt(), profile.getVerificationDecidedAt(),
                                profile.getVerificationReason(),
                                verificationLog.history(user.getId(), HISTORY_LIMIT).stream()
                                        .map(entry -> new AdminPros.ProVerificationEntry(entry.decision(),
                                                entry.adminEmail(), entry.reason(), entry.companyName(),
                                                entry.registrationNumber(), entry.at()))
                                        .toList()),
                user.isTrustedFlagger(),
                user.getStatus() == UserStatus.SUSPENDED ? reads.suspendedUntil(user.getId()).orElse(null) : null);
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }
}
