package com.split.editing;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** The body of POST /clips/{id}/edits. An empty list means "only convert". */
public record EditRequest(@NotNull @Size(max = 100) List<@NotNull Operation> ops) {
}
