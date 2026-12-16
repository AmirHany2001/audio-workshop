package com.split.editing;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * One step of an edit. The list of kinds is closed (sealed): the JSON "type" picks one of them, and anything else is a
 * 400. A user can never send free text that reaches FFmpeg; only the numbers of these records do, after validation.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
@JsonSubTypes({@JsonSubTypes.Type(value = Trim.class, name = "TRIM")})
public sealed interface Operation permits Trim {
}
