final TokenBuffer definition = tokens("[ , ]");
final MatcherNode.Repeat elements = MatcherNode.Repeat.of(
        List.of(MatcherNode.Bind.of("element", Fragment.tokenTree())),
        MatcherNode.Exact.of(KINDS.kind(Kind.COMMA), ","),
        RepeatKind.ZERO_OR_MORE);
final TranscriberNode.RepeatOut outputElements = new TranscriberNode.RepeatOut(
        List.of(new TranscriberNode.Var("element", null)),
        new TranscriberNode.Copy(2, 3), null);
final MacroRule rule = new MacroRule(
        List.of(elements),
        List.of(new TranscriberNode.DelimitedOut(0, 4, List.of(outputElements))),
        definition, null);
final Diagnostics diagnostics = Diagnostics.create();
final PatternMacro vector = Objects.requireNonNull(PatternMacro.builder("vec")
        .shape(InvocationShape.DELIMITED)
        .introducer(KINDS.kind(Kind.BANG))
        .rule(rule)
        .build(diagnostics));
final TokenPreprocessor preprocessor = TokenPreprocessor.builder(VOCABULARY, LEXER)
        .identifiers(KindSet.of(KINDS.kind(Kind.IDENT)))
        .parentheses(PARENTHESES)
        .operators(KINDS.kind(Kind.HASH), KINDS.kind(Kind.HASH_HASH), KINDS.kind(Kind.COMMA))
        .stringize(StringizeRule.cStyle(KindSet.of(KINDS.kind(Kind.STRING))))
        .build();
final SourceMap sources = SourceMap.create();
final SourceUnit root = sources.addRoot(SourceText.of("main.pattern", "vec!(a, b, c)"));
final ExpandedTokens expanded = preprocessor.run(
        PreprocessRequest.of(root, diagnostics),
        MacroTable.of(List.of(vector.asProceduralMacro())));
return IntStream.range(0, expanded.size() - 1)
        .mapToObj(expanded::text)
        .toList();
