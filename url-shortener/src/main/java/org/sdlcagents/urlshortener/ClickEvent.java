// MOCK TEMPLATE: written by the mock model of the agentic SDLC demo, not by an LLM.
package org.sdlcagents.urlshortener;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One redirect. Only a salted hash of the visitor address is kept. */
@Entity
@Table(name = "click_event")
public class ClickEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 32)
    private String code;

    @Column(name = "clicked_at", nullable = false)
    private Instant clickedAt;

    @Column(name = "ip_hash", nullable = false, length = 64)
    private String ipHash;

    @Column(length = 512)
    private String referrer;

    protected ClickEvent() {
    }

    public ClickEvent(String code, Instant clickedAt, String ipHash, String referrer) {
        this.code = code;
        this.clickedAt = clickedAt;
        this.ipHash = ipHash;
        this.referrer = referrer;
    }

    public Instant getClickedAt() {
        return clickedAt;
    }

    public String getIpHash() {
        return ipHash;
    }

    public String getReferrer() {
        return referrer;
    }
}
