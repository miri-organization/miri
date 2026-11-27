package com.miri.backend.recruitment.dto;

import jakarta.validation.constraints.NotNull;

public record CancelRequest(@NotNull String reason) {
}
