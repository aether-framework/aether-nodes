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
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.InnerClassInfo;
import java.lang.classfile.attribute.InnerClassesAttribute;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.net.URL;
import java.lang.reflect.AccessFlag;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies non-initializing class-loader lookup and reflective metadata extraction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LoaderOracleTest {

    /**
     * The fixture container's literal internal name.
     */
    private static final String FIXTURE = "de/splatgames/aether/nodes/kit/jvmsig/oracle/OracleFixtures";

    @Test
    @DisplayName("the platform oracle describes representative JDK classes literally")
    void platformDescribesJdkClasses() {
        final ClassOracle oracle = ClassOracle.platform();

        assertAll(
                () -> assertInfo(
                        oracle.lookup("java/lang/String"),
                        ClassKind.CLASS, NestKind.TOP_LEVEL, null, false, 0),
                () -> assertInfo(
                        oracle.lookup("java/util/Map$Entry"),
                        ClassKind.INTERFACE, NestKind.STATIC_MEMBER, "java/util/Map", false, 2),
                () -> assertInfo(
                        oracle.lookup("java/lang/Thread$State"),
                        ClassKind.CLASS, NestKind.STATIC_MEMBER, "java/lang/Thread", true, 0),
                () -> assertInfo(
                        oracle.lookup("java/lang/Comparable"),
                        ClassKind.INTERFACE, NestKind.TOP_LEVEL, null, false, 1),
                () -> assertThat(oracle.lookup("java/lang/Nope").status()).isEqualTo(LookupStatus.ABSENT));
    }

    @Test
    @DisplayName("the platform loader excludes application classes while an explicit loader includes them")
    void applicationClassesAreOptIn() {
        final String ownName = "de/splatgames/aether/nodes/kit/jvmsig/oracle/LoaderOracleTest";
        final ClassLoader applicationLoader = LoaderOracleTest.class.getClassLoader();

        assertAll(
                () -> assertThat(ClassOracle.platform().lookup(ownName).status()).isEqualTo(LookupStatus.ABSENT),
                () -> assertInfo(
                        ClassOracle.classLoader(applicationLoader).lookup(ownName),
                        ClassKind.CLASS, NestKind.TOP_LEVEL, null, false, 0));
    }

    @Test
    @DisplayName("an explicit loader classifies every compiled nesting form")
    void explicitLoaderClassifiesNestingMatrix() {
        final ClassOracle oracle = ClassOracle.classLoader(LoaderOracleTest.class.getClassLoader());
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
    @DisplayName("a class with a missing superclass is unknown rather than absent")
    void missingSuperclassIsUnknown(@TempDir @NotNull final Path tempDirectory) throws Exception {
        final byte[] bytes = ClassFile.of().build(
                ClassDesc.of("bad.Missing"),
                builder -> builder.withSuperclass(ClassDesc.of("nope.Gone")));
        writeClass(tempDirectory, "bad/Missing", bytes);

        try (final URLClassLoader loader = new URLClassLoader(
                new URL[]{tempDirectory.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            assertThat(ClassOracle.classLoader(loader).lookup("bad/Missing").status())
                    .isEqualTo(LookupStatus.UNKNOWN);
        }
    }

    @Test
    @DisplayName("an enum remains present when its enclosing class cannot link")
    void unlinkableEnclosingClassPreservesEnum(@TempDir @NotNull final Path tempDirectory) throws Exception {
        final ClassDesc outer = ClassDesc.of("bad.Outer");
        final ClassDesc inner = ClassDesc.of("bad.Outer$Inner");
        final byte[] outerBytes = ClassFile.of().build(
                outer, builder -> builder.withSuperclass(ClassDesc.of("nope.Gone")));
        final byte[] innerBytes = ClassFile.of().build(inner, builder -> {
            builder.withFlags(AccessFlag.ENUM);
            builder.withSuperclass(ClassDesc.of("java.lang.Enum"));
            builder.with(InnerClassesAttribute.of(
                    InnerClassInfo.of(
                            inner, Optional.of(outer), Optional.of("Inner"), AccessFlag.STATIC, AccessFlag.ENUM)));
        });
        writeClass(tempDirectory, "bad/Outer", outerBytes);
        writeClass(tempDirectory, "bad/Outer$Inner", innerBytes);

        try (final URLClassLoader loader = new URLClassLoader(
                new URL[]{tempDirectory.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            final ClassInfo info = ClassOracle.classLoader(loader).lookup("bad/Outer$Inner");

            assertAll(
                    () -> assertThat(info.status()).isEqualTo(LookupStatus.PRESENT),
                    () -> assertThat(info.kind()).isEqualTo(ClassKind.CLASS),
                    () -> assertThat(info.isEnum()).isTrue(),
                    () -> assertThat(info.nestKind()).isEqualTo(NestKind.UNKNOWN),
                    () -> assertThat(info.outerInternalName()).isNull(),
                    () -> assertThat(info.typeParameterCount()).isEqualTo(0));
        }
    }

    @Test
    @DisplayName("a malformed generic signature preserves a present class with unknown arity")
    void malformedSignatureOnlyLosesArity(@TempDir @NotNull final Path tempDirectory) throws Exception {
        final byte[] bytes = ClassFile.of().build(ClassDesc.of("bad.MalformedSignature"), builder -> {
            builder.withSuperclass(ConstantDescs.CD_Object);
            builder.with(SignatureAttribute.of(builder.constantPool().utf8Entry("<<<garbage")));
        });
        writeClass(tempDirectory, "bad/MalformedSignature", bytes);

        try (final URLClassLoader loader = new URLClassLoader(
                new URL[]{tempDirectory.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            final ClassInfo info = ClassOracle.classLoader(loader).lookup("bad/MalformedSignature");
            assertAll(
                    () -> assertThat(info.status()).isEqualTo(LookupStatus.PRESENT),
                    () -> assertThat(info.typeParameterCount()).isEqualTo(-1));
        }
    }

    @Test
    @DisplayName("an exception thrown by a user class loader propagates unchanged")
    void loaderExceptionPropagates() {
        final IllegalStateException expected = new IllegalStateException("loader failed");
        final ClassOracle oracle = ClassOracle.classLoader(new ThrowingClassLoader(expected));

        assertThatThrownBy(() -> oracle.lookup("sample/Failure")).isSameAs(expected);
    }

    @Test
    @DisplayName("array descriptors, binary names, and empty names are rejected as misuse")
    void rejectsMalformedInternalNames() {
        final ClassOracle oracle = ClassOracle.platform();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> oracle.lookup("[I")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> oracle.lookup("[Ljava/lang/String;")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> oracle.lookup("java.lang.String")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> oracle.lookup(""))
                        .withMessage("class internal name must not be empty"));
    }

    @Test
    @DisplayName("platform identity and both loader renderings are stable")
    void factoriesHaveStableIdentityAndRendering() {
        final ClassLoader named = new NamedClassLoader(LoaderOracleTest.class.getClassLoader());

        assertAll(
                () -> assertThat(ClassOracle.platform())
                        .isSameAs(ClassOracle.platform())
                        .hasToString("ClassOracle.platform()"),
                () -> assertThat(ClassOracle.classLoader(named))
                        .hasToString("ClassOracle.classLoader(test-loader)"));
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
     * Writes generated class bytes under their loader-visible relative path.
     *
     * @param root the temporary class-path root
     * @param internalName the generated class internal name
     * @param bytes the generated class file
     * @throws IOException if the temporary fixture cannot be written
     */
    private static void writeClass(@NotNull final Path root,
            @NotNull final String internalName,
            @NotNull final byte[] bytes) throws IOException {
        final Path file = root.resolve(internalName + ".class");
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
    }

    /**
     * Throws one configured runtime failure from every class lookup.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ThrowingClassLoader extends ClassLoader {

        /**
         * The exact failure propagated to the caller.
         */
        @NotNull
        private final IllegalStateException failure;

        /**
         * Creates a loader with the platform parent.
         *
         * @param failure the failure to throw
         */
        private ThrowingClassLoader(@NotNull final IllegalStateException failure) {
            super(ClassLoader.getPlatformClassLoader());
            this.failure = failure;
        }

        /**
         * Fails every requested class lookup.
         *
         * @param name the requested binary name
         * @param resolve whether the caller requests resolution
         * @return no value because the method always throws
         * @throws ClassNotFoundException retained from the superclass contract
         * @throws IllegalStateException always, using the configured instance
         */
        @Override
        @NotNull
        protected Class<?> loadClass(@NotNull final String name, final boolean resolve) throws ClassNotFoundException {
            throw this.failure;
        }
    }

    /**
     * Gives a delegating test loader deterministic rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NamedClassLoader extends ClassLoader {

        /**
         * Creates a loader that delegates to the application loader.
         *
         * @param parent the application parent
         */
        private NamedClassLoader(@NotNull final ClassLoader parent) {
            super(parent);
        }

        /**
         * Returns stable text for factory rendering tests.
         *
         * @return {@code test-loader}
         */
        @Override
        @Contract(pure = true)
        @NotNull
        public String toString() {
            return "test-loader";
        }
    }
}
