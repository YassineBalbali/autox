package com.autox.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.ResolvableType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.bind.ServletRequestDataBinder;

/**
 * The public search binds query parameters onto {@link ListingSearchCriteria}, a record with
 * list fields, and anyone chooses the parameter names. An indexed name such as
 * {@code fuelType[50000000]} must not make the server build a list that long.
 *
 * <p>This is the guard behind the CVE-2026-59282 exception in {@code backend/.trivyignore}
 * (docs/weaknesses.md, R13). That advisory is in the setter-path binder
 * ({@code AbstractNestablePropertyAccessor}) and needs a list that creates elements on demand.
 * A record has no setters: Spring binds it through its constructor, which refuses an index at
 * or past {@code autoGrowCollectionLimit} (256 by default, which AutoX keeps) before
 * allocating anything. If this test fails, the criteria are no longer bound that way and the
 * exception must be reviewed again.
 */
class SearchBindingLimitsTest {

    private static ServletRequestDataBinder bind(String parameter) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addParameter(parameter, "DIESEL");
        ServletRequestDataBinder binder = new ServletRequestDataBinder(null, "criteria");
        binder.setTargetType(ResolvableType.forClass(ListingSearchCriteria.class));
        binder.construct(request);
        return binder;
    }

    @Test
    void anIndexBelowTheLimitBinds() {
        ListingSearchCriteria criteria = (ListingSearchCriteria) bind("fuelType[255]").getTarget();

        assertThat(criteria).isNotNull();
        assertThat(criteria.fuelType()).hasSize(256);
    }

    @ParameterizedTest
    @ValueSource(strings = {"fuelType[256]", "fuelType[50000000]", "fuelType[2147483647]"})
    @Timeout(value = 2, unit = TimeUnit.SECONDS)
    void anIndexAtOrPastTheLimitIsRefusedBeforeAnyListIsBuilt(String parameter) {
        assertThatExceptionOfType(IndexOutOfBoundsException.class)
                .isThrownBy(() -> bind(parameter))
                .withMessageContaining("for length 0");
    }
}
