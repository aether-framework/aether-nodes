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

package de.splatgames.aether.nodes.source;

import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the closed source-origin values and component null contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceOriginTest {

    @Test
    @DisplayName("root origins have one structural value")
    void comparesRootOriginsStructurally() {
        assertAll(
                () -> assertThat(new SourceOrigin.Root()).isEqualTo(new SourceOrigin.Root()),
                () -> assertThat(new SourceOrigin.Root().hashCode())
                        .isEqualTo(new SourceOrigin.Root().hashCode()));
    }

    @Test
    @DisplayName("included and synthetic origins validate required components")
    void validatesSimpleOriginComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SourceOrigin.Included(null))
                        .withMessage("directive"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SourceOrigin.Synthetic(null, null))
                        .withMessage("description"),
                () -> assertThat(new SourceOrigin.Synthetic("generated", null).cause()).isNull());
    }

    @Test
    @DisplayName("expanded origins validate non-null components in declaration order")
    void validatesExpandedOriginComponents() {
        final Span callSite = Span.of(0, 0, 1);
        final SegmentMap segments = emptySegments();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SourceOrigin.Expanded(
                                null, null, null, null, null, null, null, null))
                        .withMessage("callSite"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SourceOrigin.Expanded(
                                callSite, null, null, null, null, null, null, null))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SourceOrigin.Expanded(
                                callSite, null, "m", null, null, null, null, null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SourceOrigin.Expanded(
                                callSite, null, "m", ExpansionKind.OTHER, null, null, null, null))
                        .withMessage("hygiene"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SourceOrigin.Expanded(
                                callSite, null, "m", ExpansionKind.OTHER, HygieneMode.NONE,
                                null, null, null))
                        .withMessage("layout"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SourceOrigin.Expanded(
                                callSite, null, "m", ExpansionKind.OTHER, HygieneMode.NONE,
                                ExpansionLayout.TEXT, null, null))
                        .withMessage("detail"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SourceOrigin.Expanded(
                                callSite, null, "m", ExpansionKind.OTHER, HygieneMode.NONE,
                                ExpansionLayout.TEXT, ProvenanceDetail.FULL, null))
                        .withMessage("segments"),
                () -> assertThat(new SourceOrigin.Expanded(
                        callSite, null, "m", ExpansionKind.OTHER, HygieneMode.NONE,
                        ExpansionLayout.TEXT, ProvenanceDetail.FULL, segments).segments()).isSameAs(segments));
    }

    @Test
    @DisplayName("an exhaustive switch describes all four origin forms")
    void switchesExhaustivelyOverOrigins() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("app.cfg", "@include \"net.cfg\"\n"));
        final SourceUnit included = sources.addIncluded(
                root.span(0, 18), SourceText.of("net.cfg", "port = 80\n"), ResourceId.virtual("net.cfg"));

        assertAll(
                () -> assertThat(describe(root)).isEqualTo("root"),
                () -> assertThat(describe(included)).isEqualTo("included at #0:0..18"),
                () -> assertThat(describe(sources.addSynthetic(
                        SourceText.of("generated", "x"), "generated", null))).isEqualTo("generated"));
    }

    /**
     * Applies an exhaustive origin switch matching the documented example.
     *
     * @param unit the unit to describe
     * @return the origin description
     */
    @NotNull
    private static String describe(@NotNull final SourceUnit unit) {
        return switch (unit.origin()) {
            case SourceOrigin.Root _ -> "root";
            case SourceOrigin.Included included -> "included at " + included.directive();
            case SourceOrigin.Expanded expanded -> "expansion of " + expanded.name();
            case SourceOrigin.Synthetic synthetic -> synthetic.description();
        };
    }

    /**
     * Creates the valid zero-length segment table used by constructor tests.
     *
     * @return an empty table without a virtual-text pool
     */
    @NotNull
    private static SegmentMap emptySegments() {
        return SegmentMap.of(
                new int[0], new byte[0], new int[0], new int[0], new int[0],
                new int[0], new Span[0], null);
    }
}
