@NotNull
static final Lexer LEXER = Lexer.of(LineKind.KINDS, new LineLexer());

@NotNull
static final ModeStack BASE = ModeStack.of(new LineMode.Line());

@NotNull
static final LexOptions OPTIONS = LexOptions.defaults().withInitialModes(BASE);

LineLexer() {
}

@NotNull
@Override
public LineKind next(@NotNull final LexContext cx) {
    Objects.requireNonNull(cx, "cx");
    return switch ((LineMode) cx.mode()) {
        case LineMode.Line _ -> line(cx);
        case LineMode.Value _ -> value(cx);
        case LineMode.Interpolation _ -> interpolation(cx);
    };
}

@Override
public boolean isRestartable(@NotNull final ModeStack modes) {
    return Objects.requireNonNull(modes, "modes").isBase();
}
