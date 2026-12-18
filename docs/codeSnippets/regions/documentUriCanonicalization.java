final de.splatgames.aether.nodes.ide.VfsPath path =
        DocumentUris.toPath("file:///ws/c%C3%A4.tiny");
return path.value() + ":" + DocumentUris.toUri(path);
