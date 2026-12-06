package com.asdrucorp.intellip.pixelart;

import java.io.IOException;

/**
 * Reads and writes PNG bytes as {@link Pixels}. A port: decoding needs the JDK's image classes, which the model does not
 * use, so the application provides it ({@code app/ImageIoPngCodec}).
 */
public interface PngCodec {

    /** Any PNG the JDK reads (indexed, gray, 16-bit, interlaced …), as 8-bit ARGB. */
    Pixels decode(byte[] png) throws IOException;

    /** An 8-bit RGBA PNG. */
    byte[] encode(Pixels pixels) throws IOException;
}
