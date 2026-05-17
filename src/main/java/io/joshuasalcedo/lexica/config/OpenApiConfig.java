package io.joshuasalcedo.lexica.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.examples.Example;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.tags.Tag;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Map;

/**
 * OpenAPI metadata for Lexica.
 * <ul>
 *   <li>Declares two API-key security schemes ({@code X-API-Key} header and the
 *       {@code apiKey} query param for browser WebSocket clients).</li>
 *   <li>Applies a global security requirement (every operation needs the key).</li>
 *   <li>Documents the two WebSocket endpoints as faux GET operations under a dedicated
 *       tag, with {@code x-websocket} vendor extensions describing the message shapes.
 *       Most REST-codegen tools will surface them in their generated client as plain
 *       HTTP — the descriptions and {@code x-websocket} blocks are for humans.</li>
 * </ul>
 */
@Configuration
public class OpenApiConfig {

	@Bean
	public OpenAPI lexicaOpenAPI() {
		Components components = new Components()
				.addSecuritySchemes("apiKeyHeader", new SecurityScheme()
						.type(SecurityScheme.Type.APIKEY)
						.in(SecurityScheme.In.HEADER)
						.name("X-API-Key")
						.description("Static API key. Generated at first startup and written to data/api-key.txt — pass it on every request."))
				.addSecuritySchemes("apiKeyQuery", new SecurityScheme()
						.type(SecurityScheme.Type.APIKEY)
						.in(SecurityScheme.In.QUERY)
						.name("apiKey")
						.description("Same key as X-API-Key, passed as a query parameter. Use this for browser WebSocket clients that can't set custom headers."));

		return new OpenAPI()
				.info(new Info()
						.title("Lexica Memory API")
						.version("0.1.0")
						.description("A personal search engine for everything you've ever typed, copied, or pulled from an API. Capture · Recall · Hints · Trails."))
				.components(components)
				.addSecurityItem(new SecurityRequirement().addList("apiKeyHeader"))
				.addSecurityItem(new SecurityRequirement().addList("apiKeyQuery"));
	}

	/**
	 * Injects the two WebSocket endpoints as documented operations so they appear in the
	 * generated spec. The vendor extension {@code x-websocket} carries the actual contract;
	 * the HTTP method/response on each is a documentation stand-in.
	 */
	@Bean
	public OpenApiCustomizer websocketCustomizer() {
		return openApi -> {
			openApi.addTagsItem(new Tag()
					.name("WebSockets")
					.description("Real-time bidirectional channels. Connect with ws:// or wss://. Authentication: append ?apiKey=<key> to the connect URL."));

			openApi.getPaths()
					.addPathItem("/ws/clipboard", clipboardPath())
					.addPathItem("/ws/suggest", suggestPath());
		};
	}

	private PathItem clipboardPath() {
		Operation op = new Operation()
				.summary("Clipboard capture WebSocket")
				.description("""
						Each text frame the client sends is persisted as a new text with source=CLIPBOARD.

						**Connect**: `ws://<host>/ws/clipboard?apiKey=<key>&device=<label>`

						**Outbound message** (client → server): raw text frame, the clipboard content.

						**Inbound message** (server → client): `ok:<text-id>` on success, `error: <message>` on failure.""")
				.addTagsItem("WebSockets")
				.addParametersItem(new Parameter()
						.in("query").name("device").required(false)
						.description("Optional device label recorded as the source name").schema(new StringSchema()))
				.responses(new ApiResponses().addApiResponse("101", new ApiResponse().description("Switching Protocols — WebSocket upgrade")));
		op.addExtension("x-websocket", Map.of(
				"clientToServer", Map.of(
						"contentType", "text/plain",
						"description", "Raw clipboard text (one entity per frame)"),
				"serverToClient", Map.of(
						"contentType", "text/plain",
						"description", "ok:<text-id> | error: <message>")));
		return new PathItem().get(op);
	}

	private PathItem suggestPath() {
		Schema<?> req = new Schema<>()
				.type("object")
				.addProperty("prefix", new StringSchema().description("What the user has typed so far"))
				.addProperty("source", new StringSchema().description("Optional source label to scope suggestions"))
				.addProperty("limit", new Schema<>().type("integer").example(5));
		Schema<?> sug = new Schema<>().type("object")
				.addProperty("text", new StringSchema())
				.addProperty("count", new Schema<>().type("integer"));
		Schema<?> res = new Schema<>().type("object")
				.addProperty("suggestions", new Schema<>().type("array").items(sug));

		Operation op = new Operation()
				.summary("Type-as-you-go suggestion WebSocket")
				.description("""
						Statistical next-word suggester. Anchors on the last word of `prefix` and returns the most common shingles that begin with it from your own corpus. No LLM — just the index.

						**Connect**: `ws://<host>/ws/suggest?apiKey=<key>`

						**Outbound** (client → server, JSON): `{"prefix":"hello wo","source":"vscode","limit":5}`

						**Inbound** (server → client, JSON): `{"suggestions":[{"text":"world","count":12}, ...]}` or `{"error":"..."}`""")
				.addTagsItem("WebSockets")
				.responses(new ApiResponses().addApiResponse("101", new ApiResponse().description("Switching Protocols — WebSocket upgrade")));
		op.addExtension("x-websocket", Map.of(
				"clientToServer", Map.of(
						"contentType", "application/json",
						"schema", req,
						"example", Map.of("prefix", "hello wo", "source", "vscode", "limit", 5)),
				"serverToClient", Map.of(
						"contentType", "application/json",
						"schema", res,
						"example", Map.of("suggestions", List.of(Map.of("text", "world", "count", 12))))));
		return new PathItem().get(op);
	}
}
