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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.InnerClassInfo;
import java.lang.classfile.attribute.InnerClassesAttribute;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.reflect.AccessFlag;
import java.util.Arrays;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies reflection-free metadata extraction from class-file bytes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClassBytesOracleTest {

    /**
     * The fixture container's literal internal name.
     */
    private static final String FIXTURE = "de/splatgames/aether/nodes/kit/jvmsig/oracle/OracleFixtures";

    @Test
    @DisplayName("class bytes classify every compiled nesting form like the reflective oracle")
    void classBytesClassifyNestingMatrix() {
        final ClassOracle oracle = ClassOracle.fromClassBytes(OracleFixtures::classBytes);
        final String staticName = FIXTURE + "$StaticNested";
        final String genericName = FIXTURE + "$GenericStaticNested";
        final String innerName = FIXTURE + "$Inner";
        final String interfaceName = FIXTURE + "$NestedInterface";
        final String annotationName = FIXTURE + "$NestedAnnotation";
        final String enumName = FIXTURE + "$NestedEnum";
        final String recordName = FIXTURE + "$NestedRecord";
        final String enumBodyName = OracleFixtures.internalName(OracleFixtures.enumConstantBody());
        final String localName = OracleFixtures.internalName(OracleFixtures.localClass());
        final String anonymousName = OracleFixtures.internalName(OracleFixtures.anonymousClass());

        assertAll(
                () -> assertInfo(oracle.lookup(FIXTURE), ClassKind.CLASS, NestKind.TOP_LEVEL, null, false, 0),
                () -> assertInfo(oracle.lookup(staticName), ClassKind.CLASS, NestKind.STATIC_MEMBER, FIXTURE, false, 0),
                () -> assertInfo(
                        oracle.lookup(genericName), ClassKind.CLASS, NestKind.STATIC_MEMBER, FIXTURE, false, 2),
                () -> assertInfo(oracle.lookup(innerName), ClassKind.CLASS, NestKind.INNER_MEMBER, FIXTURE, false, 0),
                () -> assertInfo(
                        oracle.lookup(interfaceName), ClassKind.INTERFACE, NestKind.STATIC_MEMBER, FIXTURE, false, 0),
                () -> assertInfo(
                        oracle.lookup(annotationName), ClassKind.INTERFACE, NestKind.STATIC_MEMBER, FIXTURE, false, 0),
                () -> assertInfo(oracle.lookup(enumName), ClassKind.CLASS, NestKind.STATIC_MEMBER, FIXTURE, true, 0),
                () -> assertInfo(oracle.lookup(recordName), ClassKind.CLASS, NestKind.STATIC_MEMBER, FIXTURE, false, 1),
                () -> assertInfo(
                        oracle.lookup(enumBodyName),
                        ClassKind.CLASS, NestKind.LOCAL_OR_ANONYMOUS, enumName, false, 0),
                () -> assertInfo(
                        oracle.lookup(localName),
                        ClassKind.CLASS, NestKind.LOCAL_OR_ANONYMOUS, FIXTURE, false, 0),
                () -> assertInfo(
                        oracle.lookup(anonymousName),
                        ClassKind.CLASS, NestKind.LOCAL_OR_ANONYMOUS, FIXTURE, false, 0));
    }

    @Test
    @DisplayName("null bytes mean absent while empty, truncated, random, and too-new bytes mean unknown")
    void malformedBytesAreValues() {
        final byte[] real = OracleFixtures.classBytes(FIXTURE + "$StaticNested");
        final byte[] truncated = Arrays.copyOf(real, 8);
        final byte[] future = real.clone();
        future[6] = 0;
        future[7] = 70;

        assertAll(
                () -> assertThat(ClassOracle.fromClassBytes(name -> null).lookup("sample/Missing").status())
                        .isEqualTo(LookupStatus.ABSENT),
                () -> assertThat(ClassOracle.fromClassBytes(name -> new byte[0]).lookup("sample/Empty").status())
                        .isEqualTo(LookupStatus.UNKNOWN),
                () -> assertThat(ClassOracle.fromClassBytes(name -> truncated).lookup("sample/Truncated").status())
                        .isEqualTo(LookupStatus.UNKNOWN),
                () -> assertThat(ClassOracle.fromClassBytes(name -> new byte[]{0, 1, 2, 3})
                        .lookup("sample/Random").status()).isEqualTo(LookupStatus.UNKNOWN),
                () -> assertThat(ClassOracle.fromClassBytes(name -> future).lookup("sample/Future").status())
                        .isEqualTo(LookupStatus.UNKNOWN));
    }

    @Test
    @DisplayName("unrepresentable class metadata is an unknown answer")
    void unrepresentableMetadataIsUnknown() {
        final byte[] enumInterface = ClassFile.of().build(ClassDesc.of("sample.EnumInterface"), builder -> {
            builder.withFlags(ClassFile.ACC_INTERFACE | ClassFile.ACC_ENUM);
            builder.withSuperclass(ClassDesc.of("java.lang.Enum"));
        });
        final ClassDesc self = ClassDesc.of("sample.Weird");
        final ClassDesc unusualOuter = ClassDesc.of("sample.Outer<");
        final byte[] unusualOuterName = ClassFile.of().build(self, builder -> {
            builder.withSuperclass(ConstantDescs.CD_Object);
            builder.with(InnerClassesAttribute.of(
                    InnerClassInfo.of(self, Optional.of(unusualOuter), Optional.of("Weird"), AccessFlag.STATIC)));
        });

        final ClassInfo enumInterfaceInfo = ClassOracle.fromClassBytes(name -> enumInterface)
                .lookup("sample/EnumInterface");
        final ClassInfo unusualOuterInfo = ClassOracle.fromClassBytes(name -> unusualOuterName)
                .lookup("sample/Weird");

        assertAll(
                () -> assertThat(enumInterfaceInfo.status()).isEqualTo(LookupStatus.UNKNOWN),
                () -> assertThat(enumInterfaceInfo.internalName()).isEqualTo("sample/EnumInterface"),
                () -> assertThat(unusualOuterInfo.status()).isEqualTo(LookupStatus.UNKNOWN),
                () -> assertThat(unusualOuterInfo.internalName()).isEqualTo("sample/Weird"));
    }

    @Test
    @DisplayName("a class-level StackMapTable attribute is an unknown answer")
    void malformedClassLevelAttributeIsUnknown() {
        final ClassInfo info = ClassOracle.fromClassBytes(name -> malformedClassLevelStackMapTable())
                .lookup("sample/Bad");

        assertAll(
                () -> assertThat(info.status()).isEqualTo(LookupStatus.UNKNOWN),
                () -> assertThat(info.internalName()).isEqualTo("sample/Bad"));
    }

    @Test
    @DisplayName("bytes for a different class name produce an unknown answer for the request")
    void mismatchedClassNameIsUnknown() {
        final byte[] bytes = OracleFixtures.classBytes(FIXTURE + "$StaticNested");
        final ClassInfo info = ClassOracle.fromClassBytes(name -> bytes).lookup("sample/Wrong");

        assertAll(
                () -> assertThat(info.status()).isEqualTo(LookupStatus.UNKNOWN),
                () -> assertThat(info.internalName()).isEqualTo("sample/Wrong"));
    }

    @Test
    @DisplayName("a malformed generic signature loses only the type parameter count")
    void malformedSignatureOnlyLosesArity() {
        final byte[] bytes = ClassFile.of().build(ClassDesc.of("sample.Malformed"), builder -> {
            builder.withSuperclass(ConstantDescs.CD_Object);
            builder.with(SignatureAttribute.of(builder.constantPool().utf8Entry("<<<garbage")));
        });
        final ClassInfo info = ClassOracle.fromClassBytes(name -> bytes).lookup("sample/Malformed");

        assertAll(
                () -> assertThat(info.status()).isEqualTo(LookupStatus.PRESENT),
                () -> assertThat(info.kind()).isEqualTo(ClassKind.CLASS),
                () -> assertThat(info.nestKind()).isEqualTo(NestKind.TOP_LEVEL),
                () -> assertThat(info.typeParameterCount()).isEqualTo(-1));
    }

    @Test
    @DisplayName("a local entry without EnclosingMethod uses its InnerClasses outer class")
    void localEntryWithoutEnclosingMethodUsesInnerClassesOuterClass() {
        final ClassDesc self = ClassDesc.of("sample.NoMethod");
        final ClassDesc outer = ClassDesc.of("sample.Host");
        final byte[] bytes = ClassFile.of().build(self, builder -> {
            builder.withSuperclass(ConstantDescs.CD_Object);
            builder.with(InnerClassesAttribute.of(
                    InnerClassInfo.of(self, Optional.of(outer), Optional.empty())));
        });

        final ClassInfo info = ClassOracle.fromClassBytes(name -> bytes).lookup("sample/NoMethod");

        assertAll(
                () -> assertThat(info.status()).isEqualTo(LookupStatus.PRESENT),
                () -> assertThat(info.nestKind()).isEqualTo(NestKind.LOCAL_OR_ANONYMOUS),
                () -> assertThat(info.outerInternalName()).isEqualTo("sample/Host"));
    }

    @Test
    @DisplayName("a local entry without enclosing evidence has no outer class")
    void localEntryWithoutEnclosingEvidenceHasNoOuterClass() {
        final ClassDesc self = ClassDesc.of("sample.Unenclosed");
        final byte[] bytes = ClassFile.of().build(self, builder -> {
            builder.withSuperclass(ConstantDescs.CD_Object);
            builder.with(InnerClassesAttribute.of(
                    InnerClassInfo.of(self, Optional.empty(), Optional.empty())));
        });

        final ClassInfo info = ClassOracle.fromClassBytes(name -> bytes).lookup("sample/Unenclosed");

        assertAll(
                () -> assertThat(info.status()).isEqualTo(LookupStatus.PRESENT),
                () -> assertThat(info.nestKind()).isEqualTo(NestKind.LOCAL_OR_ANONYMOUS),
                () -> assertThat(info.outerInternalName()).isNull());
    }

    @Test
    @DisplayName("the first duplicated self entry determines member nesting")
    void firstDuplicatedSelfEntryWins() {
        final ClassDesc self = ClassDesc.of("sample.Target");
        final byte[] bytes = ClassFile.of().build(self, builder -> {
            builder.withSuperclass(ConstantDescs.CD_Object);
            builder.with(InnerClassesAttribute.of(
                    InnerClassInfo.of(
                            self, Optional.of(ClassDesc.of("sample.First")), Optional.of("Target"), AccessFlag.STATIC),
                    InnerClassInfo.of(
                            self, Optional.of(ClassDesc.of("sample.Second")), Optional.of("Target"))));
        });
        final ClassInfo info = ClassOracle.fromClassBytes(name -> bytes).lookup("sample/Target");

        assertAll(
                () -> assertThat(info.nestKind()).isEqualTo(NestKind.STATIC_MEMBER),
                () -> assertThat(info.outerInternalName()).isEqualTo("sample/First"));
    }

    @Test
    @DisplayName("java.lang.Object has no superclass and is not mistaken for an enum")
    void objectWithoutSuperclassIsHandled() {
        final byte[] bytes = objectClassBytes();
        final ClassInfo info = ClassOracle.fromClassBytes(name -> bytes).lookup("java/lang/Object");

        assertInfo(info, ClassKind.CLASS, NestKind.TOP_LEVEL, null, false, 0);
    }

    @Test
    @DisplayName("malformed names are rejected before the byte source is called")
    void rejectsMalformedNames() {
        final ClassOracle oracle = ClassOracle.fromClassBytes(name -> {
            throw new AssertionError("source must not be called");
        });

        assertThatIllegalArgumentException()
                .isThrownBy(() -> oracle.lookup("java.lang.String"))
                .withMessage("class internal name must not contain '.': java.lang.String");
    }

    @Test
    @DisplayName("source exceptions propagate unchanged and are not converted to unknown")
    void sourceExceptionPropagates() {
        final IllegalStateException expected = new IllegalStateException("source failed");
        final ClassOracle oracle = ClassOracle.fromClassBytes(name -> {
            throw expected;
        });

        assertThatThrownBy(() -> oracle.lookup("sample/Failure")).isSameAs(expected);
    }

    @Test
    @DisplayName("the factory rendering bounds and identifies the byte source")
    void rendersSource() {
        assertThat(ClassOracle.fromClassBytes(new NamedBytesSource()))
                .hasToString("ClassOracle.fromClassBytes(test-bytes)");
    }

    /**
     * Returns a structurally parseable class whose class-level attribute uses a Code-scoped name.
     *
     * @return a malformed class file for {@code sample/Bad}
     */
    @NotNull
    private static byte[] malformedClassLevelStackMapTable() {
        return new byte[]{
                (byte) 0xca, (byte) 0xfe, (byte) 0xba, (byte) 0xbe, 0, 0, 0, 69, 0, 6,
                1, 0, 10, 's', 'a', 'm', 'p', 'l', 'e', '/', 'B', 'a', 'd',
                7, 0, 1,
                1, 0, 16, 'j', 'a', 'v', 'a', '/', 'l', 'a', 'n', 'g', '/', 'O', 'b', 'j', 'e', 'c', 't',
                7, 0, 3,
                1, 0, 13, 'S', 't', 'a', 'c', 'k', 'M', 'a', 'p', 'T', 'a', 'b', 'l', 'e',
                0, 33, 0, 2, 0, 4, 0, 0, 0, 0, 0, 0, 0, 1, 0, 5, 0, 0, 0, 2, 0, 0
        };
    }

    /**
     * Reads the running image's own Object class file through its defining class.
     *
     * @return the complete Object class bytes
     * @throws AssertionError if the runtime image does not expose its own class file
     */
    @NotNull
    private static byte[] objectClassBytes() {
        try (final InputStream stream = Object.class.getResourceAsStream("Object.class")) {
            if (stream == null) {
                throw new AssertionError("missing java/lang/Object.class");
            }
            return stream.readAllBytes();
        } catch (final IOException exception) {
            throw new AssertionError("cannot read java/lang/Object.class", exception);
        }
    }

    /**
     * Asserts all metadata fields of one present answer.
     *
     * @param info the answer under test
     * @param kind the expected class kind
     * @param nestKind the expected nesting relation
     * @param outerInternalName the expected outer name, or {@code null}
     * @param enumType whether an enum declaration is expected
     * @param typeParameterCount the expected generic arity
     */
    private static void assertInfo(@NotNull final ClassInfo info,
            @NotNull final ClassKind kind,
            @NotNull final NestKind nestKind,
            @Nullable final String outerInternalName,
            final boolean enumType,
            final int typeParameterCount) {
        assertAll(
                () -> assertThat(info.status()).isEqualTo(LookupStatus.PRESENT),
                () -> assertThat(info.kind()).isEqualTo(kind),
                () -> assertThat(info.nestKind()).isEqualTo(nestKind),
                () -> assertThat(info.outerInternalName()).isEqualTo(outerInternalName),
                () -> assertThat(info.isEnum()).isEqualTo(enumType),
                () -> assertThat(info.typeParameterCount()).isEqualTo(typeParameterCount));
    }

    /**
     * Supplies deterministic text for rendering tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NamedBytesSource implements ClassBytesSource {

        /**
         * Reports every class absent.
         *
         * @param internalName the requested internal name
         * @return {@code null}
         */
        @Override
        @Nullable
        public byte[] read(@NotNull final String internalName) {
            return null;
        }

        /**
         * Returns stable source text.
         *
         * @return {@code test-bytes}
         */
        @Override
        @Contract(pure = true)
        @NotNull
        public String toString() {
            return "test-bytes";
        }
    }
}
