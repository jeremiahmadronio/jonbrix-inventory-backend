package com.jonbrix.inventory.catalog.service;

import com.jonbrix.inventory.catalog.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;

/**
 * Generates unique, human-readable product SKUs of the form
 * {@code <category>-<name>-<random suffix>}, retrying until no active product
 * already uses the candidate code. Kept separate so SKU rules live in one place
 * for both manual product creation and bulk import.
 */
@Component
@RequiredArgsConstructor
public class ProductSkuGenerator {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final ProductRepository productRepository;

    /**
     * Builds a SKU that is not currently used by any active product.
     *
     * @param categoryName category name used for the 3-character prefix
     * @param productName  product name used for the 4-character prefix
     * @return a unique SKU code
     */
    public String generate(String categoryName, String productName) {
        String catCode = toAlphaNumPrefix(categoryName, 3, "GEN");
        String nameCode = toAlphaNumPrefix(productName, 4, "ITEM");

        for (int attempt = 0; attempt < 20; attempt++) {
            int suffix = 1000 + RANDOM.nextInt(9000);
            String candidate = catCode + "-" + nameCode + "-" + suffix;
            if (!productRepository.existsBySkuIgnoreCaseAndDeletedAtIsNullAndPurgedAtIsNull(candidate)) {
                return candidate;
            }
        }
        return catCode + "-" + nameCode + "-" + (System.currentTimeMillis() % 100000);
    }

    private String toAlphaNumPrefix(String value, int length, String fallback) {
        if (value == null) {
            return fallback;
        }
        String cleaned = value.replaceAll("[^A-Za-z0-9]", "").toUpperCase();
        if (cleaned.isEmpty()) {
            return fallback;
        }
        return cleaned.length() >= length ? cleaned.substring(0, length) : cleaned;
    }
}
