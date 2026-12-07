# Clarifications

The requirement is ambiguous. Approving accepts these defaults; or answer them by key and resume.
- A-1 [high] (threat_scope) Which threats are in scope?
    default: Reject private, loopback and link-local targets
- A-2 [high] (authentication) Must creating or deleting a link require authentication?
    default: No authentication added
- A-3 [medium] (code_length) Must codes be longer to resist guessing?
    default: Keep 7 characters
Open questions:
- Who is the attacker: anonymous creators, people guessing codes, or people clicking links?
- Which compliance controls apply?
- Is breaking existing API clients acceptable?
