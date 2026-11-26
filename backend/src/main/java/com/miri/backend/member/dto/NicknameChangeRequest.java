package com.miri.backend.member.dto;

import jakarta.validation.constraints.NotNull;

public record NicknameChangeRequest(@NotNull String nickname) {
}
