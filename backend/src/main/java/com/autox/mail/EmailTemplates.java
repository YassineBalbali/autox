package com.autox.mail;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.web.util.HtmlUtils;

/**
 * What the emails say: French, as plain text and as simple HTML.
 *
 * <p>A listing's title and a person's display name are typed by other users, so in HTML they are
 * escaped, and in a subject they lose their line breaks.
 */
public final class EmailTemplates {

    private static final Pattern EMAIL_ADDRESS = Pattern.compile("[^\\s@]+@[^\\s@]+");

    /** The last line of every email. */
    static final String NO_REPLY = "Cet e-mail est envoyé automatiquement, merci de ne pas y répondre.";

    static final String REPLY_ON_AUTOX = "Pour répondre, rendez-vous dans la conversation sur AutoX.";

    private EmailTemplates() {
    }

    /** One email's content. */
    public record Rendered(String subject, String text, String html) {
    }

    public static Rendered passwordReset(String link, long validMinutes) {
        return linkEmail(
                "Réinitialisez votre mot de passe AutoX",
                "Quelqu’un a demandé à réinitialiser le mot de passe de votre compte AutoX.",
                "Pour en choisir un nouveau, ouvrez ce lien dans les " + validMinutes + " minutes :",
                "Choisir un nouveau mot de passe",
                link,
                "Le lien ne fonctionne qu’une fois. Si vous n’êtes pas à l’origine de cette demande, ignorez "
                        + "cet e-mail : votre mot de passe n’a pas changé.");
    }

    public static Rendered emailVerification(String link, long validHours) {
        return linkEmail(
                "Confirmez votre adresse e-mail AutoX",
                "Bienvenue sur AutoX. Il reste à confirmer que cette adresse est bien la vôtre.",
                "Ouvrez ce lien dans les " + validHours + " heures :",
                "Confirmer mon adresse",
                link,
                "Le lien ne fonctionne qu’une fois. Si vous n’avez pas créé de compte AutoX, ignorez cet e-mail.");
    }

    /**
     * The last e-mail to an address: its account is gone. Sent to the address as it was, which is
     * erased from the account in the same transaction; the outbox keeps it until sent, then for
     * its usual retention.
     */
    public static Rendered accountDeleted() {
        String intro = "Votre compte AutoX a été supprimé, à votre demande.";
        String details = "Votre profil, vos annonces et leurs photos, vos recherches enregistrées et vos sessions ont "
                + "été effacés. Dans les conversations, vos messages apparaissent désormais sous « Compte supprimé », "
                + "sans leur texte.";
        String closing = "La suppression a été confirmée avec votre mot de passe. Si vous n’en êtes pas à l’origine, "
                + "quelqu’un le connaît : changez-le partout où vous l’utilisez.";
        return new Rendered(
                "Votre compte AutoX a été supprimé",
                intro + "\n\n" + details + "\n\n" + closing + "\n\n" + NO_REPLY,
                page(escape(intro), "<p style=\"margin:0 0 16px\">" + escape(details) + "</p>", escape(closing)));
    }

    /** An administrator approved the company: the badge now shows on the dealer's page and listings. */
    public static Rendered proApproved(String companyName, String companyLink) {
        String company = withoutAddress(companyName, "votre entreprise");
        String intro = "Bonne nouvelle : nous avons retrouvé " + company + " dans le répertoire public des entreprises.";
        String details = "Le badge « Pro vérifié par AutoX » s’affiche désormais sur votre page professionnelle et "
                + "sur vos annonces. Si vous modifiez votre SIRET ou votre raison sociale, il disparaît le temps "
                + "d’une nouvelle vérification.";
        return new Rendered(
                oneLine("Votre entreprise est vérifiée sur AutoX"),
                intro + "\n\n" + details + "\n\nVos informations d’entreprise :\n\n" + companyLink + "\n\n" + NO_REPLY,
                page(escape(intro), "<p style=\"margin:0 0 16px\">" + escape(details) + "</p>"
                        + button("Voir mes informations d’entreprise", companyLink), ""));
    }

    /**
     * An administrator could not match the company. The reason is the administrator's, as written:
     * short, about the SIRET or the name, and what to correct.
     */
    public static Rendered proRejected(String companyName, String reason, String companyLink) {
        String company = withoutAddress(companyName, "votre entreprise");
        String intro = "Nous n’avons pas pu vérifier " + company + " dans le répertoire public des entreprises.";
        String why = "Motif : " + oneLine(reason);
        String next = "Votre compte et vos annonces restent en ligne, sans le badge « Pro vérifié par AutoX ». "
                + "Corrigez votre SIRET ou votre raison sociale : la vérification reprendra automatiquement.";
        return new Rendered(
                oneLine("Vérification de votre entreprise sur AutoX"),
                intro + "\n\n" + why + "\n\n" + next + "\n\nVos informations d’entreprise :\n\n" + companyLink
                        + "\n\n" + NO_REPLY,
                page(escape(intro), "<p style=\"margin:0 0 16px\">" + escape(why) + "</p><p style=\"margin:0 0 16px\">"
                        + escape(next) + "</p>" + button("Corriger mes informations", companyLink), ""));
    }

    /**
     * A statement of reasons (DSA Art. 17): what was done, why, what led to it, the rule, how to
     * contest. The texts come from the statement as stored; a listing's title in them is the
     * seller's own, escaped in HTML.
     */
    public static Rendered statementOfReasons(String summary, String reasonLabel, String facts, String trigger,
                                              String rule, String contest, String link, String subject) {
        List<String[]> sections = new ArrayList<>();
        sections.add(new String[] {"Ce que nous avons fait", oneLine(summary)});
        String why = reasonLabel == null ? null : "Motif : " + reasonLabel + ".";
        String factsLine = facts == null ? null : oneLine(facts);
        sections.add(new String[] {"Pourquoi",
                why == null ? factsLine : factsLine == null ? why : why + " " + factsLine});
        sections.add(new String[] {"Ce qui a conduit à cette décision", trigger});
        sections.add(new String[] {"La règle appliquée", rule});
        sections.add(new String[] {"Contester la décision", contest});

        StringBuilder text = new StringBuilder();
        StringBuilder html = new StringBuilder();
        for (String[] section : sections) {
            text.append(section[0]).append('\n').append(section[1]).append("\n\n");
            html.append("<p style=\"margin:0 0 4px;font-weight:bold\">").append(escape(section[0])).append("</p>\n")
                    .append("<p style=\"margin:0 0 16px\">").append(escape(section[1])).append("</p>\n");
        }
        String intro = "Une décision de modération vous concerne.";
        return new Rendered(
                oneLine(subject),
                intro + "\n\n" + text + "La décision, et comment la contester :\n\n" + link + "\n\n" + NO_REPLY,
                page(escape(intro), html + button("Voir la décision et la contester", link), ""));
    }

    /** A report has arrived. {@code what}: « l’annonce « … » », with the user's title in it. */
    public static Rendered reportReceived(String what, String reasonLabel, String day) {
        String intro = "Merci. Nous avons bien reçu votre signalement de " + oneLine(what) + ", le " + day
                + (reasonLabel == null ? "" : " (motif : " + reasonLabel + ")") + ".";
        String next = "Notre équipe de modération l’examine : nous visons une décision sous 48 heures, et nous vous "
                + "écrirons pour vous dire ce qui a été décidé.";
        return new Rendered(
                "Nous avons bien reçu votre signalement",
                intro + "\n\n" + next + "\n\n" + NO_REPLY,
                page(escape(intro), "<p style=\"margin:0 0 16px\">" + escape(next) + "</p>", ""));
    }

    /**
     * What a report led to. {@code contest}: how to contest a dismissal, or null when the content
     * was acted on; the button is the contest link then, else the terms.
     */
    public static Rendered reportOutcome(String what, String decided, String contest, String link, String linkLabel) {
        String intro = "Vous nous avez signalé " + oneLine(what) + ".";
        String text = intro + "\n\n" + decided + (contest == null ? "" : "\n\n" + contest)
                + "\n\n" + linkLabel + " :\n\n" + link + "\n\n" + NO_REPLY;
        String html = "<p style=\"margin:0 0 16px\">" + escape(decided) + "</p>"
                + (contest == null ? "" : "<p style=\"margin:0 0 16px\">" + escape(contest) + "</p>")
                + button(linkLabel, link);
        return new Rendered("Votre signalement : notre décision", text, page(escape(intro), html, ""));
    }

    /** The link that confirms a notice from someone not signed in, valid {@code validHours}. */
    public static Rendered noticeConfirmation(String what, String link, long validHours) {
        String intro = "Vous avez signalé " + oneLine(what) + " sur AutoX.";
        String next = "Pour que votre signalement soit transmis à l’équipe de modération, confirmez votre adresse "
                + "e-mail avec le bouton ci-dessous. Le lien est valable " + validHours + " heures. "
                + "Si vous n’avez rien signalé, ignorez cet e-mail : rien ne sera transmis.";
        return new Rendered("Confirmez votre signalement",
                intro + "\n\n" + next + "\n\n" + link + "\n\n" + NO_REPLY,
                page(escape(intro), "<p style=\"margin:0 0 16px\">" + escape(next) + "</p>"
                        + button("Confirmer mon signalement", link), ""));
    }

    /**
     * The answer to an appeal (DSA Art. 20(5)): what was contested, what was decided and why, and
     * where else to turn.
     */
    public static Rendered appealDecided(String what, String decided, String reasons, String other, String link,
                                         String linkLabel) {
        String intro = "Vous avez contesté " + oneLine(what) + ".";
        String text = intro + "\n\n" + decided + "\n\nMotifs : " + reasons + "\n\n" + other
                + "\n\n" + linkLabel + " :\n\n" + link + "\n\n" + NO_REPLY;
        String html = "<p style=\"margin:0 0 16px\">" + escape(decided) + "</p>"
                + "<p style=\"margin:0 0 4px;font-weight:bold\">Motifs</p>"
                + "<p style=\"margin:0 0 16px;white-space:pre-line\">" + escape(reasons) + "</p>"
                + "<p style=\"margin:0 0 16px\">" + escape(other) + "</p>" + button(linkLabel, link);
        return new Rendered("Votre contestation : notre décision", text, page(escape(intro), html, ""));
    }

    /**
     * Listings held before publication for more than a day, to an administrator. Titles only: the
     * evidence stays in the queue, behind sign-in.
     */
    public static Rendered heldListingsAlert(int waiting, List<String> titles, String queueLink) {
        String count = waiting + (waiting > 1 ? " annonces retenues attendent" : " annonce retenue attend");
        String intro = count + " une décision depuis plus de 24 heures.";
        String next = "Elles ne sont pas en ligne tant qu’une personne de la modération ne les a pas approuvées ou "
                + "refusées. Leurs vendeurs viennent de recevoir l’exposé des motifs.";
        List<String> shown = titles.stream().limit(10).map(t -> withoutAddress(t, "Annonce sans titre")).toList();
        String more = waiting > shown.size() ? "Et " + (waiting - shown.size()) + " autre(s)." : "";
        String text = intro + "\n\n" + next + "\n\n" + String.join("\n", shown.stream().map(t -> "- " + t).toList())
                + (more.isEmpty() ? "" : "\n" + more) + "\n\nLa file de modération :\n\n" + queueLink + "\n\n" + NO_REPLY;
        String html = "<p style=\"margin:0 0 16px\">" + escape(next) + "</p><ul style=\"margin:0 0 16px\">"
                + String.join("", shown.stream().map(t -> "<li>" + escape(t) + "</li>").toList()) + "</ul>"
                + (more.isEmpty() ? "" : "<p style=\"margin:0 0 16px\">" + escape(more) + "</p>")
                + button("Ouvrir la file de modération", queueLink);
        return new Rendered("Annonces retenues depuis plus de 24 heures", text, page(escape(intro), html, ""));
    }

    /**
     * The administrators' alert when the day's e-mail nears the provider's free allowance (decision D8):
     * how many went out in the last 24 hours, of how many, and what happens past it.
     */
    public static Rendered emailBudgetAlert(long sent, int limit, String dashboardLink) {
        String intro = sent + " e-mails envoyés ces dernières 24 heures, sur " + limit + " par jour dans l’offre gratuite "
                + "de Brevo.";
        String next = "Au-delà, Brevo refuse les envois : chaque e-mail est retenté pendant quelques heures, puis "
                + "abandonné. Une réinitialisation de mot de passe ou un exposé des motifs pourrait ne jamais arriver. "
                + "Les alertes de recherche quotidiennes en sont souvent la plus grande part.";
        String text = intro + "\n\n" + next + "\n\nLe tableau de bord :\n\n" + dashboardLink + "\n\n" + NO_REPLY;
        String html = "<p style=\"margin:0 0 16px\">" + escape(next) + "</p>"
                + button("Ouvrir le tableau de bord", dashboardLink);
        return new Rendered("E-mails : 80 % du quota quotidien atteint", text, page(escape(intro), html, ""));
    }

    /**
     * Who wrote, about what, and a link. Never the message's text: it stays on the site, where it
     * can be reported and hidden.
     */
    public static Rendered newMessage(String senderName, String listingTitle, String conversationLink) {
        String sender = withoutAddress(senderName, "Un utilisateur");
        String listing = withoutAddress(listingTitle, "une annonce");
        String sentence = sender + " vous a écrit à propos de : " + listing + ".";
        return new Rendered(
                oneLine("Nouveau message de " + sender + " sur AutoX"),
                sentence + "\n\nLire le message et y répondre :\n\n" + conversationLink + "\n\n"
                        + REPLY_ON_AUTOX + "\n\n" + NO_REPLY,
                page(escape(sentence),
                        button("Lire le message et y répondre", conversationLink),
                        escape(REPLY_ON_AUTOX)));
    }

    /** One listing in a digest. {@code leased}: it states a monthly payment. */
    public record DigestItem(String label, String facts, String link, boolean leased) {
    }

    /**
     * One saved search in a digest.
     *
     * @param total how many are new, of which {@code items} holds the first few
     */
    public record DigestSection(String name, int total, List<DigestItem> items, String seeAllLink,
                                String unsubscribeLink) {
    }

    /**
     * One price drop in the price-drop e-mail: the listing's label, its prices formatted, and its page.
     *
     * @param fall how much it went down, formatted
     */
    public record PriceDropItem(String label, String was, String now, String fall, String link) {
    }

    /** Monthly payments are advertising for credit, which has to carry this: docs/leasing.md. */
    static final String CREDIT_MENTION =
            "Un crédit vous engage et doit être remboursé. Vérifiez vos capacités de remboursement avant de vous engager.";

    /** Every search with something new, one e-mail. A search's name and a listing's label are typed by users. */
    public static Rendered savedSearchDigest(List<DigestSection> sections, String mySearchesLink) {
        int total = sections.stream().mapToInt(DigestSection::total).sum();
        boolean anyLeased = sections.stream().flatMap(section -> section.items().stream()).anyMatch(DigestItem::leased);

        List<String> text = new ArrayList<>();
        StringBuilder html = new StringBuilder();
        for (DigestSection section : sections) {
            String name = oneLine(section.name());
            String heading = name + " : " + countOf(section.total());
            StringBuilder block = new StringBuilder(heading).append('\n');
            html.append("<h2 style=\"margin:24px 0 8px;font-size:16px\">").append(escape(heading)).append("</h2>\n");
            html.append("<ul style=\"margin:0 0 12px;padding:0;list-style:none\">\n");
            for (DigestItem item : section.items()) {
                String label = withoutAddress(item.label(), "Annonce");
                block.append("\n- ").append(label).append('\n').append("  ").append(item.facts()).append('\n')
                        .append("  ").append(item.link()).append('\n');
                html.append("<li style=\"margin:0 0 10px\"><a href=\"").append(escape(item.link())).append("\">")
                        .append(escape(label)).append("</a><br><span style=\"font-size:13px;color:#555555\">")
                        .append(escape(item.facts())).append("</span></li>\n");
            }
            block.append("\nVoir toutes les annonces : ").append(section.seeAllLink())
                    .append("\nNe plus recevoir cette alerte : ").append(section.unsubscribeLink());
            text.add(block.toString());
            html.append("</ul>\n<p style=\"margin:0 0 4px\"><a href=\"").append(escape(section.seeAllLink()))
                    .append("\">Voir toutes les annonces</a></p>\n")
                    .append("<p style=\"margin:0 0 16px;font-size:13px\"><a href=\"")
                    .append(escape(section.unsubscribeLink())).append("\">Ne plus recevoir cette alerte</a></p>\n");
        }

        String manage = "Gérer vos alertes dans Mes recherches";
        String mention = anyLeased ? CREDIT_MENTION + "\n\n" : "";
        return new Rendered(
                countOf(total) + " pour vos recherches AutoX",
                String.join("\n\n", text) + "\n\n" + mention + manage + " : " + mySearchesLink + "\n\n" + NO_REPLY,
                page(escape(countOf(total)) + " pour vos recherches.",
                        html.toString()
                                + (anyLeased ? "<p style=\"margin:0 0 16px;font-weight:bold\">" + escape(CREDIT_MENTION) + "</p>\n" : "")
                                + "<p style=\"margin:0 0 16px\"><a href=\"" + escape(mySearchesLink) + "\">" + escape(manage) + "</a></p>",
                        escape("Cet e-mail résume les nouvelles annonces de vos recherches enregistrées, une fois par jour.")));
    }

    /**
     * The opt-in daily e-mail of price drops on favourites (D11): ten at most, a link to the favourites,
     * and the signed link that turns the e-mail off. Prices and labels are public.
     */
    public static Rendered priceDropDigest(List<PriceDropItem> drops, int total, String favouritesLink,
                                           String unsubscribeLink) {
        String count = total + (total > 1 ? " baisses de prix" : " baisse de prix");
        String intro = count + " sur vos favoris AutoX.";
        StringBuilder text = new StringBuilder(intro).append('\n');
        StringBuilder html = new StringBuilder("<ul style=\"margin:0 0 12px;padding:0;list-style:none\">\n");
        List<PriceDropItem> shown = drops.stream().limit(10).toList();
        for (PriceDropItem drop : shown) {
            String label = withoutAddress(drop.label(), "Annonce");
            String prices = drop.was() + " → " + drop.now() + " (−" + drop.fall() + ")";
            text.append("\n- ").append(label).append("\n  ").append(prices).append("\n  ").append(drop.link()).append('\n');
            html.append("<li style=\"margin:0 0 10px\"><a href=\"").append(escape(drop.link())).append("\">")
                    .append(escape(label)).append("</a><br><span style=\"font-size:13px;color:#555555\">")
                    .append(escape(prices)).append("</span></li>\n");
        }
        html.append("</ul>\n");
        if (total > shown.size()) {
            String more = "Et " + (total - shown.size()) + " autre(s) dans vos favoris.";
            text.append('\n').append(more).append('\n');
            html.append("<p style=\"margin:0 0 16px\">").append(escape(more)).append("</p>\n");
        }
        text.append("\nVos favoris : ").append(favouritesLink)
                .append("\nNe plus recevoir cet e-mail : ").append(unsubscribeLink).append("\n\n").append(NO_REPLY);
        html.append(button("Voir mes favoris", favouritesLink))
                .append("<p style=\"margin:0 0 16px;font-size:13px\"><a href=\"").append(escape(unsubscribeLink))
                .append("\">Ne plus recevoir cet e-mail</a></p>\n");
        return new Rendered(count + " sur vos favoris", text.toString(), page(escape(intro), html.toString(),
                escape("Vous recevez cet e-mail parce que vous l’avez demandé dans Mon compte. Au plus un par jour.")));
    }

    private static String countOf(int count) {
        return count + (count > 1 ? " nouvelles annonces" : " nouvelle annonce");
    }

    private static Rendered linkEmail(String subject, String intro, String instruction, String action, String link,
                                      String closing) {
        return new Rendered(
                subject,
                intro + "\n\n" + instruction + "\n\n" + link + "\n\n" + closing + "\n\n" + NO_REPLY,
                page(escape(intro) + "</p><p style=\"margin:0 0 16px\">" + escape(instruction),
                        button(action, link) + "<p style=\"margin:0 0 16px;font-size:13px;word-break:break-all\">"
                                + escape(link) + "</p>",
                        escape(closing)));
    }

    private static String page(String intro, String action, String closing) {
        return """
                <!doctype html>
                <html lang="fr"><body style="margin:0;padding:24px;font-family:Arial,sans-serif;font-size:15px;line-height:1.5;color:#1a1a1a">
                <div style="max-width:520px;margin:0 auto">
                <p style="margin:0 0 16px;font-size:18px;font-weight:bold">AutoX</p>
                <p style="margin:0 0 16px">%s</p>
                %s
                <p style="margin:0 0 16px;font-size:13px;color:#555555">%s</p>
                <p style="margin:0;font-size:13px;color:#555555">%s</p>
                </div></body></html>""".formatted(intro, action, closing, escape(NO_REPLY));
    }

    private static String button(String label, String link) {
        return "<p style=\"margin:0 0 16px\"><a href=\"" + escape(link) + "\" style=\"display:inline-block;"
                + "padding:10px 16px;background:#1a56db;color:#ffffff;text-decoration:none;border-radius:4px\">"
                + escape(label) + "</a></p>";
    }

    /** A display name or a title that holds an address would put it in the email. */
    private static String withoutAddress(String value, String fallback) {
        String flat = value == null ? "" : oneLine(value);
        return flat.isEmpty() || EMAIL_ADDRESS.matcher(flat).find() ? fallback : flat;
    }

    private static String oneLine(String value) {
        return value.replaceAll("\\s+", " ").strip();
    }

    private static String escape(String value) {
        return HtmlUtils.htmlEscape(value, "UTF-8");
    }
}
