final CodeSpace space = CodeSpace.numeric("LC").displayName("Lint example").build();
final LintInfo info = new LintInfo("shadowed-key", LintLevel.WARN, "configuration");
final DiagnosticCode lint = new DiagnosticCode() {
    @NotNull
    @Override
    public String id() { return "LC0001"; }
    @NotNull
    @Override
    public CodeSpace space() { return space; }
    @NotNull
    @Override
    public Severity defaultSeverity() { return Severity.WARNING; }
    @NotNull
    @Override
    public String summary() { return "shadowed configuration key"; }
    @NotNull
    @Override
    public LintInfo lint() { return info; }
};
final CodeRegistry registry = CodeRegistry.builder().add(lint).build();
return registry.findLint("shadowed-key");
