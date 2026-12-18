final StringBuilder trace = new StringBuilder();
final ParseOptions options = ParseOptions.tree()
        .withTracer(TraceDump.recorder(trace, tokens));
final Language traced = TINY.toBuilder().parseOptions(options).build();
Objects.requireNonNull(traced.parse("a + ?").value(), "tree");
final String snapshot = trace.toString();
expect("""
        open
          bump IDENT "a"
          bump PLUS "+"
          open
            error[AN0201]: stray token
            bump UNKNOWN "?"
          complete ERROR
        complete ROOT
        """).assertMatches(snapshot);
return snapshot;
