package io.joshuasalcedo.textindex.valueobject;

public record TextCreatedEvent(TextId id, String value, Source source) {}
