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

package de.splatgames.aether.nodes.diagnostic.code;

import de.splatgames.aether.nodes.diagnostic.Severity;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable diagnostic-code declaration metadata.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeSpecTest {

    @Test
    @DisplayName("factories retain metadata and optionally parse a message template")
    void createsSpecifications() {
        final CodeSpec plain = CodeSpec.of("DC0001", Severity.ERROR, "missing value");
        final CodeSpec templated = CodeSpec.of(
                "DC0002", Severity.WARNING, "invalid value", "value {value} is invalid");

        assertAll(
                () -> assertThat(plain.id()).isEqualTo("DC0001"),
                () -> assertThat(plain.defaultSeverity()).isEqualTo(Severity.ERROR),
                () -> assertThat(plain.summary()).isEqualTo("missing value"),
                () -> assertThat(plain.template()).isNull(),
                () -> assertThat(templated.id()).isEqualTo("DC0002"),
                () -> assertThat(templated.defaultSeverity()).isEqualTo(Severity.WARNING),
                () -> assertThat(templated.summary()).isEqualTo("invalid value"),
                () -> assertThat(templated.template()).isNotNull(),
                () -> assertThat(templated.template().pattern())
                        .isEqualTo("value {value} is invalid"));
    }

    @Test
    @DisplayName("factories reject null arguments by parameter name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CodeSpec.of(null, Severity.ERROR, "summary"))
                        .withMessage("id"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CodeSpec.of("DC0001", null, "summary"))
                        .withMessage("defaultSeverity"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CodeSpec.of("DC0001", Severity.ERROR, null))
                        .withMessage("summary"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CodeSpec.of("DC0001", Severity.ERROR, "summary", null))
                        .withMessage("pattern"));
    }

    @Test
    @DisplayName("factories reject blank metadata with stable messages")
    void rejectsBlankMetadata() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CodeSpec.of("", Severity.ERROR, "summary"))
                        .withMessage("diagnostic code id must not be blank"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CodeSpec.of("  ", Severity.ERROR, "summary"))
                        .withMessage("diagnostic code id must not be blank"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CodeSpec.of("DC0001", Severity.ERROR, " \t"))
                        .withMessage("diagnostic code summary must not be blank: DC0001"));
    }

    @Test
    @DisplayName("templated factory propagates message-pattern validation")
    void rejectsMalformedTemplate() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CodeSpec.of("DC0001", Severity.ERROR, "invalid value", "{"));
    }

    @Test
    @DisplayName("equality and hashing include every component")
    void comparesEveryComponent() {
        final CodeSpec spec = CodeSpec.of("DC0001", Severity.ERROR, "invalid value", "bad {value}");
        final CodeSpec equal = CodeSpec.of("DC0001", Severity.ERROR, "invalid value", "bad {value}");

        assertAll(
                () -> assertThat(spec).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(spec).isNotEqualTo(null).isNotEqualTo("DC0001"),
                () -> assertThat(spec).isNotEqualTo(
                        CodeSpec.of("DC0002", Severity.ERROR, "invalid value", "bad {value}")),
                () -> assertThat(spec).isNotEqualTo(
                        CodeSpec.of("DC0001", Severity.WARNING, "invalid value", "bad {value}")),
                () -> assertThat(spec).isNotEqualTo(
                        CodeSpec.of("DC0001", Severity.ERROR, "other value", "bad {value}")),
                () -> assertThat(spec).isNotEqualTo(
                        CodeSpec.of("DC0001", Severity.ERROR, "invalid value", "other {value}")),
                () -> assertThat(spec).isNotEqualTo(
                        CodeSpec.of("DC0001", Severity.ERROR, "invalid value")));
    }

    @Test
    @DisplayName("different ids do not collapse into one hash bucket")
    void differentIdsHashApart() {
        final int count = 100;
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < count; index++) {
            hashes.add(CodeSpec.of(
                    "DC" + index, Severity.ERROR, "invalid value", "bad {value}").hashCode());
        }

        assertThat(hashes).hasSize(count);
    }

    @Test
    @DisplayName("string form is bounded to id and severity")
    void hasBoundedStringForm() {
        final CodeSpec spec = CodeSpec.of(
                "DC0001", Severity.ERROR, "invalid value", "template text {value}");

        assertThat(spec.toString()).isEqualTo("CodeSpec[DC0001, ERROR]");
    }
}
