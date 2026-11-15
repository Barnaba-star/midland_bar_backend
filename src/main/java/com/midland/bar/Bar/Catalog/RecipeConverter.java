package com.midland.bar.Bar.Catalog;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.ArrayList;
import java.util.List;

/** A dish's vipimo as JSON text in one column. */
@Converter
public class RecipeConverter implements AttributeConverter<List<RecipePart>, String> {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Override
    public String convertToDatabaseColumn(List<RecipePart> parts) {
        if (parts == null || parts.isEmpty())
            return null;
        try {
            return JSON.writeValueAsString(parts);
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public List<RecipePart> convertToEntityAttribute(String text) {
        if (text == null || text.isBlank())
            return new ArrayList<>();
        try {
            return JSON.readValue(text, new TypeReference<List<RecipePart>>() {});
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }
}
