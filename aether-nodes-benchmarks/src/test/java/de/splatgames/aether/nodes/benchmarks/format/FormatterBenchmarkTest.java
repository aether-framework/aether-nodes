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

package de.splatgames.aether.nodes.benchmarks.format;

import de.splatgames.aether.nodes.benchmarks.inputs.ConfigSyntax;
import de.splatgames.aether.nodes.format.DocPrinter;
import de.splatgames.aether.nodes.format.PrintOptions;
import de.splatgames.aether.nodes.format.comment.CommentMap;
import de.splatgames.aether.nodes.format.cst.FormatResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies formatting, verification, placement, document construction and idempotence.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FormatterBenchmarkTest {

    @Test
    @DisplayName("the small configuration corpus retains pinned formatting and comment results")
    void formatsPreparedTree() {
        final FormatterBenchmark benchmark = new FormatterBenchmark();
        benchmark.sourceChars = 4096;
        benchmark.setUp();
        final FormatResult plain = benchmark.format();
        final FormatResult verified = benchmark.formatVerified();
        final CommentMap comments = benchmark.placeComments();
        final String documentText = DocPrinter.create(PrintOptions.defaults().withLineWidth(100))
                .print(benchmark.toDoc());
        final FormatResult second = benchmark.formatTree(ConfigSyntax.tree(plain.text()));

        assertAll(
                () -> assertThat(plain.text()).hasSize(4080),
                () -> assertThat(plain.changed()).isTrue(),
                () -> assertThat(plain.problems()).isEmpty(),
                () -> assertThat(plain.edits()).hasSize(13),
                () -> assertThat(verified.problems()).isEmpty(),
                () -> assertThat(verified.text()).isEqualTo(plain.text()),
                () -> assertThat(comments.all()).hasSize(79),
                () -> assertThat(documentText).isEqualTo(plain.text()),
                () -> assertThat(second.changed()).isFalse(),
                () -> assertThat(second.edits()).isEmpty(),
                () -> assertThatNullPointerException().isThrownBy(() -> benchmark.formatTree(null))
                        .withMessageContaining("tree"));
    }
}
