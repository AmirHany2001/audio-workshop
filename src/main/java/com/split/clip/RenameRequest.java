package com.split.clip;

import jakarta.validation.constraints.NotNull;

/** The body of PATCH /clips/{id}. The rules for the text are in {@link ClipTitles}. */
public record RenameRequest(@NotNull String title) {
}
