private static final MessageTemplate EXPECTED = MessageTemplate.of("expected {expected}, found {found}");

@NotNull
public static String messageTemplate() {
    final Message message = EXPECTED.bind(
            Arg.code("expected", "integer"),
            Arg.text("found", "80:tcp"));
    return message.toPlainString();
}
