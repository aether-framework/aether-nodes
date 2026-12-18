final Map<Layout, Integer> sizes = new LinkedHashMap<>();
boolean depthReported = false;
for (final Layout layout : typed.layouts()) {
    int size;
    try {
        size = evaluator.get(FIXED_SIZE, layout);
    } catch (final QueryCycleException cycle) {
        if (cycle.cycle().isCanonicalMember(FIXED_SIZE, layout)) {
            context.diagnostics().emit(cycle.toDiagnostic(layout.nameSpan()));
        }
        size = UNKNOWN;
    } catch (final QueryDepthException depth) {
        if (!depthReported) {
            context.diagnostics().emit(depth.toDiagnostic(layout.nameSpan()));
            depthReported = true;
        }
        size = UNKNOWN;
    }
    sizes.put(layout, size);
}
