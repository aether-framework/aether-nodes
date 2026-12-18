@NotNull
@Blocking
public static Outcome run(@NotNull final String name, @NotNull final String text,
                          @NotNull final ExecutionLimits limits) {
    Objects.requireNonNull(limits, "limits");
    return run(name, text, Map.of(), evaluation -> Evaluations.run(limits, evaluation));
}

@NotNull
@Blocking
static Outcome run(@NotNull final String name, @NotNull final String text,
                   @NotNull final Map<String, Object> bindings,
                   @NotNull final Function<Evaluation<Object>, EvaluationResult<Object>> evaluate) {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(text, "text");
    Objects.requireNonNull(bindings, "bindings");
    Objects.requireNonNull(evaluate, "evaluate");
    final SourceMap sources = SourceMap.create(Mote.LANGUAGE.sourceLimits());
    final SourceUnit unit = sources.addRoot(SourceText.of(name, text));
    final Diagnostics diagnostics = Mote.LANGUAGE.newDiagnostics();
    final SyntaxTree tree = MoteChecks.parseAndCheck(unit, diagnostics);
    final StringBuilder output = new StringBuilder();
    Object value = null;
    if (!diagnostics.hasErrors()) {
        final MoteSyntax.File file = MoteSyntax.File.TYPE.require(tree.root());
        final EvaluationResult<Object> result = evaluate.apply(context -> {
            final MoteInterpreter interpreter = new MoteInterpreter(context, output);
            for (final Map.Entry<String, Object> binding : bindings.entrySet()) {
                interpreter.bind(binding.getKey(), binding.getValue());
            }
            return interpreter.run(file);
        });
        diagnostics.emitAll(result.notices().all());
        if (result instanceof final EvaluationResult.Completed<Object> completed) {
            value = completed.value();
        } else if (result instanceof final EvaluationResult.Failed<Object> failed
                && failed.failure() instanceof final MoteInterpreter.Failure failure) {
            diagnostics.emit(failure.diagnostic);
        } else {
            final Diagnostic diagnostic = result.toDiagnostic();
            if (diagnostic != null) {
                diagnostics.emit(diagnostic);
            }
        }
    }
    final DiagnosticList result = diagnostics.finish();
    return new Outcome(output.toString(), value, result, Mote.LANGUAGE.render(result, sources));
}
