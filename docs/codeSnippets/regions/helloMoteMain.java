@NotNull
public static LanguageResult<Long> evaluate(@NotNull final String text) {
    Objects.requireNonNull(text, "text");
    return HELLO.parseValue(text, Grammar::new, Grammar::sum);
}

public static void main(@NotNull final String[] args) {
    Objects.requireNonNull(args, "args");
    final String text = args.length == 0 ? "1 + 2 * 3" : String.join(" ", args);
    final LanguageResult<Long> result = evaluate(text);
    if (result.hasErrors()) {
        System.err.print(result.render());
        System.exit(1);
        return;
    }
    System.out.println(result.value());
}
