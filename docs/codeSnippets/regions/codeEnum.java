@SuppressWarnings("ImmutableEnumChecker")
enum ConfigCodes implements DiagnosticCode {

    INVALID_PORT("MC2004", Severity.ERROR, "invalid port", null),

    SHADOWED_KEY("MC3001", Severity.WARNING, "shadowed key",
            new LintInfo("shadowed-key", LintLevel.WARN, "configuration"));

    static final CodeSpace SPACE = CodeSpace.numeric("MC")
            .displayName("Mini Config")
            .build();

    @NotNull
    private final String id;

    @NotNull
    private final Severity severity;

    @NotNull
    private final String summary;

    @Nullable
    private final LintInfo lint;

    ConfigCodes(@NotNull final String id, @NotNull final Severity severity,
                @NotNull final String summary, @Nullable final LintInfo lint) {
        this.id = id;
        this.severity = severity;
        this.summary = summary;
        this.lint = lint;
    }

    @NotNull
    @Override
    public String id() {
        return this.id;
    }

    @NotNull
    @Override
    public CodeSpace space() {
        return SPACE;
    }

    @NotNull
    @Override
    public Severity defaultSeverity() {
        return this.severity;
    }

    @NotNull
    @Override
    public String summary() {
        return this.summary;
    }

    @Nullable
    @Override
    public LintInfo lint() {
        return this.lint;
    }

    @NotNull
    @Override
    public String toString() {
        return this.id;
    }
}
