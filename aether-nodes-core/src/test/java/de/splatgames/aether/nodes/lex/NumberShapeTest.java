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

package de.splatgames.aether.nodes.lex;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable number-shape configuration, validation and structural identity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NumberShapeTest {

    @Test
    @DisplayName("decimal integer is one shared shape with every optional feature disabled")
    void providesSharedDecimalDefault() {
        final NumberShape first = NumberShape.decimalInteger();
        final NumberShape second = NumberShape.decimalInteger();

        assertAll(
                () -> assertThat(first).isSameAs(second),
                () -> assertThat(first.separator()).isEqualTo(-1),
                () -> assertThat(first.radixPrefixes()).isFalse(),
                () -> assertThat(first.fraction()).isFalse(),
                () -> assertThat(first.exponent()).isFalse(),
                () -> assertThat(first.suffixes()).isEmpty());
    }

    @Test
    @DisplayName("every copy operation creates a new shape and leaves its receiver unchanged")
    void copiesWithoutMutatingReceiver() {
        final NumberShape original = NumberShape.decimalInteger();
        final NumberShape separated = original.withSeparator('_');
        final NumberShape prefixed = original.withRadixPrefixes();
        final NumberShape fractional = original.withFraction();
        final NumberShape exponential = original.withExponent();
        final NumberShape suffixed = original.withSuffixes("L");

        assertAll(
                () -> assertThat(separated).isNotSameAs(original),
                () -> assertThat(prefixed).isNotSameAs(original),
                () -> assertThat(fractional).isNotSameAs(original),
                () -> assertThat(exponential).isNotSameAs(original),
                () -> assertThat(suffixed).isNotSameAs(original),
                () -> assertThat(original).isSameAs(NumberShape.decimalInteger()),
                () -> assertThat(original.toString()).isEqualTo(
                        "NumberShape[separator=none, radixPrefixes=false, fraction=false, "
                                + "exponent=false, suffixes=[]]"));
    }

    @Test
    @DisplayName("copy operations remain new when the requested setting is already selected")
    void copiesAlreadySelectedSettings() {
        final NumberShape shape = NumberShape.decimalInteger()
                .withSeparator('_')
                .withRadixPrefixes()
                .withFraction()
                .withExponent()
                .withSuffixes("L");

        assertAll(
                () -> assertThat(shape.withSeparator('_')).isEqualTo(shape).isNotSameAs(shape),
                () -> assertThat(shape.withRadixPrefixes()).isEqualTo(shape).isNotSameAs(shape),
                () -> assertThat(shape.withFraction()).isEqualTo(shape).isNotSameAs(shape),
                () -> assertThat(shape.withExponent()).isEqualTo(shape).isNotSameAs(shape),
                () -> assertThat(shape.withSuffixes("L")).isEqualTo(shape).isNotSameAs(shape));
    }

    @Test
    @DisplayName("suffixes are copied and normalized by descending length then lexical order")
    void normalizesSuffixes() {
        final String[] supplied = {"L", "u8", "i8", "word"};
        final NumberShape first = NumberShape.decimalInteger().withSuffixes(supplied);
        supplied[0] = "changed";
        final NumberShape second = NumberShape.decimalInteger().withSuffixes("word", "i8", "u8", "L");

        assertAll(
                () -> assertThat(first.suffixes()).containsExactly("word", "i8", "u8", "L"),
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first.suffixes()).isUnmodifiable());
    }

    @Test
    @DisplayName("an empty suffix list clears a previously configured set")
    void clearsSuffixes() {
        final NumberShape configured = NumberShape.decimalInteger().withSuffixes("L");
        final NumberShape cleared = configured.withSuffixes();

        assertAll(
                () -> assertThat(cleared).isNotSameAs(configured),
                () -> assertThat(cleared).isEqualTo(NumberShape.decimalInteger()),
                () -> assertThat(cleared.suffixes()).isEmpty());
    }

    @Test
    @DisplayName("separator validation rejects syntax characters, hexadecimal digits, line ends and surrogates")
    void rejectsInvalidSeparators() {
        final char[] invalid = {'0', '9', 'a', 'f', 'A', 'F', '.', '+', '-', '\n', '\r', '\uD800', '\uDFFF'};

        for (final char separator : invalid) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> NumberShape.decimalInteger().withSeparator(separator))
                    .withMessageContaining("separator");
        }
    }

    @Test
    @DisplayName("separator validation accepts conventional underscore and apostrophe values")
    void acceptsConventionalSeparators() {
        assertAll(
                () -> assertThat(NumberShape.decimalInteger().withSeparator('_').separator()).isEqualTo('_'),
                () -> assertThat(NumberShape.decimalInteger().withSeparator('\'').separator()).isEqualTo('\''));
    }

    @Test
    @DisplayName("suffix validation rejects a null array and a null element")
    void rejectsNullSuffixInputs() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> NumberShape.decimalInteger().withSuffixes((String[]) null))
                        .withMessage("suffixes"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> NumberShape.decimalInteger().withSuffixes("L", null))
                        .withMessage("suffixes[1]"));
    }

    @Test
    @DisplayName("suffix validation accepts exactly 16 UTF-16 units")
    void acceptsSuffixAtLengthLimit() {
        final String atLimit = "xxxxxxxxxxxxxxxx";

        assertThat(NumberShape.decimalInteger().withSuffixes(atLimit).suffixes()).containsExactly(atLimit);
    }

    @Test
    @DisplayName("suffix validation rejects empty, overlong, multiline and duplicate values")
    void rejectsInvalidSuffixValues() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> NumberShape.decimalInteger().withSuffixes(""))
                        .withMessageContaining("empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> NumberShape.decimalInteger().withSuffixes("x".repeat(17)))
                        .withMessageContaining("16"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> NumberShape.decimalInteger().withSuffixes("u\n8"))
                        .withMessageContaining("line terminator"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> NumberShape.decimalInteger().withSuffixes("u\r8"))
                        .withMessageContaining("line terminator"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> NumberShape.decimalInteger().withSuffixes("L", "L"))
                        .withMessageContaining("duplicate"));
    }

    @Test
    @DisplayName("suffix validation accepts exactly 32 entries and rejects 33")
    void enforcesSuffixCountLimit() {
        final String[] atLimit = new String[32];
        final String[] overLimit = new String[33];
        for (int index = 0; index < overLimit.length; index++) {
            overLimit[index] = "s" + index;
            if (index < atLimit.length) {
                atLimit[index] = "s" + index;
            }
        }

        assertAll(
                () -> assertThat(NumberShape.decimalInteger().withSuffixes(atLimit).suffixes()).hasSize(32),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> NumberShape.decimalInteger().withSuffixes(overLimit))
                        .withMessageContaining("32"));
    }

    @Test
    @DisplayName("structural equality compares every setting")
    @SuppressWarnings("EqualsWithItself")
    void comparesEverySetting() {
        final NumberShape base = NumberShape.decimalInteger();
        final NumberShape same = NumberShape.decimalInteger().withSuffixes();

        assertAll(
                () -> assertThat(base.equals(base)).isTrue(),
                () -> assertThat(base.equals(same)).isTrue(),
                () -> assertThat(base.equals(null)).isFalse(),
                () -> assertThat(base.equals((Object) "number")).isFalse(),
                () -> assertThat(base).isNotEqualTo(base.withSeparator('_')),
                () -> assertThat(base).isNotEqualTo(base.withRadixPrefixes()),
                () -> assertThat(base).isNotEqualTo(base.withFraction()),
                () -> assertThat(base).isNotEqualTo(base.withExponent()),
                () -> assertThat(base).isNotEqualTo(base.withSuffixes("L")));
    }

    @Test
    @DisplayName("hash codes distinguish 32 shapes that differ only by suffix")
    void hashesSuffixesApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 32; index++) {
            hashes.add(NumberShape.decimalInteger().withSuffixes("suffix" + index).hashCode());
        }

        assertThat(hashes).hasSize(32);
    }

    @Test
    @DisplayName("hash codes distinguish 16 shapes that differ only by separator")
    void hashesSeparatorsApart() {
        final List<Character> separators = List.of(
                '_', '\'', '!', '@', '#', '$', '%', '^', '&', '*', '(', ')', '[', ']', '{', '}');
        final Set<Integer> hashes = new HashSet<>();
        for (final char separator : separators) {
            hashes.add(NumberShape.decimalInteger().withSeparator(separator).withSuffixes("L").hashCode());
        }

        assertThat(hashes).hasSize(16);
    }

    @Test
    @DisplayName("toString renders every setting and normalized suffix order literally")
    void rendersBoundedDescription() {
        final NumberShape shape = NumberShape.decimalInteger()
                .withSeparator('_')
                .withRadixPrefixes()
                .withSuffixes("L", "u8");

        assertThat(shape.toString()).isEqualTo(
                "NumberShape[separator='_', radixPrefixes=true, fraction=false, exponent=false, suffixes=[u8, L]]");
    }
}
