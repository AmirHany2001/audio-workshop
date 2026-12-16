package com.split.clip;

import java.util.List;

public record ClipListResponse(List<ClipResponse> clips, QuotaView quota) {
}
