@NotNull
Object run(@NotNull final MoteSyntax.File file) {
    Objects.requireNonNull(file, "file");
    for (final MoteSyntax.Function function : file.functions()) {
        final SyntaxToken token = Objects.requireNonNull(function.name(), "checked function name");
        this.functions.putIfAbsent(token.text(), function);
    }
    return this.items(file.items(), this.global);
}

@NotNull
static String show(@NotNull final Object value) {
    Objects.requireNonNull(value, "value");
    return value == Unit.UNIT ? "()" : String.valueOf(value);
}
