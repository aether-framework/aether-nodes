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

import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassInfo;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassKind;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.LookupStatus;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.NestKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassSignature;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.ProviderNotFoundException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the built-in Java language package table and its JDK-image regeneration oracle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JavaLangTableTest {

    @Test
    @DisplayName("the Java 25 table has exactly 108 public top-level entries")
    void hasExpectedEntryCount() {
        assertThat(JavaLangTable.simpleNames()).hasSize(108);
    }

    @Test
    @DisplayName("representative classes, interfaces, annotations, and new JDK types have literal metadata")
    void representativeEntriesHaveLiteralMetadata() {
        assertAll(
                () -> assertEntry("String", "java/lang/String", ClassKind.CLASS, 0),
                () -> assertEntry("Comparable", "java/lang/Comparable", ClassKind.INTERFACE, 1),
                () -> assertEntry("Deprecated", "java/lang/Deprecated", ClassKind.INTERFACE, 0),
                () -> assertEntry("IO", "java/lang/IO", ClassKind.CLASS, 0),
                () -> assertEntry("StableValue", "java/lang/StableValue", ClassKind.INTERFACE, 1),
                () -> assertEntry("Record", "java/lang/Record", ClassKind.CLASS, 0),
                () -> assertEntry("MatchException", "java/lang/MatchException", ClassKind.CLASS, 0),
                () -> assertEntry("WrongThreadException", "java/lang/WrongThreadException", ClassKind.CLASS, 0));
    }

    @Test
    @DisplayName("exactly nine table entries are generic and each has one parameter")
    void genericEntriesArePinned() {
        final List<String> generic = JavaLangTable.simpleNames().stream()
                .filter(name -> JavaLangTable.find(name).typeParameterCount() > 0)
                .toList();

        assertAll(
                () -> assertThat(generic).containsExactly(
                        "Class",
                        "ClassValue",
                        "Comparable",
                        "Enum",
                        "InheritableThreadLocal",
                        "Iterable",
                        "ScopedValue",
                        "StableValue",
                        "ThreadLocal"),
                () -> assertThat(generic)
                        .allSatisfy(name -> assertThat(JavaLangTable.find(name).typeParameterCount()).isEqualTo(1)));
    }

    @Test
    @DisplayName("qualified, nested, wrong-case, and non-java.lang names do not match")
    void lookupIsExactAndCaseSensitive() {
        assertAll(
                () -> assertThat(JavaLangTable.find("Map")).isNull(),
                () -> assertThat(JavaLangTable.find("string")).isNull(),
                () -> assertThat(JavaLangTable.find("java.lang.String")).isNull(),
                () -> assertThat(JavaLangTable.find("Thread.State")).isNull(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> JavaLangTable.find(null))
                        .withMessage("simpleName"));
    }

    @Test
    @DisplayName("simple names are sorted, duplicate-free, and unmodifiable")
    void simpleNamesHaveStableCollectionContract() {
        final List<String> names = JavaLangTable.simpleNames();

        assertAll(
                () -> assertThat(names).isSorted().doesNotHaveDuplicates(),
                () -> assertThatThrownBy(() -> names.add("Added"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @Tag("jdk-image")
    @DisplayName("table matches the running JDK image when Java 25 and jrt are available")
    void tableMatchesRunningJdk() throws IOException {
        Assumptions.assumeTrue(
                Runtime.version().feature() == 25,
                "the frozen table describes the Java 25 runtime image");
        final FileSystem jrt = jrtFileSystem();
        Assumptions.assumeTrue(jrt != null, "the running JDK must expose the jrt file system");
        final Path directory = jrt.getPath("/modules/java.base/java/lang");
        final List<String> actual;
        try (final java.util.stream.Stream<Path> paths = Files.list(directory)) {
            actual = paths
                    .filter(path -> path.getFileName().toString().endsWith(".class"))
                    .filter(path -> !path.getFileName().toString().contains("$"))
                    .filter(path -> !path.getFileName().toString().equals("module-info.class"))
                    .filter(path -> !path.getFileName().toString().equals("package-info.class"))
                    .map(JavaLangTableTest::readRow)
                    .filter(row -> row != null)
                    .sorted()
                    .toList();
        }
        final List<String> expected = JavaLangTable.simpleNames().stream()
                .map(name -> {
                    final ClassInfo info = JavaLangTable.find(name);
                    final String kind = info.kind() == ClassKind.INTERFACE ? "I" : "C";
                    return name + " " + kind + " " + info.typeParameterCount();
                })
                .toList();

        assertThat(actual)
                .withFailMessage("java.lang table drifted; replace the text block with:%n%s", String.join("\n", actual))
                .containsExactlyElementsOf(expected);
    }

    /**
     * Asserts the complete fixed metadata for one table key.
     *
     * @param simpleName the simple table key
     * @param internalName the expected internal name
     * @param kind the expected class kind
     * @param typeParameterCount the expected generic arity
     */
    private static void assertEntry(@NotNull final String simpleName,
            @NotNull final String internalName,
            @NotNull final ClassKind kind,
            final int typeParameterCount) {
        final ClassInfo info = JavaLangTable.find(simpleName);
        assertAll(
                () -> assertThat(info).isNotNull(),
                () -> assertThat(info.internalName()).isEqualTo(internalName),
                () -> assertThat(info.status()).isEqualTo(LookupStatus.PRESENT),
                () -> assertThat(info.kind()).isEqualTo(kind),
                () -> assertThat(info.nestKind()).isEqualTo(NestKind.TOP_LEVEL),
                () -> assertThat(info.typeParameterCount()).isEqualTo(typeParameterCount));
    }

    /**
     * Returns the already mounted runtime-image file system when available.
     *
     * @return the jrt file system, or {@code null} when the runtime does not expose one
     */
    @Nullable
    private static FileSystem jrtFileSystem() {
        try {
            return FileSystems.getFileSystem(URI.create("jrt:/"));
        } catch (final FileSystemNotFoundException | ProviderNotFoundException unavailable) {
            return null;
        }
    }

    /**
     * Recomputes one public top-level table row from a class file.
     *
     * @param path the runtime-image class file
     * @return the row, or {@code null} for a non-public class
     * @throws AssertionError if the runtime-image class cannot be read or parsed
     */
    @Nullable
    private static String readRow(@NotNull final Path path) {
        final ClassModel model;
        try {
            model = ClassFile.of().parse(path);
        } catch (final IOException exception) {
            throw new AssertionError("cannot read " + path, exception);
        }
        if ((model.flags().flagsMask() & ClassFile.ACC_PUBLIC) == 0) {
            return null;
        }
        final String fileName = path.getFileName().toString();
        final String simpleName = fileName.substring(0, fileName.length() - ".class".length());
        final String kind = (model.flags().flagsMask() & ClassFile.ACC_INTERFACE) != 0 ? "I" : "C";
        final int typeParameterCount = model.findAttribute(Attributes.signature())
                .map(attribute -> ClassSignature.parseFrom(attribute.signature().stringValue()).typeParameters().size())
                .orElse(0);
        return simpleName + " " + kind + " " + typeParameterCount;
    }
}
