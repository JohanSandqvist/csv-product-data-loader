package com.etl.assignment.model;

public record RawRow(
        String variantId,
        int productId,
        String productName,
        String brandRaw,
        String color,
        String sizeLabel,
        String ageGroup,
        String gender,
        String sizeType,
        String productType
) {}
