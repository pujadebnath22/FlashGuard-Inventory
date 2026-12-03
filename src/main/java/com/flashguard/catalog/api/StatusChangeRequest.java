package com.flashguard.catalog.api;

import com.flashguard.catalog.ProductStatus;
import jakarta.validation.constraints.NotNull;

public record StatusChangeRequest(@NotNull ProductStatus status) {
}
