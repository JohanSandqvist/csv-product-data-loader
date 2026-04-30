package com.etl.assignment.model;

public record ProductVariation(
        String variantId,
        int productId,
        String sizeLabel,
        String productName,
        String brand,
        String brandRaw,
        String color,
        String ageGroup,
        String gender,
        String sizeType,
        String productType
) {}
