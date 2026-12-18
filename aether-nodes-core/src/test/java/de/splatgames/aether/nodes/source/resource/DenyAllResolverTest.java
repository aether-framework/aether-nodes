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

package de.splatgames.aether.nodes.source.resource;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the deny-all resolver's stable result shapes and reasons.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DenyAllResolverTest {

    @Test
    @DisplayName("deny-all returns the stable refusal for all four operations")
    void refusesEveryOperation() {
        final ResourceResolver resolver = ResourceResolvers.denyAll();
        final ResourceId id = ResourceId.parse("mem:/a.cfg");
        final LoadResult.Failed failed = (LoadResult.Failed) resolver.load(id, Cancellation.NONE);

        assertAll(
                () -> assertThat(resolver.resolve("a.cfg", id))
                        .isEqualTo(new ResourceLookup.Denied("resource access is not permitted")),
                () -> assertThat(failed.problem()).isEqualTo(new LoadProblem(
                        "mem:/a.cfg", LoadProblem.Kind.IO, -1, "resource access is not permitted")),
                () -> assertThat(failed.replacement()).isNull(),
                () -> assertThat(resolver.list(id, Cancellation.NONE))
                        .isEqualTo(new ListingResult.Denied("directory listing is not supported")),
                () -> assertThat(resolver.environment("HOME"))
                        .isEqualTo(new EnvironmentValue.Denied("environment access is not granted")));
    }

    @Test
    @DisplayName("deny-all rejects every null non-null parameter")
    void rejectsNulls() {
        final ResourceResolver resolver = ResourceResolvers.denyAll();
        final ResourceId id = ResourceId.parse("mem:/a");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> resolver.resolve(null, null))
                        .withMessage("request"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> resolver.load(null, Cancellation.NONE))
                        .withMessage("resource"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> resolver.load(id, null))
                        .withMessage("cancellation"));
    }
}
