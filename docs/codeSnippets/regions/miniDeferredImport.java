final DeferredEdgeId id = builder.deferredEdge(
        current.scope(), Label.STAR_IMPORT, view -> {
            final Resolution<Decl> resolution = view.resolve(
                    root, name, Ns.MODULE, SyntaxContext.ROOT, LEXICAL);
            if (resolution instanceof final Resolution.Found<Decl> found
                    && found.symbol() instanceof final ModuleDecl target) {
                return target.scope();
            }
            return null;
        });
importSites.put(id, span);
