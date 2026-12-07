// MOCK TEMPLATE: written by the mock model of the agentic SDLC demo, not by an LLM.
package org.sdlcagents.urlshortener;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LinkService {

    private static final Set<String> RESERVED = Set.of("api", "actuator", "healthz");

    private final LinkRepository links;
    private final ClickEventRepository clicks;
    private final CodeGenerator codes;
    private final UrlValidator validator;
    private final String salt;

    public LinkService(LinkRepository links, ClickEventRepository clicks, CodeGenerator codes,
                       UrlValidator validator, @Value("${shortener.ip-salt:}") String configuredSalt) {
        this.links = links;
        this.clicks = clicks;
        this.codes = codes;
        this.validator = validator;
        this.salt = configuredSalt.isBlank() ? UUID.randomUUID().toString() : configuredSalt;
    }

    public record LinkView(String code, String targetUrl, Instant createdAt) {
    }

    public record Referrer(String referrer, long clicks) {
    }

    public record Stats(String code, long totalClicks, long uniqueVisitors, Map<String, Long> clicksByDay,
                        List<Referrer> topReferrers) {
    }

    @Transactional
    public LinkView create(String url, String alias) {
        if (!validator.isValid(url)) {
            throw new ApiExceptionHandler.InvalidUrlException("url must be an absolute http or https URL");
        }
        String code;
        if (alias == null || alias.isBlank()) {
            code = unusedCode();
        } else {
            if (RESERVED.contains(alias.toLowerCase())) {
                throw new ApiExceptionHandler.AliasConflictException("alias is reserved: " + alias);
            }
            if (links.existsByCode(alias)) {
                throw new ApiExceptionHandler.AliasConflictException("alias already taken: " + alias);
            }
            code = alias;
        }
        return view(links.saveAndFlush(new Link(code, url, Instant.now())));
    }

    @Cacheable(CacheConfig.LINKS)
    public LinkView find(String code) {
        return links.findByCode(code).map(link -> view(link))
                .orElseThrow(() -> new ApiExceptionHandler.LinkNotFoundException(code));
    }

    public long clickCount(String code) {
        return clicks.countByCode(code);
    }

    public void recordClick(String code, String clientAddress, String referrer) {
        String trimmed = referrer;
        if (trimmed != null && trimmed.length() > 512) {
            trimmed = trimmed.substring(0, 512);
        }
        clicks.save(new ClickEvent(code, Instant.now(), hash(clientAddress), trimmed));
    }

    @Transactional(readOnly = true)
    public Stats stats(String code) {
        if (!links.existsByCode(code)) {
            throw new ApiExceptionHandler.LinkNotFoundException(code);
        }
        List<ClickEvent> events = clicks.findByCode(code);
        Set<String> visitors = new HashSet<>();
        Map<String, Long> byDay = new TreeMap<>();
        Map<String, Long> byReferrer = new TreeMap<>();
        for (ClickEvent event : events) {
            visitors.add(event.getIpHash());
            count(byDay, event.getClickedAt().atZone(ZoneOffset.UTC).toLocalDate().toString());
            if (event.getReferrer() != null) {
                count(byReferrer, event.getReferrer());
            }
        }
        List<Referrer> top = new ArrayList<>();
        for (Map.Entry<String, Long> entry : byReferrer.entrySet()) {
            top.add(new Referrer(entry.getKey(), entry.getValue()));
        }
        top.sort((a, b) -> Long.compare(b.clicks(), a.clicks()));
        return new Stats(code, events.size(), visitors.size(), byDay, top.subList(0, Math.min(5, top.size())));
    }

    @Transactional
    @CacheEvict(CacheConfig.LINKS)
    public void delete(String code) {
        Link link = links.findByCode(code).orElseThrow(() -> new ApiExceptionHandler.LinkNotFoundException(code));
        clicks.deleteByCode(code);
        links.delete(link);
    }

    private String unusedCode() {
        String code = codes.next();
        while (links.existsByCode(code)) {
            code = codes.next();
        }
        return code;
    }

    private String hash(String clientAddress) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest((salt + clientAddress).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void count(Map<String, Long> counts, String key) {
        if (counts.containsKey(key)) {
            counts.put(key, counts.get(key) + 1);
        } else {
            counts.put(key, 1L);
        }
    }

    private static LinkView view(Link link) {
        return new LinkView(link.getCode(), link.getTargetUrl(), link.getCreatedAt());
    }
}
