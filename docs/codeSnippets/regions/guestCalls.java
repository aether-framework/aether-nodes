final GuestCallSite call = new GuestCallSite("f", null);
final ExecutionContext context = ExecutionContext.builder()
        .limits(ExecutionLimits.DEFAULTS.withMaxCallDepth(3))
        .build();
final Diagnostics diagnostics = Diagnostics.create();
try {
    while (true) {
        context.enterCall(call);
        context.step();
    }
} catch (final EvaluationAbort abort) {
    abort.report(diagnostics);
}
final Diagnostic reported = diagnostics.finish().get(0);
return Objects.requireNonNull(reported.code()).id() + " with " + reported.trace().size() + " frames";
