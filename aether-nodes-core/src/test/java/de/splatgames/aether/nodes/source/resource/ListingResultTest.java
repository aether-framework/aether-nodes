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
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies listing result ordering, copying and frozen exhaustiveness.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ListingResultTest {

    @Test
    @DisplayName("listed accepts empty and sorted entries and copies its input")
    void listedAcceptsSortedEntriesAndCopies() {
        final DirectoryEntry a = entry("a");
        final DirectoryEntry b = entry("b");
        final List<DirectoryEntry> source = new ArrayList<>(List.of(a, b));
        final ListingResult.Listed listed = new ListingResult.Listed(source);
        source.clear();

        assertAll(
                () -> assertThat(listed.entries()).containsExactly(a, b),
                () -> assertThat(new ListingResult.Listed(List.of()).entries()).isEmpty(),
                () -> assertThatThrownBy(() -> listed.entries().add(entry("c")))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("listed rejects descending and duplicate names with the exact ordering message")
    void listedRejectsNonAscendingNames() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new ListingResult.Listed(List.of(entry("b"), entry("a"))))
                        .withMessage(
                                "listing entries must be sorted by name in ascending order: \"b\" before \"a\""),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new ListingResult.Listed(List.of(entry("a"), entry("a"))))
                        .withMessage(
                                "listing entries must be sorted by name in ascending order: \"a\" before \"a\""));
    }

    @Test
    @DisplayName("listing variants reject null non-null components")
    void variantsRejectNullComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ListingResult.Listed(null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ListingResult.Listed(List.of(entry("a"), null))),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ListingResult.Denied(null))
                        .withMessage("reason"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ListingResult.Failed(null))
                        .withMessage("reason"));
    }

    @Test
    @DisplayName("the listing hierarchy has exactly three exhaustive variants")
    void permittedSetIsFrozenAndExhaustive() {
        final List<ListingResult> variants = List.of(
                new ListingResult.Listed(List.of()),
                new ListingResult.Denied("denied"),
                new ListingResult.Failed("failed"));

        assertAll(
                () -> assertThat(variants).extracting(ListingResultTest::category)
                        .containsExactly("listed", "denied", "failed"),
                () -> assertThat(ListingResult.class.getPermittedSubclasses()).containsExactlyInAnyOrder(
                        ListingResult.Listed.class,
                        ListingResult.Denied.class,
                        ListingResult.Failed.class));
    }

    /**
     * Creates a deterministic directory entry for ordering tests.
     *
     * @param name the entry name and final identity component
     * @return a non-directory in-memory entry
     */
    @NotNull
    private static DirectoryEntry entry(@NotNull final String name) {
        return new DirectoryEntry(name, ResourceId.parse("mem:/" + name), false);
    }

    /**
     * Exercises the frozen exhaustive pattern switch.
     *
     * @param result the listing result to classify
     * @return the selected variant label
     */
    @NotNull
    private static String category(@NotNull final ListingResult result) {
        return switch (result) {
            case ListingResult.Listed _ -> "listed";
            case ListingResult.Denied _ -> "denied";
            case ListingResult.Failed _ -> "failed";
        };
    }
}
