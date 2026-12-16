package com.split.clip;

import java.io.IOException;
import java.io.InputStream;

/** The file part of an upload request: its name as the browser sent it, and its bytes. Closing removes any temp copy. */
interface IncomingFile extends AutoCloseable {

    String filename();

    InputStream stream() throws IOException;

    @Override
    void close();
}
