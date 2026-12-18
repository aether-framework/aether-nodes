static final class Failure extends RuntimeException {
    private static final long serialVersionUID = 1L;
    @NotNull
    final Diagnostic diagnostic;

    Failure(@NotNull final Diagnostic diagnostic) {
        super(null, null, false, false);
        this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
    }
}
