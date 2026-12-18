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

import de.splatgames.aether.nodes.source.ResourceId;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies resource lookup validation, copying and frozen exhaustiveness.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResourceLookupTest {

    @Test
    @DisplayName("lookup variants expose their exact component values")
    void variantsExposeComponents() {
        final ResourceId id = ResourceId.parse("mem:/a.cfg");
        final ResourceLookup.Found found = new ResourceLookup.Found(id);
        final ResourceLookup.NotFound missing = new ResourceLookup.NotFound(List.of("mem:/b.cfg"));
        final ResourceLookup.Denied denied = new ResourceLookup.Denied("blocked");
        final ResourceLookup.Invalid invalid = new ResourceLookup.Invalid("bad request");

        assertAll(
                () -> assertThat(found.resource()).isSameAs(id),
                () -> assertThat(missing.tried()).containsExactly("mem:/b.cfg"),
                () -> assertThat(denied.reason()).isEqualTo("blocked"),
                () -> assertThat(invalid.reason()).isEqualTo("bad request"));
    }

    @Test
    @DisplayName("not-found copies its candidate list and accepts an empty list")
    void notFoundCopiesCandidates() {
        final List<String> source = new ArrayList<>(List.of("mem:/a.cfg"));
        final ResourceLookup.NotFound missing = new ResourceLookup.NotFound(source);
        source.set(0, "mem:/changed.cfg");

        assertAll(
                () -> assertThat(missing.tried()).containsExactly("mem:/a.cfg"),
                () -> assertThat(new ResourceLookup.NotFound(List.of()).tried()).isEmpty(),
                () -> assertThatThrownBy(() -> missing.tried().add("mem:/b.cfg"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("lookup variants reject null non-null components")
    void variantsRejectNullComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ResourceLookup.Found(null))
                        .withMessage("resource"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ResourceLookup.NotFound(null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ResourceLookup.NotFound(List.of("ok", null))),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ResourceLookup.Denied(null))
                        .withMessage("reason"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ResourceLookup.Invalid(null))
                        .withMessage("reason"));
    }

    @Test
    @DisplayName("lookup records use structural equality and hash codes")
    void variantsHaveStructuralValueSemantics() {
        final ResourceLookup first = new ResourceLookup.NotFound(List.of("mem:/a.cfg"));
        final ResourceLookup equal = new ResourceLookup.NotFound(List.of("mem:/a.cfg"));
        final ResourceLookup different = new ResourceLookup.NotFound(List.of("mem:/b.cfg"));

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(different));
    }

    @Test
    @DisplayName("the lookup hierarchy has exactly four exhaustive variants")
    void permittedSetIsFrozenAndExhaustive() {
        final List<ResourceLookup> variants = List.of(
                new ResourceLookup.Found(ResourceId.parse("mem:/a")),
                new ResourceLookup.NotFound(List.of()),
                new ResourceLookup.Denied("denied"),
                new ResourceLookup.Invalid("invalid"));

        assertAll(
                () -> assertThat(variants).extracting(ResourceLookupTest::category)
                        .containsExactly("found", "not-found", "denied", "invalid"),
                () -> assertThat(ResourceLookup.class.getPermittedSubclasses()).containsExactlyInAnyOrder(
                        ResourceLookup.Found.class,
                        ResourceLookup.NotFound.class,
                        ResourceLookup.Denied.class,
                        ResourceLookup.Invalid.class));
    }

    /**
     * Exercises the frozen exhaustive pattern switch.
     *
     * @param lookup the lookup result to classify
     * @return the selected variant label
     */
    @NotNull
    private static String category(@NotNull final ResourceLookup lookup) {
        return switch (lookup) {
            case ResourceLookup.Found _ -> "found";
            case ResourceLookup.NotFound _ -> "not-found";
            case ResourceLookup.Denied _ -> "denied";
            case ResourceLookup.Invalid _ -> "invalid";
        };
    }
}
