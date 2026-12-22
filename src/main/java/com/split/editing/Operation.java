package com.split.editing;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * One step of an edit. The list of kinds is closed (sealed): the JSON "type" picks one of them, and anything else is a
 * 400. A user can never send free text that reaches FFmpeg; only the numbers of these records do, after validation.
 * The ORDER in the request does not matter: FFmpeg always applies them in the fixed order trim, denoise, speed, pitch,
 * reverse, loop, noise gate, eq, compressor, chorus, echo, fade, volume, normalize (see {@link FfmpegCommandBuilder#filters}).
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = Trim.class, name = "TRIM"),
        @JsonSubTypes.Type(value = Speed.class, name = "SPEED"),
        @JsonSubTypes.Type(value = Fade.class, name = "FADE"),
        @JsonSubTypes.Type(value = Volume.class, name = "VOLUME"),
        @JsonSubTypes.Type(value = Normalize.class, name = "NORMALIZE"),
        @JsonSubTypes.Type(value = Pitch.class, name = "PITCH"),
        @JsonSubTypes.Type(value = Reverse.class, name = "REVERSE"),
        @JsonSubTypes.Type(value = Loop.class, name = "LOOP"),
        @JsonSubTypes.Type(value = Eq.class, name = "EQ"),
        @JsonSubTypes.Type(value = Echo.class, name = "ECHO"),
        @JsonSubTypes.Type(value = NoiseGate.class, name = "NOISE_GATE"),
        @JsonSubTypes.Type(value = Compressor.class, name = "COMPRESSOR"),
        @JsonSubTypes.Type(value = Chorus.class, name = "CHORUS"),
        @JsonSubTypes.Type(value = Denoise.class, name = "DENOISE")})
public sealed interface Operation permits Trim, Speed, Fade, Volume, Normalize, Pitch, Reverse, Loop, Eq, Echo, NoiseGate,
        Compressor, Chorus, Denoise {
}
