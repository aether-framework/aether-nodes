final Directive<TokenDirectiveContext> emitExpanded = (context, line) -> {
    final TokenSlice raw = context.argumentTokens(line);
    final TokenSlice expanded = context.expand(raw, false);
    return new DirectiveOutcome.EmitText(expanded.text(), line.argument());
};
return emitExpanded;
