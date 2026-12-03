package com.autox.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import com.autox.assistant.tools.CompareListingsTool;
import com.autox.assistant.tools.CreditFormula;
import com.autox.assistant.tools.FinancingTool;
import com.autox.assistant.tools.ValuationTool;
import com.autox.catalog.FuelType;
import com.autox.search.SearchSort;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Year;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Each row of docs/assistant-plan.md, 2.2, fed hostile plans as a model could write them. */
class PlanValidatorTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final UUID FIRST = UUID.randomUUID();
    private static final UUID SECOND = UUID.randomUUID();
    private static final References.Table TABLE = new References.Table(List.of(
            new References.Reference("L1", FIRST, "Peugeot 208, 2020, 40000 km, 10000 EUR, PETROL, MANUAL"),
            new References.Reference("L2", SECOND, "Peugeot 208, 2019, 60000 km, 9000 EUR, PETROL, MANUAL")), "L1");

    /** A message the test is not about: one that asks of a listing, as a follow-up does. */
    private static final String ANY = "Et celle-ci ?";

    private final PlanValidator validator = new PlanValidator();

    private PlanValidator.Result check(String plan, String message) throws Exception {
        return validator.validate(JSON.readTree(plan), message, TABLE, 2);
    }

    private Plan valid(String plan, String message) throws Exception {
        PlanValidator.Result result = check(plan, message);
        assertThat(result).isInstanceOf(PlanValidator.Valid.class);
        return ((PlanValidator.Valid) result).plan();
    }

    private String invalid(String plan, String message) throws Exception {
        PlanValidator.Result result = check(plan, message);
        assertThat(result).isInstanceOf(PlanValidator.Invalid.class);
        return ((PlanValidator.Invalid) result).field();
    }

    @Nested
    class TheWholePlan {

        @Test
        @DisplayName("refuses what is not an object, an intent that is not ours, and a call its intent does not use")
        void shape() throws Exception {
            assertThat(validator.validate(JSON.readTree("[]"), ANY, TABLE, 2)).isEqualTo(new PlanValidator.Invalid("plan"));
            assertThat(invalid("{\"intent\": \"POEM\"}", ANY)).isEqualTo("intent");
            assertThat(invalid("{\"intent\": \"search\", \"calls\": []}", ANY)).isEqualTo("intent");
            assertThat(invalid("""
                    {"intent": "SEARCH", "calls": [{"tool": "simulate_financing", "amountEuros": 10000}]}""", ANY))
                    .isEqualTo("calls[0].tool");
            assertThat(invalid("{\"intent\": \"SEARCH\", \"calls\": [{\"tool\": \"send_email\"}]}", ANY))
                    .isEqualTo("calls[0].tool");
        }

        @Test
        @DisplayName("needs one to three calls, the intent's own among them")
        void calls() throws Exception {
            assertThat(invalid("{\"intent\": \"SEARCH\"}", ANY)).isEqualTo("calls");
            assertThat(invalid("{\"intent\": \"SEARCH\", \"calls\": []}", ANY)).isEqualTo("calls");
            String four = "{\"tool\": \"get_listing\", \"ref\": \"L1\"}";
            assertThat(invalid("{\"intent\": \"EXPLAIN\", \"calls\": [%s, %s, %s, %s]}".formatted(four, four, four, four), ANY))
                    .isEqualTo("calls");
            // EXPLAIN may add Crit'Air; a lone Crit'Air is the Crit'Air (second evaluation).
            Plan critAir = valid("{\"intent\": \"EXPLAIN\", \"calls\": [{\"tool\": \"crit_air\", \"ref\": \"L1\"}]}", ANY);
            assertThat(critAir.intent()).isEqualTo(Plan.Intent.CRIT_AIR);
            assertThat(critAir.calls()).containsExactly(new Plan.CritAirOf(FIRST, null, null, null));
        }

        @Test
        @DisplayName("takes a no-answer only with a reason the planner may give, and a question from the list")
        void noAnswerAndClarify() throws Exception {
            assertThat(valid("{\"intent\": \"NO_ANSWER\", \"noAnswer\": \"OUT_OF_SCOPE\", \"calls\": null}", ANY).noAnswer())
                    .isEqualTo(Plan.Reason.OUT_OF_SCOPE);
            assertThat(invalid("{\"intent\": \"NO_ANSWER\", \"noAnswer\": \"NO_RESULTS\"}", ANY)).isEqualTo("noAnswer");
            assertThat(invalid("{\"intent\": \"NO_ANSWER\", \"noAnswer\": \"ADVICE\", \"calls\": [{\"tool\": \"search_help\"}]}", ANY))
                    .isEqualTo("calls");
            assertThat(valid("{\"intent\": \"CLARIFY\", \"clarify\": \"BUDGET\"}", ANY).clarify()).isEqualTo(Plan.Question.BUDGET);
            assertThat(invalid("{\"intent\": \"CLARIFY\", \"clarify\": \"What is your budget?\"}", ANY)).isEqualTo("clarify");
        }

        @Test
        @DisplayName("keeps a not-understood quotation only when the message contains it")
        void quotations() throws Exception {
            Plan plan = valid("""
                    {"intent": "CLARIFY", "clarify": "VEHICLE", "notUnderstood": ["première main", "toit ouvrant", 3]}""",
                    "Une voiture de Première  main");
            assertThat(plan.notUnderstood()).containsExactly("première main");
        }
    }

    @Nested
    class References_ {

        @Test
        @DisplayName("maps a reference to the id the server holds, and refuses one that is not in the table")
        void refs() throws Exception {
            Plan plan = valid("{\"intent\": \"EXPLAIN\", \"calls\": [{\"tool\": \"get_listing\", \"ref\": \"L2\"}]}", ANY);
            assertThat(plan.calls()).containsExactly(new Plan.OneListing(Plan.Tool.GET_LISTING, SECOND));

            assertThat(invalid("{\"intent\": \"EXPLAIN\", \"calls\": [{\"tool\": \"get_listing\", \"ref\": \"L3\"}]}", ANY))
                    .isEqualTo("calls[0].ref");
            assertThat(invalid("{\"intent\": \"EXPLAIN\", \"calls\": [{\"tool\": \"get_listing\", \"ref\": \"" + FIRST + "\"}]}", ANY))
                    .isEqualTo("calls[0].ref");
            assertThat(invalid("{\"intent\": \"EXPLAIN\", \"calls\": [{\"tool\": \"get_listing\", \"ref\": 1}]}", ANY))
                    .isEqualTo("calls[0].ref");
        }

        @Test
        @DisplayName("compares two or three distinct known listings, and nothing else")
        void compare() throws Exception {
            assertThat(valid("{\"intent\": \"COMPARE\", \"calls\": [{\"tool\": \"compare_listings\", \"refs\": [\"L2\", \"L1\"]}]}", ANY)
                    .calls()).containsExactly(new Plan.Compare(List.of(SECOND, FIRST)));
            for (String refs : List.of("[\"L1\"]", "[\"L1\", \"L1\"]", "[\"L1\", \"L9\"]", "\"L1,L2\"",
                    "[\"L1\", \"L2\", \"L1\", \"L2\"]")) {
                assertThat(invalid("{\"intent\": \"COMPARE\", \"calls\": [{\"tool\": \"compare_listings\", \"refs\": " + refs + "}]}", ANY))
                        .as(refs).isEqualTo("calls[0].refs");
            }
        }
    }

    @Nested
    class Financing {

        private Plan.Finance finance(String args) throws Exception {
            Plan plan = valid("{\"intent\": \"FINANCE\", \"calls\": [{\"tool\": \"simulate_financing\", " + args + "}]}", ANY);
            return (Plan.Finance) plan.calls().getFirst();
        }

        @Test
        @DisplayName("takes a listing, or a price in euros turned into cents, and the terms")
        void terms() throws Exception {
            assertThat(finance("\"ref\": \"L1\", \"downPaymentEuros\": 2000, \"months\": 60, \"ratePercent\": 4.5"))
                    .isEqualTo(new Plan.Finance(FIRST, null, 200_000L, 60, 4.5));
            assertThat(finance("\"amountEuros\": 15000"))
                    .isEqualTo(new Plan.Finance(null, 1_500_000L, null, null, null));
        }

        @Test
        @DisplayName("drops a duration not by year or out of 12–84, a rate out of 0–30 %, a negative down payment")
        void dropped() throws Exception {
            assertThat(finance("\"ref\": \"L1\", \"months\": 30, \"ratePercent\": 45, \"downPaymentEuros\": -5"))
                    .isEqualTo(new Plan.Finance(FIRST, null, null, null, null));
            assertThat(finance("\"ref\": \"L1\", \"months\": 96, \"ratePercent\": -1"))
                    .isEqualTo(new Plan.Finance(FIRST, null, null, null, null));
            // The wrong type is absent, never coerced.
            assertThat(finance("\"ref\": \"L1\", \"months\": \"48\", \"downPaymentEuros\": 1000.5"))
                    .isEqualTo(new Plan.Finance(FIRST, null, null, null, null));
        }

        @Test
        @DisplayName("refuses neither a listing nor a price, a price out of bounds, and an unknown listing")
        void refused() throws Exception {
            String base = "{\"intent\": \"FINANCE\", \"calls\": [{\"tool\": \"simulate_financing\", %s}]}";
            // Neither a price nor a code, and no page's or single listing to fall back on.
            assertThat(validator.validate(JSON.readTree(base.formatted("\"months\": 48")), ANY,
                    new References.Table(TABLE.references(), null), 2)).isEqualTo(new PlanValidator.Invalid("calls[0].amountEuros"));
            assertThat(invalid(base.formatted("\"amountEuros\": 50"), ANY)).isEqualTo("calls[0].amountEuros");
            assertThat(invalid(base.formatted("\"amountEuros\": 20000000"), ANY)).isEqualTo("calls[0].amountEuros");
            assertThat(invalid(base.formatted("\"ref\": \"L7\", \"amountEuros\": 10000"), ANY)).isEqualTo("calls[0].ref");
        }
    }

    @Nested
    class ValueAndCritAir {

        private static final String VALUE = """
                {"intent": "VALUE", "calls": [{"tool": "estimate_value", "make": "Peugeot", "model": "208",
                 "fuel": "PETROL", "powerHp": %s, "year": %s, "month": %s, "mileageKm": %s}]}""";

        @Test
        @DisplayName("needs the model, fuel, power, year and mileage in their bounds, and drops a bad month")
        void value() throws Exception {
            Plan.Value value = (Plan.Value) valid(VALUE.formatted(100, 2020, 13, 40000), ANY).calls().getFirst();
            assertThat(value).isEqualTo(new Plan.Value("Peugeot", "208", FuelType.PETROL, 100, 2020, null, 40000, null));

            assertThat(invalid(VALUE.formatted(5, 2020, 1, 40000), ANY)).isEqualTo("calls[0].powerHp");
            assertThat(invalid(VALUE.formatted(100, 1900, 1, 40000), ANY)).isEqualTo("calls[0].year");
            assertThat(invalid(VALUE.formatted(100, Year.now().getValue() + 2, 1, 40000), ANY)).isEqualTo("calls[0].year");
            assertThat(invalid(VALUE.formatted(100, 2020, 1, 2_000_000), ANY)).isEqualTo("calls[0].mileageKm");
            assertThat(invalid(VALUE.replace("PETROL", "OTHER").formatted(100, 2020, 1, 40000), ANY)).isEqualTo("calls[0].fuel");
        }

        @Test
        @DisplayName("reads a listing's Crit'Air, or a described car's from a fuel and a year")
        void critAir() throws Exception {
            String base = "{\"intent\": \"CRIT_AIR\", \"calls\": [{\"tool\": \"crit_air\", %s}]}";
            assertThat(valid(base.formatted("\"ref\": \"L1\""), ANY).calls())
                    .containsExactly(new Plan.CritAirOf(FIRST, null, null, null));
            assertThat(valid(base.formatted("\"fuel\": \"DIESEL\", \"year\": 2015, \"month\": 4"), ANY).calls())
                    .containsExactly(new Plan.CritAirOf(null, FuelType.DIESEL, 2015, 4));
            assertThat(invalid(base.formatted("\"fuel\": \"OTHER\", \"year\": 2015"), ANY)).isEqualTo("calls[0].fuel");
            assertThat(invalid(base.formatted("\"fuel\": \"DIESEL\", \"year\": 1900"), ANY)).isEqualTo("calls[0].year");
        }
    }

    @Nested
    class SearchAndHelp {

        @Test
        @DisplayName("takes a criteria object and a known sort, leaving the criteria to the smart search's validator")
        void search() throws Exception {
            Plan.Search search = (Plan.Search) valid("""
                    {"intent": "SEARCH", "calls": [{"tool": "search_listings", "criteria": {"make": "peugeot"}, "sort": "PRICE_ASC"}]}""",
                    ANY).calls().getFirst();
            assertThat(search.criteria().get("make").asText()).isEqualTo("peugeot");
            assertThat(search.sort()).isEqualTo(SearchSort.PRICE_ASC);
            assertThat(invalid("{\"intent\": \"SEARCH\", \"calls\": [{\"tool\": \"search_listings\", \"criteria\": \"peugeot\"}]}", ANY))
                    .isEqualTo("calls[0].criteria");
        }

        @Test
        @DisplayName("searches the help pages only with the user's own words")
        void help() throws Exception {
            String base = "{\"intent\": \"HELP\", \"calls\": [{\"tool\": \"search_help\", \"query\": %s}]}";
            assertThat(valid(base.formatted("\"supprimer compte\""), "Comment SUPPRIMER mon compte ?").calls())
                    .containsExactly(new Plan.Help("supprimer compte"));
            assertThat(invalid(base.formatted("\"supprimer annonce\""), "Comment supprimer mon compte ?"))
                    .isEqualTo("calls[0].query");
            // Another form of a word written is the user's word (second evaluation); another word is not.
            assertThat(valid(base.formatted("\"arrêter les mails d'alerte\""), "comment j'arrête les mails d'alerte ?").calls())
                    .containsExactly(new Plan.Help("arrêter les mails d'alerte"));
            assertThat(valid(base.formatted("\"annonce disparue\""), "Pourquoi mon annonce a disparu ?").calls())
                    .containsExactly(new Plan.Help("annonce disparue"));
            assertThat(invalid(base.formatted("\"vendre annonce\""), "Pourquoi mon annonce a disparu ?"))
                    .isEqualTo("calls[0].query");
            // The same first six letters, all the help search compares (fourth evaluation); four are not enough.
            assertThat(valid(base.formatted("\"signaliser annonce suspecte\""), "Comment signaler une annonce suspecte ?")
                    .calls()).containsExactly(new Plan.Help("signaliser annonce suspecte"));
            assertThat(invalid(base.formatted("\"signature annonce\""), "Comment signaler une annonce suspecte ?"))
                    .isEqualTo("calls[0].query");
            assertThat(invalid(base.formatted("\"" + "a ".repeat(101) + "\""), "a")).isEqualTo("calls[0].query");
            assertThat(invalid(base.formatted("null"), ANY)).isEqualTo("calls[0].query");
        }
    }

    /** The plans of the second evaluation read for what they mean (docs/assistant-plan.md, 12). */
    @Nested
    class AfterTheSecondEvaluation {

        private final UUID only = UUID.randomUUID();
        private final References.Table one = new References.Table(List.of(
                new References.Reference("L1", only, "Peugeot 208, 2021, 38000 km, 11890 EUR, PETROL, MANUAL")), "L1");
        private final References.Table none = new References.Table(List.of(), null);
        private final References.Table several = new References.Table(List.of(
                new References.Reference("L1", FIRST, "Tesla Model 3, 2021, 50000 km, 24990 EUR, ELECTRIC, AUTOMATIC"),
                new References.Reference("L2", SECOND, "Tesla Model Y, 2022, 30000 km, 32990 EUR, ELECTRIC, AUTOMATIC")), null);

        private PlanValidator.Result check(String plan, String message, References.Table table) throws Exception {
            return validator.validate(JSON.readTree(plan), message, table, 2);
        }

        @Test
        @DisplayName("reads EXPLAIN with a lone crit_air as the Crit'Air")
        void intentOfTheCalls() throws Exception {
            Plan plan = ((PlanValidator.Valid) check("""
                    {"intent": "EXPLAIN", "calls": [{"tool": "crit_air", "fuel": "DIESEL", "year": 2011, "month": 1}]}""",
                    "Un diesel de janvier 2011, c'est quelle vignette ?", none)).plan();
            assertThat(plan.intent()).isEqualTo(Plan.Intent.CRIT_AIR);
            assertThat(plan.calls()).containsExactly(new Plan.CritAirOf(null, FuelType.DIESEL, 2011, 1));
            // A call the intent does not use at all is still a plan at odds with itself.
            assertThat(check("{\"intent\": \"SEARCH\", \"calls\": [{\"tool\": \"crit_air\", \"ref\": \"L1\"}]}", ANY, one))
                    .isEqualTo(new PlanValidator.Invalid("calls[0].tool"));
        }

        @Test
        @DisplayName("runs a listing intent with no call on the listing meant, or asks the planner's question")
        void noCall() throws Exception {
            assertThat(((PlanValidator.Valid) check("{\"intent\": \"FINANCE\", \"calls\": [], \"clarify\": \"BUDGET\"}",
                    "Ça ferait combien par mois ?", one)).plan().calls())
                    .containsExactly(new Plan.Finance(only, null, null, null, null));
            assertThat(((PlanValidator.Valid) check("{\"intent\": \"COMPARE\", \"calls\": [], \"clarify\": \"WHICH_LISTING\"}",
                    "Compare les deux premières", one)).plan().calls())
                    .containsExactly(new Plan.TooFewToCompare(List.of(only)));
            // No listing meant: the question the planner asked.
            assertThat(((PlanValidator.Valid) check("{\"intent\": \"FINANCE\", \"clarify\": \"BUDGET\"}", ANY, several))
                    .plan().clarify()).isEqualTo(Plan.Question.BUDGET);
            assertThat(check("{\"intent\": \"FINANCE\"}", ANY, several)).isEqualTo(new PlanValidator.Invalid("calls"));
        }

        @Test
        @DisplayName("asks for the car when a valuation or a described car's Crit'Air lacks a detail")
        void detailsMissing() throws Exception {
            Plan value = ((PlanValidator.Valid) check("""
                    {"intent": "VALUE", "calls": [{"tool": "estimate_value", "make": "Peugeot", "model": "208"}]}""",
                    "Ma 208, elle vaut combien ?", none)).plan();
            assertThat(value.intent()).isEqualTo(Plan.Intent.CLARIFY);
            assertThat(value.clarify()).isEqualTo(Plan.Question.VEHICLE);
            assertThat(((PlanValidator.Valid) check("{\"intent\": \"CRIT_AIR\", \"calls\": [{\"tool\": \"crit_air\", \"year\": 2015}]}",
                    ANY, none)).plan().clarify()).isEqualTo(Plan.Question.VEHICLE);
            // With no detail at all and a listing meant, it is that listing's.
            assertThat(((PlanValidator.Valid) check("{\"intent\": \"CRIT_AIR\", \"calls\": [{\"tool\": \"crit_air\"}]}", ANY, one))
                    .plan().calls()).containsExactly(new Plan.CritAirOf(only, null, null, null));
        }

        @Test
        @DisplayName("finances the listing whose price was copied, among several, when the message has another number")
        void priceCopiedAmongSeveral() throws Exception {
            String copied = "{\"intent\": \"FINANCE\", \"calls\": [{\"tool\": \"simulate_financing\", \"amountEuros\": 24990, \"months\": 60}]}";
            assertThat(((PlanValidator.Valid) check(copied, "Combien par mois pour la première sur 5 ans ?", several)).plan().calls())
                    .containsExactly(new Plan.Finance(FIRST, null, null, 60, null));
            // Written by the user, in any of the usual ways: their amount.
            for (String message : List.of("Et pour 24 990 € sur 5 ans ?", "Pour 24990 euros", "Pour 24.990 €")) {
                assertThat(((PlanValidator.Valid) check(copied, message, several)).plan().calls()).as(message)
                        .containsExactly(new Plan.Finance(null, 2_499_000L, null, 60, null));
            }
            assertThat(((PlanValidator.Valid) check(copied.replace("24990", "25000"), "Pour 25k sur 5 ans", several)).plan().calls())
                    .containsExactly(new Plan.Finance(null, 2_500_000L, null, 60, null));
        }
    }

    /** The fixes after the first trial on Groq (docs/assistant-plan.md, 12). */
    @Nested
    class AfterTheFirstTrial {

        private final UUID only = UUID.randomUUID();
        private final References.Table one = new References.Table(List.of(
                new References.Reference("L1", only, "Peugeot 208, 2021, 38000 km, 11890 EUR, PETROL, MANUAL")), null);
        private final References.Table none = new References.Table(List.of(), null);

        private PlanValidator.Result check(String plan, String message, References.Table table) throws Exception {
            return validator.validate(JSON.readTree(plan), message, table, 2);
        }

        @Test
        @DisplayName("finances the only listing known, or the page's, when no listing is named (bug 1)")
        void implicitListing() throws Exception {
            String finance = "{\"intent\": \"FINANCE\", \"calls\": [{\"tool\": \"simulate_financing\", \"downPaymentEuros\": 2000, \"months\": 48}]}";

            assertThat(check(finance, "Combien par mois sur 4 ans avec 2 000 € d'apport ?", one))
                    .isEqualTo(new PlanValidator.Valid(new Plan(Plan.Intent.FINANCE,
                            List.of(new Plan.Finance(only, null, 200_000L, 48, null)), null, null, List.of())));
            // Two listings and no page: which one is not for the server to guess.
            assertThat(check(finance, ANY, new References.Table(TABLE.references(), null)))
                    .isEqualTo(new PlanValidator.Invalid("calls[0].amountEuros"));
            // The page's listing, among several.
            assertThat(((PlanValidator.Valid) check(finance, ANY, TABLE)).plan().calls())
                    .containsExactly(new Plan.Finance(FIRST, null, 200_000L, 48, null));
            assertThat(((PlanValidator.Valid) check("{\"intent\": \"EXPLAIN\", \"calls\": [{\"tool\": \"get_listing\"}]}", ANY, one))
                    .plan().calls()).containsExactly(new Plan.OneListing(Plan.Tool.GET_LISTING, only));
            assertThat(((PlanValidator.Valid) check("{\"intent\": \"CRIT_AIR\", \"calls\": [{\"tool\": \"crit_air\"}]}", ANY, one))
                    .plan().calls()).containsExactly(new Plan.CritAirOf(only, null, null, null));
        }

        @Test
        @DisplayName("reads a listing code written loosely, and a blank one as none (first evaluation)")
        void looseCodes() throws Exception {
            for (String ref : List.of("\"l1\"", "\" L 1 \"")) {
                assertThat(((PlanValidator.Valid) check("{\"intent\": \"EXPLAIN\", \"calls\": [{\"tool\": \"get_listing\", \"ref\": "
                        + ref + "}]}", ANY, one)).plan().calls()).as(ref).containsExactly(new Plan.OneListing(Plan.Tool.GET_LISTING, only));
            }
            // Blank: no code, so the listing meant, here the only one.
            assertThat(((PlanValidator.Valid) check("{\"intent\": \"SIMILAR\", \"calls\": [{\"tool\": \"similar_listings\", \"ref\": \" \"}]}",
                    ANY, one)).plan().calls()).containsExactly(new Plan.OneListing(Plan.Tool.SIMILAR_LISTINGS, only));
            // A code that names nothing is still refused.
            assertThat(check("{\"intent\": \"EXPLAIN\", \"calls\": [{\"tool\": \"get_listing\", \"ref\": \"L2\"}]}", ANY, one))
                    .isEqualTo(new PlanValidator.Invalid("calls[0].ref"));
            assertThat(((PlanValidator.Valid) check("{\"intent\": \"COMPARE\", \"calls\": [{\"tool\": \"compare_listings\", \"refs\": [\"l1\", \"L2 \"]}]}",
                    ANY, TABLE)).plan().calls()).containsExactly(new Plan.Compare(List.of(FIRST, SECOND)));
        }

        @Test
        @DisplayName("finances the listing meant, not a price the user never wrote (first evaluation)")
        void priceNotWritten() throws Exception {
            String copied = "{\"intent\": \"FINANCE\", \"calls\": [{\"tool\": \"simulate_financing\", \"amountEuros\": 11890}]}";
            // « Ça ferait combien par mois ? » on the listing's page: the model copied its price from the label.
            assertThat(((PlanValidator.Valid) check(copied, "Ça ferait combien par mois ?", one)).plan().calls())
                    .containsExactly(new Plan.Finance(only, null, null, null, null));
            // A price the user wrote is theirs, listing or not.
            assertThat(((PlanValidator.Valid) check(copied, "Et pour 11 890 € ?", one)).plan().calls())
                    .containsExactly(new Plan.Finance(null, 1_189_000L, null, null, null));
            // No listing meant: the amount stands, whoever wrote it.
            assertThat(((PlanValidator.Valid) check(copied, "Combien par mois ?", none)).plan().calls())
                    .containsExactly(new Plan.Finance(null, 1_189_000L, null, null, null));
            // An amount in words is not the listing's price: it stands.
            assertThat(((PlanValidator.Valid) check(copied.replace("11890", "15000"), "Pour quinze mille euros ?", one)).plan().calls())
                    .containsExactly(new Plan.Finance(null, 1_500_000L, null, null, null));
        }

        @Test
        @DisplayName("has no clarifying question about financing terms: the simulator has defaults (bug 1)")
        void noFinancingQuestion() throws Exception {
            assertThat(check("{\"intent\": \"CLARIFY\", \"clarify\": \"FINANCING_TERMS\"}", ANY, one))
                    .isEqualTo(new PlanValidator.Invalid("clarify"));
        }

        @Test
        @DisplayName("turns a comparison with fewer than two listings known into the 'only one' answer (bug 3)")
        void tooFewToCompare() throws Exception {
            String compare = "{\"intent\": \"COMPARE\", \"calls\": [{\"tool\": \"compare_listings\", \"refs\": [\"L1\", \"L2\"]}]}";
            assertThat(((PlanValidator.Valid) check(compare, "Compare les deux premières", one)).plan().calls())
                    .containsExactly(new Plan.TooFewToCompare(List.of(only)));
            assertThat(((PlanValidator.Valid) check(compare, "Compare les deux premières", none)).plan().calls())
                    .containsExactly(new Plan.TooFewToCompare(List.of()));

            // And when the planner asks "which listing?" to a comparison it cannot make.
            Plan asked = ((PlanValidator.Valid) check("{\"intent\": \"CLARIFY\", \"clarify\": \"WHICH_LISTING\"}",
                    "Compare les deux premières", one)).plan();
            assertThat(asked.intent()).isEqualTo(Plan.Intent.COMPARE);
            assertThat(asked.calls()).containsExactly(new Plan.TooFewToCompare(List.of(only)));
            // Not a comparison: the question stands.
            assertThat(((PlanValidator.Valid) check("{\"intent\": \"CLARIFY\", \"clarify\": \"WHICH_LISTING\"}",
                    "Et celle en diesel ?", one)).plan().clarify()).isEqualTo(Plan.Question.WHICH_LISTING);
        }

        @Test
        @DisplayName("compares the two or three listings known when the planner names none")
        void compareTheKnown() throws Exception {
            assertThat(((PlanValidator.Valid) check("{\"intent\": \"COMPARE\", \"calls\": [{\"tool\": \"compare_listings\"}]}",
                    "Compare-les", new References.Table(TABLE.references(), null))).plan().calls())
                    .containsExactly(new Plan.Compare(List.of(FIRST, SECOND)));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"12", "24", "36", "48", "60", "72", "84"})
    @DisplayName("lets through only durations the financing tool accepts")
    void durationsInsideTheTool(String months) throws Exception {
        Plan.Finance finance = (Plan.Finance) valid("""
                {"intent": "FINANCE", "calls": [{"tool": "simulate_financing", "ref": "L1", "months": %s}]}""".formatted(months),
                ANY).calls().getFirst();
        assertThat(finance.months()).isBetween(CreditFormula.MIN_MONTHS, CreditFormula.MAX_MONTHS);
        assertThat(finance.months() % 12).isZero();
    }

    @Test
    @DisplayName("has bounds inside the tools' own, so a valid plan never makes a tool throw")
    void boundsInsideTheTools() {
        assertThat(PlanValidator.MIN_AMOUNT_EUROS * 100).isGreaterThanOrEqualTo(FinancingTool.MIN_AMOUNT);
        assertThat(PlanValidator.MAX_AMOUNT_EUROS * 100).isLessThanOrEqualTo(FinancingTool.MAX_AMOUNT);
        assertThat(PlanValidator.MIN_POWER_HP).isGreaterThanOrEqualTo(ValuationTool.MIN_POWER_HP);
        assertThat(PlanValidator.MAX_POWER_HP).isLessThanOrEqualTo(ValuationTool.MAX_POWER_HP);
        assertThat(PlanValidator.MIN_YEAR).isGreaterThanOrEqualTo(ValuationTool.MIN_YEAR);
        assertThat(PlanValidator.MAX_MILEAGE_KM).isLessThanOrEqualTo(ValuationTool.MAX_MILEAGE_KM);
        assertThat(PlanValidator.MAX_CALLS).isEqualTo(3);
        assertThat(CompareListingsTool.MAX_LISTINGS).isEqualTo(3);
    }

    @Test
    @DisplayName("never coerces: a string where a number belongs is absent")
    void noCoercion() throws Exception {
        JsonNode plan = JSON.readTree("""
                {"intent": "FINANCE", "calls": [{"tool": "simulate_financing", "amountEuros": "15000"}]}""");
        assertThat(validator.validate(plan, ANY, TABLE, 2)).isEqualTo(new PlanValidator.Invalid("calls[0].amountEuros"));
    }

    /** What a follow-up leaves out, read from the conversation's memory: the third evaluation. */
    @Nested
    class FromTheMemory {

        private static final References.Table NONE = new References.Table(List.of(), null);
        private static final TurnRequest.Car CAR_208 = new TurnRequest.Car(null, "208", FuelType.PETROL, 100, 2020,
                null, 40_000);

        private final PlanValidator catalogue = new PlanValidator(word -> switch (word) {
            case "golf" -> java.util.Optional.of("Golf");
            case "3008" -> java.util.Optional.of("3008");
            default -> java.util.Optional.empty();
        });

        private Plan read(PlanValidator with, String plan, String message, ConversationMemory.Memory memory)
                throws Exception {
            PlanValidator.Result result = with.validate(JSON.readTree(plan), message, NONE, 2, memory);
            assertThat(result).isInstanceOf(PlanValidator.Valid.class);
            return ((PlanValidator.Valid) result).plan();
        }

        private static ConversationMemory.Memory searched(String criteria) throws Exception {
            return new ConversationMemory.Memory((com.fasterxml.jackson.databind.node.ObjectNode) JSON.readTree(criteria),
                    null);
        }

        @Test
        @DisplayName("reads a search with no criteria as the one model the message names, when the catalogue knows it")
        void emptySearchNamedModel() throws Exception {
            Plan.Search search = (Plan.Search) read(catalogue, """
                    {"intent": "SEARCH", "calls": [{"tool": "search_listings", "criteria": {}, "sort": "NEWEST"}]}""",
                    "Une Golf", searched("{\"model\": \"3008\", \"gearbox\": [\"AUTOMATIC\"]}")).calls().getFirst();
            assertThat(search.criteria()).isEqualTo(JSON.readTree("{\"model\": \"Golf\"}"));
            assertThat(search.sort()).isEqualTo(SearchSort.NEWEST);
        }

        @Test
        @DisplayName("reads a search with no criteria, naming no model, as the last search with the order asked")
        void emptySearchResorted() throws Exception {
            Plan.Search search = (Plan.Search) read(catalogue, """
                    {"intent": "SEARCH", "calls": [{"tool": "search_listings", "criteria": {"model": null, "gearbox": []},
                     "sort": "PRICE_ASC"}]}""",
                    "la moins chère d'abord", searched("{\"model\": \"3008\", \"gearbox\": [\"AUTOMATIC\"]}"))
                    .calls().getFirst();
            assertThat(search.criteria()).isEqualTo(JSON.readTree("{\"model\": \"3008\", \"gearbox\": [\"AUTOMATIC\"]}"));
            assertThat(search.sort()).isEqualTo(SearchSort.PRICE_ASC);
        }

        @Test
        @DisplayName("keeps criteria the planner wrote, and an empty search with nothing remembered, as they are")
        void criteriaKept() throws Exception {
            Plan.Search written = (Plan.Search) read(catalogue, """
                    {"intent": "SEARCH", "calls": [{"tool": "search_listings", "criteria": {"priceMax": 15000}}]}""",
                    "moins de 15 000 €", searched("{\"model\": \"Golf\"}")).calls().getFirst();
            assertThat(written.criteria()).isEqualTo(JSON.readTree("{\"priceMax\": 15000}"));
            Plan.Search everything = (Plan.Search) read(catalogue, """
                    {"intent": "SEARCH", "calls": [{"tool": "search_listings", "criteria": {}}]}""",
                    "Montre-moi les annonces", ConversationMemory.Memory.NONE).calls().getFirst();
            assertThat(everything.criteria()).isEqualTo(JSON.readTree("{}"));
        }

        @Test
        @DisplayName("takes the listing in focus as the one meant, among several and with no page open")
        void focusListing() throws Exception {
            References.Table two = new References.Table(TABLE.references(), null);
            PlanValidator.Result result = validator.validate(JSON.readTree("""
                    {"intent": "FINANCE", "calls": [{"tool": "simulate_financing", "months": 48}]}"""),
                    "Combien par mois sur 4 ans ?", two, 2, new ConversationMemory.Memory(null, null, SECOND));
            assertThat(((PlanValidator.Valid) result).plan().calls())
                    .containsExactly(new Plan.Finance(SECOND, null, null, 48, null));
            // An open page still comes first; a focus not among the listings is no listing.
            assertThat(((PlanValidator.Valid) validator.validate(JSON.readTree("""
                    {"intent": "FINANCE", "calls": [{"tool": "simulate_financing"}]}"""), ANY, TABLE, 2,
                    new ConversationMemory.Memory(null, null, SECOND))).plan().calls())
                    .containsExactly(new Plan.Finance(FIRST, null, null, null, null));
            assertThat(validator.validate(JSON.readTree("""
                    {"intent": "FINANCE", "calls": [{"tool": "simulate_financing"}]}"""), ANY, two, 2,
                    new ConversationMemory.Memory(null, null, UUID.randomUUID())))
                    .isEqualTo(new PlanValidator.Invalid("calls[0].amountEuros"));
        }

        @Test
        @DisplayName("takes a Crit'Air's absent fuel and year from the car last described, not the question VEHICLE")
        void critAirOfTheCar() throws Exception {
            Plan plan = read(validator, """
                    {"intent": "CRIT_AIR", "calls": [{"tool": "crit_air"}]}""", "Et sa Crit'Air ?",
                    new ConversationMemory.Memory(null, CAR_208));
            assertThat(plan.calls()).containsExactly(new Plan.CritAirOf(null, FuelType.PETROL, 2020, null));
            // A fuel written is the user's; the year still the car's.
            Plan diesel = read(validator, """
                    {"intent": "CRIT_AIR", "calls": [{"tool": "crit_air", "fuel": "DIESEL"}]}""", "Et en diesel ?",
                    new ConversationMemory.Memory(null, CAR_208));
            assertThat(diesel.calls()).containsExactly(new Plan.CritAirOf(null, FuelType.DIESEL, 2020, null));
            // No car remembered: still the question.
            assertThat(read(validator, """
                    {"intent": "CRIT_AIR", "calls": [{"tool": "crit_air"}]}""", "Et sa Crit'Air ?",
                    ConversationMemory.Memory.NONE).clarify()).isEqualTo(Plan.Question.VEHICLE);
        }

        @Test
        @DisplayName("takes a valuation's absent details from the car last described, unless it names another model")
        void valueOfTheCar() throws Exception {
            Plan plan = read(validator, """
                    {"intent": "VALUE", "calls": [{"tool": "estimate_value", "mileageKm": 80000}]}""",
                    "Et avec 80 000 km ?", new ConversationMemory.Memory(null, CAR_208));
            assertThat(plan.calls()).containsExactly(new Plan.Value(null, "208", FuelType.PETROL, 100, 2020, null,
                    80_000, null));
            assertThat(read(validator, """
                    {"intent": "VALUE", "calls": [{"tool": "estimate_value", "model": "Clio", "year": 2015}]}""",
                    "Et une Clio de 2015 ?", new ConversationMemory.Memory(null, CAR_208)).clarify())
                    .isEqualTo(Plan.Question.VEHICLE);
        }
    }

    /** The held-out run's two plans the server could read for what they mean. */
    @Nested
    class AfterTheHeldOutRun {

        @ParameterizedTest
        @ValueSource(strings = {"LOA", "LLD", "loa"})
        @DisplayName("reads a kind of lease written as the offer as a lease of that kind, once in the list")
        void leasingKindAsOffer(String kind) throws Exception {
            Plan.Search search = (Plan.Search) valid("""
                    {"intent": "SEARCH", "calls": [{"tool": "search_listings",
                     "criteria": {"offer": "%s", "leasingType": ["%s"], "make": null}}]}""".formatted(kind, kind.toUpperCase()),
                    "Je veux louer une voiture").calls().getFirst();
            assertThat(search.criteria()).isEqualTo(JSON.readTree("""
                    {"offer": "LEASING", "leasingType": ["%s"], "make": null}""".formatted(kind.toUpperCase())));
        }

        @Test
        @DisplayName("adds the kind when the list lacks it, and leaves a real offer as it is")
        void leasingKindAdded() throws Exception {
            Plan.Search added = (Plan.Search) valid("""
                    {"intent": "SEARCH", "calls": [{"tool": "search_listings", "criteria": {"offer": "LLD"}}]}""",
                    "une LLD").calls().getFirst();
            assertThat(added.criteria()).isEqualTo(JSON.readTree("{\"offer\": \"LEASING\", \"leasingType\": [\"LLD\"]}"));
            Plan.Search sale = (Plan.Search) valid("""
                    {"intent": "SEARCH", "calls": [{"tool": "search_listings", "criteria": {"offer": "SALE", "model": "208"}}]}""",
                    "une 208 à vendre").calls().getFirst();
            assertThat(sale.criteria()).isEqualTo(JSON.readTree("{\"offer\": \"SALE\", \"model\": \"208\"}"));
        }

        @Test
        @DisplayName("reads a valuation with no call as the question VEHICLE, or the car described when there is one")
        void valuationWithNoCall() throws Exception {
            assertThat(valid("{\"intent\": \"VALUE\", \"calls\": [], \"clarify\": \"VEHICLE\"}", "Combien vaut ma voiture ?")
                    .clarify()).isEqualTo(Plan.Question.VEHICLE);
            assertThat(valid("{\"intent\": \"VALUE\"}", "Combien vaut ma voiture ?").clarify()).isEqualTo(Plan.Question.VEHICLE);
            PlanValidator.Result described = validator.validate(JSON.readTree("{\"intent\": \"VALUE\", \"calls\": []}"),
                    "Et elle vaut combien ?", TABLE, 2, new ConversationMemory.Memory(null,
                            new TurnRequest.Car(null, "208", FuelType.PETROL, 100, 2020, null, 40_000)));
            assertThat(((PlanValidator.Valid) described).plan().calls())
                    .containsExactly(new Plan.Value(null, "208", FuelType.PETROL, 100, 2020, null, 40_000, null));
        }

        @Test
        @DisplayName("reads any intent with no call and a question of the planner's as that question")
        void questionWithNoCall() throws Exception {
            assertThat(valid("{\"intent\": \"SEARCH\", \"calls\": [], \"clarify\": \"BUDGET\"}", "Une voiture pas chère")
                    .clarify()).isEqualTo(Plan.Question.BUDGET);
            // With neither a call nor a question, still a plan that cannot be followed.
            assertThat(invalid("{\"intent\": \"SEARCH\", \"calls\": []}", "Une voiture")).isEqualTo("calls");
        }
    }

    /** The Android live test: a plan on listings that the message did not ask for. */
    @Nested
    class AfterTheAndroidLiveTest {

        private final UUID third = UUID.randomUUID();
        /** Three listings shown, the second explained and financed: in focus, no page open. */
        private final References.Table shown = new References.Table(List.of(
                TABLE.references().get(0), TABLE.references().get(1),
                new References.Reference("L3", third, "Renault Clio, 2019, 62500 km, 10900 EUR, PETROL, MANUAL")), null);
        private final ConversationMemory.Memory focused = new ConversationMemory.Memory(null, null, SECOND);
        private static final String AGAIN = """
                {"intent": "EXPLAIN", "calls": [{"tool": "get_listing", "ref": "L2"},
                 {"tool": "simulate_financing", "ref": "L2", "months": 48, "downPaymentEuros": 2000}]}""";

        private Plan read(String plan, String message) throws Exception {
            return ((PlanValidator.Valid) validator.validate(JSON.readTree(plan), message, shown, 2, focused)).plan();
        }

        @ParameterizedTest
        @ValueSource(strings = {"Je cherche", "Bonjour", "je cherche une voiture"})
        @DisplayName("asks which car to a message that names none and asks nothing, though the plan repeats the listing in focus")
        void nothingAsked(String message) throws Exception {
            Plan plan = read(AGAIN, message);
            assertThat(plan.intent()).isEqualTo(Plan.Intent.CLARIFY);
            assertThat(plan.clarify()).isEqualTo(Plan.Question.WHAT_CAR);
            assertThat(plan.calls()).isEmpty();
            // Another listing than the one in focus, or a comparison, the same.
            assertThat(read("{\"intent\": \"FINANCE\", \"calls\": [{\"tool\": \"simulate_financing\", \"ref\": \"L3\"}]}",
                    message).clarify()).isEqualTo(Plan.Question.WHAT_CAR);
            assertThat(read("{\"intent\": \"COMPARE\", \"calls\": [{\"tool\": \"compare_listings\", \"refs\": [\"L1\", \"L2\"]}]}",
                    message).clarify()).isEqualTo(Plan.Question.WHAT_CAR);
        }

        @Test
        @DisplayName("asks which listing to a question about one that is not the listing meant and names none")
        void whichListing() throws Exception {
            Plan plan = read("{\"intent\": \"FINANCE\", \"calls\": [{\"tool\": \"simulate_financing\", \"ref\": \"L3\"}]}",
                    "Combien par mois ?");
            assertThat(plan.intent()).isEqualTo(Plan.Intent.CLARIFY);
            assertThat(plan.clarify()).isEqualTo(Plan.Question.WHICH_LISTING);
        }

        @ParameterizedTest
        @ValueSource(strings = {"Et sur 5 ans ?", "Combien par mois avec 2000 € d'apport", "Et sa vignette",
                "Elle a combien de km ?", "Des annonces similaires ?"})
        @DisplayName("follows a plan on the listing in focus for a question that leaves it unnamed")
        void followUpOnTheFocus(String message) throws Exception {
            assertThat(read(AGAIN, message).intent()).isEqualTo(Plan.Intent.EXPLAIN);
        }

        @ParameterizedTest
        @ValueSource(strings = {"Explique-moi la troisième", "Et L3", "Et la Clio", "celle à 10900 €", "Et celle-ci",
                "La dernière"})
        @DisplayName("follows a plan on any listing the message points at: a rank, a code, its model, its price, a demonstrative")
        void pointedAt(String message) throws Exception {
            Plan plan = read("{\"intent\": \"EXPLAIN\", \"calls\": [{\"tool\": \"get_listing\", \"ref\": \"L3\"}]}", message);
            assertThat(plan.calls()).containsExactly(new Plan.OneListing(Plan.Tool.GET_LISTING, third));
        }

        @Test
        @DisplayName("follows a comparison asked for, and a plan on the page's listing")
        void comparedAndPage() throws Exception {
            assertThat(read("{\"intent\": \"COMPARE\", \"calls\": [{\"tool\": \"compare_listings\", \"refs\": [\"L1\", \"L3\"]}]}",
                    "Compare-les").intent()).isEqualTo(Plan.Intent.COMPARE);
            References.Table page = new References.Table(shown.references(), "L3");
            assertThat(((PlanValidator.Valid) validator.validate(JSON.readTree(
                    "{\"intent\": \"CRIT_AIR\", \"calls\": [{\"tool\": \"crit_air\"}]}"), "Quelle vignette ?", page, 2,
                    focused)).plan().calls()).containsExactly(new Plan.CritAirOf(third, null, null, null));
        }

        @Test
        @DisplayName("knows the listing meant for a refusal: the page's, else the one in focus, else the only one shown")
        void meant() {
            assertThat(PlanValidator.meant(new References.Table(shown.references(), "L3"), SECOND)).isEqualTo(third);
            assertThat(PlanValidator.meant(shown, SECOND)).isEqualTo(SECOND);
            assertThat(PlanValidator.meant(shown, null)).isNull();
            assertThat(PlanValidator.meant(new References.Table(List.of(shown.references().get(2)), null), null))
                    .isEqualTo(third);
        }
    }
}
