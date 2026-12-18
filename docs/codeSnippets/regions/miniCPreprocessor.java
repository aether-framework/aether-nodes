@NotNull
private static TokenPreprocessor configure(@NotNull final HygieneMode defineHygiene,
        @NotNull final PreprocessLimits limits,
        @NotNull final ProvenanceDetail detail) {
    return TokenPreprocessor.builder(MiniCKind.KINDS.vocabulary(), MiniCLexer.LEXER)
            .identifiers(MiniCKind.KINDS.setOf(
                    MiniCKind.IDENT, MiniCKind.KW_INT, MiniCKind.KW_RETURN, MiniCKind.KW_IMPORT))
            .parentheses(new BracketPair(
                    MiniCKind.KINDS.kind(MiniCKind.L_PAREN),
                    MiniCKind.KINDS.kind(MiniCKind.R_PAREN)))
            .operators(
                    MiniCKind.KINDS.kind(MiniCKind.HASH),
                    MiniCKind.KINDS.kind(MiniCKind.HASH_HASH),
                    MiniCKind.KINDS.kind(MiniCKind.COMMA))
            .stringize(StringizeRule.cStyle(
                    MiniCKind.KINDS.setOf(MiniCKind.STRING, MiniCKind.CHAR)))
            .variadicOptional("__VA_OPT__")
            .definedOperator("defined")
            .directives(TokenDirectiveSyntax.lineStart(MiniCKind.KINDS.kind(MiniCKind.HASH))
                    .withSpliceTrivia(
                            MiniCKind.KINDS.setOf(MiniCKind.SPLICE, MiniCKind.BLOCK_COMMENT)))
            .directive("define", TokenDirectives.define(defineHygiene))
            .directive("undef", TokenDirectives.undefine())
            .directive("include", TokenDirectives.include(
                    MiniCKind.KINDS.kind(MiniCKind.STRING),
                    MiniCKind.KINDS.kind(MiniCKind.LESS),
                    MiniCKind.KINDS.kind(MiniCKind.GREATER)))
            .directive("line", TokenDirectives.line(
                    MiniCKind.KINDS.kind(MiniCKind.NUMBER),
                    MiniCKind.KINDS.kind(MiniCKind.STRING)))
            .directive("error", TokenDirectives.error())
            .directive("warning", TokenDirectives.warning())
            .directive("pragma", MiniCFrontEnd::pragma)
            .conditionals(
                    ConditionalKeywords.c(),
                    IntegerConditionEvaluator.of(
                            IntegerConditionEvaluator.IdentifierPolicy.ZERO,
                            OPERATOR_KINDS))
            .macro(ProceduralMacro.objectLike("__LINE__", (invocation, output) -> {
                output.synthesized(
                        MiniCKind.KINDS.kind(MiniCKind.NUMBER),
                        Integer.toString(invocation.presumedLine()));
                return MacroResult.expanded();
            }))
            .includes(IncludeOptions.textual())
            .limits(limits)
            .detail(detail)
            .build();
}
