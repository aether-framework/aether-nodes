final String header = "#define SWAP(a, b) { int tmp = a; a = b; b = tmp; }\n";
final String source = """
        #include "swap.h"
        int tmp = 1;
        int main(int x) {
          SWAP(tmp, x)
          return tmp;
        }
        """;
final SourceMap sources = SourceMap.create();
final SourceUnit root = sources.addRoot(
        SourceText.of("main.c", source), ResourceId.parse("mem:/main.c"));
final Diagnostics diagnostics = Diagnostics.create();
final MiniCFrontEnd.Parsed parsed = frontEnd.parse(PreprocessRequest.of(root, diagnostics)
        .withResolver(ResourceResolvers.inMemory(Map.of("/swap.h", header))));
final HygieneTable table = HygieneTable.create(sources);
final MiniScopeGraph graph = MiniScopeGraph.build(
        List.of(new MiniScopeGraph.Module("main", parsed.tree())),
        table, MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE);
return graph.bindings().stream()
        .filter(binding -> sources.text(binding.reference()).equals("tmp"))
        .map(MiniScopeGraph.Binding::target)
        .filter(Objects::nonNull)
        .findFirst()
        .orElseThrow(() -> new IllegalStateException("the copied tmp reference is unresolved"))
        .span()
        .start();
