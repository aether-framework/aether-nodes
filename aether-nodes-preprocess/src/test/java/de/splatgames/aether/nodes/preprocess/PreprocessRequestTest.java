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

package de.splatgames.aether.nodes.preprocess;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies preprocessing request defaults, withers, identity, and summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PreprocessRequestTest {

    @Test
    @DisplayName("factory defaults deny resources and configure no budget or cancellation")
    void usesSafeDefaults() {
        final SourceUnit root = root();
        final Diagnostics diagnostics = Diagnostics.create();
        final PreprocessRequest request = PreprocessRequest.of(root, diagnostics);
        final ResourceLookup lookup = request.resolver().resolve("anything", null);

        assertAll(
                () -> assertThat(lookup).isInstanceOf(ResourceLookup.Denied.class),
                () -> assertThat(request.root()).isSameAs(root),
                () -> assertThat(request.sources()).isSameAs(root.map()),
                () -> assertThat(request.diagnostics()).isSameAs(diagnostics),
                () -> assertThat(request.budget()).isNull(),
                () -> assertThat(request.cancellation()).isSameAs(Cancellation.NONE));
    }

    @Test
    @DisplayName("withers create independent holders and leave the original unchanged")
    void withersCreateIndependentHolders() {
        final PreprocessRequest original = PreprocessRequest.of(root(), Diagnostics.create());
        final ResourceResolver resolver = ResourceResolvers.inMemory(Map.of("/x", "x"));
        final Budget budget = Budget.defaults();
        final Cancellation cancellation = () -> false;
        final PreprocessRequest withResolver = original.withResolver(resolver);
        final PreprocessRequest withBudget = withResolver.withBudget(budget);
        final PreprocessRequest changed = withBudget.withCancellation(cancellation);
        final PreprocessRequest cleared = changed.withBudget(null);

        assertAll(
                () -> assertThat(withResolver).isNotSameAs(original),
                () -> assertThat(original.resolver()).isNotSameAs(resolver),
                () -> assertThat(withResolver.resolver()).isSameAs(resolver),
                () -> assertThat(withBudget.budget()).isSameAs(budget),
                () -> assertThat(changed.cancellation()).isSameAs(cancellation),
                () -> assertThat(cleared.budget()).isNull(),
                () -> assertThat(cleared.cancellation()).isSameAs(cancellation));
    }

    @Test
    @DisplayName("required request references reject null by parameter name")
    void rejectsNullReferences() {
        final SourceUnit root = root();
        final Diagnostics diagnostics = Diagnostics.create();
        final PreprocessRequest request = PreprocessRequest.of(root, diagnostics);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PreprocessRequest.of(null, diagnostics))
                        .withMessage("root"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PreprocessRequest.of(root, null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> request.withResolver(null))
                        .withMessage("resolver"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> request.withCancellation(null))
                        .withMessage("cancellation"));
    }

    @Test
    @DisplayName("summary uses stable collaborator states and never prints lambda class names")
    void summarizesDeterministically() {
        final SourceUnit root = root();
        final ResourceResolver resolver = ResourceResolvers.inMemory(Map.of("/x", "x"));
        final PreprocessRequest plain = PreprocessRequest.of(root, Diagnostics.create());
        final PreprocessRequest configured = plain
                .withResolver(ResourceResolvers.snapshot(resolver))
                .withBudget(Budget.defaults())
                .withCancellation(() -> false);

        assertAll(
                () -> assertThat(plain.toString()).isEqualTo(
                        "PreprocessRequest[root=#0 root main.conf (1 chars), resolver=custom, "
                                + "budget=none, cancellation=none]"),
                () -> assertThat(configured.toString()).isEqualTo(
                        "PreprocessRequest[root=#0 root main.conf (1 chars), resolver=snapshot, "
                                + "budget=set, cancellation=set]"),
                () -> assertThat(configured.toString()).doesNotContain("$$Lambda"));
    }

    /**
     * Creates one deterministic root fixture.
     *
     * @return a live root with canonical resource identity
     */
    @NotNull
    private static SourceUnit root() {
        final SourceMap sources = SourceMap.create();
        return sources.addRoot(SourceText.of("main.conf", "x"), ResourceId.parse("mem:/main.conf"));
    }
}
