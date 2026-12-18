final TokenPreprocessor cpp = TokenPreprocessor.builder(VOCABULARY, LEXER)
        .identifiers(KindSet.of(KINDS.kind(Kind.IDENT)))
        .parentheses(new BracketPair(
                KINDS.kind(Kind.L_PAREN), KINDS.kind(Kind.R_PAREN)))
        .operators(
                KINDS.kind(Kind.HASH), KINDS.kind(Kind.HASH_HASH), KINDS.kind(Kind.COMMA))
        .stringize(StringizeRule.cStyle(KindSet.of(
                KINDS.kind(Kind.STRING), KINDS.kind(Kind.CHAR))))
        .definedOperator("defined")
        .directives(TokenDirectiveSyntax.lineStart(KINDS.kind(Kind.HASH))
                .withSpliceTrivia(KindSet.of(
                        KINDS.kind(Kind.SPLICE), KINDS.kind(Kind.BLOCK_COMMENT))))
        .directive("define", TokenDirectives.define(HygieneMode.NONE))
        .directive("undef", TokenDirectives.undefine())
        .directive("include", TokenDirectives.include(
                KINDS.kind(Kind.STRING), KINDS.kind(Kind.LESS), KINDS.kind(Kind.GREATER)))
        .directive("line", TokenDirectives.line(
                KINDS.kind(Kind.NUMBER), KINDS.kind(Kind.STRING)))
        .directive("error", TokenDirectives.error())
        .directive("warning", TokenDirectives.warning())
        .directive("pragma", TokenDirectives.pragma("once"))
        .conditionals(ConditionalKeywords.c(), integerConditionEvaluator())
        .includes(IncludeOptions.textual())
        .build();
return cpp;
