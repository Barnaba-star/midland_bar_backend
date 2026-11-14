package com.midland.bar.Bar.Cut;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.midland.bar.Bar.Dto.LadderLevel;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.ArrayList;
import java.util.List;

/** A ladder of measures as JSON text in one column. */
@Converter
public class LadderConverter implements AttributeConverter<List<LadderLevel>, String> {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Override
    public String convertToDatabaseColumn(List<LadderLevel> levels) {
        if (levels == null || levels.isEmpty())
            return null;
        try {
            return JSON.writeValueAsString(levels);
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public List<LadderLevel> convertToEntityAttribute(String text) {
        if (text == null || text.isBlank())
            return new ArrayList<>();
        try {
            return JSON.readValue(text, new TypeReference<List<LadderLevel>>() {});
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }
}
