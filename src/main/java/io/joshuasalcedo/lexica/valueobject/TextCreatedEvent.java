package io.joshuasalcedo.lexica.valueobject;

public record TextCreatedEvent(TextId id, String value, Source source) {}
