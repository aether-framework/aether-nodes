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

package de.splatgames.aether.nodes.kit.jvmsig.print;

import de.splatgames.aether.nodes.kit.jvmsig.Imports;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the immutable signature-printing options.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignaturePrintOptionsTest {

    @Test
    @DisplayName("defaults are shared and contain the documented values")
    void exposesSharedDefaults() {
        final SignaturePrintOptions options = SignaturePrintOptions.defaults();

        assertAll(
                () -> assertThat(options).isSameAs(SignaturePrintOptions.defaults()),
                () -> assertThat(options.shortenJavaLang()).isTrue(),
                () -> assertThat(options.imports()).isEqualTo(Imports.none()),
                () -> assertThat(options.nestedSeparator())
                        .isSameAs(SignaturePrintOptions.NestedSeparator.DOT),
                () -> assertThat(options.varargs()).isFalse());
    }

    @Test
    @DisplayName("with methods return values differing only in the selected component")
    void copiesOneComponentAtATime() {
        final Imports imports = Imports.builder().onDemand("java.util").build();
        final SignaturePrintOptions defaults = SignaturePrintOptions.defaults();

        assertAll(
                () -> assertThat(defaults.withShortenJavaLang(false))
                        .isEqualTo(new SignaturePrintOptions(
                                false, Imports.none(), SignaturePrintOptions.NestedSeparator.DOT, false)),
                () -> assertThat(defaults.withImports(imports))
                        .isEqualTo(new SignaturePrintOptions(
                                true, imports, SignaturePrintOptions.NestedSeparator.DOT, false)),
                () -> assertThat(defaults.withNestedSeparator(SignaturePrintOptions.NestedSeparator.DOLLAR))
                        .isEqualTo(new SignaturePrintOptions(
                                true, Imports.none(), SignaturePrintOptions.NestedSeparator.DOLLAR, false)),
                () -> assertThat(defaults.withVarargs(true))
                        .isEqualTo(new SignaturePrintOptions(
                                true, Imports.none(), SignaturePrintOptions.NestedSeparator.DOT, true)));
    }

    @Test
    @DisplayName("equal option records retain generated equality and hash behavior")
    void retainsRecordValueSemantics() {
        final SignaturePrintOptions first = new SignaturePrintOptions(
                true, Imports.none(), SignaturePrintOptions.NestedSeparator.DOT, false);
        final SignaturePrintOptions second = new SignaturePrintOptions(
                true, Imports.none(), SignaturePrintOptions.NestedSeparator.DOT, false);

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first.toString()).isEqualTo(second.toString()));
    }

    @Test
    @DisplayName("reference components reject null")
    void rejectsNullReferences() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new SignaturePrintOptions(
                        true, null, SignaturePrintOptions.NestedSeparator.DOT, false)).withMessage("imports"),
                () -> assertThatNullPointerException().isThrownBy(() -> new SignaturePrintOptions(
                        true, Imports.none(), null, false)).withMessage("nestedSeparator"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        SignaturePrintOptions.defaults().withImports(null)).withMessage("imports"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        SignaturePrintOptions.defaults().withNestedSeparator(null)).withMessage("separator"));
    }

    @Test
    @DisplayName("nested separator values and order are frozen")
    void freezesNestedSeparatorValues() {
        assertThat(SignaturePrintOptions.NestedSeparator.values()).containsExactly(
                SignaturePrintOptions.NestedSeparator.DOT,
                SignaturePrintOptions.NestedSeparator.DOLLAR);
    }
}
