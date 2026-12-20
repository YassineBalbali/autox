package com.autox.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.TestPropertySource;

/**
 * The suite must not depend on the developer's {@code .env}. {@code .env} is read as environment
 * variables, which outrank {@code application-test.yml}; only a test property outranks them. So
 * every switch production reads from the environment, every {@code *.enabled} and the push
 * credentials, is pinned on {@link AbstractIntegrationTest}. This fails when one is added to
 * {@code application.yml} and forgotten there.
 */
class FeatureSwitchesPinnedTest {

    @Test
    void everyFeatureSwitchFromTheEnvironmentIsPinnedForTheSuite() throws IOException {
        assertThat(pinned()).containsAll(switchesReadFromTheEnvironment());
    }

    @Test
    void findsTheSwitchesItIsAbout() throws IOException {
        // A guard that matched nothing would pass for ever.
        assertThat(switchesReadFromTheEnvironment()).contains(
                "autox.push.enabled",
                "autox.push.fcm-credentials",
                "autox.favourites.enabled",
                "autox.recommendations.enabled",
                "springdoc.api-docs.enabled");
    }

    /** Keys of the production file whose value comes from an AUTOX_ variable and is a switch. */
    private static Set<String> switchesReadFromTheEnvironment() throws IOException {
        Set<String> keys = new TreeSet<>();
        for (PropertySource<?> source :
                new YamlPropertySourceLoader().load("production", new ClassPathResource("application.yml"))) {
            EnumerablePropertySource<?> enumerable = (EnumerablePropertySource<?>) source;
            for (String key : enumerable.getPropertyNames()) {
                Object value = enumerable.getProperty(key);
                boolean fromEnvironment = value != null && value.toString().contains("${AUTOX_");
                boolean isSwitch = key.endsWith(".enabled")
                        || key.endsWith(".eval-trace")
                        || key.startsWith("autox.push.fcm-");
                if (fromEnvironment && isSwitch) {
                    keys.add(key);
                }
            }
        }
        return keys;
    }

    private static Set<String> pinned() {
        TestPropertySource annotation = AbstractIntegrationTest.class.getAnnotation(TestPropertySource.class);
        return Arrays.stream(annotation.properties())
                .map(property -> property.substring(0, property.indexOf('=')).strip())
                .collect(Collectors.toSet());
    }
}
