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

import com.sun.source.doctree.AuthorTree;
import com.sun.source.doctree.DocCommentTree;
import com.sun.source.doctree.DocTree;
import com.sun.source.doctree.ParamTree;
import com.sun.source.doctree.ReturnTree;
import com.sun.source.doctree.SinceTree;
import com.sun.source.doctree.ThrowsTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.PrimitiveTypeTree;
import com.sun.source.tree.ThrowTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeParameterTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.DocTreeScanner;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.TreeScanner;
import de.splatgames.aether.nodes.architecture.support.Declarations;
import de.splatgames.aether.nodes.architecture.support.Findings;
import de.splatgames.aether.nodes.architecture.support.JavaNames;
import de.splatgames.aether.nodes.architecture.support.JavaSources;
import de.splatgames.aether.nodes.architecture.support.JavadocScanner;
import de.splatgames.aether.nodes.architecture.support.ParsedSource;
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
import java.math.BigInteger;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Enforces JavaDoc presence and mandatory declaration tags across reactor sources.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class JavadocCoverageTest {

    /**
     * Exact semantic-version syntax accepted by JavaDoc coverage.
     */
    private static final Pattern VERSION = Pattern.compile("\\d+\\.\\d+\\.\\d+");

    /**
     * Required type author text.
     */
    private static final String AUTHOR = "Erik Pförtner";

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
    @DisplayName("every member or top-level type has author and version JavaDoc")
    void typesAreDocumented() {
        assertThat(this.report.types()).as("type JavaDoc coverage").isEmpty();
    }

    @Test
    @DisplayName("every production package-info declaration has a package comment")
    void packagesAreDocumented() {
        assertThat(this.report.packages()).as("package JavaDoc coverage").isEmpty();
    }

    @Test
    @DisplayName("every production member and explicit public constructor has JavaDoc")
    void membersAreDocumented() {
        assertThat(this.report.members()).as("member JavaDoc coverage").isEmpty();
    }

    @Test
    @DisplayName("documented declarations carry complete parameter, return and throws tags")
    void mandatoryTagsAreComplete() {
        assertThat(this.report.tags()).as("mandatory JavaDoc tags").isEmpty();
    }

    @Test
    @DisplayName("member version tags identify a release later than their enclosing type")
    void memberVersionsAreLater() {
        assertThat(this.report.since()).as("member version tags").isEmpty();
    }

    /**
     * Scans JavaDoc coverage in all existing reactor modules.
     *
     * @param repository repository to inspect
     * @return immutable component report
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    static Report scan(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final Findings types = Findings.create();
        final Findings packages = Findings.create();
        final Findings members = Findings.create();
        final Findings tags = Findings.create();
        final Findings since = Findings.create();
        JavaSources.forEach(repository, (@NotNull final SourceFile file) -> true,
                (@NotNull final ParsedSource source) -> scanSource(source, types, packages, members, tags, since));
        return new Report(types.list(), packages.list(), members.list(), tags.list(), since.list());
    }

    /**
     * Runs every applicable coverage rule over one compilation unit.
     *
     * @param source parsed source
     * @param types type findings
     * @param packages package findings
     * @param members member findings
     * @param tags tag-completeness findings
     * @param since member-version findings
     */
    private static void scanSource(@NotNull final ParsedSource source, @NotNull final Findings types,
                                   @NotNull final Findings packages, @NotNull final Findings members,
                                   @NotNull final Findings tags, @NotNull final Findings since) {
        if (source.file().set() == SourceSet.MAIN && source.file().path().getFileName().toString()
                .equals("package-info.java") && source.unit().getPackage() != null) {
            final TreePath packagePath = new TreePath(new TreePath(source.unit()), source.unit().getPackage());
            if (source.docComment(packagePath) == null) {
                packages.add(source, source.unit().getPackage(),
                        "package " + source.packageName() + " has no package comment");
            }
        }
        new TreePathScanner<Void, Void>() {
            /**
             * Checks each top-level or member type and then its direct production members.
             *
             * @param node type declaration
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitClass(@NotNull final ClassTree node, @Nullable final Void unused) {
                final TreePath classPath = this.getCurrentPath();
                if (Declarations.isMemberOrTopLevel(classPath)) {
                    final DocCommentTree comment = source.docComment(classPath);
                    checkType(source, node, comment, types);
                    if (source.file().set() == SourceSet.MAIN) {
                        checkTypeTags(source, node, comment, tags);
                        checkMembers(source, node, classPath, members, tags);
                    }
                    checkMemberSince(source, node, classPath, since);
                }
                return super.visitClass(node, unused);
            }
        }.scan(source.unit(), null);
    }

    /**
     * Checks documentation and type-level author/version tags.
     *
     * @param source parsed source
     * @param type type declaration
     * @param comment attached comment, or {@code null}
     * @param findings destination findings
     */
    private static void checkType(@NotNull final ParsedSource source, @NotNull final ClassTree type,
                                  @Nullable final DocCommentTree comment, @NotNull final Findings findings) {
        final String description = "type " + type.getSimpleName();
        if (comment == null) {
            findings.add(source, type, description + " has no JavaDoc");
            return;
        }
        boolean author = false;
        final List<String> versions = new ArrayList<>();
        for (final DocTree tag : comment.getBlockTags()) {
            if (tag instanceof final AuthorTree authorTree
                    && AUTHOR.equals(JavadocScanner.text(authorTree.getName()).strip())) {
                author = true;
            } else if (tag instanceof final SinceTree sinceTree) {
                versions.add(JavadocScanner.text(sinceTree.getBody()).strip());
            }
        }
        if (!author) {
            findings.add(source, type, description + " has no @author " + AUTHOR);
        }
        if (versions.isEmpty()) {
            findings.add(source, type, description + " has no @since");
        }
        for (final String version : versions) {
            if (!VERSION.matcher(version).matches()) {
                findings.add(source, type, "@since " + version + " of " + description
                        + " is not a version MAJOR.MINOR.PATCH");
            }
        }
    }

    /**
     * Checks direct members of one production type for comments and complete tags.
     *
     * @param source parsed source
     * @param type enclosing type
     * @param classPath path of the enclosing type
     * @param memberFindings missing-member-documentation findings
     * @param tagFindings mandatory-tag findings
     */
    private static void checkMembers(@NotNull final ParsedSource source, @NotNull final ClassTree type,
                                     @NotNull final TreePath classPath, @NotNull final Findings memberFindings,
                                     @NotNull final Findings tagFindings) {
        boolean constructor = false;
        for (final Tree member : type.getMembers()) {
            if (member instanceof ClassTree || !(member instanceof MethodTree || member instanceof VariableTree)) {
                continue;
            }
            if (member instanceof final VariableTree variable && Declarations.isRecordComponent(variable, type)) {
                continue;
            }
            final TreePath memberPath = new TreePath(classPath, member);
            final DocCommentTree comment = source.docComment(memberPath);
            final String description = Declarations.describe(member, type);
            if (member instanceof final MethodTree method && method.getName().contentEquals("<init>")) {
                constructor = true;
            }
            if (comment == null) {
                memberFindings.add(source, member, description + " has no JavaDoc");
            } else if (member instanceof final MethodTree method) {
                checkMethodTags(source, method, type, comment, description, tagFindings);
            }
        }
        if (type.getKind() == Tree.Kind.CLASS && Declarations.isPublished(classPath) && !constructor) {
            memberFindings.add(source, type, "class " + type.getSimpleName()
                    + " has no explicit constructor; a default constructor cannot carry JavaDoc");
        }
    }

    /**
     * Checks record and generic type parameter tags.
     *
     * @param source parsed source
     * @param type documented type
     * @param comment attached JavaDoc, or {@code null}
     * @param findings destination findings
     */
    private static void checkTypeTags(@NotNull final ParsedSource source, @NotNull final ClassTree type,
                                      @Nullable final DocCommentTree comment, @NotNull final Findings findings) {
        if (comment == null) {
            return;
        }
        final List<String> expected = new ArrayList<>();
        addTypeParameters(type.getTypeParameters(), expected);
        if (type.getKind() == Tree.Kind.RECORD) {
            for (final Tree member : type.getMembers()) {
                if (member instanceof final VariableTree variable && Declarations.isRecordComponent(variable, type)) {
                    expected.add(variable.getName().toString());
                }
            }
        }
        checkParamTags(source, type, "type " + type.getSimpleName(), comment, expected, findings);
    }

    /**
     * Checks parameter, return, declared-throws and body-derived throws tags.
     *
     * @param source parsed source
     * @param method documented method or constructor
     * @param enclosing enclosing type
     * @param comment attached JavaDoc
     * @param description stable declaration description
     * @param findings destination findings
     */
    private static void checkMethodTags(@NotNull final ParsedSource source, @NotNull final MethodTree method,
                                        @NotNull final ClassTree enclosing, @NotNull final DocCommentTree comment,
                                        @NotNull final String description, @NotNull final Findings findings) {
        if (enclosing.getKind() == Tree.Kind.ANNOTATION_TYPE) {
            return;
        }
        if (isCompactConstructor(source, method, enclosing)) {
            checkCompactConstructorParamTags(source, method, enclosing, comment, findings);
        } else {
            final List<String> expected = new ArrayList<>();
            addTypeParameters(method.getTypeParameters(), expected);
            for (final VariableTree parameter : method.getParameters()) {
                expected.add(parameter.getName().toString());
            }
            checkParamTags(source, method, description, comment, expected, findings);
        }

        final boolean constructor = method.getName().contentEquals("<init>");
        final Tree returnType = method.getReturnType();
        final boolean isVoid = returnType instanceof final PrimitiveTypeTree primitive
                && primitive.getPrimitiveTypeKind() == TypeKind.VOID;
        final boolean returnsValue = !constructor && returnType != null && !isVoid;
        final boolean blockReturn = comment.getBlockTags().stream().anyMatch(ReturnTree.class::isInstance);
        final boolean anyReturn = hasReturnTag(comment);
        if (returnsValue && !anyReturn) {
            findings.add(source, method, description + " has no @return");
        }
        if (!returnsValue && blockReturn) {
            findings.add(source, method, description + " returns nothing but has @return");
        }

        final Set<String> documentedThrows = documentedThrows(comment);
        for (final ExpressionTree thrown : method.getThrows()) {
            final String name = simpleTypeName(thrown);
            if (!documentedThrows.contains(name)) {
                findings.add(source, method, description + " declares throws " + name + " but has no @throws " + name);
            }
        }
        final Set<String> bodyThrows = bodyThrownExceptions(method);
        for (final String name : bodyThrows) {
            if (!documentedThrows.contains(name)) {
                findings.add(source, method, description + " throws " + name + " but has no @throws " + name);
            }
        }
        final String rejected = rejectedParameter(source, method);
        if (rejected != null && !documentedThrows.contains("NullPointerException")) {
            findings.add(source, method, description
                    + " rejects null for " + rejected + " but has no @throws NullPointerException");
        }
    }

    /**
     * Reports every parameter tag attached to a compact canonical constructor.
     *
     * <p>Record components are documented on their record declaration, so a compact constructor must not repeat any
     * {@code @param} tag.
     *
     * @param source parsed source
     * @param method compact constructor
     * @param enclosing enclosing record
     * @param comment attached JavaDoc
     * @param findings destination findings
     */
    private static void checkCompactConstructorParamTags(@NotNull final ParsedSource source,
                                                         @NotNull final MethodTree method,
                                                         @NotNull final ClassTree enclosing,
                                                         @NotNull final DocCommentTree comment,
                                                         @NotNull final Findings findings) {
        for (final DocTree tag : comment.getBlockTags()) {
            if (tag instanceof final ParamTree parameter) {
                final String name = parameter.isTypeParameter()
                        ? "<" + parameter.getName() + ">" : parameter.getName().toString();
                findings.add(source, method, "@param " + name + " on the compact constructor of "
                        + enclosing.getSimpleName() + ": document record components on the record type");
            }
        }
    }

    /**
     * Reports whether a constructor is compact by checking synthetic component parameter positions.
     *
     * @param source parsed source
     * @param method constructor candidate
     * @param enclosing enclosing type
     * @return {@code true} for a compact record constructor
     */
    private static boolean isCompactConstructor(@NotNull final ParsedSource source,
                                                @NotNull final MethodTree method,
                                                @NotNull final ClassTree enclosing) {
        if (enclosing.getKind() != Tree.Kind.RECORD || !method.getName().contentEquals("<init>")
                || method.getParameters().isEmpty()) {
            return false;
        }
        final long methodStart = source.docTrees().getSourcePositions().getStartPosition(source.unit(), method);
        return method.getParameters().stream().allMatch((@NotNull final VariableTree parameter) -> {
            final long parameterStart = source.docTrees().getSourcePositions()
                    .getStartPosition(source.unit(), parameter);
            return parameterStart == Diagnostic.NOPOS
                    || methodStart != Diagnostic.NOPOS && parameterStart < methodStart;
        });
    }

    /**
     * Checks expected parameter names, duplicates, unknown names and relative order.
     *
     * @param source parsed source
     * @param declaration documented declaration
     * @param description stable declaration description
     * @param comment attached JavaDoc
     * @param expected expected type and value parameter names
     * @param findings destination findings
     */
    private static void checkParamTags(@NotNull final ParsedSource source, @NotNull final Tree declaration,
                                       @NotNull final String description, @NotNull final DocCommentTree comment,
                                       @NotNull final List<String> expected, @NotNull final Findings findings) {
        final List<String> actual = new ArrayList<>();
        final Map<String, Integer> counts = new LinkedHashMap<>();
        for (final DocTree tag : comment.getBlockTags()) {
            if (tag instanceof final ParamTree parameter) {
                final String name = parameter.isTypeParameter()
                        ? "<" + parameter.getName() + ">" : parameter.getName().toString();
                actual.add(name);
                counts.merge(name, 1, Integer::sum);
            }
        }
        for (final String parameter : expected) {
            if (!counts.containsKey(parameter)) {
                findings.add(source, declaration, description + " has no @param " + parameter);
            }
        }
        for (final Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (!expected.contains(entry.getKey())) {
                findings.add(source, declaration,
                        "@param " + entry.getKey() + " of " + description + " names no parameter");
            }
            if (entry.getValue() > 1) {
                findings.add(source, declaration,
                        "@param " + entry.getKey() + " of " + description + " is duplicated");
            }
        }
        final List<String> actualExpected = actual.stream().filter(expected::contains).distinct().toList();
        final Set<String> present = new LinkedHashSet<>(actualExpected);
        final List<String> expectedPresent = expected.stream().filter(present::contains).toList();
        if (!actualExpected.equals(expectedPresent)) {
            findings.add(source, declaration, "@param tags of " + description + " are not in declaration order");
        }
    }

    /**
     * Adds type parameter names in angle-bracket form.
     *
     * @param parameters type parameter trees
     * @param destination expected-name list
     */
    private static void addTypeParameters(@NotNull final List<? extends TypeParameterTree> parameters,
                                          @NotNull final List<String> destination) {
        for (final TypeParameterTree parameter : parameters) {
            destination.add("<" + parameter.getName() + ">");
        }
    }

    /**
     * Reports whether a comment contains a block or inline return tag.
     *
     * @param comment JavaDoc comment
     * @return {@code true} when any return tree occurs
     */
    private static boolean hasReturnTag(@NotNull final DocCommentTree comment) {
        final boolean[] found = {false};
        new DocTreeScanner<Void, Void>() {
            /**
             * Records block and inline return trees.
             *
             * @param node return tree
             * @param unused scanner context
             * @return always {@code null}
             */
            @Override
            @Nullable
            public Void visitReturn(@NotNull final ReturnTree node, @Nullable final Void unused) {
                found[0] = true;
                return null;
            }
        }.scan(comment, null);
        return found[0];
    }

    /**
     * Collects simple exception names documented by throws or exception tags.
     *
     * @param comment JavaDoc comment
     * @return insertion-ordered simple-name set
     */
    @NotNull
    private static Set<String> documentedThrows(@NotNull final DocCommentTree comment) {
        final Set<String> result = new LinkedHashSet<>();
        for (final DocTree tag : comment.getBlockTags()) {
            if (tag instanceof final ThrowsTree throwsTree) {
                final String signature = throwsTree.getExceptionName().getSignature();
                result.add(JavaNames.simpleName(signature));
            }
        }
        return result;
    }

    /**
     * Collects directly thrown exception class names outside nested executable scopes.
     *
     * @param method method or constructor
     * @return immutable exception-name set
     */
    @NotNull
    private static Set<String> bodyThrownExceptions(@NotNull final MethodTree method) {
        if (method.getBody() == null) {
            return Set.of();
        }
        final Set<String> result = new LinkedHashSet<>();
        new TreeScanner<Void, Void>() {
            /**
             * Records explicit construction of exception types.
             *
             * @param node throw statement
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitThrow(@NotNull final ThrowTree node, @Nullable final Void unused) {
                if (node.getExpression() instanceof final NewClassTree creation) {
                    final String name = simpleTypeName(creation.getIdentifier());
                    if (name.endsWith("Exception")) {
                        result.add(name);
                    }
                }
                return super.visitThrow(node, unused);
            }

            /**
             * Excludes lambda bodies from the enclosing method contract.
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

            /**
             * Excludes local and anonymous class bodies from the enclosing method contract.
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
        }.scan(method.getBody(), null);
        return Set.copyOf(result);
    }

    /**
     * Returns the first parameter rejected by a direct requireNonNull invocation.
     *
     * <p>Assignments, returns and initializers preserve the call's null-rejection contract just as an expression
     * statement does.
     *
     * @param source parsed source used to validate bare static calls
     * @param method method or constructor
     * @return rejected parameter name, or {@code null}
     */
    @Nullable
    private static String rejectedParameter(@NotNull final ParsedSource source,
                                            @NotNull final MethodTree method) {
        if (method.getBody() == null) {
            return null;
        }
        final Set<String> parameters = method.getParameters().stream()
                .map((@NotNull final VariableTree parameter) -> parameter.getName().toString())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        final String[] result = {null};
        new TreeScanner<Void, Void>() {
            /**
             * Recognizes direct null-rejection invocations for formal parameters.
             *
             * @param node invocation tree
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitMethodInvocation(@NotNull final MethodInvocationTree node,
                                              @Nullable final Void unused) {
                if (result[0] == null && isRequireNonNull(source, node) && !node.getArguments().isEmpty()
                        && node.getArguments().getFirst() instanceof final IdentifierTree identifier
                        && parameters.contains(identifier.getName().toString())) {
                    result[0] = identifier.getName().toString();
                }
                return super.visitMethodInvocation(node, unused);
            }

            /**
             * Excludes nested lambdas from the enclosing null contract.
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

            /**
             * Excludes nested classes from the enclosing null contract.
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
        }.scan(method.getBody(), null);
        return result[0];
    }

    /**
     * Recognizes qualified and statically imported requireNonNull calls.
     *
     * @param source parsed source containing the invocation
     * @param invocation method invocation
     * @return {@code true} for a supported call spelling
     */
    private static boolean isRequireNonNull(@NotNull final ParsedSource source,
                                            @NotNull final MethodInvocationTree invocation) {
        final ExpressionTree select = invocation.getMethodSelect();
        if (select instanceof final IdentifierTree identifier) {
            return identifier.getName().contentEquals("requireNonNull") && hasRequireNonNullImport(source);
        }
        final MemberSelectTree member = (MemberSelectTree) select;
        if (!member.getIdentifier().contentEquals("requireNonNull")) {
            return false;
        }
        final String owner = JavaNames.qualifiedName(member.getExpression());
        return "Objects".equals(owner) || "java.util.Objects".equals(owner);
    }

    /**
     * Reports whether a compilation unit statically imports the recognized null guard.
     *
     * @param source parsed source containing the imports
     * @return {@code true} for an exact or wildcard import from {@code java.util.Objects}
     */
    private static boolean hasRequireNonNullImport(@NotNull final ParsedSource source) {
        for (final ImportTree importTree : source.unit().getImports()) {
            if (!importTree.isStatic()) {
                continue;
            }
            final String name = JavaNames.qualifiedName(importTree.getQualifiedIdentifier());
            if ("java.util.Objects.requireNonNull".equals(name) || "java.util.Objects.*".equals(name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns a simple source-level type name.
     *
     * @param type type tree
     * @return final qualified-name segment, or an empty string for an unsupported shape
     */
    @NotNull
    private static String simpleTypeName(@NotNull final Tree type) {
        final String qualified = JavaNames.qualifiedName(type);
        return qualified == null ? "" : JavaNames.simpleName(qualified);
    }

    /**
     * Checks member version tags against the nearest enclosing type version.
     *
     * @param source parsed source
     * @param type enclosing type
     * @param classPath enclosing type path
     * @param findings destination findings
     */
    private static void checkMemberSince(@NotNull final ParsedSource source, @NotNull final ClassTree type,
                                         @NotNull final TreePath classPath, @NotNull final Findings findings) {
        final DocCommentTree typeComment = source.docComment(classPath);
        final String typeVersion = validSince(typeComment);
        if (typeVersion == null) {
            return;
        }
        for (final Tree member : type.getMembers()) {
            if (member instanceof ClassTree
                    || !(member instanceof MethodTree || member instanceof VariableTree)) {
                continue;
            }
            checkOneMemberSince(
                    source, member, new TreePath(classPath, member), classPath, type, findings, typeVersion);
        }
    }

    /**
     * Checks version tags attached to one non-type member.
     *
     * @param source parsed source
     * @param member member declaration
     * @param memberPath member path
     * @param classPath enclosing type path
     * @param type enclosing type
     * @param findings destination findings
     * @param knownTypeVersion valid enclosing type version, or {@code null} to resolve it
     */
    private static void checkOneMemberSince(@NotNull final ParsedSource source, @NotNull final Tree member,
                                            @NotNull final TreePath memberPath, @NotNull final TreePath classPath,
                                            @NotNull final ClassTree type, @NotNull final Findings findings,
                                            @Nullable final String knownTypeVersion) {
        final String typeVersion = knownTypeVersion == null
                ? validSince(source.docComment(classPath)) : knownTypeVersion;
        if (typeVersion == null) {
            return;
        }
        final DocCommentTree comment = source.docComment(memberPath);
        if (comment == null) {
            return;
        }
        for (final DocTree tag : comment.getBlockTags()) {
            if (tag instanceof final SinceTree sinceTree) {
                final String memberVersion = JavadocScanner.text(sinceTree.getBody()).strip();
                if (!VERSION.matcher(memberVersion).matches() || compareVersions(memberVersion, typeVersion) <= 0) {
                    findings.add(source, member, "@since " + memberVersion + " on "
                            + Declarations.describe(member, type) + " repeats or predates @since "
                            + typeVersion + " of its type");
                }
            }
        }
    }

    /**
     * Returns the first valid version tag of a type comment.
     *
     * @param comment type comment, or {@code null}
     * @return valid semantic version, or {@code null}
     */
    @Nullable
    private static String validSince(@Nullable final DocCommentTree comment) {
        if (comment == null) {
            return null;
        }
        for (final DocTree tag : comment.getBlockTags()) {
            if (tag instanceof final SinceTree sinceTree) {
                final String version = JavadocScanner.text(sinceTree.getBody()).strip();
                if (VERSION.matcher(version).matches()) {
                    return version;
                }
            }
        }
        return null;
    }

    /**
     * Compares three-component numeric semantic versions.
     *
     * @param left first valid version
     * @param right second valid version
     * @return negative, zero or positive according to numeric component order
     */
    private static int compareVersions(@NotNull final String left, @NotNull final String right) {
        final String[] leftParts = left.split("\\.");
        final String[] rightParts = right.split("\\.");
        for (int index = 0; index < 3; index++) {
            final BigInteger leftPart = new BigInteger(leftParts[index]);
            final BigInteger rightPart = new BigInteger(rightParts[index]);
            final int comparison = leftPart.compareTo(rightPart);
            if (comparison != 0) {
                return comparison;
            }
        }
        return 0;
    }

    /**
     * Groups independently asserted JavaDoc coverage findings.
     *
     * @param types missing or malformed type documentation
     * @param packages missing package comments
     * @param members missing production member comments or constructors
     * @param tags incomplete mandatory tags
     * @param since invalid member version relationships
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Report(@NotNull List<String> types, @NotNull List<String> packages, @NotNull List<String> members,
                  @NotNull List<String> tags, @NotNull List<String> since) {

        /**
         * Returns an empty initialization report.
         *
         * @return empty report
         */
        @NotNull
        static Report empty() {
            return new Report(List.of(), List.of(), List.of(), List.of(), List.of());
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
        @DisplayName("reports an undocumented top-level type")
        void reportsUndocumentedType() {
            final Repository repository = source("src/main/java", "A.java", "final class A { }");

            assertThat(scan(repository).types()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/A.java:2: type A has no JavaDoc");
        }

        @Test
        @DisplayName("reports an undocumented nested test type")
        void reportsUndocumentedNestedTestType() {
            final Repository repository = source("src/test/java", "A.java", """
                    /**
                     * Summary.
                     * @author Erik Pförtner
                     * @since 0.1.0
                     */
                    final class A {
                        /** Creates A. */ A() { }
                        @org.junit.jupiter.api.Nested
                        final class Inner { }
                    }
                    """);

            assertThat(scan(repository).types()).containsExactly(
                    "aether-nodes-core/src/test/java/de/splatgames/aether/nodes/A.java:9: type Inner has no JavaDoc");
        }

        @Test
        @DisplayName("requires the exact type author")
        void requiresExactAuthor() {
            final Repository repository = source("src/main/java", "A.java", """
                    /**
                     * Summary.
                     * @author Someone
                     * @since 0.1.0
                     */
                    final class A { }
                    """);

            assertThat(scan(repository).types()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/A.java:7: "
                            + "type A has no @author Erik Pförtner");
        }

        @Test
        @DisplayName("reports an undocumented private production field")
        void reportsUndocumentedPrivateField() {
            final Repository repository = source("src/main/java", "A.java", """
                    /** Summary. @author Erik Pförtner @since 0.1.0 */
                    final class A {
                        /** Creates A. */ A() { }
                        private int value;
                    }
                    """);

            assertThat(scan(repository).members()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/A.java:5: field value has no JavaDoc");
        }

        @Test
        @DisplayName("does not require JavaDoc on test methods")
        void ignoresUndocumentedTestMethod() {
            final Repository repository = source("src/test/java", "A.java", """
                    /** Summary. @author Erik Pförtner @since 0.1.0 */
                    final class A { void testMethod() { } }
                    """);

            assertThat(scan(repository).members()).isEmpty();
        }

        @Test
        @DisplayName("requires record type parameter tags before component tags")
        void checksRecordParameters() {
            final Repository repository = source("src/main/java", "R.java", """
                    /**
                     * Summary.
                     * @param x the component
                     * @author Erik Pförtner
                     * @since 0.1.0
                     */
                    record R<T>(int x) { }
                    """);

            assertThat(scan(repository).tags()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/R.java:8: "
                            + "type R has no @param <T>");
        }

        @Test
        @DisplayName("does not require parameter tags on a compact record constructor")
        void acceptsCompactConstructorWithoutParameterTags() {
            final Repository repository = source("src/main/java", "R.java", """
                    /**
                     * Summary.
                     * @param value the component
                     * @author Erik Pförtner
                     * @since 0.1.0
                     */
                    record R(int value) {
                        /** Validates the component. */
                        R { }
                    }
                    """);

            assertThat(scan(repository).tags()).isEmpty();
        }

        @Test
        @DisplayName("reports parameter tags on a compact record constructor")
        void rejectsCompactConstructorParameterTags() {
            final Repository repository = source("src/main/java", "R.java", """
                    /**
                     * Summary.
                     * @param value the component
                     * @author Erik Pförtner
                     * @since 0.1.0
                     */
                    record R(int value) {
                        /**
                         * Validates the component.
                         * @param value the component
                         */
                        R { }
                    }
                    """);

            assertThat(scan(repository).tags()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/R.java:13: "
                            + "@param value on the compact constructor of R: document record components on the record "
                            + "type");
        }

        @Test
        @DisplayName("requires parameter tags for every record component on the record type")
        void requiresRecordComponentParameterTags() {
            final Repository repository = source("src/main/java", "R.java", """
                    /**
                     * Summary.
                     * @author Erik Pförtner
                     * @since 0.1.0
                     */
                    record R(int value) { }
                    """);

            assertThat(scan(repository).tags()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/R.java:7: "
                            + "type R has no @param value");
        }

        @Test
        @DisplayName("reports incomplete generic method tags in deterministic message order")
        void reportsIncompleteMethodTags() {
            final Repository repository = source("src/main/java", "A.java", """
                    /** Summary. @author Erik Pförtner @since 0.1.0 */
                    final class A {
                        /** Creates A. */ A() { }
                        /**
                         * Summary.
                         * @param b the b
                         * @param a the a
                         */
                        <T> T m(T a, int b) throws java.io.IOException { return a; }
                    }
                    """);

            assertThat(scan(repository).tags()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/A.java:10: "
                            + "@param tags of method m are not in declaration order",
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/A.java:10: "
                            + "method m declares throws IOException but has no @throws IOException",
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/A.java:10: "
                            + "method m has no @param <T>",
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/A.java:10: method m has no @return");
        }

        @Test
        @DisplayName("requires a null-rejection throws tag for a formal parameter")
        void requiresNullRejectionTag() {
            final Repository repository = source("src/main/java", "A.java", """
                    /** Summary. @author Erik Pförtner @since 0.1.0 */
                    final class A {
                        /** Creates A. */ A() { }
                        /** @param value the value */
                        void set(Object value) { java.util.Objects.requireNonNull(value, "value"); }
                    }
                    """);

            assertThat(scan(repository).tags()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/A.java:6: "
                            + "method set rejects null for value but has no @throws NullPointerException");
        }

        @Test
        @DisplayName("does not infer a formal-parameter null guard from an explicit field receiver")
        void ignoresExplicitFieldNullGuard() {
            final Repository repository = source("src/main/java", "A.java", """
                    /** Summary. @author Erik Pförtner @since 0.1.0 */
                    final class A {
                        private Object value;
                        /** Creates A. */ A() { }
                        /** Summary. */
                        void validate() { java.util.Objects.requireNonNull(this.value, "value"); }
                    }
                    """);

            assertThat(scan(repository).tags()).isEmpty();
        }

        @Test
        @DisplayName("requires a null-rejection throws tag for a parameter assigned after validation")
        void requiresNullRejectionTagForAssignment() {
            final Repository repository = source("src/main/java", "A.java", """
                    /** Summary. @author Erik Pförtner @since 0.1.0 */
                    final class A {
                        private Object value;
                        /** Creates A. */ A() { }
                        /** @param value the value */
                        void set(Object value) { this.value = java.util.Objects.requireNonNull(value, "value"); }
                    }
                    """);

            assertThat(scan(repository).tags()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/A.java:7: "
                            + "method set rejects null for value but has no @throws NullPointerException");
        }

        @Test
        @DisplayName("requires throws tags for direct exception construction but not nested lambdas")
        void checksBodyDerivedThrows() {
            final Repository repository = source("src/main/java", "A.java", """
                    /** Summary. @author Erik Pförtner @since 0.1.0 */
                    final class A {
                        /** Creates A. */ A() { }
                        /** Summary. */
                        void direct() { throw new IllegalStateException(); }
                        /** Summary. */
                        void nested() {
                            Runnable lambda = () -> { throw new IllegalStateException(); };
                            class Local { void run() { throw new IllegalStateException(); } }
                            Runnable anonymous = new Runnable() {
                                @Override public void run() { throw new IllegalStateException(); }
                            };
                        }
                    }
                    """);

            assertThat(scan(repository).tags()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/A.java:6: "
                            + "method direct throws IllegalStateException but has no @throws IllegalStateException");
        }

        @Test
        @DisplayName("recognizes statically imported requireNonNull calls")
        void requiresTagForStaticNullGuard() {
            final Repository repository = source("src/main/java", "A.java", """
                    import static java.util.Objects.requireNonNull;
                    /** Summary. @author Erik Pförtner @since 0.1.0 */
                    final class A {
                        /** Creates A. */ A() { }
                        /** @param value the value */
                        void set(Object value) { requireNonNull(value); }
                    }
                    """);

            assertThat(scan(repository).tags()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/A.java:7: "
                            + "method set rejects null for value but has no @throws NullPointerException");
        }

        @Test
        @DisplayName("requires an explicit constructor only on published classes")
        void checksDefaultConstructors() {
            final Repository repository = source("src/main/java", "PublicApi.java", """
                    /** Summary. @author Erik Pförtner @since 0.1.0 */
                    public class PublicApi { }
                    /** Summary. @author Erik Pförtner @since 0.1.0 */
                    class InternalType { }
                    """);

            assertThat(scan(repository).members()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/PublicApi.java:3: "
                            + "class PublicApi has no explicit constructor; a default constructor cannot carry "
                            + "JavaDoc");
        }

        @Test
        @DisplayName("reports a production package declaration without a package comment")
        void reportsUndocumentedPackage() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .file("aether-nodes-core/src/main/java/de/splatgames/aether/nodes/package-info.java",
                            "package de.splatgames.aether.nodes;\n")
                    .build();

            assertThat(scan(repository).packages()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/package-info.java:1: "
                            + "package de.splatgames.aether.nodes has no package comment");
        }

        @Test
        @DisplayName("accepts inline return tags and rejects block returns on void methods")
        void checksReturnTagForms() {
            final Repository repository = source("src/main/java", "A.java", """
                    /** Summary. @author Erik Pförtner @since 0.1.0 */
                    final class A {
                        /** Creates A. */ A() { }
                        /** {@return the value} */ Object value() { return new Object(); }
                        /**
                         * Summary.
                         * @return a value
                         */
                        void run() { }
                    }
                    """);

            assertThat(scan(repository).tags()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/A.java:10: "
                            + "method run returns nothing but has @return");
        }

        @Test
        @DisplayName("bare requireNonNull calls need a static Objects import")
        void distinguishesLocalRequireNonNullMethod() {
            final Repository repository = source("src/main/java", "A.java", """
                    /** Summary. @author Erik Pförtner @since 0.1.0 */
                    final class A {
                        /** Creates A. */ A() { }
                        /** @param value the value */ void set(Object value) { requireNonNull(value); }
                        /** @param value the value */ void requireNonNull(Object value) { }
                    }
                    """);

            assertThat(scan(repository).tags()).isEmpty();
        }

        @Test
        @DisplayName("does not attach JavaDoc written after an annotation")
        void doesNotAttachJavadocAfterAnnotation() {
            final Repository repository = source("src/main/java", "A.java", """
                    /**
                     * Summary.
                     * @author Erik Pförtner
                     * @since 0.1.0
                     */
                    final class A {
                        @Deprecated
                        /** Runs late. */
                        void late() { }
                    }
                    """);

            assertThat(scan(repository).members()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/A.java:8: method late has no JavaDoc");
        }

        @Test
        @DisplayName("accepts qualified throws tags and exception tags")
        void acceptsQualifiedAndExceptionThrowTags() {
            final Repository repository = source("src/main/java", "A.java", """
                    /** Summary. @author Erik Pförtner @since 0.1.0 */
                    final class A {
                        /** Creates A. */ A() { }
                        /** @throws java.io.IOException if reading fails */
                        void checked() throws java.io.IOException { }
                        /** @exception IllegalStateException if state rejects the operation */
                        void unchecked() { throw new IllegalStateException(); }
                    }
                    """);

            assertThat(scan(repository).tags()).isEmpty();
        }

        @Test
        @DisplayName("excludes enum constant bodies from production member documentation")
        void excludesEnumConstantBodies() {
            final Repository repository = source("src/main/java", "E.java", """
                    /** Summary. @author Erik Pförtner @since 0.1.0 */
                    enum E {
                        /** The only value. */
                        VALUE {
                            @Override void run() { }
                        };
                        /** Runs. */ abstract void run();
                    }
                    """);

            assertThat(scan(repository).members()).isEmpty();
        }

        @Test
        @DisplayName("allows a member version later than its type and rejects an equal version")
        void comparesMemberVersionsNumerically() {
            final Repository repository = source("src/main/java", "A.java", """
                    /**
                     * Summary.
                     * @author Erik Pförtner
                     * @since 0.1.0
                     */
                    final class A {
                        /** Creates A. */ A() { }
                        /**
                         * Summary.
                         * @since 0.1.0
                         */
                        void oldMember() { }
                        /**
                         * Summary.
                         * @since 0.2.0
                         */
                        void newMember() { }
                    }
                    /**
                     * Summary.
                     * @author Erik Pförtner
                     * @since 0.9.0
                     */
                    final class B {
                        /** Creates B. */ B() { }
                        /**
                         * Summary.
                         * @since 0.10.0
                         */
                        void newerMember() { }
                    }
                    """);

            assertThat(scan(repository).since()).containsExactly(
                    "aether-nodes-core/src/main/java/de/splatgames/aether/nodes/A.java:13: "
                            + "@since 0.1.0 on method oldMember repeats or predates @since 0.1.0 of its type");
        }

        /**
         * Builds one core source below a chosen source-set directory.
         *
         * @param sourceDirectory conventional source directory
         * @param fileName source file name
         * @param declaration content following the package declaration
         * @return synthetic repository
         */
        @NotNull
        private Repository source(@NotNull final String sourceDirectory, @NotNull final String fileName,
                                  @NotNull final String declaration) {
            return SyntheticRepository.in(this.directory)
                    .module("aether-nodes-core")
                    .file("aether-nodes-core/" + sourceDirectory
                            + "/de/splatgames/aether/nodes/" + fileName,
                            "package de.splatgames.aether.nodes;\n" + declaration)
                    .build();
        }
    }
}
