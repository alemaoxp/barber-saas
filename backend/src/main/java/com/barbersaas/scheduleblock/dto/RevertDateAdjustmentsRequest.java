package com.barbersaas.scheduleblock.dto;

import java.util.List;
import java.util.UUID;

public record RevertDateAdjustmentsRequest(List<UUID> extraIds, List<UUID> blockIds) {}
