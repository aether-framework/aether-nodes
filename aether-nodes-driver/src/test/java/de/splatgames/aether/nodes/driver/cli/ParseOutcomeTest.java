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

package de.splatgames.aether.nodes.driver.cli;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies parse-outcome component validation and common parsed state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParseOutcomeTest {

    @Test
    @DisplayName("every successful outcome carries its parsed options")
    void carriesParsedOptions() {
        final ParsedOptions options = StandardOptions.ALL.defaults();
        assertAll(
                () -> assertThat(new ParseOutcome.Parsed(options).options()).isSameAs(options),
                () -> assertThat(new ParseOutcome.Help(HelpVisibility.ADVANCED, options).options())
                        .isSameAs(options),
                () -> assertThat(new ParseOutcome.Version(options).options()).isSameAs(options),
                () -> assertThat(new ParseOutcome.Explain("AN0800", options).options()).isSameAs(options));
    }

    @Test
    @DisplayName("invalid outcomes require at least one diagnostic")
    void rejectsEmptyInvalidOutcome() {
        assertThatIllegalArgumentException().isThrownBy(() -> new ParseOutcome.Invalid(
                DiagnosticList.empty(), StandardOptions.ALL.defaults()));
    }

    @Test
    @DisplayName("outcome record components reject null")
    void rejectsNullComponents() {
        final ParsedOptions options = StandardOptions.ALL.defaults();
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new ParseOutcome.Parsed(null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ParseOutcome.Help(null, options)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ParseOutcome.Help(HelpVisibility.STANDARD, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> new ParseOutcome.Version(null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ParseOutcome.Explain(null, options)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ParseOutcome.Explain("AN0800", null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ParseOutcome.Invalid(null, options)));
    }
}
