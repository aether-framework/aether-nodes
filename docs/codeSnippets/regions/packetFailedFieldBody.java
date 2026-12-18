for (final MappedFrame frame : traces.translate(failure)) {
    if (frame.span() != null) {
        return frame.span();
    }
}
return null;
