private static void checkFunctions(@NotNull final MoteSyntax.File file,
                                   @NotNull final Diagnostics diagnostics) {
    final Map<String, SyntaxToken> firstByName = new HashMap<>();
    for (final MoteSyntax.Function function : file.functions()) {
        final SyntaxToken nameToken = function.name();
        if (nameToken == null) {
            continue;
        }
        final String name = nameToken.text();
        final SyntaxToken first = firstByName.putIfAbsent(name, nameToken);
        if (first != null) {
            diagnostics.emit(Diagnostic.builder(
                            MoteCodes.DUPLICATE_FUNCTION,
                            MoteCodes.DUPLICATE_FUNCTION.message(Arg.symbol("name", name)))
                    .label(Label.primary(nameToken.span()))
                    .label(Label.secondary(first.span(), "first declared here"))
                    .build());
        }
    }
}
