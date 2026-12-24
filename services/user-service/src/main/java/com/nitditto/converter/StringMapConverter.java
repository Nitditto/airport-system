package com.nitditto.converter;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Converter
public class StringMapConverter implements AttributeConverter<Map<String, String>, String> {

  private static final TypeReference<LinkedHashMap<String, String>> TYPE = new TypeReference<>() {
  };

  private final ObjectMapper objectMapper = new ObjectMapper();

  @Override
  public String convertToDatabaseColumn(final Map<String, String> attribute) {
    return attribute == null || attribute.isEmpty() ? null : this.objectMapper.writeValueAsString(attribute);
  }

  @Override
  public Map<String, String> convertToEntityAttribute(final String column) {
    return column == null ? Map.of() : this.objectMapper.readValue(column, TYPE);
  }
}
