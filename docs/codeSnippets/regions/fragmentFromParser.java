final Fragment expr = Fragment.of("expr", (window, cancellation) -> {
    final ParseResult<Integer> parsed = Parsing.parse(window,
            ParseOptions.defaults().withPartialInput(true).withCancellation(cancellation),
            Diagnostics.create(), MiniExpr::new, MiniExpr::expression);
    return parsed.hasErrors() ? Fragment.NO_MATCH : parsed.endPosition();
});
