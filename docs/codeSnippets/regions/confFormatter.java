@NotNull
public static final Formatter FORMATTER = Formatter.create(
        new ConfFormatter(),
        FormatOptions.builder(ConfKind.KINDS.setOf(ConfKind.COMMENT))
                .verifyWith(text -> Objects.requireNonNull(
                        ConfLanguage.LANGUAGE.parse("<formatted>", text).value()))
                .build());
