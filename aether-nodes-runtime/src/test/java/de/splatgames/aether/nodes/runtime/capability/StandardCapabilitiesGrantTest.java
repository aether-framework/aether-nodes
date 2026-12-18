/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.nodes.runtime.capability;

import de.splatgames.aether.nodes.runtime.EvaluationAbort;
import de.splatgames.aether.nodes.runtime.EvaluationResult;
import de.splatgames.aether.nodes.runtime.Evaluator;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that all standard capability interfaces satisfy exact-type grants and work together in one context.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StandardCapabilitiesGrantTest {

    @Test
    @DisplayName("all five standard capabilities can be granted and used through one execution context")
    void grantsAndUsesEveryStandardCapability() {
        final StringBuilder outputText = new StringBuilder();
        final ResourceResolver resolver = ResourceResolvers.denyAll();
        final CapabilitySet capabilities = CapabilitySet.builder()
                .grant(GuestClock.class, GuestClock.fixed(Instant.EPOCH))
                .grant(GuestRandom.class, GuestRandom.seeded(42L))
                .grant(GuestOutput.class, GuestOutput.to(outputText))
                .grant(GuestEnvironment.class, GuestEnvironment.of(Map.of("MODE", "test")))
                .grant(GuestResources.class, GuestResources.of(resolver))
                .build();
        final EvaluationResult<String> result;
        try (Evaluator evaluator = Evaluator.builder().capabilities(capabilities).callerThread().build()) {
            result = evaluator.run(context -> {
                context.capabilities().require(GuestOutput.class).write("guest", context);
                final GuestResources resources = context.capabilities().require(GuestResources.class);
                assertThat(resources.resolver()).isSameAs(resolver);
                return outputText + " "
                        + context.capabilities().require(GuestClock.class).now() + " "
                        + context.capabilities().require(GuestRandom.class).nextLong() + " "
                        + context.capabilities().require(GuestEnvironment.class).variable("MODE");
            });
        }

        assertAll(
                () -> assertThat(result.valueOrThrow())
                        .isEqualTo("guest 1970-01-01T00:00:00Z -4767286540954276203 test"),
                () -> assertThat(capabilities.types()).containsExactly(
                        GuestClock.class, GuestEnvironment.class, GuestOutput.class,
                        GuestRandom.class, GuestResources.class));
    }

    @Test
    @DisplayName("requiring an absent standard capability reports denial rather than an evaluation abort")
    void absentStandardCapabilityIsDenied() {
        final CapabilitySet capabilities = CapabilitySet.builder()
                .grant(GuestClock.class, GuestClock.fixed(Instant.EPOCH))
                .build();

        assertThatThrownBy(() -> capabilities.require(GuestRandom.class))
                .isInstanceOf(CapabilityDeniedException.class)
                .isNotInstanceOf(EvaluationAbort.class);
    }
}
