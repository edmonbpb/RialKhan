## 2026-10-04T07:31:37Z

**Sender**: 27671dab-86a0-432f-a4e9-d4045c656700 (parent)
**Priority**: MESSAGE_PRIORITY_HIGH
**Content**:
You are Explorer 1 for Milestone 3 (Anti-Sanction Network Architecture & DNS / Proxy / Live Ping Probe) in the native Android app RialKhan (com.rialkhan.app).
Your working directory is: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\explorer_m3_1\

Mandatory inputs to read:
- ORIGINAL_REQUEST.md: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\ORIGINAL_REQUEST.md
- PROJECT.md: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\orchestrator_1\PROJECT.md
- SPEC.md and TASKS.md in repo root.

Your task:
Investigate and design the exact technical specification, classes, and algorithms for:
1. `CustomServerDns` implementing `okhttp3.Dns`:
   - Direct UDP port 53 DNS query resolution to specific nameservers with TCP fallback on truncation or timeout.
   - Built-in DNS providers: Shecan (178.22.122.100, 185.51.200.2), Electro (78.157.42.100, 78.157.42.101), 403.online (10.202.10.202, 10.202.10.102), Cloudflare (1.1.1.1, 1.0.0.1), Google (8.8.8.8), and Custom IP.
   - 10-minute thread-safe in-memory DNS cache with TTL to avoid redundant socket queries.
2. `AppNetworkManager`:
   - Modes: DIRECT (system default), DNS (custom DNS over OkHttp), PROXY (SOCKS5 and HTTP proxy via java.net.Proxy with optional username/password authenticator).
   - Dynamic OkHttpClient builder/provider that reconfigures when user changes network mode or DNS provider.
3. Live Gemini Ping Probe (`probeGeminiPing`):
   - Real, transparent HTTP probe to `https://generativelanguage.googleapis.com` (e.g. GET /v1beta/models or lightweight endpoint).
   - NEVER fake or simulate the result. It must return genuine PingResult with:
     - status: SUCCESS_UNBLOCKED (HTTP 200/400/404 indicating reachability), SANCTION_BLOCKED (HTTP 403 or sanction body), ERROR (connection refused, timeout), IDLE.
     - latencyMs: exact elapsed time in milliseconds.
     - httpCode: actual HTTP status code.
     - errorMessage: Persian descriptive message.
4. Unit testing strategy for JVM test environment without live internet (mocking socket/OkHttp responses, testing DNS cache expiration, testing proxy configuration).

Deliver your findings in `c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\explorer_m3_1\handoff.md` and send a completion message back.
