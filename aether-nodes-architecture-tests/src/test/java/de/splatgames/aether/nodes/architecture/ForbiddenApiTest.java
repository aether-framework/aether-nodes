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

package de.splatgames.aether.nodes.architecture;

import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.ArrayTypeTree;
import com.sun.source.tree.CatchTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.PrimitiveTypeTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.UnionTypeTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.TreeScanner;
import de.splatgames.aether.nodes.architecture.support.Findings;
import de.splatgames.aether.nodes.architecture.support.JavaNames;
import de.splatgames.aether.nodes.architecture.support.JavaSources;
import de.splatgames.aether.nodes.architecture.support.ModuleMap;
import de.splatgames.aether.nodes.architecture.support.ModuleMap.ModuleSpec;
import de.splatgames.aether.nodes.architecture.support.ParsedSource;
import de.splatgames.aether.nodes.architecture.support.Pom;
import de.splatgames.aether.nodes.architecture.support.References;
import de.splatgames.aether.nodes.architecture.support.References.Reference;
import de.splatgames.aether.nodes.architecture.support.Repository;
import de.splatgames.aether.nodes.architecture.support.SourceFile;
import de.splatgames.aether.nodes.architecture.support.SourceSet;
import de.splatgames.aether.nodes.architecture.support.SyntheticRepository;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import javax.lang.model.type.TypeKind;
import javax.tools.Diagnostic;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Rejects source patterns whose APIs violate platform, encoding or reflection constraints.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ForbiddenApiTest {

    /**
     * Reflective operations forbidden when their receiver derives from a declared-member lookup.
     */
    private static final Set<String> REFLECTIVE_ACCESS = Set.of(
            "invoke", "newInstance", "get", "set", "getBoolean", "getByte", "getChar", "getShort", "getInt",
            "getLong", "getFloat", "getDouble", "setBoolean", "setByte", "setChar", "setShort", "setInt",
            "setLong", "setFloat", "setDouble");

    /**
     * Declared-member lookup operations whose values must not be reflectively accessed.
     */
    private static final Set<String> DECLARED_LOOKUPS = Set.of(
            "getDeclaredMethod", "getDeclaredMethods", "getDeclaredField", "getDeclaredFields",
            "getDeclaredConstructor", "getDeclaredConstructors");

    /**
     * Byte-producing method names recognized without attribution.
     */
    private static final Set<String> BYTE_METHODS = Set.of(
            "getBytes", "readAllBytes", "readNBytes", "toByteArray");

    /**
     * Report for the real repository, initialized before test methods run.
     */
    @NotNull
    private Report report = Report.empty();

    /**
     * Scans the real repository once for all component assertions.
     */
    @BeforeAll
    void scanRepository() {
        this.report = scan(Repository.current());
    }

    @Test
    @DisplayName("core does not use ServiceLoader")
    void serviceLoaderStaysOutOfCore() {
        assertThat(this.report.serviceLoaderInCore()).as("ServiceLoader references in core").isEmpty();
    }

    @Test
    @DisplayName("byte arrays are converted to strings only with an explicit charset")
    void stringsFromBytesNameACharset() {
        assertThat(this.report.stringFromBytes()).as("charset-free String constructors").isEmpty();
    }

    @Test
    @DisplayName("regular expressions do not use the broad Unicode linebreak matcher")
    void linebreakMatchersAreExplicit() {
        assertThat(this.report.linebreakMatcher()).as("broad linebreak matchers").isEmpty();
    }

    @Test
    @DisplayName("preview flags and incubator modules are absent")
    void previewAndIncubatorFeaturesAreAbsent() {
        assertThat(this.report.previewAndIncubator()).as("preview or incubator usage").isEmpty();
    }

    @Test
    @DisplayName("process termination is confined to the driver and worker entry points")
    void processTerminationIsConfined() {
        assertThat(this.report.systemExit()).as("process termination calls").isEmpty();
    }

    @Test
    @DisplayName("deep or non-public reflection patterns are absent")
    void reflectionPatternsAreSafe() {
        assertThat(this.report.reflection()).as("forbidden reflection").isEmpty();
    }

    @Test
    @DisplayName("class lookup never initializes a class implicitly")
    void classLookupAvoidsInitialization() {
        assertThat(this.report.initializingForName()).as("initializing Class.forName calls").isEmpty();
    }

    @Test
    @DisplayName("class-path and module scanning APIs are absent")
    void scanningApisAreAbsent() {
        assertThat(this.report.scanning()).as("class-path or module scanning").isEmpty();
    }

    @Test
    @DisplayName("internal JDK packages are absent")
    void internalJdkApisAreAbsent() {
        assertThat(this.report.internalJdk()).as("internal JDK references").isEmpty();
    }

    @Test
    @DisplayName("dynamic proxies are absent")
    void dynamicProxiesAreAbsent() {
        assertThat(this.report.proxies()).as("dynamic proxy references").isEmpty();
    }

    @Test
    @DisplayName("StackOverflowError catches are confined to designated boundaries")
    void stackOverflowCatchesAreConfined() {
        assertThat(this.report.stackOverflowCatch()).as("StackOverflowError catch sites").isEmpty();
    }

    /**
     * Scans POM text and published production Java sources for forbidden patterns.
     *
     * @param repository repository to inspect
     * @return immutable component report
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    static Report scan(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final MutableReport findings = new MutableReport();
        checkBuildConfiguration(repository, findings.previewAndIncubator);
        final Map<String, List<CatchSite>> boundedCatchSites = new LinkedHashMap<>();
        JavaSources.forEach(repository, ForbiddenApiTest::isPublishedMainSource,
                (@NotNull final ParsedSource source) -> scanSource(source, findings, boundedCatchSites));
        for (final Map.Entry<String, List<CatchSite>> entry : boundedCatchSites.entrySet()) {
            final List<CatchSite> sites = entry.getValue();
            if (sites.size() > 1) {
                for (final CatchSite site : sites) {
                    findings.stackOverflowCatch.add(site.location(), site.line(), entry.getKey()
                            + " may catch StackOverflowError at one site only; found " + sites.size());
                }
            }
        }
        return findings.freeze();
    }

    /**
     * Selects production sources of published modules while excluding examples.
     *
     * @param file candidate source
     * @return {@code true} when forbidden-API scanning applies
     */
    private static boolean isPublishedMainSource(@NotNull final SourceFile file) {
        if (file.set() != SourceSet.MAIN || !ModuleMap.hasSources(file.module())) {
            return false;
        }
        final ModuleSpec module = ModuleMap.find(file.module());
        return module != null && module.published();
    }

    /**
     * Checks searchable POM and Maven configuration text for preview and incubator switches.
     *
     * @param repository repository to inspect
     * @param findings destination findings
     */
    private static void checkBuildConfiguration(@NotNull final Repository repository,
                                                @NotNull final Findings findings) {
        checkBuildText("pom.xml", repository.rootPom().text(), findings);
        for (final String module : repository.existingModules()) {
            checkBuildText(module + "/pom.xml",
                    Pom.read(repository.moduleDirectory(module).resolve("pom.xml")).text(), findings);
        }
        checkPlainBuildFile(repository, ".mvn/jvm.config", findings);
        checkPlainBuildFile(repository, ".mvn/maven.config", findings);
    }

    /**
     * Checks one POM's comment-free searchable text.
     *
     * @param location repository-relative location
     * @param text searchable POM text
     * @param findings destination findings
     */
    private static void checkBuildText(@NotNull final String location, @NotNull final String text,
                                       @NotNull final Findings findings) {
        if (text.contains("--enable-preview")) {
            findings.add(location, 0, "--enable-preview is forbidden");
        }
        if (text.contains("jdk.incubator")) {
            findings.add(location, 0, "incubator modules are forbidden");
        }
    }

    /**
     * Checks a plain Maven configuration file when present.
     *
     * @param repository repository to inspect
     * @param relativePath configuration path
     * @param findings destination findings
     * @throws UncheckedIOException if the file cannot be read
     */
    private static void checkPlainBuildFile(@NotNull final Repository repository,
                                            @NotNull final String relativePath,
                                            @NotNull final Findings findings) {
        final Path file = repository.root().resolve(relativePath);
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            checkBuildText(relativePath, Files.readString(file, StandardCharsets.UTF_8), findings);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + file, exception);
        }
    }

    /**
     * Checks references and syntax patterns in one production source.
     *
     * @param source parsed source
     * @param findings mutable component findings
     * @param boundedCatchSites catch sites counted per runtime or driver module
     */
    private static void scanSource(@NotNull final ParsedSource source, @NotNull final MutableReport findings,
                                   @NotNull final Map<String, List<CatchSite>> boundedCatchSites) {
        final List<Reference> references = References.collect(source);
        for (final Reference reference : references) {
            if ("aether-nodes-core".equals(source.file().module())
                    && JavaNames.isWithin(reference.qualifiedName(), "java.util.ServiceLoader")) {
                findings.serviceLoaderInCore.add(source, reference.tree(),
                        "ServiceLoader is not used in core; languages register implementations explicitly");
            }
            if (JavaNames.isWithin(reference.qualifiedName(), "java.lang.module.ModuleFinder")
                    || JavaNames.isWithin(reference.qualifiedName(), "java.lang.module.ModuleReader")) {
                findings.scanning.add(source, reference.tree(), "module scanning is forbidden");
            }
            if (JavaNames.isWithin(reference.packageName(), "sun")
                    || JavaNames.isWithin(reference.packageName(), "jdk.internal")) {
                findings.internalJdk.add(source, reference.tree(),
                        "internal JDK API " + reference.packageName() + " is forbidden");
            }
            if (JavaNames.isWithin(reference.qualifiedName(), "java.lang.reflect.Proxy")) {
                findings.proxies.add(source, reference.tree(), "dynamic proxies are forbidden");
            }
            if (JavaNames.isWithin(reference.packageName(), "jdk.incubator")) {
                findings.previewAndIncubator.add(source, reference.tree(), "incubator modules are forbidden");
            }
        }
        final Set<String> staticImports = staticImports(source);
        new SourceScanner(source, findings, boundedCatchSites, staticImports).scan(source.unit(), null);
    }

    /**
     * Collects static-import names used by bare-call checks.
     *
     * @param source parsed source
     * @return immutable qualified static-import set
     */
    @NotNull
    private static Set<String> staticImports(@NotNull final ParsedSource source) {
        final Set<String> result = new LinkedHashSet<>();
        source.unit().getImports().stream()
                .filter((@NotNull final var importTree) -> importTree.isStatic())
                .forEach((@NotNull final var importTree) -> {
                    final String name = JavaNames.qualifiedName(importTree.getQualifiedIdentifier());
                    if (name != null) {
                        result.add(name);
                    }
                });
        return Set.copyOf(result);
    }

    /**
     * Reports whether a bare method is imported exactly or through a wildcard.
     *
     * @param imports static import names
     * @param owner declaring type name
     * @param method method name
     * @return {@code true} when imported
     */
    private static boolean isStaticImported(@NotNull final Set<String> imports, @NotNull final String owner,
                                            @NotNull final String method) {
        return imports.contains(owner + "." + method) || imports.contains(owner + ".*");
    }

    /**
     * Returns a method invocation's simple method name.
     *
     * @param invocation method invocation
     * @return simple method name
     */
    @NotNull
    private static String methodName(@NotNull final MethodInvocationTree invocation) {
        final ExpressionTree select = invocation.getMethodSelect();
        if (select instanceof final IdentifierTree identifier) {
            return identifier.getName().toString();
        }
        return ((MemberSelectTree) select).getIdentifier().toString();
    }

    /**
     * Returns the receiver name of a selected method, when it is a pure dotted name.
     *
     * @param invocation method invocation
     * @return receiver text, or {@code null} for bare or computed calls
     */
    @Nullable
    private static String receiverName(@NotNull final MethodInvocationTree invocation) {
        if (invocation.getMethodSelect() instanceof final MemberSelectTree select) {
            return JavaNames.qualifiedName(select.getExpression());
        }
        return null;
    }

    /**
     * Removes parentheses and casts from an expression.
     *
     * @param expression expression to normalize
     * @return innermost expression
     */
    @NotNull
    private static ExpressionTree strip(@NotNull final ExpressionTree expression) {
        ExpressionTree current = expression;
        while (true) {
            if (current instanceof final ParenthesizedTree parentheses) {
                current = parentheses.getExpression();
            } else if (current instanceof final TypeCastTree cast) {
                current = cast.getExpression();
            } else {
                return current;
            }
        }
    }

    /**
     * Reports whether an expression determinably produces bytes for charset-constructor checks.
     *
     * @param expression constructor argument
     * @param source parsed source that provides declaration positions
     * @param path syntax path at the constructor call
     * @return {@code true} when the expression is known to have byte-array shape
     */
    private static boolean isByteExpression(@NotNull final ExpressionTree expression,
                                            @NotNull final ParsedSource source, @NotNull final TreePath path) {
        if (isDirectByteExpression(expression)) {
            return true;
        }
        final ExpressionTree variableExpression = withoutParentheses(expression);
        final String variable = variableName(variableExpression);
        if (variable == null) {
            return false;
        }
        final List<VariableTree> declarations = isExplicitThisField(variableExpression)
                ? fieldsInEnclosingClasses(path, variable) : variablesInScope(source, path, variable);
        return !declarations.isEmpty() && declarations.stream().allMatch(ForbiddenApiTest::isByteVariable);
    }

    /**
     * Removes parentheses while preserving casts that carry source-level type evidence.
     *
     * @param expression expression to normalize
     * @return innermost expression not enclosed by parentheses
     */
    @NotNull
    private static ExpressionTree withoutParentheses(@NotNull final ExpressionTree expression) {
        ExpressionTree current = expression;
        while (current instanceof final ParenthesizedTree parentheses) {
            current = parentheses.getExpression();
        }
        return current;
    }

    /**
     * Reports whether an expression directly has a recognized byte-array-producing shape.
     *
     * <p>Parentheses are transparent, while a cast retains its declared array type. This distinction prevents stripping
     * away the only evidence available for a cast from an unattributed expression.
     *
     * @param expression expression to inspect
     * @return {@code true} for a byte array creation or cast, or a known byte-producing invocation
     */
    private static boolean isDirectByteExpression(@NotNull final ExpressionTree expression) {
        final ExpressionTree current = withoutParentheses(expression);
        if (current instanceof final NewArrayTree array) {
            return isByteType(array.getType());
        }
        if (current instanceof final TypeCastTree cast) {
            return cast.getType() instanceof final ArrayTypeTree array && isByteType(array.getType());
        }
        return current instanceof final MethodInvocationTree invocation
                && BYTE_METHODS.contains(methodName(invocation));
    }

    /**
     * Extracts a plain identifier or {@code this.field} variable name.
     *
     * @param expression normalized expression
     * @return variable name, or {@code null} for another expression shape
     */
    @Nullable
    private static String variableName(@NotNull final ExpressionTree expression) {
        if (expression instanceof final IdentifierTree identifier) {
            return identifier.getName().toString();
        }
        if (expression instanceof final MemberSelectTree select
                && select.getExpression() instanceof final IdentifierTree receiver
                && receiver.getName().contentEquals("this")) {
            return select.getIdentifier().toString();
        }
        return null;
    }

    /**
     * Reports whether an expression is an explicit {@code this.field} access.
     *
     * @param expression normalized expression
     * @return {@code true} when the expression selects a field from {@code this}
     */
    private static boolean isExplicitThisField(@NotNull final ExpressionTree expression) {
        return expression instanceof final MemberSelectTree select
                && select.getExpression() instanceof final IdentifierTree receiver
                && receiver.getName().contentEquals("this");
    }

    /**
     * Reports whether a variable declaration has byte-array type or a byte-producing {@code var} initializer.
     *
     * @param variable variable declaration
     * @return {@code true} when the declaration determinably denotes bytes
     */
    private static boolean isByteVariable(@NotNull final VariableTree variable) {
        final Tree type = variable.getType();
        if (type instanceof final ArrayTypeTree array && isByteType(array.getType())) {
            return true;
        }
        if (type == null
                || (type instanceof final IdentifierTree identifier && identifier.getName().contentEquals("var"))) {
            final ExpressionTree initializer = variable.getInitializer();
            return initializer != null && isDirectByteExpression(initializer);
        }
        return false;
    }

    /**
     * Reports whether a syntax type is primitive {@code byte}.
     *
     * @param type type tree, possibly absent for an inferred array initializer
     * @return {@code true} for primitive byte
     */
    private static boolean isByteType(@Nullable final Tree type) {
        return type instanceof final PrimitiveTypeTree primitive
                && primitive.getPrimitiveTypeKind() == TypeKind.BYTE;
    }

    /**
     * Resolves declarations from executable scopes, then fields of enclosing classes.
     *
     * @param source parsed source that provides declaration positions
     * @param path use-site path
     * @param name variable name
     * @return declarations from the first scope containing the name
     */
    @NotNull
    private static List<VariableTree> variablesInScope(@NotNull final ParsedSource source,
                                                       @NotNull final TreePath path, @NotNull final String name) {
        final List<VariableTree> local = localVariablesInExecutable(source, path, name);
        if (!local.isEmpty()) {
            return local;
        }
        return fieldsInEnclosingClasses(path, name);
    }

    /**
     * Resolves same-name fields through enclosing classes, from inner to outer.
     *
     * @param path use-site path
     * @param name field name
     * @return matching fields from the nearest enclosing class that contains the name
     */
    @NotNull
    private static List<VariableTree> fieldsInEnclosingClasses(@NotNull final TreePath path,
                                                                @NotNull final String name) {
        TreePath current = path;
        while (current != null) {
            if (current.getLeaf() instanceof final ClassTree type) {
                final List<VariableTree> fields = new ArrayList<>();
                for (final Tree member : type.getMembers()) {
                    if (member instanceof final VariableTree variable && variable.getName().contentEquals(name)) {
                        fields.add(variable);
                    }
                }
                if (!fields.isEmpty()) {
                    return List.copyOf(fields);
                }
            }
            current = current.getParentPath();
        }
        return List.of();
    }

    /**
     * Resolves same-name declarations through enclosing lambda and method scopes.
     *
     * <p>The lookup checks the innermost lambda first, then each enclosing lambda, followed by the enclosing method
     * or constructor. Parameters and preceding local declarations form each executable scope.
     *
     * @param source parsed source that provides declaration positions
     * @param path use-site path
     * @param name variable name
     * @return matching parameters and local declarations from the nearest scope that contains the name
     */
    @NotNull
    private static List<VariableTree> localVariablesInExecutable(@NotNull final ParsedSource source,
                                                                 @NotNull final TreePath path,
                                                                 @NotNull final String name) {
        TreePath current = path;
        while (current != null) {
            final Tree leaf = current.getLeaf();
            final List<VariableTree> local;
            if (leaf instanceof final LambdaExpressionTree lambda) {
                local = localVariables(source, lambda, path, name);
            } else if (leaf instanceof final MethodTree method) {
                local = localVariables(source, method, path, name);
            } else {
                current = current.getParentPath();
                continue;
            }
            if (!local.isEmpty()) {
                return local;
            }
            current = current.getParentPath();
        }
        return List.of();
    }

    /**
     * Collects same-name parameters and preceding locals of one method while excluding nested scopes.
     *
     * @param source parsed source that provides declaration positions
     * @param method method or constructor
     * @param usePath path of the identifier use
     * @param name requested variable name
     * @return matching declarations
     */
    @NotNull
    private static List<VariableTree> localVariables(@NotNull final ParsedSource source,
                                                     @NotNull final MethodTree method,
                                                     @NotNull final TreePath usePath, @NotNull final String name) {
        final List<VariableTree> result = new ArrayList<>();
        for (final VariableTree parameter : method.getParameters()) {
            if (parameter.getName().contentEquals(name)) {
                result.add(parameter);
            }
        }
        if (method.getBody() != null) {
            collectLocalVariables(source, method.getBody(), usePath, name, result);
        }
        return List.copyOf(result);
    }

    /**
     * Collects same-name parameters and preceding locals of one lambda while excluding nested scopes.
     *
     * @param source parsed source that provides declaration positions
     * @param lambda lambda expression
     * @param usePath path of the identifier use
     * @param name requested variable name
     * @return matching declarations
     */
    @NotNull
    private static List<VariableTree> localVariables(@NotNull final ParsedSource source,
                                                     @NotNull final LambdaExpressionTree lambda,
                                                     @NotNull final TreePath usePath, @NotNull final String name) {
        final List<VariableTree> result = new ArrayList<>();
        for (final VariableTree parameter : lambda.getParameters()) {
            if (parameter.getName().contentEquals(name)) {
                result.add(parameter);
            }
        }
        collectLocalVariables(source, lambda.getBody(), usePath, name, result);
        return List.copyOf(result);
    }

    /**
     * Collects preceding variables from one executable body without entering nested classes or lambdas.
     *
     * @param source parsed source that provides declaration positions
     * @param body executable body tree
     * @param usePath path of the identifier use
     * @param name requested variable name
     * @param result destination declarations
     */
    private static void collectLocalVariables(@NotNull final ParsedSource source, @NotNull final Tree body,
                                              @NotNull final TreePath usePath, @NotNull final String name,
                                              @NotNull final List<VariableTree> result) {
        final long usePosition = source.docTrees().getSourcePositions().getStartPosition(source.unit(),
                usePath.getLeaf());
        new TreeScanner<Void, Void>() {
            /*
             * Records matching local declarations that precede the identifier use.
             *
             * @param node variable declaration
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitVariable(@NotNull final VariableTree node, @Nullable final Void unused) {
                final long declarationPosition = source.docTrees().getSourcePositions()
                        .getStartPosition(source.unit(), node);
                if (node.getName().contentEquals(name) && declarationPosition != Diagnostic.NOPOS
                        && usePosition != Diagnostic.NOPOS && declarationPosition < usePosition) {
                    result.add(node);
                }
                return super.visitVariable(node, null);
            }

            /*
             * Keeps nested classes outside the enclosing local scope.
             *
             * @param node nested class
             * @param unused scanner context
             * @return always {@code null}
             */
            @Override
            @Nullable
            public Void visitClass(@NotNull final ClassTree node, @Nullable final Void unused) {
                return null;
            }

            /*
             * Keeps nested lambdas outside the enclosing local scope.
             *
             * @param node nested lambda
             * @param unused scanner context
             * @return always {@code null}
             */
            @Override
            @Nullable
            public Void visitLambdaExpression(@NotNull final LambdaExpressionTree node,
                                              @Nullable final Void unused) {
                return null;
            }
        }.scan(body, null);
    }

    /**
     * Resolves same-name declarations in only the innermost executable scope.
     *
     * @param path use-site path
     * @param name variable name
     * @return matching parameters and locals of the innermost executable, or an empty list
     */
    @NotNull
    private static List<VariableTree> localVariablesInInnermostExecutable(@NotNull final TreePath path,
                                                                           @NotNull final String name) {
        TreePath current = path;
        while (current != null) {
            final Tree leaf = current.getLeaf();
            if (leaf instanceof final MethodTree method) {
                return allLocalVariables(method.getParameters(), method.getBody(), name);
            }
            if (leaf instanceof final LambdaExpressionTree lambda) {
                return allLocalVariables(lambda.getParameters(), lambda.getBody(), name);
            }
            current = current.getParentPath();
        }
        return List.of();
    }

    /**
     * Collects same-name parameters and locals while excluding nested executable scopes.
     *
     * @param parameters executable parameters
     * @param body executable body, or {@code null}
     * @param name requested variable name
     * @return matching declarations
     */
    @NotNull
    private static List<VariableTree> allLocalVariables(@NotNull final List<? extends VariableTree> parameters,
            @Nullable final Tree body,
            @NotNull final String name) {
        final List<VariableTree> result = new ArrayList<>();
        for (final VariableTree parameter : parameters) {
            if (parameter.getName().contentEquals(name)) {
                result.add(parameter);
            }
        }
        if (body != null) {
            collectAllLocalVariables(body, name, result);
        }
        return List.copyOf(result);
    }

    /**
     * Collects variables from one executable body without entering nested classes or lambdas.
     *
     * @param body executable body tree
     * @param name requested variable name
     * @param result destination declarations
     */
    private static void collectAllLocalVariables(@NotNull final Tree body, @NotNull final String name,
                                                 @NotNull final List<VariableTree> result) {
        new TreeScanner<Void, Void>() {
            /*
             * Records matching local declarations.
             *
             * @param node variable declaration
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitVariable(@NotNull final VariableTree node, @Nullable final Void unused) {
                if (node.getName().contentEquals(name)) {
                    result.add(node);
                }
                return super.visitVariable(node, null);
            }

            /*
             * Keeps nested classes outside the enclosing local scope.
             *
             * @param node nested class
             * @param unused scanner context
             * @return always {@code null}
             */
            @Override
            @Nullable
            public Void visitClass(@NotNull final ClassTree node, @Nullable final Void unused) {
                return null;
            }

            /*
             * Keeps nested lambdas outside the enclosing local scope.
             *
             * @param node nested lambda
             * @param unused scanner context
             * @return always {@code null}
             */
            @Override
            @Nullable
            public Void visitLambdaExpression(@NotNull final LambdaExpressionTree node,
                                              @Nullable final Void unused) {
                return null;
            }
        }.scan(body, null);
    }

    /**
     * Reports whether an expression derives from a declared-member lookup.
     *
     * @param expression receiver expression
     * @param path use-site path
     * @param resolving local names currently being expanded
     * @return {@code true} when the derivation is established
     */
    private static boolean derivedFromDeclared(@NotNull final ExpressionTree expression,
                                               @NotNull final TreePath path,
                                               @NotNull final Set<String> resolving) {
        final ExpressionTree normalized = strip(expression);
        if (normalized instanceof final MethodInvocationTree invocation
                && DECLARED_LOOKUPS.contains(methodName(invocation))) {
            return true;
        }
        if (normalized instanceof final ArrayAccessTree access) {
            return derivedFromDeclared(access.getExpression(), path, resolving);
        }
        final String name = variableName(normalized);
        if (name == null || !resolving.add(name)) {
            return false;
        }
        try {
            TreePath current = path;
            while (current != null) {
                if (current.getLeaf() instanceof final EnhancedForLoopTree loop
                        && loop.getVariable().getName().contentEquals(name)) {
                    return derivedFromDeclared(loop.getExpression(), path, resolving);
                }
                current = current.getParentPath();
            }
            final List<VariableTree> declarations = localVariablesInInnermostExecutable(path, name);
            if (declarations.isEmpty()) {
                return false;
            }
            for (final VariableTree declaration : declarations) {
                final ExpressionTree initializer = declaration.getInitializer();
                if (initializer == null || !derivedFromDeclared(initializer, path, resolving)) {
                    return false;
                }
            }
            return true;
        } finally {
            resolving.remove(name);
        }
    }

    /**
     * Reports whether a catch parameter type includes {@code StackOverflowError}.
     *
     * @param catchTree catch clause
     * @return {@code true} when the caught type or union contains the error type
     */
    private static boolean catchesStackOverflow(@NotNull final CatchTree catchTree) {
        final Tree type = catchTree.getParameter().getType();
        if (type instanceof final UnionTypeTree union) {
            for (final Tree alternative : union.getTypeAlternatives()) {
                if (isStackOverflowType(alternative)) {
                    return true;
                }
            }
            return false;
        }
        return isStackOverflowType(type);
    }

    /**
     * Tests one catch type spelling.
     *
     * @param type catch parameter type
     * @return {@code true} for simple or fully qualified {@code StackOverflowError}
     */
    private static boolean isStackOverflowType(@NotNull final Tree type) {
        final String name = JavaNames.qualifiedName(type);
        return "StackOverflowError".equals(name) || "java.lang.StackOverflowError".equals(name);
    }

    /**
     * Scans syntax patterns requiring use-site paths or module context.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SourceScanner extends TreePathScanner<Void, Void> {

        /**
         * Parsed source being scanned.
         */
        private final ParsedSource source;

        /**
         * Mutable destination categories.
         */
        private final MutableReport findings;

        /**
         * Runtime and driver catch sites counted after all sources are scanned.
         */
        private final Map<String, List<CatchSite>> boundedCatchSites;

        /**
         * Static imports used to recognize bare calls.
         */
        private final Set<String> staticImports;

        /**
         * Creates a contextual syntax scanner.
         *
         * @param source parsed source
         * @param findings mutable destination categories
         * @param boundedCatchSites module-level catch-site accumulator
         * @param staticImports static imports of the compilation unit
         */
        SourceScanner(@NotNull final ParsedSource source, @NotNull final MutableReport findings,
                      @NotNull final Map<String, List<CatchSite>> boundedCatchSites,
                      @NotNull final Set<String> staticImports) {
            this.source = source;
            this.findings = findings;
            this.boundedCatchSites = boundedCatchSites;
            this.staticImports = staticImports;
        }

        /**
         * Checks constructor charset requirements.
         *
         * @param node constructor invocation
         * @param unused scanner context
         * @return scan continuation result
         */
        @Override
        @Nullable
        public Void visitNewClass(@NotNull final NewClassTree node, @Nullable final Void unused) {
            final String type = JavaNames.qualifiedName(node.getIdentifier());
            if (("String".equals(type) || "java.lang.String".equals(type))
                    && hasCharsetFreeArity(node.getArguments(), this.source, this.getCurrentPath())
                    && isByteExpression(node.getArguments().getFirst(), this.source, this.getCurrentPath())) {
                this.findings.stringFromBytes.add(this.source, node, "new String(byte[]) without a charset");
            }
            return super.visitNewClass(node, null);
        }

        /**
         * Checks broad linebreak literals.
         *
         * @param node literal tree
         * @param unused scanner context
         * @return scan continuation result
         */
        @Override
        @Nullable
        public Void visitLiteral(@NotNull final LiteralTree node, @Nullable final Void unused) {
            if (node.getValue() instanceof final String value && containsBroadLinebreak(value)) {
                this.findings.linebreakMatcher.add(this.source, node,
                        "\\R also matches U+000B, U+000C, U+0085, U+2028 and U+2029; split on \\n, \\r\\n and \\r");
            }
            return super.visitLiteral(node, null);
        }

        /**
         * Checks termination, reflection, lookup, scanning and proxy invocations.
         *
         * @param node method invocation
         * @param unused scanner context
         * @return scan continuation result
         */
        @Override
        @Nullable
        public Void visitMethodInvocation(@NotNull final MethodInvocationTree node, @Nullable final Void unused) {
            final String name = methodName(node);
            this.checkTermination(node, name);
            this.checkReflection(node, name);
            this.checkClassLookup(node, name);
            if (("getResources".equals(name) || "getSystemResources".equals(name))
                    && !this.isMavenProjectResources(node, name)) {
                this.findings.scanning.add(this.source, node, "class-path scanning through getResources is forbidden");
            }
            if ("newProxyInstance".equals(name)) {
                this.findings.proxies.add(this.source, node, "dynamic proxies are forbidden");
            }
            return super.visitMethodInvocation(node, null);
        }

        /**
         * Distinguishes Maven project resource declarations from class-path resource enumeration.
         *
         * <p>The syntax-only scanner has no attributed receiver type. Maven plugin sources therefore receive one narrow
         * exemption only for a {@code this.project} field declared as the imported {@code MavenProject} type.
         *
         * @param node method invocation
         * @param name simple method name
         * @return whether the invocation reads Maven project resource declarations
         */
        private boolean isMavenProjectResources(@NotNull final MethodInvocationTree node,
                @NotNull final String name) {
            if (!"getResources".equals(name)
                    || !"aether-nodes-maven-plugin".equals(this.source.file().module())
                    || !"this.project".equals(receiverName(node))) {
                return false;
            }
            final List<VariableTree> fields = fieldsInEnclosingClasses(this.getCurrentPath(), "project");
            return !fields.isEmpty()
                    && fields.stream().allMatch(field ->
                            "MavenProject".equals(JavaNames.qualifiedName(field.getType())))
                    && this.source.unit().getImports().stream()
                            .map(importTree -> JavaNames.qualifiedName(importTree.getQualifiedIdentifier()))
                            .anyMatch("org.apache.maven.project.MavenProject"::equals);
        }

        /**
         * Checks StackOverflowError catch placement and per-module counts.
         *
         * @param node catch clause
         * @param unused scanner context
         * @return scan continuation result
         */
        @Override
        @Nullable
        public Void visitCatch(@NotNull final CatchTree node, @Nullable final Void unused) {
            if (catchesStackOverflow(node)) {
                final String module = this.source.file().module();
                final String topLevel = this.source.topLevelTypeName();
                final boolean testkitBoundary = "aether-nodes-testkit".equals(module)
                        && ("de.splatgames.aether.nodes.testkit.fuzz.FuzzChecks".equals(topLevel)
                        || "de.splatgames.aether.nodes.testkit.invariant.Invariants".equals(topLevel));
                if (!testkitBoundary) {
                    if ("aether-nodes-runtime".equals(module) || "aether-nodes-driver".equals(module)) {
                        this.boundedCatchSites.computeIfAbsent(module,
                                (@NotNull final String unusedModule) -> new ArrayList<>())
                                .add(new CatchSite(this.source.file().relativePath(), this.source.line(node)));
                    } else {
                        this.findings.stackOverflowCatch.add(this.source, node,
                                "catch (StackOverflowError) is allowed only at the designated boundary sites");
                    }
                }
            }
            return super.visitCatch(node, unused);
        }

        /**
         * Checks explicit or imported process-termination calls.
         *
         * @param invocation method invocation
         * @param name simple method name
         */
        private void checkTermination(@NotNull final MethodInvocationTree invocation,
                                      @NotNull final String name) {
            boolean terminates = false;
            final ExpressionTree select = invocation.getMethodSelect();
            if ("exit".equals(name)) {
                if (select instanceof final MemberSelectTree member) {
                    final String receiver = JavaNames.qualifiedName(member.getExpression());
                    terminates = "System".equals(receiver) || "java.lang.System".equals(receiver);
                } else {
                    terminates = isStaticImported(this.staticImports, "java.lang.System", "exit");
                }
            }
            if (("exit".equals(name) || "halt".equals(name))
                    && select instanceof final MemberSelectTree member
                    && member.getExpression() instanceof final MethodInvocationTree receiver
                    && "getRuntime".equals(methodName(receiver))) {
                final String runtime = receiverName(receiver);
                terminates = terminates || "Runtime".equals(runtime) || "java.lang.Runtime".equals(runtime);
            }
            final boolean allowed = ("aether-nodes-driver".equals(this.source.file().module())
                    && "de.splatgames.aether.nodes.driver.DriverMain".equals(this.source.topLevelTypeName()))
                    || ("aether-nodes-process".equals(this.source.file().module())
                    && "de.splatgames.aether.nodes.process.isolation.worker.WorkerMain"
                    .equals(this.source.topLevelTypeName()));
            if (terminates && !allowed) {
                this.findings.systemExit.add(this.source, invocation,
                        "System.exit and Runtime.exit/halt are allowed only in "
                                + "de.splatgames.aether.nodes.driver.DriverMain and "
                                + "de.splatgames.aether.nodes.process.isolation.worker.WorkerMain");
            }
        }

        /**
         * Checks forbidden reflective operation shapes.
         *
         * @param invocation method invocation
         * @param name simple method name
         */
        private void checkReflection(@NotNull final MethodInvocationTree invocation,
                                     @NotNull final String name) {
            if ("setAccessible".equals(name)) {
                this.findings.reflection.add(this.source, invocation, "setAccessible is forbidden");
            } else if ("trySetAccessible".equals(name)) {
                this.findings.reflection.add(this.source, invocation, "trySetAccessible is forbidden");
            } else if ("privateLookupIn".equals(name)) {
                this.findings.reflection.add(this.source, invocation,
                        "MethodHandles.privateLookupIn is forbidden; use the caller's Lookup");
            }
            if (REFLECTIVE_ACCESS.contains(name)
                    && invocation.getMethodSelect() instanceof final MemberSelectTree select
                    && derivedFromDeclared(select.getExpression(), this.getCurrentPath(), new HashSet<>())) {
                this.findings.reflection.add(this.source, invocation,
                        "reflective access to a member obtained through getDeclared* is forbidden");
            }
        }

        /**
         * Checks Class.forName overloads that initialize classes.
         *
         * @param invocation method invocation
         * @param name simple method name
         */
        private void checkClassLookup(@NotNull final MethodInvocationTree invocation,
                                      @NotNull final String name) {
            if (!"forName".equals(name)) {
                return;
            }
            final ExpressionTree select = invocation.getMethodSelect();
            final boolean classCall;
            if (select instanceof final MemberSelectTree member) {
                final String receiver = JavaNames.qualifiedName(member.getExpression());
                classCall = "Class".equals(receiver) || "java.lang.Class".equals(receiver);
            } else {
                classCall = isStaticImported(this.staticImports, "java.lang.Class", "forName");
            }
            if (!classCall) {
                return;
            }
            final List<? extends ExpressionTree> arguments = invocation.getArguments();
            if (arguments.size() == 1) {
                this.findings.initializingForName.add(this.source, invocation,
                        "Class.forName(name) initializes the class; use Class.forName(name, false, loader)");
            } else if (arguments.size() == 3 && !isFalseLiteral(arguments.get(1))) {
                this.findings.initializingForName.add(this.source, invocation,
                        "Class.forName with initialize other than the literal false is forbidden");
            }
        }
    }

    /**
     * Reports whether a source expression has an integral primitive type recognized without attribution.
     *
     * @param expression expression to inspect
     * @param source parsed source that provides declaration positions
     * @param path syntax path at the expression use
     * @return {@code true} for an integer literal or a resolved byte, short, char or int declaration
     */
    private static boolean isIntegralExpression(@NotNull final ExpressionTree expression,
                                                @NotNull final ParsedSource source, @NotNull final TreePath path) {
        final ExpressionTree normalized = withoutParentheses(expression);
        if (normalized.getKind() == Tree.Kind.INT_LITERAL) {
            return true;
        }
        final String variable = variableName(normalized);
        if (variable == null) {
            return false;
        }
        final List<VariableTree> declarations = isExplicitThisField(normalized)
                ? fieldsInEnclosingClasses(path, variable) : variablesInScope(source, path, variable);
        return !declarations.isEmpty() && declarations.stream().allMatch(ForbiddenApiTest::isIntegralVariable);
    }

    /**
     * Reports whether a variable declaration has one of the integral primitive types accepted by the legacy overload.
     *
     * @param variable variable declaration
     * @return {@code true} for a byte, short, char or int declaration
     */
    private static boolean isIntegralVariable(@NotNull final VariableTree variable) {
        if (!(variable.getType() instanceof final PrimitiveTypeTree primitive)) {
            return false;
        }
        return switch (primitive.getPrimitiveTypeKind()) {
            case BYTE, SHORT, CHAR, INT -> true;
            default -> false;
        };
    }

    /**
     * Reports whether String constructor arguments match a charset-free byte overload shape.
     *
     * <p>The four-argument charset overload shares an integer second argument with the legacy hibyte overload. A
     * final argument resolved as an integral primitive is the unambiguous source form the checker can recognize
     * without type attribution.
     *
     * @param arguments constructor arguments
     * @param source parsed source that provides declaration positions
     * @param path syntax path at the constructor call
     * @return {@code true} for one, three, integer-second two, or integral-final four argument forms
     */
    private static boolean hasCharsetFreeArity(@NotNull final List<? extends ExpressionTree> arguments,
                                               @NotNull final ParsedSource source, @NotNull final TreePath path) {
        if (arguments.size() == 1 || arguments.size() == 3) {
            return true;
        }
        if (arguments.size() == 2) {
            return arguments.get(1).getKind() == Tree.Kind.INT_LITERAL;
        }
        return arguments.size() == 4 && isIntegralExpression(arguments.get(3), source, path);
    }

    /**
     * Reports whether a string value contains an odd backslash run immediately before {@code R}.
     *
     * @param value runtime string-literal value
     * @return {@code true} when the broad linebreak escape is present
     */
    private static boolean containsBroadLinebreak(@NotNull final String value) {
        for (int index = 0; index < value.length(); index++) {
            if (value.charAt(index) != 'R') {
                continue;
            }
            int slashes = 0;
            for (int cursor = index - 1; cursor >= 0 && value.charAt(cursor) == '\\'; cursor--) {
                slashes++;
            }
            if ((slashes & 1) == 1) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether an expression is exactly the boolean literal {@code false}.
     *
     * @param expression expression to inspect
     * @return {@code true} only for the literal
     */
    private static boolean isFalseLiteral(@NotNull final ExpressionTree expression) {
        return expression instanceof final LiteralTree literal && Boolean.FALSE.equals(literal.getValue());
    }

    /**
     * Holds mutable finding categories during one scan.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MutableReport {

        /**
         * Core ServiceLoader findings.
         */
        private final Findings serviceLoaderInCore = Findings.create();
        /**
         * Charset-free string findings.
         */
        private final Findings stringFromBytes = Findings.create();
        /**
         * Broad linebreak matcher findings.
         */
        private final Findings linebreakMatcher = Findings.create();
        /**
         * Preview and incubator findings.
         */
        private final Findings previewAndIncubator = Findings.create();
        /**
         * Process termination findings.
         */
        private final Findings systemExit = Findings.create();
        /**
         * Reflection findings.
         */
        private final Findings reflection = Findings.create();
        /**
         * Initializing class lookup findings.
         */
        private final Findings initializingForName = Findings.create();
        /**
         * Class-path or module scanning findings.
         */
        private final Findings scanning = Findings.create();
        /**
         * Internal JDK findings.
         */
        private final Findings internalJdk = Findings.create();
        /**
         * Dynamic proxy findings.
         */
        private final Findings proxies = Findings.create();
        /**
         * Stack-overflow catch findings.
         */
        private final Findings stackOverflowCatch = Findings.create();

        /**
         * Freezes all categories into one immutable report.
         *
         * @return immutable report
         */
        @NotNull
        private Report freeze() {
            return new Report(
                    this.serviceLoaderInCore.list(), this.stringFromBytes.list(), this.linebreakMatcher.list(),
                    this.previewAndIncubator.list(), this.systemExit.list(), this.reflection.list(),
                    this.initializingForName.list(), this.scanning.list(), this.internalJdk.list(),
                    this.proxies.list(), this.stackOverflowCatch.list());
        }
    }

    /**
     * Stores one rendered catch location beyond the parser callback lifetime.
     *
     * @param location repository-relative source path
     * @param line one-based catch line
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record CatchSite(@NotNull String location, long line) {
    }

    /**
     * Groups independently asserted forbidden-API findings.
     *
     * @param serviceLoaderInCore ServiceLoader references in core
     * @param stringFromBytes charset-free byte-to-string conversions
     * @param linebreakMatcher broad Unicode linebreak escapes
     * @param previewAndIncubator preview flags and incubator references
     * @param systemExit process termination outside the driver entry point
     * @param reflection forbidden reflection patterns
     * @param initializingForName class-initializing lookup calls
     * @param scanning class-path and module scanning
     * @param internalJdk internal JDK package references
     * @param proxies dynamic proxy references
     * @param stackOverflowCatch misplaced or excessive stack-overflow catches
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Report(@NotNull List<String> serviceLoaderInCore, @NotNull List<String> stringFromBytes,
                  @NotNull List<String> linebreakMatcher, @NotNull List<String> previewAndIncubator,
                  @NotNull List<String> systemExit, @NotNull List<String> reflection,
                  @NotNull List<String> initializingForName, @NotNull List<String> scanning,
                  @NotNull List<String> internalJdk, @NotNull List<String> proxies,
                  @NotNull List<String> stackOverflowCatch) {

        /**
         * Returns an empty initialization report.
         *
         * @return empty report
         */
        @NotNull
        static Report empty() {
            return new Report(List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                    List.of(), List.of(), List.of(), List.of());
        }
    }

    /**
     * Verifies the checker against isolated repository trees.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class CheckerItself {

        /**
         * Test-owned directory for synthetic repositories.
         */
        @TempDir
        @NotNull
        Path directory;

        @Test
        @DisplayName("rejects Class.forName with implicit initialization")
        void rejectsInitializingClassLookup() {
            final Repository repository = sourceRepository("aether-nodes-core", "diagnostic", "A", """
                    final class A {
                        Class<?> load(String name) throws Exception { return Class.forName(name); }
                    }
                    """);

            assertThat(scan(repository).initializingForName()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/diagnostic/A.java:3: "
                            + "Class.forName(name) initializes the class; use Class.forName(name, false, loader)");
        }

        @Test
        @DisplayName("accepts Class.forName with literal false initialization")
        void acceptsNonInitializingClassLookup() {
            final Repository repository = sourceRepository("aether-nodes-driver", "driver", "A", """
                    final class A {
                        Class<?> load(String name, ClassLoader loader) throws Exception {
                            return Class.forName(name, false, loader);
                        }
                    }
                    """);

            assertThat(scan(repository).initializingForName()).isEmpty();
        }

        @Test
        @DisplayName("rejects a nonliteral Class.forName initialization argument")
        void rejectsVariableInitializationFlag() {
            final Repository repository = sourceRepository("aether-nodes-driver", "driver", "A", """
                    final class A {
                        Class<?> load(String name, boolean initialize, ClassLoader loader) throws Exception {
                            return Class.forName(name, initialize, loader);
                        }
                    }
                    """);

            assertThat(scan(repository).initializingForName()).containsExactly(
                    "aether-nodes-driver/src/main/java/de/splatgames/aether/nodes/driver/A.java:4: "
                            + "Class.forName with initialize other than the literal false is forbidden");
        }

        @Test
        @DisplayName("accepts the module-aware Class.forName overload")
        void acceptsModuleClassLookup() {
            final Repository repository = sourceRepository("aether-nodes-driver", "driver", "A", """
                    final class A {
                        Class<?> load(Module module, String name) { return Class.forName(module, name); }
                    }
                    """);

            assertThat(scan(repository).initializingForName()).isEmpty();
        }

        @Test
        @DisplayName("rejects a charset-free byte-array String constructor")
        void rejectsCharsetFreeStringConstruction() {
            final Repository repository = sourceRepository("aether-nodes-json", "json", "A", """
                    final class A {
                        String decode(byte[] bytes) { return new String(bytes); }
                    }
                    """);

            assertThat(scan(repository).stringFromBytes()).containsExactly(
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:3: "
                            + "new String(byte[]) without a charset");
        }

        @Test
        @DisplayName("accepts byte-array String construction with a charset")
        void acceptsExplicitCharset() {
            final Repository repository = sourceRepository("aether-nodes-json", "json", "A", """
                    final class A {
                        String decode(byte[] bytes) {
                            return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
                        }
                    }
                    """);

            assertThat(scan(repository).stringFromBytes()).isEmpty();
        }

        @Test
        @DisplayName("accepts offset byte-array String construction with a charset")
        void acceptsOffsetAndLengthWithExplicitCharset() {
            final Repository repository = sourceRepository("aether-nodes-json", "json", "A", """
                    final class A {
                        String decode(byte[] bytes, int length) {
                            return new String(bytes, 0, length, java.nio.charset.StandardCharsets.UTF_8);
                        }
                    }
                    """);

            assertThat(scan(repository).stringFromBytes()).isEmpty();
        }

        @Test
        @DisplayName("rejects four-argument byte-array String constructors with integral final arguments")
        void rejectsFourArgumentIntegralByteConstruction() {
            final Repository repository = sourceRepository("aether-nodes-json", "json", "A", """
                    final class A {
                        private final byte[] bytes = new byte[0];
                        private final byte fieldLength = 1;
                        private final char fieldCount = 1;
                        String local() { final int length = 1; return new String(this.bytes, 0, 1, length); }
                        String parameter(short length) { return new String(this.bytes, 0, 1, length); }
                        String field() { return new String(this.bytes, 0, 1, fieldLength); }
                        String explicitField() { return new String(this.bytes, 0, 1, this.fieldCount); }
                        String literal() { return new String(this.bytes, 0, 1, 1); }
                    }
                    """);

            assertThat(scan(repository).stringFromBytes()).containsExactly(
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:6: "
                            + "new String(byte[]) without a charset",
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:7: "
                            + "new String(byte[]) without a charset",
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:8: "
                            + "new String(byte[]) without a charset",
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:9: "
                            + "new String(byte[]) without a charset",
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:10: "
                            + "new String(byte[]) without a charset");
        }

        @Test
        @DisplayName("accepts four-argument byte-array String constructors with a charset name or object")
        void acceptsFourArgumentCharsetConstruction() {
            final Repository repository = sourceRepository("aether-nodes-json", "json", "A", """
                    final class A {
                        String named(byte[] bytes, int offset, int length) {
                            return new String(bytes, offset, length, "UTF-8");
                        }
                        String object(byte[] bytes, int offset, int length) {
                            return new String(bytes, offset, length, java.nio.charset.StandardCharsets.UTF_8);
                        }
                    }
                    """);

            assertThat(scan(repository).stringFromBytes()).isEmpty();
        }

        @Test
        @DisplayName("distinguishes charset-free byte constructors from character and charset overloads")
        void recognizesByteConstructorShapes() {
            final Repository repository = sourceRepository("aether-nodes-json", "json", "A", """
                    final class A {
                        String chars(char[] chars) { return new String(chars, 0, 1); }
                        String legacy(byte[] bytes) { return new String(bytes, 0); }
                        String file(java.nio.file.Path path) throws Exception {
                            return new String(java.nio.file.Files.readAllBytes(path));
                        }
                        String cast(Object value) { return new String(((byte[]) value)); }
                        String characterCast(Object value) { return new String(((char[]) value)); }
                        String inferred(Object value) { var bytes = (byte[]) value; return new String(bytes); }
                    }
                    """);

            assertThat(scan(repository).stringFromBytes()).containsExactly(
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:4: "
                            + "new String(byte[]) without a charset",
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:6: "
                            + "new String(byte[]) without a charset",
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:8: "
                            + "new String(byte[]) without a charset",
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:10: "
                            + "new String(byte[]) without a charset");
        }

        @Test
        @DisplayName("resolves captured byte arrays through enclosing executable scopes")
        void resolvesCapturedBytesAndRespectsLambdaShadows() {
            final Repository repository = sourceRepository("aether-nodes-json", "json", "A", """
                    final class A {
                        java.util.function.Supplier<String> captured(java.nio.file.Path path)
                                throws java.io.IOException {
                            final byte[] bytes = java.nio.file.Files.readAllBytes(path);
                            return () -> new String(bytes);
                        }
                        java.util.function.Function<String, String> parameterShadow() {
                            final byte[] bytes = new byte[0];
                            return bytes -> new String(bytes);
                        }
                        java.util.function.Supplier<String> localShadow() {
                            return () -> {
                                String bytes = "";
                                return new String(bytes);
                            };
                        }
                    }
                    """);

            assertThat(scan(repository).stringFromBytes()).containsExactly(
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:6: "
                            + "new String(byte[]) without a charset");
        }

        @Test
        @DisplayName("resolves captured byte arrays and explicit fields using Java lexical scope")
        void resolvesAnonymousCapturesAndExplicitFields() {
            final Repository repository = sourceRepository("aether-nodes-json", "json", "A", """
                    final class A {
                        byte[] raw = new byte[0];
                        char[] data = new char[0];
                        String captured(java.io.InputStream in) throws java.io.IOException {
                            final byte[] bytes = in.readAllBytes();
                            return new Object() {
                                @Override public String toString() { return new String(bytes); }
                            }.toString();
                        }
                        String parameterShadow(String raw) { return new String(this.raw); }
                        String localShadow() {
                            final byte[] data = new byte[0];
                            return new String(this.data);
                        }
                    }
                    """);

            assertThat(scan(repository).stringFromBytes()).containsExactly(
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:8: "
                            + "new String(byte[]) without a charset",
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:11: "
                            + "new String(byte[]) without a charset");
        }

        @Test
        @DisplayName("rejects the broad linebreak escape but accepts an escaped backslash")
        void checksLinebreakEscapeParity() {
            final Repository repository = sourceRepository("aether-nodes-json", "json", "A", """
                    final class A {
                        String broad() { return "\\\\R"; }
                        String literal() { return "\\\\\\\\R"; }
                    }
                    """);

            assertThat(scan(repository).linebreakMatcher()).containsExactly(
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:3: "
                            + "\\R also matches U+000B, U+000C, U+0085, U+2028 and U+2029; "
                            + "split on \\n, \\r\\n and \\r");
        }

        @Test
        @DisplayName("checks broad linebreak escapes inside text blocks")
        void checksTextBlockLinebreakEscape() {
            final String body = "final class A {\n"
                    + "    String broad() { return \"\"\"\n"
                    + "            \\\\R\n"
                    + "            \"\"\"; }\n"
                    + "}\n";
            final Repository repository = sourceRepository("aether-nodes-json", "json", "A", body);

            assertThat(scan(repository).linebreakMatcher()).containsExactly(
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:3: "
                            + "\\R also matches U+000B, U+000C, U+0085, U+2028 and U+2029; "
                            + "split on \\n, \\r\\n and \\r");
        }

        @Test
        @DisplayName("allows one StackOverflowError boundary in runtime and rejects two")
        void boundsRuntimeCatchSites() {
            final Repository repository = sourceRepository("aether-nodes-runtime", "runtime", "A", """
                    final class A {
                        void first() { try { } catch (StackOverflowError error) { } }
                        void second() { try { } catch (StackOverflowError error) { } }
                    }
                    """);

            assertThat(scan(repository).stackOverflowCatch()).containsExactly(
                    "aether-nodes-runtime/src/main/java/de/splatgames/aether/nodes/runtime/A.java:3: "
                            + "aether-nodes-runtime may catch StackOverflowError at one site only; found 2",
                    "aether-nodes-runtime/src/main/java/de/splatgames/aether/nodes/runtime/A.java:4: "
                            + "aether-nodes-runtime may catch StackOverflowError at one site only; found 2");
        }

        @Test
        @DisplayName("allows StackOverflowError only in the named testkit boundaries")
        void scopesTestkitCatchSites() {
            final Repository allowed = sourceRepository("aether-nodes-testkit", "testkit.fuzz", "FuzzChecks", """
                    public final class FuzzChecks {
                        void run() { try { } catch (StackOverflowError error) { } }
                    }
                    """);
            assertThat(scan(allowed).stackOverflowCatch()).isEmpty();

            final Path otherDirectory = this.directory.resolve("other");
            final Repository rejected = SyntheticRepository.in(otherDirectory)
                    .module("aether-nodes-testkit")
                    .file("aether-nodes-testkit/src/main/java/de/splatgames/aether/nodes/testkit/Other.java", """
                            package de.splatgames.aether.nodes.testkit;
                            final class Other {
                                void run() { try { } catch (StackOverflowError error) { } }
                            }
                            """)
                    .build();
            assertThat(scan(rejected).stackOverflowCatch()).containsExactly(
                    "aether-nodes-testkit/src/main/java/de/splatgames/aether/nodes/testkit/Other.java:3: "
                            + "catch (StackOverflowError) is allowed only at the designated boundary sites");
        }

        @Test
        @DisplayName("allows one StackOverflowError boundary in runtime")
        void allowsOneRuntimeCatchSite() {
            final Repository repository = sourceRepository("aether-nodes-runtime", "runtime", "A", """
                    final class A {
                        void run() { try { } catch (StackOverflowError error) { } }
                    }
                    """);

            assertThat(scan(repository).stackOverflowCatch()).isEmpty();
        }

        @Test
        @DisplayName("counts union catches and each of two driver StackOverflowError sites")
        void checksUnionAndDriverCatchSites() {
            final Repository union = sourceRepository("aether-nodes-json", "json", "A", """
                    final class A {
                        void run() { try { } catch (IllegalStateException | StackOverflowError error) { } }
                    }
                    """);
            assertThat(scan(union).stackOverflowCatch()).containsExactly(
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:3: "
                            + "catch (StackOverflowError) is allowed only at the designated boundary sites");

            final Repository driver = SyntheticRepository.in(this.directory.resolve("driver"))
                    .module("aether-nodes-driver")
                    .file("aether-nodes-driver/src/main/java/de/splatgames/aether/nodes/driver/A.java", """
                            package de.splatgames.aether.nodes.driver;
                            final class A {
                                void first() { try { } catch (StackOverflowError error) { } }
                                void second() { try { } catch (StackOverflowError error) { } }
                            }
                            """)
                    .build();
            assertThat(scan(driver).stackOverflowCatch()).containsExactly(
                    "aether-nodes-driver/src/main/java/de/splatgames/aether/nodes/driver/A.java:3: "
                            + "aether-nodes-driver may catch StackOverflowError at one site only; found 2",
                    "aether-nodes-driver/src/main/java/de/splatgames/aether/nodes/driver/A.java:4: "
                            + "aether-nodes-driver may catch StackOverflowError at one site only; found 2");
        }

        @Test
        @DisplayName("accepts the designated invariant StackOverflowError boundary")
        void allowsInvariantCatchSite() {
            final Repository repository = sourceRepository("aether-nodes-testkit", "testkit.invariant",
                    "Invariants", """
                    public final class Invariants {
                        void run() { try { } catch (StackOverflowError error) { } }
                    }
                    """);

            assertThat(scan(repository).stackOverflowCatch()).isEmpty();
        }

        @Test
        @DisplayName("rejects reflective invocation derived from getDeclaredMethod")
        void rejectsDeclaredMemberInvocation() {
            final Repository repository = sourceRepository("aether-nodes-jvm", "jvm", "A", """
                    final class A {
                        Object call(Class<?> type, Object target) throws Exception {
                            return type.getDeclaredMethod("x").invoke(target);
                        }
                    }
                    """);

            assertThat(scan(repository).reflection()).containsExactly(
                    "aether-nodes-jvm/src/main/java/de/splatgames/aether/nodes/jvm/A.java:4: "
                            + "reflective access to a member obtained through getDeclared* is forbidden");
        }

        @Test
        @DisplayName("rejects reflective field access inside a declared-fields loop")
        void rejectsDeclaredFieldLoopAccess() {
            final Repository repository = sourceRepository("aether-nodes-jvm", "jvm", "A", """
                    final class A {
                        Object read(Class<?> type, Object target) throws Exception {
                            for (java.lang.reflect.Field field : type.getDeclaredFields()) { return field.get(target); }
                            return null;
                        }
                    }
                    """);

            assertThat(scan(repository).reflection()).containsExactly(
                    "aether-nodes-jvm/src/main/java/de/splatgames/aether/nodes/jvm/A.java:4: "
                            + "reflective access to a member obtained through getDeclared* is forbidden");
        }

        @Test
        @DisplayName("allows reflective invocation of a public member lookup result")
        void allowsPublicMemberInvocation() {
            final Repository repository = sourceRepository("aether-nodes-jvm", "jvm", "A", """
                    final class A {
                        Object call(Class<?> type, Object target) throws Exception {
                            return type.getMethods()[0].invoke(target);
                        }
                    }
                    """);

            assertThat(scan(repository).reflection()).isEmpty();
        }

        @Test
        @DisplayName("allows read-only class metadata and caller-supplied lookups")
        void allowsReadOnlyReflection() {
            final Repository repository = sourceRepository("aether-nodes-runtime", "runtime", "A", """
                    final class A {
                        Object inspect(Class<?> type, java.lang.invoke.MethodHandles.Lookup lookup) throws Exception {
                            type.getRecordComponents(); type.getEnumConstants();
                            return lookup.unreflect(type.getDeclaredMethods()[0]);
                        }
                    }
                    """);

            assertThat(scan(repository).reflection()).isEmpty();
        }

        @Test
        @DisplayName("allows a class to read a resource from its own jar")
        void allowsClassResourceLookup() {
            final Repository repository = sourceRepository("aether-nodes-json", "json", "A", """
                    final class A {
                        Object read() { return A.class.getResourceAsStream("x"); }
                    }
                    """);

            assertThat(scan(repository).scanning()).isEmpty();
        }

        @Test
        @DisplayName("allows Maven plugin code to read declared project resources")
        void allowsMavenProjectResources() {
            final Repository repository = sourceRepository("aether-nodes-maven-plugin", "maven.plugin", "A", """
                    import org.apache.maven.project.MavenProject;
                    final class A {
                        MavenProject project;
                        Object resources() { return this.project.getResources(); }
                    }
                    """);

            assertThat(scan(repository).scanning()).isEmpty();
        }

        @Test
        @DisplayName("rejects a Maven plugin class-path scan hidden behind a project field name")
        void rejectsNonMavenProjectResourceLookup() {
            final Repository repository = sourceRepository("aether-nodes-maven-plugin", "maven.plugin", "A", """
                    import org.apache.maven.project.MavenProject;
                    final class A {
                        ClassLoader project;
                        Object resources() throws Exception { return this.project.getResources("x"); }
                    }
                    """);

            assertThat(scan(repository).scanning()).containsExactly(
                    "aether-nodes-maven-plugin/src/main/java/de/splatgames/aether/nodes/maven/plugin/A.java:5: "
                            + "class-path scanning through getResources is forbidden");
        }

        @Test
        @DisplayName("rejects class-path enumeration while allowing singular resource lookup and network Proxy")
        void distinguishesScanningAndNetworkProxy() {
            final Repository repository = sourceRepository("aether-nodes-json", "json", "A", """
                    import java.net.Proxy;
                    final class A {
                        Object one(ClassLoader loader) throws Exception {
                            loader.getResource("x");
                            return loader.getResources("x");
                        }
                        Object two() throws Exception { return ClassLoader.getSystemResources("x"); }
                        Proxy proxy;
                    }
                    """);

            assertThat(scan(repository).scanning()).containsExactly(
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:6: "
                            + "class-path scanning through getResources is forbidden",
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:8: "
                            + "class-path scanning through getResources is forbidden");
            assertThat(scan(repository).proxies()).isEmpty();
        }

        @Test
        @DisplayName("rejects trySetAccessible")
        void rejectsTrySetAccessible() {
            final Repository repository = sourceRepository("aether-nodes-jvm", "jvm", "A", """
                    final class A {
                        void expose(java.lang.reflect.Method method) {
                            method.trySetAccessible();
                        }
                    }
                    """);

            assertThat(scan(repository).reflection()).containsExactly(
                    "aether-nodes-jvm/src/main/java/de/splatgames/aether/nodes/jvm/A.java:4: "
                            + "trySetAccessible is forbidden");
        }

        @Test
        @DisplayName("rejects incubator API references")
        void rejectsIncubatorApiReference() {
            final Repository repository = sourceRepository("aether-nodes-json", "json", "A", """
                    import jdk.incubator.vector.IntVector;
                    final class A { IntVector value; }
                    """);

            assertThat(scan(repository).previewAndIncubator()).containsExactly(
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:2: "
                            + "incubator modules are forbidden");
        }

        @Test
        @DisplayName("rejects static imports of process exit and initializing class lookup")
        void rejectsStaticImportedForbiddenCalls() {
            final Repository repository = sourceRepository("aether-nodes-json", "json", "A", """
                    import static java.lang.Class.forName;
                    import static java.lang.System.exit;
                    final class A {
                        void stop() { exit(0); }
                        Class<?> load(String name) throws Exception { return forName(name); }
                    }
                    """);

            final Report report = scan(repository);
            assertThat(report.systemExit()).containsExactly(
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:5: "
                            + "System.exit and Runtime.exit/halt are allowed only in "
                            + "de.splatgames.aether.nodes.driver.DriverMain and "
                            + "de.splatgames.aether.nodes.process.isolation.worker.WorkerMain");
            assertThat(report.initializingForName()).containsExactly(
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:6: "
                            + "Class.forName(name) initializes the class; use Class.forName(name, false, loader)");
        }

        @Test
        @DisplayName("rejects accessible overrides and private lookup creation")
        void rejectsDeepReflectionEntryPoints() {
            final Repository repository = sourceRepository("aether-nodes-jvm", "jvm", "A", """
                    final class A {
                        void expose(java.lang.reflect.Method method, Class<?> type,
                                java.lang.invoke.MethodHandles.Lookup lookup) {
                            method.setAccessible(true);
                            java.lang.invoke.MethodHandles.privateLookupIn(type, lookup);
                        }
                    }
                    """);

            assertThat(scan(repository).reflection()).containsExactly(
                    "aether-nodes-jvm/src/main/java/de/splatgames/aether/nodes/jvm/A.java:5: "
                            + "setAccessible is forbidden",
                    "aether-nodes-jvm/src/main/java/de/splatgames/aether/nodes/jvm/A.java:6: "
                            + "MethodHandles.privateLookupIn is forbidden; use the caller's Lookup");
        }

        @Test
        @DisplayName("rejects dynamic proxies and internal JDK package references")
        void rejectsProxyAndInternalJdkApi() {
            final Repository repository = sourceRepository("aether-nodes-jvm", "jvm", "A", """
                    import sun.misc.Unsafe;
                    final class A {
                        Object proxy(ClassLoader loader) {
                            return java.lang.reflect.Proxy.newProxyInstance(loader, new Class<?>[0],
                                    (proxy, method, arguments) -> null);
                        }
                        Unsafe unsafe;
                    }
                    """);

            assertThat(scan(repository).proxies()).containsExactly(
                    "aether-nodes-jvm/src/main/java/de/splatgames/aether/nodes/jvm/A.java:5: "
                            + "dynamic proxies are forbidden");
            assertThat(scan(repository).internalJdk()).containsExactly(
                    "aether-nodes-jvm/src/main/java/de/splatgames/aether/nodes/jvm/A.java:2: "
                            + "internal JDK API sun.misc is forbidden");
        }

        @Test
        @DisplayName("allows process termination only from DriverMain and WorkerMain")
        void scopesProcessTermination() {
            final Repository driver = sourceRepository("aether-nodes-driver", "driver", "DriverMain", """
                    public final class DriverMain { void stop() { System.exit(1); } }
                    """);
            final Repository worker = sourceRepository(
                    "aether-nodes-process", "process.isolation.worker", "WorkerMain", """
                            public abstract class WorkerMain {
                                void stop() { Runtime.getRuntime().halt(0); }
                            }
                            """);
            assertThat(scan(driver).systemExit()).isEmpty();
            assertThat(scan(worker).systemExit()).isEmpty();

            final Repository workerInWrongModule = sourceRepository(
                    "aether-nodes-json", "process.isolation.worker", "WorkerMain", """
                            public abstract class WorkerMain { void stop() { Runtime.getRuntime().halt(0); } }
                            """);
            assertThat(scan(workerInWrongModule).systemExit()).containsExactly(
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/process/isolation/worker/"
                            + "WorkerMain.java:2: "
                            + "System.exit and Runtime.exit/halt are allowed only in "
                            + "de.splatgames.aether.nodes.driver.DriverMain and "
                            + "de.splatgames.aether.nodes.process.isolation.worker.WorkerMain");

            final Repository rejected = SyntheticRepository.in(this.directory.resolve("other-exit"))
                    .module("aether-nodes-process")
                    .file(
                            "aether-nodes-process/src/main/java/de/splatgames/aether/nodes/process/"
                                    + "isolation/Other.java",
                            """
                            package de.splatgames.aether.nodes.process.isolation;
                            final class Other { void stop() { Runtime.getRuntime().halt(1); } }
                            """)
                    .build();
            assertThat(scan(rejected).systemExit()).containsExactly(
                    "aether-nodes-process/src/main/java/de/splatgames/aether/nodes/process/isolation/Other.java:2: "
                            + "System.exit and Runtime.exit/halt are allowed only in "
                            + "de.splatgames.aether.nodes.driver.DriverMain and "
                            + "de.splatgames.aether.nodes.process.isolation.worker.WorkerMain");
        }

        @Test
        @DisplayName("rejects Runtime halt outside the approved entry points")
        void rejectsRuntimeHalt() {
            final Repository repository = sourceRepository("aether-nodes-json", "json", "A", """
                    final class A { void stop() { Runtime.getRuntime().halt(1); } }
                    """);

            assertThat(scan(repository).systemExit()).containsExactly(
                    "aether-nodes-json/src/main/java/de/splatgames/aether/nodes/json/A.java:2: "
                            + "System.exit and Runtime.exit/halt are allowed only in "
                            + "de.splatgames.aether.nodes.driver.DriverMain and "
                            + "de.splatgames.aether.nodes.process.isolation.worker.WorkerMain");
        }

        @Test
        @DisplayName("rejects ServiceLoader in core but allows it in the Maven plugin")
        void scopesServiceLoader() {
            final Repository rejected = sourceRepository("aether-nodes-core", "diagnostic", "A", """
                    final class A { Object load() { return java.util.ServiceLoader.load(A.class); } }
                    """);
            assertThat(scan(rejected).serviceLoaderInCore()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/diagnostic/A.java:2: "
                            + "ServiceLoader is not used in core; languages register implementations explicitly");

            final Repository allowed = SyntheticRepository.in(this.directory.resolve("plugin"))
                    .module("aether-nodes-maven-plugin")
                    .file("aether-nodes-maven-plugin/src/main/java/de/splatgames/aether/nodes/maven/plugin/A.java", """
                            package de.splatgames.aether.nodes.maven.plugin;
                            final class A { Object load() { return java.util.ServiceLoader.load(A.class); } }
                            """)
                    .build();
            assertThat(scan(allowed).serviceLoaderInCore()).isEmpty();
        }

        @Test
        @DisplayName("rejects preview switches in effective POM text")
        void rejectsPreviewBuildFlag() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-json", "<properties><arg>--enable-preview</arg></properties>")
                    .build();

            assertThat(scan(repository).previewAndIncubator()).containsExactly(
                    "aether-nodes-json/pom.xml: --enable-preview is forbidden");
        }

        @Test
        @DisplayName("ignores forbidden APIs in the unpublished examples module")
        void excludesExamples() {
            final Repository repository = sourceRepository("aether-nodes-examples", "examples", "A", """
                    final class A { void stop() { System.exit(0); } }
                    """);

            assertThat(scan(repository).systemExit()).isEmpty();
        }

        /**
         * Builds one synthetic module with one production source.
         *
         * @param module module artifact id
         * @param packageSuffix package suffix below the framework root
         * @param type top-level type name
         * @param body declarations after the package line
         * @return synthetic repository
         */
        @NotNull
        private Repository sourceRepository(@NotNull final String module, @NotNull final String packageSuffix,
                                            @NotNull final String type, @NotNull final String body) {
            final String packageName = "de.splatgames.aether.nodes." + packageSuffix;
            final String path = module + "/src/main/java/" + packageName.replace('.', '/') + "/" + type + ".java";
            return SyntheticRepository.in(this.directory)
                    .module(module)
                    .file(path, "package " + packageName + ";\n" + body)
                    .build();
        }
    }
}
