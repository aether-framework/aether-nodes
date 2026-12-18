final Diagnostics diagnostics = context.diagnostics();
final Scope<Layout> types = Scope.root();
final Map<Integer, Layout> ids = new HashMap<>();
final String holder = context.require(HOLDER);
for (final Layout layout : layouts) {
    final Declared<Layout> declared = types.declare(layout);
    if (declared instanceof Declared.Duplicate<Layout> duplicate) {
        ResolutionDiagnostics.duplicate(
                diagnostics,
                duplicate.rejected().nameSpan(),
                duplicate.existing().nameSpan(),
                duplicate.rejected().name());
    }
    validateTypeName(diagnostics, layout, holder);
    if (layout.packet() && layout.packetId() >= 0) {
        final Layout previous = ids.putIfAbsent(layout.packetId(), layout);
        if (previous != null) {
            final ErrorReported _ = diagnostics.build(
                            PacketCodes.DUPLICATE_PACKET_ID,
                            layout.idSpan(),
                            PacketCodes.DUPLICATE_PACKET_ID.message(
                                    Arg.number("id", layout.packetId()),
                                    Arg.code("name", previous.name().text())))
                    .label(Label.secondary(previous.idSpan(), "first used here"))
                    .emitError();
        }
    }
}
types.freeze();
