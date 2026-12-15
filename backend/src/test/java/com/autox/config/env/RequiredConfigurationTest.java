package com.autox.config.env;

import static org.assertj.core.api.Assertions.assertThat;

import com.autox.config.env.MissingConfigurationException.Finding;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

/**
 * The fail-fast configuration check, and the message it produces.
 *
 * <p>Tested against a synthetic environment rather than by starting the application, which
 * is both faster and the only way to assert on the <em>message</em> — the message being the
 * entire point. What it replaces was
 * {@code java.lang.IllegalArgumentException: 'url' must start with "jdbc"} at the end of a
 * hundred and fifty lines, and later
 * {@code FATAL: password authentication failed for user "autox"}: two errors that blame
 * Hikari and PostgreSQL for a variable nobody set.
 */
class RequiredConfigurationTest {

    /** An environment with everything required present and valid. */
    private static Map<String, Object> validConfiguration() {
        Map<String, Object> properties = new HashMap<>();
        properties.put("spring.datasource.url", "jdbc:postgresql://localhost:5433/autox");
        properties.put("spring.datasource.password", "a-password");
        properties.put("autox.auth.jwt-secret", "a-signing-key-of-at-least-32-bytes-length");
        properties.put("autox.storage.access-key", "an-access-key");
        properties.put("autox.storage.secret-key", "a-secret-key");
        properties.put("autox.detection.contact-key", "a-contact-key-of-at-least-32-bytes-long");
        return properties;
    }

    private static StandardEnvironment environmentWith(Map<String, Object> properties) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test", properties));
        return environment;
    }

    private static Map<String, Object> brevoConfiguration() {
        Map<String, Object> properties = validConfiguration();
        properties.put("autox.mail.provider", "brevo");
        properties.put("autox.mail.api-key", "a-key");
        properties.put("autox.mail.from-address", "sender@example.com");
        properties.put("autox.mail.from-name", "AutoX");
        properties.put("autox.mail.site-url", "https://example.com");
        return properties;
    }

    @Test
    @DisplayName("the mail settings are not needed with the logging sender, or with none named")
    void mailSettingsNotNeededByDefault() {
        Map<String, Object> properties = validConfiguration();
        assertThat(RequiredConfigurationEnvironmentPostProcessor.inspect(environmentWith(properties))).isEmpty();

        properties.put("autox.mail.provider", "log");
        properties.put("autox.mail.api-key", "");
        assertThat(RequiredConfigurationEnvironmentPostProcessor.inspect(environmentWith(properties))).isEmpty();
    }

    @Test
    @DisplayName("brevo with everything set passes")
    void brevoConfigured() {
        assertThat(RequiredConfigurationEnvironmentPostProcessor.inspect(environmentWith(brevoConfiguration())))
                .isEmpty();
    }

    @Test
    @DisplayName("brevo requires the key, the sender and the site, each named, whether missing or blank")
    void brevoRequiresItsSettings() {
        Map<String, Object> missing = brevoConfiguration();
        missing.remove("autox.mail.api-key");
        missing.put("autox.mail.from-address", "");
        missing.put("autox.mail.from-name", " ");
        missing.put("autox.mail.site-url", "");

        List<Finding> findings = RequiredConfigurationEnvironmentPostProcessor.inspect(environmentWith(missing));

        assertThat(findings).extracting(finding -> finding.setting().variable()).containsExactlyInAnyOrder(
                "AUTOX_MAIL_API_KEY", "AUTOX_MAIL_FROM", "AUTOX_MAIL_FROM_NAME", "AUTOX_SITE_URL");
    }

    @Test
    @DisplayName("a mail provider the application does not know is reported, not left to fail as a missing bean")
    void unknownMailProvider() {
        Map<String, Object> properties = validConfiguration();
        properties.put("autox.mail.provider", "brevo ");

        List<Finding> findings = RequiredConfigurationEnvironmentPostProcessor.inspect(environmentWith(properties));

        assertThat(findings).singleElement().satisfies(finding -> {
            assertThat(finding.setting().variable()).isEqualTo("AUTOX_MAIL_PROVIDER");
            assertThat(finding.problem()).isEqualTo(Finding.Problem.MALFORMED);
        });
    }

    @Test
    @DisplayName("a fully configured environment produces no findings")
    void fullyConfiguredPasses() {
        assertThat(RequiredConfigurationEnvironmentPostProcessor.inspect(
                environmentWith(validConfiguration())))
                .isEmpty();
    }

    @Test
    @DisplayName("an unresolved placeholder counts as not set")
    void unresolvedPlaceholderIsMissing() {
        // The actual root cause. application.yml wires these to ${AUTOX_*} with no default,
        // and when the variable is absent Spring returns the placeholder TEXT — not null,
        // not an exception. That literal then travels on as if it were a value, which is
        // how "${AUTOX_DB_PASSWORD}" ended up being offered to PostgreSQL as a password.
        Map<String, Object> properties = validConfiguration();
        properties.put("spring.datasource.password", "${AUTOX_DB_PASSWORD}");
        properties.put("autox.auth.jwt-secret", "${AUTOX_JWT_SECRET}");

        List<Finding> findings =
                RequiredConfigurationEnvironmentPostProcessor.inspect(environmentWith(properties));

        assertThat(findings).extracting(finding -> finding.setting().variable())
                .containsExactly("AUTOX_DB_PASSWORD", "AUTOX_JWT_SECRET");
        assertThat(findings).allMatch(finding -> finding.problem() == Finding.Problem.MISSING);
    }

    @Test
    @DisplayName("an awkward but placeholder-free credential is left alone")
    void unusualCharactersAreFine() {
        // The comparison is against the exact placeholder for that variable, not a search
        // for a dollar sign: reporting a correctly-set credential as missing would be a
        // worse bug than the one being fixed.
        Map<String, Object> properties = validConfiguration();
        properties.put("spring.datasource.password", "p$w0rd#with@odd~chars");

        assertThat(RequiredConfigurationEnvironmentPostProcessor.inspect(environmentWith(properties)))
                .isEmpty();
    }

    @Test
    @DisplayName("a credential containing ${ cannot be used at all — and that is Spring, not this check")
    void dollarBraceInACredentialIsAnUnusableValue() {
        // Worth a test because it is a real constraint on what a developer may put in .env,
        // and it is invisible until it bites. Spring resolves nested placeholders inside
        // every property value, so a password of literally p${ass}word makes
        // environment.getProperty() throw — it is trying to expand ${ass}. Nothing here can
        // rescue that: the value is unusable before this check ever sees it.
        //
        // So it is reported as not set, which is the least misleading of the available
        // answers, and .env.example warns against the character sequence.
        Map<String, Object> properties = validConfiguration();
        properties.put("spring.datasource.password", "p${ass}word");

        assertThat(RequiredConfigurationEnvironmentPostProcessor.inspect(environmentWith(properties)))
                .extracting(finding -> finding.setting().variable())
                .containsExactly("AUTOX_DB_PASSWORD");
    }

    @Test
    @DisplayName("an empty value is reported as set-but-empty, not as missing")
    void blankIsDistinguishedFromMissing() {
        // .env.example ships `AUTOX_JWT_SECRET=` blank on purpose, so this is the state of
        // every freshly copied file. "is not set" would be a lie about a line the developer
        // is looking straight at.
        Map<String, Object> properties = validConfiguration();
        properties.put("autox.auth.jwt-secret", "");
        properties.put("autox.storage.secret-key", "   ");

        List<Finding> findings =
                RequiredConfigurationEnvironmentPostProcessor.inspect(environmentWith(properties));

        assertThat(findings).extracting(Finding::problem)
                .containsOnly(Finding.Problem.BLANK);
        assertThat(findings).extracting(finding -> finding.setting().variable())
                .containsExactlyInAnyOrder("AUTOX_JWT_SECRET", "AUTOX_S3_SECRET_KEY");
    }

    @Test
    @DisplayName("a datasource URL that is not a JDBC URL is caught here, not by Hikari")
    void malformedJdbcUrlIsCaught() {
        // The original failure, pre-empted: Hikari's assertion is the thing this check
        // exists to replace, so the malformed case matters as much as the missing one.
        Map<String, Object> properties = validConfiguration();
        properties.put("spring.datasource.url", "postgresql://localhost:5433/autox");

        List<Finding> findings =
                RequiredConfigurationEnvironmentPostProcessor.inspect(environmentWith(properties));

        assertThat(findings).singleElement().satisfies(finding -> {
            assertThat(finding.setting().variable()).isEqualTo("AUTOX_DB_URL");
            assertThat(finding.problem()).isEqualTo(Finding.Problem.MALFORMED);
            assertThat(finding.actualValue()).isEqualTo("postgresql://localhost:5433/autox");
        });
    }

    @Test
    @DisplayName("an environment with nothing in it reports every required setting")
    void emptyEnvironmentReportsEverything() {
        // A bare StandardEnvironment has no application.yml behind it, so not even the
        // defaulted coordinates resolve. That is the right assertion for this method:
        // nothing is assumed to be present.
        List<Finding> findings =
                RequiredConfigurationEnvironmentPostProcessor.inspect(new StandardEnvironment());

        assertThat(findings).extracting(finding -> finding.setting().variable())
                .containsExactlyInAnyOrder(
                        "AUTOX_DB_URL",
                        "AUTOX_DB_PASSWORD",
                        "AUTOX_JWT_SECRET",
                        "AUTOX_S3_ACCESS_KEY",
                        "AUTOX_S3_SECRET_KEY",
                        "AUTOX_CONTACT_KEY");
    }

    @Test
    @DisplayName("application.yml defaults the coordinates and defaults no credential")
    void defaultsCoverCoordinatesButNeverCredentials() {
        // The standing rule: credentials come from the environment with no fallback. A
        // default password is a password in version control, and one that works locally is
        // one that reaches a server eventually. Asserted against the file itself, because
        // that is where the rule is either kept or quietly broken.
        String configuration = readClasspath("application.yml");

        // Non-secret coordinates: defaulted, so a stock local stack starts.
        assertThat(configuration)
                .contains("${AUTOX_DB_URL:jdbc:postgresql://localhost:5433/autox}")
                .contains("${AUTOX_DB_USERNAME:autox}");

        // Credentials: referenced with no default, i.e. "${VAR}" and never "${VAR:".
        for (String credential : List.of(
                "AUTOX_DB_PASSWORD", "AUTOX_JWT_SECRET", "AUTOX_S3_ACCESS_KEY", "AUTOX_S3_SECRET_KEY",
                "AUTOX_CONTACT_KEY")) {
            assertThat(configuration)
                    .as(credential + " must be referenced without a default")
                    .contains("${" + credential + "}")
                    .doesNotContain("${" + credential + ":");
        }
    }

    // --- natural-language search: optional, so its key is conditional ----

    @Test
    @DisplayName("with no AI provider, or provider none, no AI key is asked for")
    void aiKeyNotRequiredWhenTheFeatureIsOff() {
        Map<String, Object> properties = validConfiguration();
        properties.put("autox.ai.api-key", "${AUTOX_AI_API_KEY}");
        assertThat(RequiredConfigurationEnvironmentPostProcessor.inspect(environmentWith(properties))).isEmpty();

        properties.put("autox.ai.provider", "none");
        assertThat(RequiredConfigurationEnvironmentPostProcessor.inspect(environmentWith(properties))).isEmpty();
    }

    @Test
    @DisplayName("provider groq without a key fails at startup, naming AUTOX_AI_API_KEY")
    void aiKeyRequiredForGroq() {
        Map<String, Object> properties = validConfiguration();
        properties.put("autox.ai.provider", "groq");
        properties.put("autox.ai.api-key", "${AUTOX_AI_API_KEY}");

        assertThat(RequiredConfigurationEnvironmentPostProcessor.inspect(environmentWith(properties)))
                .singleElement().satisfies(finding -> {
                    assertThat(finding.setting().variable()).isEqualTo("AUTOX_AI_API_KEY");
                    assertThat(finding.problem()).isEqualTo(Finding.Problem.MISSING);
                });

        properties.put("autox.ai.api-key", " ");
        assertThat(RequiredConfigurationEnvironmentPostProcessor.inspect(environmentWith(properties)))
                .extracting(Finding::problem).containsExactly(Finding.Problem.BLANK);

        properties.put("autox.ai.api-key", "gsk_a-key");
        // Spelt as an operator might, with a capital and a stray space: read the way AiProperties reads it.
        properties.put("autox.ai.provider", " Groq");
        assertThat(RequiredConfigurationEnvironmentPostProcessor.inspect(environmentWith(properties))).isEmpty();
    }

    @Test
    @DisplayName("an unknown AI provider is reported here, not left to fail as a missing bean")
    void unknownAiProviderIsMalformed() {
        Map<String, Object> properties = validConfiguration();
        properties.put("autox.ai.provider", "openai");

        assertThat(RequiredConfigurationEnvironmentPostProcessor.inspect(environmentWith(properties)))
                .singleElement().satisfies(finding -> {
                    assertThat(finding.setting().variable()).isEqualTo("AUTOX_AI_PROVIDER");
                    assertThat(finding.problem()).isEqualTo(Finding.Problem.MALFORMED);
                    assertThat(finding.actualValue()).isEqualTo("openai");
                });
    }

    @Test
    @DisplayName("the AI key, a credential like the others, has no default in application.yml")
    void aiKeyHasNoDefault() {
        assertThat(readClasspath("application.yml"))
                .contains("${AUTOX_AI_API_KEY}")
                .doesNotContain("${AUTOX_AI_API_KEY:")
                .contains("${AUTOX_AI_PROVIDER:none}");
    }

    private static String readClasspath(String resource) {
        try (var stream = RequiredConfigurationTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(stream).as(resource + " on the classpath").isNotNull();
            return new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new AssertionError("Could not read " + resource, e);
        }
    }

    // --- the message ------------------------------------------------------

    @Test
    @DisplayName("the failure names every variable, what it needs, and the property it sets")
    void messageNamesTheVariables() {
        List<Finding> findings =
                RequiredConfigurationEnvironmentPostProcessor.inspect(new StandardEnvironment());
        FailureAnalysis analysis = analyze(findings, false);

        assertThat(analysis.getDescription())
                .contains("AUTOX_DB_PASSWORD")
                .contains("AUTOX_JWT_SECRET")
                .contains("is not set")
                // What a valid value looks like, so the next step does not need a search.
                .contains("openssl rand -base64 48")
                // And which Spring property it feeds, for anyone reading application.yml.
                .contains("spring.datasource.password");

        // The thing that must never come back.
        assertThat(analysis.getDescription()).doesNotContain("must start with");
    }

    @Test
    @DisplayName("with no .env, the action is to create one from the example")
    void actionWithoutDotenvFile() {
        FailureAnalysis analysis = analyze(
                RequiredConfigurationEnvironmentPostProcessor.inspect(new StandardEnvironment()),
                false);

        assertThat(analysis.getAction())
                // A deployed container has no .env either, and is told so first.
                .contains("On a server or in a container")
                .contains("docs/deployment.md")
                .contains("no .env file was found")
                .contains("cp .env.example .env")
                .contains("docker compose up -d")
                // Says where it looked, so "but I made one" has an answer.
                .contains("backend");
    }

    @Test
    @DisplayName("with a .env present, the action is to edit it — not to create it again")
    void actionWithDotenvFile() {
        FailureAnalysis analysis = analyze(
                RequiredConfigurationEnvironmentPostProcessor.inspect(new StandardEnvironment()),
                true);

        // Telling someone to create a file they are looking at is how a good error message
        // becomes a confusing one.
        assertThat(analysis.getAction())
                .contains("Edit the .env")
                .doesNotContain("cp .env.example");
        // And the one thing that explains a value in the file appearing to be ignored.
        assertThat(analysis.getAction()).contains("overrides .env");
    }

    @Test
    @DisplayName("no credential value is echoed into the failure message")
    void messageNeverEchoesACredential() {
        // MALFORMED is the one problem that quotes the offending value, and the datasource
        // URL is the only setting with a shape check — so a password can never be printed.
        // Worth asserting: an error report is a thing people paste into chat.
        Map<String, Object> properties = validConfiguration();
        properties.put("spring.datasource.password", "");
        properties.put("autox.auth.jwt-secret", "");
        properties.put("autox.storage.access-key", "super-secret-value");
        properties.put("autox.storage.secret-key", "another-secret-value");

        FailureAnalysis analysis = analyze(
                RequiredConfigurationEnvironmentPostProcessor.inspect(environmentWith(properties)),
                true);

        assertThat(analysis.getDescription())
                .doesNotContain("super-secret-value")
                .doesNotContain("another-secret-value");
    }

    // ---- the database connection must verify the server --------------------------------

    private static List<Finding> withDatabaseUrl(String url) {
        Map<String, Object> properties = validConfiguration();
        properties.put("spring.datasource.url", url);
        return RequiredConfigurationEnvironmentPostProcessor.inspect(environmentWith(properties));
    }

    @Test
    @DisplayName("a remote database with sslmode=require is refused: it encrypts but checks nobody")
    void requireIsRefusedForARemoteDatabase() {
        // The URL Neon's console hands out, which is what production ran on.
        List<Finding> findings = withDatabaseUrl(
                "jdbc:postgresql://ep-quiet-sun-a1b2c3d4.eu-central-1.aws.neon.tech/neondb?sslmode=require&password=s3cret");

        assertThat(findings).singleElement().satisfies(finding -> {
            assertThat(finding.setting().variable()).isEqualTo("AUTOX_DB_URL");
            assertThat(finding.problem()).isEqualTo(Finding.Problem.UNVERIFIED_TLS);
            assertThat(finding.actualValue()).contains("ep-quiet-sun-a1b2c3d4.eu-central-1.aws.neon.tech", "sslmode=require");
            // A URL can carry a password; the finding never repeats it.
            assertThat(finding.actualValue()).doesNotContain("s3cret");
        });
    }

    @Test
    @DisplayName("a remote database with no sslmode, or a weaker one, is refused too")
    void otherModesAreRefused() {
        for (String mode : List.of("", "?sslmode=disable", "?sslmode=prefer", "?sslmode=allow", "?sslmode=verify-ca")) {
            assertThat(withDatabaseUrl("jdbc:postgresql://db.example.com:5432/autox" + mode))
                    .as(mode).singleElement().extracting(Finding::problem).isEqualTo(Finding.Problem.UNVERIFIED_TLS);
        }
    }

    @Test
    @DisplayName("verify-full needs something to verify against: the JVM's truststore or a root file")
    void verifyFullNeedsATrustSource() {
        // Without one the driver looks for ~/.postgresql/root.crt, which the container has not
        // got, and fails at the first connection instead of here.
        assertThat(withDatabaseUrl("jdbc:postgresql://db.example.com/autox?sslmode=verify-full"))
                .singleElement().extracting(Finding::actualValue).asString().contains("no sslfactory or sslrootcert");
        assertThat(withDatabaseUrl("jdbc:postgresql://db.example.com/autox?" + DatabaseTls.REQUIRED)).isEmpty();
        assertThat(withDatabaseUrl("jdbc:postgresql://db.example.com/autox?sslmode=VERIFY-FULL&sslrootcert=/etc/ssl/neon.pem")).isEmpty();
    }

    @Test
    @DisplayName("a database on this machine needs no TLS: local development and its containers")
    void loopbackIsExempt() {
        for (String host : List.of("localhost:5433", "127.0.0.1:5433", "[::1]:5433", "LOCALHOST")) {
            assertThat(withDatabaseUrl("jdbc:postgresql://" + host + "/autox")).as(host).isEmpty();
        }
    }

    @Test
    @DisplayName("with several hosts, every remote one must verify")
    void everyHostCounts() {
        assertThat(withDatabaseUrl("jdbc:postgresql://localhost:5433,db.example.com:5432/autox?sslmode=require"))
                .singleElement().extracting(Finding::actualValue).asString().contains("db.example.com").doesNotContain("localhost");
    }

    @Test
    @DisplayName("the refusal says what to add to the URL")
    void refusalGivesTheFix() {
        FailureAnalysis analysis = analyze(
                withDatabaseUrl("jdbc:postgresql://ep-x.eu-central-1.aws.neon.tech/neondb?sslmode=require"), false);

        assertThat(analysis.getDescription())
                .contains("AUTOX_DB_URL")
                .contains("does not check the server's certificate")
                .contains("sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory");
    }

    private static FailureAnalysis analyze(List<Finding> findings, boolean dotenvFound) {
        MissingConfigurationException exception =
                new MissingConfigurationException(findings, dotenvFound);
        FailureAnalysis analysis =
                new MissingConfigurationFailureAnalyzer().analyze(exception, exception);
        assertThat(analysis).isNotNull();
        return analysis;
    }
}
