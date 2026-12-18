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

package de.splatgames.aether.nodes.kit.jvmsig.internal;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies shared JVM identifier, class-name, and bounded-text rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmNamesTest {

    @Test
    @DisplayName("empty names and every signature delimiter are rejected with the first offending unit")
    void identifiersRejectForbiddenUnits() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> JvmNames.requireIdentifier("", "name"))
                        .withMessage("name must not be empty"),
                () -> rejects("a.b", "name must not contain '.': a.b"),
                () -> rejects("a;b", "name must not contain ';': a;b"),
                () -> rejects("a[b", "name must not contain '[': a[b"),
                () -> rejects("a/b", "name must not contain '/': a/b"),
                () -> rejects("a<b", "name must not contain '<': a<b"),
                () -> rejects("a>b", "name must not contain '>': a>b"),
                () -> rejects("a:b", "name must not contain ':': a:b"),
                () -> rejects("a:b.c", "name must not contain ':': a:b.c"));
    }

    @Test
    @DisplayName("identifier validation accepts dollar signs, NUL, and surrogate pairs")
    void identifiersAcceptOtherUtf16Units() {
        assertAll(
                () -> assertThat(JvmNames.requireIdentifier("Map$Entry", "name")).isEqualTo("Map$Entry"),
                () -> assertThat(JvmNames.requireIdentifier("a\0b", "name")).isEqualTo("a\0b"),
                () -> assertThat(JvmNames.requireIdentifier("𝔸", "name")).isEqualTo("𝔸"));
    }

    @Test
    @DisplayName("class validation rejects non-classes and generic-signature delimiters")
    void classValidationRejectsInvalidDescriptors() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> JvmNames.requireClassOrInterface(ConstantDescs.CD_int, "type"))
                        .withMessage("type must be a class or interface type: I"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> JvmNames.requireClassOrInterface(
                                ClassDesc.ofDescriptor("La>b;"), "type"))
                        .withMessage("type must not contain '>': a>b"),
                () -> assertThat(JvmNames.internalName(ConstantDescs.CD_String))
                        .isEqualTo("java/lang/String"));
    }

    @Test
    @DisplayName("bounded text keeps exact boundaries and does not split a surrogate pair")
    void boundedTextUsesSurrogateSafeBoundary() {
        final String exact = "a".repeat(256);
        final String over = "a".repeat(257);
        final String splitPair = "a".repeat(255) + "𝔸" + "z";

        assertAll(
                () -> assertThat(JvmNames.bounded(exact)).isSameAs(exact),
                () -> assertThat(JvmNames.bounded(over)).isEqualTo("a".repeat(256) + "..."),
                () -> assertThat(JvmNames.bounded(splitPair)).isEqualTo("a".repeat(255) + "..."),
                () -> assertThat(JvmNames.bounded("𝔸".repeat(300)))
                        .endsWith("𝔸...")
                        .doesNotEndWith("\uD835..."));
    }

    @Test
    @DisplayName("shared validators reject null arguments by parameter name")
    void validatorsRejectNull() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JvmNames.requireIdentifier(null, "name"))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JvmNames.requireIdentifier("x", null))
                        .withMessage("role"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JvmNames.bounded(null))
                        .withMessage("text"));
    }

    @Test
    @DisplayName("internal names accept non-empty slash-separated identifier segments")
    void internalNamesAcceptValidSegments() {
        assertAll(
                () -> assertThat(JvmNames.requireInternalName("a", "class internal name")).isEqualTo("a"),
                () -> assertThat(JvmNames.requireInternalName("a/b", "class internal name")).isEqualTo("a/b"),
                () -> assertThat(JvmNames.requireInternalName("a/b$C", "class internal name"))
                        .isEqualTo("a/b$C"),
                () -> assertThat(JvmNames.requireInternalName("paket/Ä", "class internal name"))
                        .isEqualTo("paket/Ä"));
    }

    @Test
    @DisplayName("internal names reject empty segments and every forbidden unit literally")
    void internalNamesRejectMalformedSegments() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> JvmNames.requireInternalName("", "class internal name"))
                        .withMessage("class internal name must not be empty"),
                () -> rejectsInternal("/a", "class internal name must not have an empty segment: /a"),
                () -> rejectsInternal("a/", "class internal name must not have an empty segment: a/"),
                () -> rejectsInternal("a//b", "class internal name must not have an empty segment: a//b"),
                () -> rejectsInternal("a.b", "class internal name must not contain '.': a.b"),
                () -> rejectsInternal("a;b", "class internal name must not contain ';': a;b"),
                () -> rejectsInternal("a[b", "class internal name must not contain '[': a[b"),
                () -> rejectsInternal("a<b", "class internal name must not contain '<': a<b"),
                () -> rejectsInternal("a>b", "class internal name must not contain '>': a>b"),
                () -> rejectsInternal("a:b", "class internal name must not contain ':': a:b"));
    }

    @Test
    @DisplayName("internal-name validation rejects null arguments by parameter name")
    void internalNamesRejectNull() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JvmNames.requireInternalName(null, "class internal name"))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JvmNames.requireInternalName("a/B", null))
                        .withMessage("role"));
    }

    /**
     * Asserts one literal malformed-internal-name failure.
     *
     * @param value the invalid internal name
     * @param message the exact expected message
     */
    private static void rejectsInternal(@NotNull final String value, @NotNull final String message) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JvmNames.requireInternalName(value, "class internal name"))
                .withMessage(message);
    }

    /**
     * Asserts one literal forbidden-unit failure.
     *
     * @param value the invalid identifier
     * @param message the exact expected message
     */
    private static void rejects(@NotNull final String value, @NotNull final String message) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> JvmNames.requireIdentifier(value, "name"))
                .withMessage(message);
    }
}
