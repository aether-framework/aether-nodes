@NotNull
public static String prompt(@NotNull final String buffer) {
    Objects.requireNonNull(buffer, "buffer");
    return switch (parse("<repl>", buffer).status()) {
        case COMPLETE -> "ok";
        case INCOMPLETE -> "...";
        case INVALID -> "error";
        case EMPTY -> "";
    };
}
