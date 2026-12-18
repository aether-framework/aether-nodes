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

package de.splatgames.aether.nodes.source.load;

import de.splatgames.aether.nodes.source.text.SourceText;
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies source-loading result validation, value semantics and sealed exhaustiveness.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LoadResultTest {

    @Test
    @DisplayName("loaded results reject null text and charset")
    void loadedRejectsNullComponents() {
        final SourceText text = SourceText.of("n", "x");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LoadResult.Loaded(null, StandardCharsets.UTF_8, false))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LoadResult.Loaded(text, null, false))
                        .withMessage("charset"));
    }

    @Test
    @DisplayName("failed results require a problem and accept absent replacement text")
    void failedValidatesProblemOnly() {
        final LoadProblem problem = new LoadProblem("n", LoadProblem.Kind.IO, -1, "no such file");
        final LoadResult.Failed failed = new LoadResult.Failed(problem, null);

        assertAll(
                () -> assertThat(failed.replacement()).isNull(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LoadResult.Failed(null, null))
                        .withMessage("problem"));
    }

    @Test
    @DisplayName("result records use structural equality and rendering")
    void recordsHaveStructuralValueSemantics() {
        final SourceText text = SourceText.of("n", "x");
        final LoadResult.Loaded first = new LoadResult.Loaded(text, StandardCharsets.UTF_8, false);
        final LoadResult.Loaded equal = new LoadResult.Loaded(text, StandardCharsets.UTF_8, false);
        final LoadResult.Loaded different = new LoadResult.Loaded(text, StandardCharsets.UTF_8, true);
        final LoadProblem problem = new LoadProblem("n", LoadProblem.Kind.IO, -1, "no such file");
        final LoadResult.Failed failed = new LoadResult.Failed(problem, null);
        final LoadResult.Failed equalFailure = new LoadResult.Failed(problem, null);
        final LoadResult.Failed differentFailure = new LoadResult.Failed(
                problem, SourceText.of("replacement", "x"));

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(first.toString()).isEqualTo(
                        "Loaded[text=SourceText[n, length=1], charset=UTF-8, replacedMalformedInput=false]"),
                () -> assertThat(failed).isEqualTo(equalFailure),
                () -> assertThat(failed.hashCode()).isEqualTo(equalFailure.hashCode()),
                () -> assertThat(failed).isNotEqualTo(differentFailure),
                () -> assertThat(failed.toString()).isEqualTo(
                        "Failed[problem=LoadProblem[name=n, kind=IO, byteOffset=-1, detail=no such file], "
                                + "replacement=null]"));
    }

    @Test
    @DisplayName("the sealed result switch selects both exhaustive arms")
    void exhaustiveSwitchSelectsBothArms() {
        final LoadResult loaded = new LoadResult.Loaded(
                SourceText.of("n", "x"), StandardCharsets.UTF_8, false);
        final LoadResult failed = new LoadResult.Failed(
                new LoadProblem("n", LoadProblem.Kind.IO, -1, "no such file"), null);

        assertAll(
                () -> assertThat(category(loaded)).isEqualTo("loaded"),
                () -> assertThat(category(failed)).isEqualTo("failed"));
    }

    @Test
    @DisplayName("the sealed result permits exactly loaded and failed records")
    void permittedSetIsFrozen() {
        assertThat(LoadResult.class.getPermittedSubclasses()).containsExactlyInAnyOrder(
                LoadResult.Loaded.class,
                LoadResult.Failed.class);
    }

    /**
     * Exercises the frozen exhaustive pattern switch.
     *
     * @param result the result to classify
     * @return the selected arm name
     */
    @NotNull
    private static String category(@NotNull final LoadResult result) {
        return switch (result) {
            case LoadResult.Loaded _ -> "loaded";
            case LoadResult.Failed _ -> "failed";
        };
    }
}
