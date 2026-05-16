package io.joshuasalcedo.textindex.valueobject;

import jakarta.persistence.Embeddable;

import java.util.UUID;

@Embeddable
public record TextId(UUID value) {
	public static TextId generate(){
		return new TextId(UUID.randomUUID());
	}
	public static TextId of(UUID value){
		return new TextId(value);
	}
	public static TextId of(String value ){
		return new TextId(UUID.fromString(value));
	}
	public String asString(){
		return value.toString();
	}
}