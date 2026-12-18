final Span suppressed = Span.of(0, 1, 2);
final SuppressionProvider suppressions = (code, span) ->
        span.equals(suppressed) ? LintLevel.ALLOW : LintLevel.WARN;
final DiagnosticPolicy policy = DiagnosticPolicy.builder().suppressions(suppressions).build();
final Diagnostics diagnostics = Diagnostics.create(policy);
final ErrorReported _ = diagnostics.build(DiagnosticSnippets.ConfigCodes.SHADOWED_KEY, suppressed,
        Message.text("shadowed key")).emit();
final Span retained = Span.of(0, 5, 6);
final ErrorReported _ = diagnostics.build(DiagnosticSnippets.ConfigCodes.SHADOWED_KEY, retained,
        Message.text("shadowed key")).emit();
return diagnostics.finish();
