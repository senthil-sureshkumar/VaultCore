package com.vaultcore.common.web;

import java.util.List;
import org.springframework.data.domain.Page;

/**
 * Our own stable page shape. Returning Spring's PageImpl directly would tie the public API to
 * Spring's internal JSON layout, which can change between versions.
 */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}
