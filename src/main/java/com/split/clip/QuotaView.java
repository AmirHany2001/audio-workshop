package com.split.clip;

/** "X of Y used", for the clip list. Bytes include the room reserved by uploads that are still in progress. */
public record QuotaView(long clipsUsed, long clipsMax, long bytesUsed, long bytesMax) {
}
