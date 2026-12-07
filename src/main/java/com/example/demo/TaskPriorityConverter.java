package com.example.demo;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
class TaskPriorityConverter implements AttributeConverter<String, String> {
    @Override
    public String convertToDatabaseColumn(String priority) {
        return switch (priority) {
            case null -> null;
            case "niedrig" -> "LOW";
            case "mittel" -> "MEDIUM";
            case "hoch" -> "HIGH";
            default -> priority;
        };
    }

    @Override
    public String convertToEntityAttribute(String priority) {
        return switch (priority) {
            case null -> null;
            case "LOW" -> "niedrig";
            case "MEDIUM" -> "mittel";
            case "HIGH" -> "hoch";
            default -> priority;
        };
    }
}
