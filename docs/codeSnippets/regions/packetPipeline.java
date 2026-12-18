@NotNull
static final Pipeline<List<Layout>, Resolved> ANALYZE = Pipeline.start(
                Phase.<List<Layout>, Typed>of("resolve", PacketAnalysis::resolve)
                        .withErrorPolicy(ErrorPolicy.CONTINUE))
        .then("layout", PacketAnalysis::layout);
