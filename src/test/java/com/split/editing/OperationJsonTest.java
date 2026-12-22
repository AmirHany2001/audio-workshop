package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** The request body of POST /clips/{id}/edits for the new kinds: the "type" picks the kind, nothing else is accepted. */
class OperationJsonTest {

    private final JsonMapper json = JsonMapper.builder().build();

    private EditRequest read(String body) {
        return json.readValue(body, EditRequest.class);
    }

    @Test
    void everyNewKindIsReadFromItsTypeName() {
        EditRequest r = read("""
                {"ops":[{"type":"PITCH","semitones":-3},{"type":"REVERSE"},{"type":"LOOP","times":4},
                 {"type":"EQ","gainsDb":[1,2,3,4,5,6,7,8,9,10]},{"type":"ECHO","delayMs":250,"decay":0.35}]}""");

        assertThat(r.ops()).containsExactly(new Pitch(-3), new Reverse(), new Loop(4),
                new Eq(java.util.List.of(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0, 9.0, 10.0)), new Echo(250, 0.35));
    }

    @Test
    void anUnknownTypeIsRefused() {
        assertThatThrownBy(() -> read("{\"ops\":[{\"type\":\"FLANGER\"}]}")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> read("{\"ops\":[{\"type\":\"ECHO\",\"delayMs\":\"-af evil\",\"decay\":0.5}]}"))
                .isInstanceOf(RuntimeException.class);
    }
}
