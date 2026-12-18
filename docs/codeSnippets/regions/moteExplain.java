@Nullable
public static String explain(@NotNull final String id) {
    Objects.requireNonNull(id, "id");
    final DiagnosticCode code = LANGUAGE.codes().find(id);
    return code == null ? null : code.space().explanation(code);
}
