final PreprocessReport report = PreprocessReport.builder()
        .addInactiveRange(Span.of(0, 10, 12))
        .addInactiveRange(Span.of(0, 2, 4))
        .addInclude(new IncludeEdge(
                Span.of(0, 0, 1),
                "common.conf",
                ResourceId.parse("mem:/common.conf"),
                SourceId.of(1),
                IncludeEdgeKind.ENTERED))
        .build();
return report.inactiveRanges().toString();
