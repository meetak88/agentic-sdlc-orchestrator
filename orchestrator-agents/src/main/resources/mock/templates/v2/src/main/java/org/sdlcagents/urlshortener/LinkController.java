// MOCK TEMPLATE: written by the mock model of the agentic SDLC demo, not by an LLM.
package org.sdlcagents.urlshortener;

import java.time.Instant;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LinkController {

    private final LinkService service;
    private final String baseUrl;

    public LinkController(LinkService service, @Value("${shortener.base-url}") String baseUrl) {
        this.service = service;
        this.baseUrl = baseUrl;
    }

    public record CreateLink(@NotBlank String url, @Pattern(regexp = "^[A-Za-z0-9_-]{3,32}$") String alias,
                             Long ttlSeconds) {
    }

    public record LinkResponse(String code, String shortUrl, String targetUrl, Instant createdAt, long clickCount,
                               Instant expiresAt) {
    }

    @GetMapping("/healthz")
    public void health() {
        // 200 with no body: liveness only
    }

    @PostMapping("/api/v1/links")
    @ResponseStatus(HttpStatus.CREATED)
    public LinkResponse create(@Valid @RequestBody CreateLink request) {
        return response(service.create(request.url(), request.alias(), request.ttlSeconds()), 0);
    }

    @GetMapping("/api/v1/links/{code}")
    public LinkResponse get(@PathVariable String code) {
        return response(service.find(code), service.clickCount(code));
    }

    @GetMapping("/api/v1/links/{code}/stats")
    public LinkService.Stats stats(@PathVariable String code) {
        return service.stats(code);
    }

    @DeleteMapping("/api/v1/links/{code}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String code) {
        service.delete(code);
    }

    private LinkResponse response(LinkService.LinkView link, long clickCount) {
        return new LinkResponse(link.code(), baseUrl + "/" + link.code(), link.targetUrl(), link.createdAt(), clickCount,
                link.expiresAt());
    }
}
