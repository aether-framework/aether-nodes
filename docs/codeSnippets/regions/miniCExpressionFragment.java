@NotNull
static Fragment expression() {
    return Fragment.of("expr", (window, cancellation) -> {
        final ParseResult<Boolean> parsed = Parsing.parse(
                window,
                ParseOptions.defaults().withPartialInput(true).withCancellation(cancellation),
                Diagnostics.create(),
                MiniCGrammar::new,
                MiniCGrammar::expressionFragment);
        return parsed.hasErrors() || !parsed.value() ? Fragment.NO_MATCH : parsed.endPosition();
    });
}
