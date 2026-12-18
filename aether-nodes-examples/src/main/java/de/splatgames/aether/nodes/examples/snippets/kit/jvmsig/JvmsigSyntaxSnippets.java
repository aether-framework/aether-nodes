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

package de.splatgames.aether.nodes.examples.snippets.kit.jvmsig;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.kit.jvmsig.KitJvmsigCodes;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.FieldSyntax;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.MethodSyntax;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.SignatureLexer;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.SignatureParser;
import org.jetbrains.annotations.NotNull;

/**
 * Provides compiled snippets for tokenizing and parsing Java-like JVM signatures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class JvmsigSyntaxSnippets {

    /**
     * Prevents instantiation of the snippet container.
     */
    private JvmsigSyntaxSnippets() {
    }

    /**
     * Tokenizes one method declaration signature.
     *
     * @return the first line of the lossless token dump
     */
    @NotNull
    public static String signatureTokens() {
        // @formatter:off
        // @start region="signatureTokens"
        final TokenBuffer tokens = SignatureLexer.tokenize(
                SourceText.of("<signature>", "void foo(String s, int[] a)"));
        final String firstLine = tokens.dump().lines().findFirst().orElseThrow();
        // firstLine -> VOID@0..4 "void" [AT_LINE_START]
        // @end
        // @formatter:on
        return firstLine;
    }

    /**
     * Parses one method declaration into syntax values.
     *
     * @return the first retained parameter name
     */
    @NotNull
    public static String signatureParse() {
        // @formatter:off
        // @start region="signatureParse"
        final ParseResult<MethodSyntax> result = SignatureParser.parseMethod(
                SourceText.of("<signature>", "void foo(String s, int[] a)"));
        final MethodSyntax method = result.value();
        final String first = method.parameters().getFirst().name();
        // first -> s
        // @end
        // @formatter:on
        return first;
    }

    /**
     * Parses one field while recording the lossless syntax event stream.
     *
     * @return the complete event dump
     */
    @NotNull
    public static String signatureSyntaxDump() {
        // @formatter:off
        // @start region="signatureSyntaxDump"
        final SourceText text = SourceText.of("<signature>", "List<String> value");
        final ParseResult<FieldSyntax> result = Parsing.parse(
                SignatureLexer.tokenize(text),
                ParseOptions.tree().withMaxNesting(128),
                Diagnostics.create(),
                SignatureParser::new,
                SignatureParser::field);
        final String events = result.events().dump();
        // events starts with FIELD_SIG@0..18
        // @end
        // @formatter:on
        return events;
    }

    /**
     * Binds a typed diagnostic argument to a reusable code template.
     *
     * @return the rendered primitive-type-argument message
     */
    @NotNull
    public static String signatureDiagnostic() {
        // @formatter:off
        // @start region="signatureDiagnostic"
        final String message = KitJvmsigCodes.PRIMITIVE_TYPE_ARGUMENT.template()
                .bind(Arg.type("type", "int"))
                .toPlainString();
        // message -> primitive type `int` cannot be a type argument
        // @end
        // @formatter:on
        return message;
    }
}
