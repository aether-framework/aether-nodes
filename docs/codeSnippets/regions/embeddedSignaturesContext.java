@NotNull
public static final SignatureContext HANDLER_CONTEXT = SignatureContext.builder()
        .declaringClass(HANDLER)
        .classTypeParameters("<M extends Frame>")
        .build();
