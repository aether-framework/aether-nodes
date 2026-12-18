@NotNull
private static PatternMacro createSwap() {
    // Raw indices: 0:{ 2:int 4:tmp 6:= 8:; 10:= 12:; 14:= 16:tmp 18:; 20:}
    final TokenBuffer definition = definition("<swap definition>", "{ int tmp = ; = ; = tmp ; }");
    final MacroRule rule = new MacroRule(
            List.of(
                    MatcherNode.Bind.of("a", IDENTIFIER),
                    MatcherNode.Exact.of(MiniCKind.KINDS.kind(MiniCKind.COMMA), ","),
                    MatcherNode.Bind.of("b", IDENTIFIER)),
            List.of(new TranscriberNode.DelimitedOut(0, 20, List.of(
                    new TranscriberNode.Copy(2, 7),
                    new TranscriberNode.Var("a", null),
                    new TranscriberNode.Copy(8, 9),
                    new TranscriberNode.Var("a", null),
                    new TranscriberNode.Copy(10, 11),
                    new TranscriberNode.Var("b", null),
                    new TranscriberNode.Copy(12, 13),
                    new TranscriberNode.Var("b", null),
                    new TranscriberNode.Copy(14, 19)))),
            definition,
            null);
    return build(PatternMacro.builder("swap")
            .introducer(MiniCKind.KINDS.kind(MiniCKind.BANG))
            .rule(rule));
}
