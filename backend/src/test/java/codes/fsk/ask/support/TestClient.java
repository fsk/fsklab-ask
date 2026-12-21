package codes.fsk.ask.support;

import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockServletContext;
import java.util.UUID;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

public class TestClient {

    private final MockMvc mvc;
    private final ObjectMapper mapper;
    private final Map<String, Cookie> cookies = new LinkedHashMap<>();
    private MockHttpSession session;
    public String forwardedFor = "203.0.113." + (int) (Math.random() * 200 + 1);
    public boolean automaticSubmissionContract = true;

    public TestClient(MockMvc mvc, ObjectMapper mapper) {
        this.mvc = mvc;
        this.mapper = mapper;
    }

    public JsonNode login(String email, String name) throws Exception {
        return json(perform(post("/api/auth/dev-login"), Map.of("email", email, "name", name)));
    }

    public JsonNode createProfile(String username, String displayName) throws Exception {
        return json(perform(post("/api/auth/onboarding"), Map.of(
                "username", username,
                "displayName", displayName,
                "biography", "Merhaba",
                "questionPrompt", "Bana anonim olarak bir şey sor..."
        )));
    }

    public MvcResult getRequest(String path) throws Exception {
        return perform(get(path), null);
    }

    public MvcResult postRequest(String path, Object body) throws Exception {
        return perform(post(path), body);
    }

    public MvcResult putRequest(String path, Object body) throws Exception {
        return perform(put(path), body);
    }

    public MvcResult deleteRequest(String path) throws Exception {
        return perform(delete(path), null);
    }

    public MvcResult perform(MockHttpServletRequestBuilder builder, Object body) throws Exception {
        MockHttpServletRequest preview = builder.buildRequest(
                new MockServletContext());
        String path = preview.getRequestURI();
        boolean submission = "POST".equals(preview.getMethod())
                && path.matches("^/api/public/profiles/[^/]+/conversations$");
        boolean reply = "POST".equals(preview.getMethod())
                && path.matches("^/api/conversations/[^/]+/replies$");
        boolean initializeSession = automaticSubmissionContract && submission;
        if (initializeSession) {
            initializeAnonymousSession();
        }
        boolean addIdempotencyKey = automaticSubmissionContract
                && (submission || reply)
                && preview.getHeader("Idempotency-Key") == null;
        if (addIdempotencyKey) {
            builder.header("Idempotency-Key", UUID.randomUUID().toString());
        }
        builder.with(request -> {
            request.setRemoteAddr(forwardedFor);
            if (!cookies.isEmpty()) {
                request.setCookies(cookies.values().toArray(Cookie[]::new));
            }
            return request;
        });
        if (session != null) {
            builder.session(session);
        }
        String method = "GET";
        MockHttpServletRequestBuilder csrfRequest = get("/api/auth/csrf").with(request -> {
            request.setRemoteAddr(forwardedFor);
            return request;
        });
        if (!cookies.isEmpty()) {
            csrfRequest.cookie(cookies.values().toArray(Cookie[]::new));
        }
        if (session != null) {
            csrfRequest.session(session);
        }
        MvcResult csrf = mvc.perform(csrfRequest).andReturn();
        if (csrf.getRequest().getSession(false) instanceof MockHttpSession csrfSession) {
            session = csrfSession;
        }
        capture(csrf);
        Cookie xsrf = cookies.get("XSRF-TOKEN");
        if (xsrf != null) {
            builder.header("X-XSRF-TOKEN", xsrf.getValue());
        }
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body));
        }
        MvcResult result = mvc.perform(builder).andReturn();
        capture(result);
        if (result.getRequest().getSession(false) instanceof MockHttpSession mockSession) {
            session = mockSession;
        }
        return result;
    }

    public void initializeAnonymousSession() throws Exception {
        MockHttpServletRequestBuilder initialization = post("/api/anonymous/session");
        MvcResult result = performWithoutContract(initialization);
        if (result.getResponse().getStatus() != 204) {
            throw new IllegalStateException("Anonim oturum başlatılamadı: " + result.getResponse().getStatus());
        }
    }

    private MvcResult performWithoutContract(MockHttpServletRequestBuilder builder) throws Exception {
        boolean previous = automaticSubmissionContract;
        automaticSubmissionContract = false;
        try {
            return perform(builder, Map.of());
        } finally {
            automaticSubmissionContract = previous;
        }
    }

    private String cookieHeader() {
        return cookies.values().stream()
                .map(cookie -> cookie.getName() + "=" + cookie.getValue())
                .reduce((a, b) -> a + "; " + b)
                .orElse("");
    }

    private void capture(MvcResult result) {
        Cookie[] responseCookies = result.getResponse().getCookies();
        if (responseCookies == null) {
            return;
        }
        for (Cookie cookie : responseCookies) {
            if (cookie.getMaxAge() == 0) {
                cookies.remove(cookie.getName());
            } else {
                cookies.put(cookie.getName(), cookie);
            }
        }
    }

    public JsonNode json(MvcResult result) throws Exception {
        String content = result.getResponse().getContentAsString();
        if (content == null || content.isBlank()) {
            return mapper.createObjectNode();
        }
        return mapper.readTree(content);
    }

    public Cookie cookie(String name) {
        return cookies.get(name);
    }

    public void setCookie(Cookie cookie) {
        cookies.put(cookie.getName(), cookie);
    }

    public void removeCookie(String name) {
        cookies.remove(name);
    }

    public String sessionId() {
        return session == null ? null : session.getId();
    }

    public void invalidateSessionOnServerSide() {
        session = null;
    }
}
