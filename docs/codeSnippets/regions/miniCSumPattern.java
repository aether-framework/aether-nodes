@NotNull
private static PatternMacro createSum() {
    final TokenBuffer definition = definition("<sum definition>", "0 ( ) + sum!(,)");
    final MatcherNode.Exact comma = MatcherNode.Exact.of(
            MiniCKind.KINDS.kind(MiniCKind.COMMA), ",");
    final MacroRule empty = new MacroRule(
            List.of(),
            List.of(new TranscriberNode.Copy(0, 1)),
            definition,
            null);
    final MacroRule one = new MacroRule(
            List.of(MatcherNode.Bind.of("x", EXPRESSION)),
            List.of(new TranscriberNode.DelimitedOut(
                    2, 4, List.of(new TranscriberNode.Var("x", null)))),
            definition,
            null);
    final MacroRule many = new MacroRule(
            List.of(
                    MatcherNode.Bind.of("x", EXPRESSION),
                    comma,
                    MatcherNode.Repeat.of(
                            List.of(MatcherNode.Bind.of("rest", EXPRESSION)),
                            comma,
                            RepeatKind.ONE_OR_MORE)),
            List.of(
                    new TranscriberNode.DelimitedOut(
                            2, 4, List.of(new TranscriberNode.Var("x", null))),
                    new TranscriberNode.Copy(6, 10),
                    new TranscriberNode.DelimitedOut(10, 12, List.of(
                            new TranscriberNode.RepeatOut(
                                    List.of(new TranscriberNode.Var("rest", null)),
                                    new TranscriberNode.Copy(11, 12),
                                    null)))),
            definition,
            null);
    return build(PatternMacro.builder("sum")
            .introducer(MiniCKind.KINDS.kind(MiniCKind.BANG))
            .rule(empty)
            .rule(one)
            .rule(many));
}
