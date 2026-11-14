package com.midland.bar.Bar.Cut;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.ArrayList;
import java.util.List;

/** The pieces as JSON text in one column. */
@Converter
public class CutPiecesConverter implements AttributeConverter<List<CutPiece>, String> {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Override
    public String convertToDatabaseColumn(List<CutPiece> pieces) {
        if (pieces == null || pieces.isEmpty())
            return null;
        try {
            return JSON.writeValueAsString(pieces);
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public List<CutPiece> convertToEntityAttribute(String text) {
        if (text == null || text.isBlank())
            return new ArrayList<>();
        try {
            return JSON.readValue(text, new TypeReference<List<CutPiece>>() {});
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }
}
