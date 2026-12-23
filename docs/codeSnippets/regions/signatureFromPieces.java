final Signature signature = Signature.builder()
        .text("clamp(")
        .parameter("value: int")
        .text(", ")
        .parameter("maximum: int", Markup.markdown("The *largest* result."))
        .text("): int")
        .build();
final TextRange maximum = signature.parameters().get(1).label();
return signature.label() + " " + maximum.start() + ".." + maximum.end();
