package com.split.clip;

/**
 * Gives the file of the request. Opening it is what reads (parses) the body, so the service calls it only AFTER the
 * room is reserved: a user over the limit is refused without receiving the file.
 */
@FunctionalInterface
interface IncomingFileSource {

    IncomingFile open();
}
