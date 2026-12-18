final VfsPath path = VfsPath.of("mem:///dir/a.tar.gz");
return List.of(path.fileName(), path.extension());
