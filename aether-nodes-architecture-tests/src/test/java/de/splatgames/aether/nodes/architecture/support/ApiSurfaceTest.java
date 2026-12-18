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

package de.splatgames.aether.nodes.architecture.support;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies class-file API surface discovery on classes compiled during each test.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ApiSurfaceTest {

    /**
     * Test-owned synthetic repository directory.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @DisplayName("discovers sealed hierarchies and renders permitted names in attribute order")
    void discoversSealedTypes() throws IOException {
        final Repository repository = this.repository();
        this.compile(repository, "p/S.java", """
                package p;
                public sealed interface S permits S.B, S.A {
                    record A() implements S { }
                    record B() implements S { }
                }
                """);
        this.compile(repository, "p/T.java", """
                package p;
                public sealed interface T permits U, V { }
                final class U implements T { }
                final class V implements T { }
                """);
        this.compile(repository, "p/Outer.java", """
                package p;
                public final class Outer {
                    private sealed interface Hidden permits Only { }
                    private record Only() implements Hidden { }
                }
                """);

        final ApiSurface surface = ApiSurface.scan(repository);

        assertThat(surface.sealedTypes()).containsExactly(
                new ApiSurface.SealedType("aether-nodes-core", "p.S", List.of("S$B", "S$A"),
                        ApiSurface.Stability.STABLE),
                new ApiSurface.SealedType("aether-nodes-core", "p.T", List.of("U", "V"),
                        ApiSurface.Stability.STABLE));
    }

    @Test
    @DisplayName("renders permitted subtypes outside the sealed package with their qualified names")
    void rendersCrossPackagePermittedSubtype() throws IOException {
        final Repository repository = this.repository();
        this.compile(repository, "module-info.java", """
                module synthetic.api { }
                """, "p/S.java", """
                package p;
                public sealed interface S permits q.A { }
                """, "q/A.java", """
                package q;
                public final class A implements p.S { }
                """);

        assertThat(ApiSurface.scan(repository).sealedTypes()).containsExactly(
                new ApiSurface.SealedType("aether-nodes-core", "p.S", List.of("q.A"),
                        ApiSurface.Stability.STABLE));
    }

    @Test
    @DisplayName("discovers protected nested enums and skips enum constant body classes")
    void discoversEnums() throws IOException {
        final Repository repository = this.repository();
        this.compile(repository, "p/Outer.java", """
                package p;
                public class Outer {
                    protected enum Choice { A { }, B }
                }
                """);
        this.compile(repository,
                "de/splatgames/aether/nodes/diagnostic/code/DiagnosticCode.java", """
                        package de.splatgames.aether.nodes.diagnostic.code;
                        public interface DiagnosticCode { }
                        """,
                "p/Codes.java", """
                        package p;
                        public enum Codes implements de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode { ONE }
                        """);

        final ApiSurface surface = ApiSurface.scan(repository);

        assertThat(surface.enums()).containsExactly(
                new ApiSurface.EnumType("aether-nodes-core", "p.Codes", List.of("ONE"), true,
                        ApiSurface.Stability.STABLE),
                new ApiSurface.EnumType("aether-nodes-core", "p.Outer$Choice", List.of("A", "B"), false,
                        ApiSurface.Stability.STABLE));
        assertThat(surface.sealedTypes()).isEmpty();
    }

    @Test
    @DisplayName("lists direct experimental annotations outside marked scopes")
    void listsExperimentalElements() throws IOException {
        final Repository repository = this.repository();
        this.compile(repository, "p/Marked.java", """
                package p;
                import org.jetbrains.annotations.ApiStatus;
                @ApiStatus.Experimental
                public class Marked {
                    public static class Nested { }
                    @ApiStatus.Experimental
                    public static class Repeated { }
                }
                """,
                "p/Api.java", """
                        package p;
                        import org.jetbrains.annotations.ApiStatus;
                        public class Api {
                            @ApiStatus.Experimental
                            public Api() { }
                            @ApiStatus.Experimental
                            public void call() { }
                            @ApiStatus.Experimental
                            public int value;
                        }
                        """);
        this.compile(repository, "q/package-info.java", """
                @org.jetbrains.annotations.ApiStatus.Experimental
                package q;
                """, "q/InPackage.java", """
                package q;
                @org.jetbrains.annotations.ApiStatus.Experimental
                public class InPackage { }
                """);

        final ApiSurface surface = ApiSurface.scan(repository);

        assertThat(surface.experimentalElements()).containsExactly(
                "member p.Api#<init>()V",
                "member p.Api#call()V",
                "member p.Api#value",
                "package q",
                "type p.Marked");
        assertThat(surface.unannotatedNestedTypes()).containsExactly("p.Marked$Nested");
    }

    @Test
    @DisplayName("internal package names win over experimental markers and require package metadata")
    void classifiesInternalPackages() throws IOException {
        final Repository repository = this.repository();
        this.compile(repository, "p/internal/Hidden.java", """
                package p.internal;
                @org.jetbrains.annotations.ApiStatus.Experimental
                public sealed interface Hidden permits Hidden.Only {
                    record Only() implements Hidden { }
                }
                """);

        final ApiSurface surface = ApiSurface.scan(repository);

        assertThat(surface.sealedTypes()).containsExactly(
                new ApiSurface.SealedType("aether-nodes-core", "p.internal.Hidden", List.of("Hidden$Only"),
                        ApiSurface.Stability.INTERNAL));
        assertThat(surface.experimentalElements()).isEmpty();
        assertThat(surface.unannotatedInternalPackages()).containsExactly("p.internal");
    }

    @Test
    @DisplayName("package annotations suppress the corresponding missing-marker findings")
    void acceptsAnnotatedInternalPackages() throws IOException {
        final Repository repository = this.repository();
        this.compile(repository, "p/internal/package-info.java", """
                @org.jetbrains.annotations.ApiStatus.Experimental
                @org.jetbrains.annotations.ApiStatus.Internal
                package p.internal;
                """, "p/internal/Hidden.java", """
                package p.internal;
                public class Hidden { }
                """);

        final ApiSurface surface = ApiSurface.scan(repository);

        assertThat(surface.unannotatedInternalPackages()).isEmpty();
        assertThat(surface.experimentalElements()).isEmpty();
    }

    @Test
    @DisplayName("finds only modules whose accessible API is entirely unstable")
    void findsModulesWithoutStableApi() throws IOException {
        final Repository repository = this.repository();
        this.compile(repository, "p/Unstable.java", """
                package p;
                @org.jetbrains.annotations.ApiStatus.Experimental
                public class Unstable { }
                """);

        assertThat(ApiSurface.scan(repository).modulesWithoutStableApi())
                .containsExactly("aether-nodes-core");

        this.compile(repository, "p/Stable.java", """
                package p;
                public class Stable { }
                """);

        assertThat(ApiSurface.scan(repository).modulesWithoutStableApi()).isEmpty();
    }

    @Test
    @DisplayName("classifies type-level internal API and reports its unmarked nested type")
    void classifiesTypeLevelInternalApi() throws IOException {
        final Repository repository = this.repository();
        this.compile(repository, "p/Marked.java", """
                package p;
                @org.jetbrains.annotations.ApiStatus.Internal
                public class Marked {
                    public static enum Nested { VALUE }
                }
                """);

        final ApiSurface surface = ApiSurface.scan(repository);

        assertThat(surface.enums()).containsExactly(
                new ApiSurface.EnumType("aether-nodes-core", "p.Marked$Nested", List.of("VALUE"), false,
                        ApiSurface.Stability.INTERNAL));
        assertThat(surface.unannotatedNestedTypes()).containsExactly("p.Marked$Nested");
    }

    @Test
    @DisplayName("ignores inaccessible experimental types and members")
    void ignoresInaccessibleExperimentalElements() throws IOException {
        final Repository repository = this.repository();
        this.compile(repository, "p/Api.java", """
                package p;
                import org.jetbrains.annotations.ApiStatus;
                public class Api {
                    @ApiStatus.Experimental private void privateMethod() { }
                    @ApiStatus.Experimental void packageMethod() { }
                    @ApiStatus.Experimental public void publicMethod() { }
                }
                @ApiStatus.Experimental class Hidden {
                    @ApiStatus.Experimental public void method() { }
                }
                """);

        assertThat(ApiSurface.scan(repository).experimentalElements())
                .containsExactly("member p.Api#publicMethod()V");
    }

    @Test
    @DisplayName("ignores local and anonymous experimental classes")
    void ignoresLocalAndAnonymousClasses() throws IOException {
        final Repository repository = this.repository();
        this.compile(repository, "p/Api.java", """
                package p;
                import org.jetbrains.annotations.ApiStatus;
                public class Api {
                    public Object local() {
                        @ApiStatus.Experimental class Local { }
                        return new Local();
                    }
                    public Object anonymous() {
                        return new Object() { };
                    }
                }
                """);

        assertThat(ApiSurface.scan(repository).experimentalElements()).isEmpty();
    }

    @Test
    @DisplayName("rejects a null repository")
    void rejectsNullRepository() {
        assertThatThrownBy(() -> ApiSurface.scan(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("repository");
    }

    /**
     * Creates a synthetic repository with one published module.
     *
     * @return repository whose compiled output receives test classes
     */
    @NotNull
    private Repository repository() {
        return SyntheticRepository.in(this.directory).module("aether-nodes-core").build();
    }

    /**
     * Compiles source path/content pairs into the synthetic module's production output.
     *
     * @param repository synthetic repository
     * @param pathAndSource alternating source paths and contents
     * @throws IOException if source or class-file output cannot be written
     */
    private void compile(@NotNull final Repository repository,
                         @NotNull final String... pathAndSource) throws IOException {
        if ((pathAndSource.length & 1) != 0) {
            throw new IllegalArgumentException("source arguments must be path/content pairs");
        }
        final Path sourceRoot = repository.moduleDirectory("aether-nodes-core").resolve("generated-test-sources");
        final Path output = CompiledClasses.outputDirectory(repository, "aether-nodes-core");
        Files.createDirectories(output);
        final List<Path> sources = new ArrayList<>();
        for (int index = 0; index < pathAndSource.length; index += 2) {
            final Path source = sourceRoot.resolve(pathAndSource[index]);
            Files.createDirectories(source.getParent());
            Files.writeString(source, pathAndSource[index + 1], StandardCharsets.UTF_8);
            sources.add(source);
        }
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        try (StandardJavaFileManager files = compiler.getStandardFileManager(null, Locale.ROOT,
                StandardCharsets.UTF_8)) {
            final List<String> options = List.of(
                    "--release", "25",
                    "-proc:none",
                    "-classpath", System.getProperty("java.class.path"),
                    "-d", output.toString());
            final Boolean succeeded = compiler.getTask(null, files, null, options, null,
                    files.getJavaFileObjectsFromPaths(sources)).call();
            assertThat(succeeded).as("synthetic source compilation").isTrue();
        }
    }
}
