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

package de.splatgames.aether.nodes.kit.jvmsig.oracle;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable class information and its reusable builder.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClassInfoTest {

    @Test
    @DisplayName("absent and unknown values expose only their requested name and status")
    void nonPresentValuesUseUnknownMetadataDefaults() {
        final ClassInfo absent = ClassInfo.absent("java/lang/Nope");
        final ClassInfo unknown = ClassInfo.unknown("java/lang/Maybe");

        assertAll(
                () -> assertThat(absent.internalName()).isEqualTo("java/lang/Nope"),
                () -> assertThat(absent.status()).isEqualTo(LookupStatus.ABSENT),
                () -> assertThat(absent.kind()).isNull(),
                () -> assertThat(absent.nestKind()).isEqualTo(NestKind.UNKNOWN),
                () -> assertThat(absent.outerInternalName()).isNull(),
                () -> assertThat(absent.isEnum()).isFalse(),
                () -> assertThat(absent.typeParameterCount()).isEqualTo(-1),
                () -> assertThat(unknown.status()).isEqualTo(LookupStatus.UNKNOWN),
                () -> assertThat(unknown.kind()).isNull(),
                () -> assertThat(unknown.nestKind()).isEqualTo(NestKind.UNKNOWN),
                () -> assertThat(unknown.outerInternalName()).isNull(),
                () -> assertThat(unknown.isEnum()).isFalse(),
                () -> assertThat(unknown.typeParameterCount()).isEqualTo(-1));
    }

    @Test
    @DisplayName("a present builder begins with explicit unknown metadata defaults")
    void presentBuilderUsesDocumentedDefaults() {
        final ClassInfo info = ClassInfo.present("sample/Box", ClassKind.CLASS).build();

        assertAll(
                () -> assertThat(info.status()).isEqualTo(LookupStatus.PRESENT),
                () -> assertThat(info.kind()).isEqualTo(ClassKind.CLASS),
                () -> assertThat(info.nestKind()).isEqualTo(NestKind.UNKNOWN),
                () -> assertThat(info.outerInternalName()).isNull(),
                () -> assertThat(info.isEnum()).isFalse(),
                () -> assertThat(info.typeParameterCount()).isEqualTo(-1));
    }

    @Test
    @DisplayName("internal names preserve valid spelling and reject every invalid shape literally")
    void internalNamesAreValidated() {
        assertAll(
                () -> assertThat(ClassInfo.absent("a/b$C").internalName()).isEqualTo("a/b$C"),
                () -> rejectsName("", "class internal name must not be empty"),
                () -> rejectsName("/a", "class internal name must not have an empty segment: /a"),
                () -> rejectsName("a/", "class internal name must not have an empty segment: a/"),
                () -> rejectsName("a//b", "class internal name must not have an empty segment: a//b"),
                () -> rejectsName("a.b", "class internal name must not contain '.': a.b"),
                () -> rejectsName("[I", "class internal name must not contain '[': [I"),
                () -> rejectsName("a<b", "class internal name must not contain '<': a<b"));
    }

    @Test
    @DisplayName("builder cross-field invariants fail with actionable messages")
    void buildRejectsInconsistentMetadata() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassInfo.present("a/B", ClassKind.CLASS)
                                .nestKind(NestKind.TOP_LEVEL)
                                .outerInternalName("a/A")
                                .build())
                        .withMessage("a top-level class has no outer class: a/A"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassInfo.present("a/B$C", ClassKind.CLASS)
                                .nestKind(NestKind.STATIC_MEMBER)
                                .build())
                        .withMessage("a member class needs its outer class: a/B$C"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassInfo.present("a/B$C", ClassKind.CLASS)
                                .nestKind(NestKind.INNER_MEMBER)
                                .build())
                        .withMessage("a member class needs its outer class: a/B$C"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassInfo.present("a/B$C", ClassKind.CLASS)
                                .outerInternalName("a.B"))
                        .withMessage("outer class internal name must not contain '.': a.B"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassInfo.present("a/E", ClassKind.INTERFACE)
                                .enumType(true)
                                .build())
                        .withMessage("an enum is a class, not an interface: a/E"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassInfo.present("a/B", ClassKind.CLASS)
                                .typeParameterCount(-2))
                        .withMessage("type parameter count must be -1 or non-negative: -2"));
    }

    @Test
    @DisplayName("type parameter counts have no artificial upper bound")
    void acceptsThreeHundredTypeParameters() {
        assertThat(ClassInfo.present("sample/Many", ClassKind.CLASS)
                .typeParameterCount(300)
                .build()
                .typeParameterCount()).isEqualTo(300);
    }

    @Test
    @DisplayName("value equality and hashes include every field")
    void equalityIsStructuralAcrossEveryField() {
        final ClassInfo base = ClassInfo.present("java/util/Map$Entry", ClassKind.INTERFACE)
                .nestKind(NestKind.STATIC_MEMBER)
                .outerInternalName("java/util/Map")
                .typeParameterCount(2)
                .build();
        final ClassInfo same = ClassInfo.present("java/util/Map$Entry", ClassKind.INTERFACE)
                .nestKind(NestKind.STATIC_MEMBER)
                .outerInternalName("java/util/Map")
                .typeParameterCount(2)
                .build();

        assertAll(
                () -> assertThat(base).isEqualTo(same).hasSameHashCodeAs(same),
                () -> assertThat(base).isNotEqualTo(ClassInfo.absent("java/util/Map$Entry")),
                () -> assertThat(base).isNotEqualTo(ClassInfo.present("java/util/Map$Other", ClassKind.INTERFACE)
                        .nestKind(NestKind.STATIC_MEMBER)
                        .outerInternalName("java/util/Map")
                        .typeParameterCount(2)
                        .build()),
                () -> assertThat(base).isNotEqualTo(ClassInfo.present("java/util/Map$Entry", ClassKind.CLASS)
                        .nestKind(NestKind.STATIC_MEMBER)
                        .outerInternalName("java/util/Map")
                        .typeParameterCount(2)
                        .build()),
                () -> assertThat(base).isNotEqualTo(ClassInfo.present("java/util/Map$Entry", ClassKind.INTERFACE)
                        .nestKind(NestKind.INNER_MEMBER)
                        .outerInternalName("java/util/Map")
                        .typeParameterCount(2)
                        .build()),
                () -> assertThat(base).isNotEqualTo(ClassInfo.present("java/util/Map$Entry", ClassKind.INTERFACE)
                        .nestKind(NestKind.STATIC_MEMBER)
                        .outerInternalName("java/util/Other")
                        .typeParameterCount(2)
                        .build()),
                () -> assertThat(base).isNotEqualTo(ClassInfo.present("java/util/Map$Entry", ClassKind.INTERFACE)
                        .nestKind(NestKind.STATIC_MEMBER)
                        .outerInternalName("java/util/Map")
                        .typeParameterCount(1)
                        .build()),
                () -> assertThat(ClassInfo.present("java/lang/Thread$State", ClassKind.CLASS)
                        .nestKind(NestKind.STATIC_MEMBER)
                        .outerInternalName("java/lang/Thread")
                        .typeParameterCount(0)
                        .build())
                        .isNotEqualTo(ClassInfo.present("java/lang/Thread$State", ClassKind.CLASS)
                                .nestKind(NestKind.STATIC_MEMBER)
                                .outerInternalName("java/lang/Thread")
                                .enumType(true)
                                .typeParameterCount(0)
                                .build()));
    }

    @Test
    @DisplayName("bounded rendering uses the exact status and metadata field order")
    void toStringUsesSpecifiedForms() {
        assertAll(
                () -> assertThat(ClassInfo.absent("java/lang/Nope").toString())
                        .isEqualTo("ClassInfo[java/lang/Nope ABSENT]"),
                () -> assertThat(ClassInfo.unknown("java/lang/Nope").toString())
                        .isEqualTo("ClassInfo[java/lang/Nope UNKNOWN]"),
                () -> assertThat(ClassInfo.present("java/lang/String", ClassKind.CLASS)
                        .nestKind(NestKind.TOP_LEVEL)
                        .typeParameterCount(0)
                        .build())
                        .hasToString("ClassInfo[java/lang/String PRESENT CLASS TOP_LEVEL typeParameters=0]"),
                () -> assertThat(ClassInfo.present("java/util/Map$Entry", ClassKind.INTERFACE)
                        .nestKind(NestKind.STATIC_MEMBER)
                        .outerInternalName("java/util/Map")
                        .typeParameterCount(2)
                        .build())
                        .hasToString("ClassInfo[java/util/Map$Entry PRESENT INTERFACE STATIC_MEMBER "
                                + "outer=java/util/Map typeParameters=2]"),
                () -> assertThat(ClassInfo.present("java/lang/Thread$State", ClassKind.CLASS)
                        .nestKind(NestKind.STATIC_MEMBER)
                        .outerInternalName("java/lang/Thread")
                        .enumType(true)
                        .typeParameterCount(0)
                        .build())
                        .hasToString("ClassInfo[java/lang/Thread$State PRESENT CLASS enum STATIC_MEMBER "
                                + "outer=java/lang/Thread typeParameters=0]"),
                () -> assertThat(ClassInfo.present("sample/Box", ClassKind.CLASS).build())
                        .hasToString("ClassInfo[sample/Box PRESENT CLASS UNKNOWN typeParameters=unknown]"));
    }

    @Test
    @DisplayName("reusing a builder leaves earlier values independent")
    void builderReuseCopiesState() {
        final ClassInfo.Builder builder = ClassInfo.present("sample/Box", ClassKind.CLASS);
        final ClassInfo first = builder.typeParameterCount(1).build();
        final ClassInfo second = builder.typeParameterCount(2).build();

        assertAll(
                () -> assertThat(first.typeParameterCount()).isEqualTo(1),
                () -> assertThat(second.typeParameterCount()).isEqualTo(2),
                () -> assertThat(first).isNotSameAs(second));
    }

    @Test
    @DisplayName("reusing a builder can clear an enclosing class before a top-level value")
    void builderReuseCanClearOuterClass() {
        final ClassInfo.Builder builder = ClassInfo.present("sample/Shape", ClassKind.CLASS);
        final ClassInfo member = builder
                .nestKind(NestKind.STATIC_MEMBER)
                .outerInternalName("sample/Outer")
                .build();
        final ClassInfo topLevel = builder
                .nestKind(NestKind.TOP_LEVEL)
                .outerInternalName(null)
                .build();

        assertAll(
                () -> assertThat(member.nestKind()).isEqualTo(NestKind.STATIC_MEMBER),
                () -> assertThat(member.outerInternalName()).isEqualTo("sample/Outer"),
                () -> assertThat(topLevel.nestKind()).isEqualTo(NestKind.TOP_LEVEL),
                () -> assertThat(topLevel.outerInternalName()).isNull());
    }

    @Test
    @DisplayName("null parameters follow their documented contracts")
    void nullParametersFollowTheirDocumentedContracts() {
        final ClassInfo.Builder builder = ClassInfo.present("a/B", ClassKind.CLASS);
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ClassInfo.absent(null))
                        .withMessage("internalName"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ClassInfo.unknown(null))
                        .withMessage("internalName"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ClassInfo.present(null, ClassKind.CLASS))
                        .withMessage("internalName"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ClassInfo.present("a/B", null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.nestKind(null))
                        .withMessage("nestKind"),
                () -> assertThat(builder.outerInternalName(null)).isSameAs(builder));
    }

    /**
     * Asserts the literal error for one malformed class internal name.
     *
     * @param name the malformed name
     * @param message the exact failure message
     */
    private static void rejectsName(@NotNull final String name, @NotNull final String message) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ClassInfo.absent(name))
                .withMessage(message);
    }
}
