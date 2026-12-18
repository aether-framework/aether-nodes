@Nullable
public static Program compile(@NotNull final SourceUnit script,
                              @NotNull final Map<String, Object> bindings,
                              @NotNull final Diagnostics diagnostics,
                              @NotNull final Cancellation cancellation) {
    Objects.requireNonNull(script, "script");
    Objects.requireNonNull(bindings, "bindings");
    Objects.requireNonNull(diagnostics, "diagnostics");
    Objects.requireNonNull(cancellation, "cancellation");
    requireOpen(diagnostics);
    final Map<String, Object> copiedBindings = copyBindings(bindings);
    if (script.length() > MAX_SCRIPT_CHARS) {
        diagnostics.emit(Diagnostic.error(
                script.span(0, 0), "script is longer than 65536 characters"));
        return null;
    }
    final Compiler[] compiler = new Compiler[1];
    final ParseResult<Program> parsed = LANGUAGE.parseValue(
            script,
            diagnostics,
            cancellation,
            parser -> {
                final Compiler created = new Compiler(parser, copiedBindings, diagnostics);
                compiler[0] = created;
                return created;
            },
            Compiler::file);
    final Compiler completedCompiler = Objects.requireNonNull(compiler[0]);
    if (parsed.hasErrors() || completedCompiler.semanticErrors != 0) {
        return null;
    }
    return parsed.value();
}
