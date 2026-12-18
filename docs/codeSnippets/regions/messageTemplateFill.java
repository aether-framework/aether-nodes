final MessageTemplate expected =
        MessageTemplate.of("expected {expected}, found {found}");
final Message message = expected.bind(
        Arg.code("expected", "integer"),
        Arg.text("found", "80:tcp"));
return message.toPlainString();
