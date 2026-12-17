package com.autox.moderation;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A statement of reasons in the shape the EU's DSA Transparency Database takes (Art. 24(5)).
 *
 * <p>AutoX is assumed a small enterprise and sends nothing there (decision D10); this keeps the
 * data exportable in that format, for the day it must. Nothing personal goes out: not the
 * listing's title, not the moderator's words to the person, only the codes, the rule and the
 * dates. Field names and values follow the database's public API documentation; check them
 * against its current version before the first real submission.
 */
public final class TransparencyFormat {

    private TransparencyFormat() {
    }

    /**
     * Whether a statement belongs in the database: a restriction of content or of an account. A warning
     * restricts nothing, and reports examined later are about how we read someone's notices (Art. 23),
     * not a decision on their content or their account.
     */
    public static boolean exported(Restriction restriction) {
        return switch (restriction) {
            case LISTING_REJECTED, LISTING_REMOVED, LISTING_HELD, MESSAGE_HIDDEN, ACCOUNT_SUSPENDED, DEALER_PAGE_HIDDEN -> true;
            case ACCOUNT_WARNED, REPORTER_WARNED, REPORTS_DEPRIORITISED -> false;
        };
    }

    public static Map<String, Object> of(StatementOfReasons statement) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("puid", statement.id().toString());
        switch (statement.restriction()) {
            case LISTING_REJECTED, LISTING_REMOVED -> out.put("decision_visibility", List.of("DECISION_VISIBILITY_CONTENT_REMOVED"));
            case MESSAGE_HIDDEN, DEALER_PAGE_HIDDEN, LISTING_HELD -> out.put("decision_visibility", List.of("DECISION_VISIBILITY_CONTENT_DISABLED"));
            case ACCOUNT_SUSPENDED -> out.put("decision_account", "DECISION_ACCOUNT_SUSPENDED");
            case ACCOUNT_WARNED, REPORTER_WARNED, REPORTS_DEPRIORITISED ->
                    throw new IllegalArgumentException(statement.restriction() + " is not exported (see exported)");
        }
        if (statement.ground() == DecisionGround.ILLEGAL) {
            out.put("decision_ground", "DECISION_GROUND_ILLEGAL_CONTENT");
            out.put("illegal_content_legal_ground", statement.rule());
            out.put("illegal_content_explanation", explanation(statement));
        } else {
            out.put("decision_ground", "DECISION_GROUND_INCOMPATIBLE_CONTENT");
            out.put("incompatible_content_ground", statement.rule());
            out.put("incompatible_content_explanation", explanation(statement));
        }
        out.put("category", category(statement.reasonCode()));
        out.put("content_type", switch (statement.restriction()) {
            case LISTING_REJECTED, LISTING_REMOVED, LISTING_HELD -> List.of("CONTENT_TYPE_PRODUCT", "CONTENT_TYPE_TEXT", "CONTENT_TYPE_IMAGE");
            case MESSAGE_HIDDEN, DEALER_PAGE_HIDDEN -> List.of("CONTENT_TYPE_TEXT");
            case ACCOUNT_SUSPENDED, ACCOUNT_WARNED, REPORTER_WARNED, REPORTS_DEPRIORITISED -> List.of("CONTENT_TYPE_OTHER");
        });
        if (statement.restriction() == Restriction.ACCOUNT_SUSPENDED) {
            out.put("content_type_other", "Compte utilisateur");
        }
        out.put("decision_facts", explanation(statement));
        out.put("source_type", switch (statement.source()) {
            case USER_NOTICE -> "SOURCE_ARTICLE_16";
            case TRUSTED_FLAGGER -> "SOURCE_TRUSTED_FLAGGER";
            default -> "SOURCE_VOLUNTARY";
        });
        out.put("automated_detection", statement.automatedDetection() ? "Yes" : "No");
        out.put("automated_decision", statement.automatedDecision()
                ? "AUTOMATED_DECISION_FULLY" : "AUTOMATED_DECISION_NOT_AUTOMATED");
        out.put("application_date", LocalDate.ofInstant(statement.decidedAt(), StatementWording.PARIS).toString());
        out.put("content_language", "FR");
        return out;
    }

    /** The reason in words, never the person's or the moderator's own text. */
    private static String explanation(StatementOfReasons statement) {
        return statement.reasonLabel() == null ? "Décision de modération : voir la règle appliquée."
                : statement.reasonLabel() + ".";
    }

    static String category(String reasonCode) {
        if (reasonCode == null) {
            return "STATEMENT_CATEGORY_SCOPE_OF_PLATFORM_SERVICE";
        }
        return switch (reasonCode) {
            case "SUSPECTED_FRAUD", "SCAM" -> "STATEMENT_CATEGORY_SCAMS_AND_FRAUD";
            case "MISLEADING_INFORMATION", "MISLEADING" -> "STATEMENT_CATEGORY_CONSUMER_INFORMATION";
            case "PROHIBITED_CONTENT", "ABUSIVE" -> "STATEMENT_CATEGORY_ILLEGAL_OR_HARMFUL_SPEECH";
            default -> "STATEMENT_CATEGORY_SCOPE_OF_PLATFORM_SERVICE";
        };
    }
}
