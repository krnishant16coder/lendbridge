package com.lendbridge.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Small stateful HTTP client for MockMvc integration tests. Keeps track of cookies (web session),
 * the double-submit CSRF token and an optional bearer token (mobile session), mirroring a real client.
 */
public final class ApiClient {

    private final MockMvc mockMvc;
    private final ObjectMapper mapper;

    public final Map<String, String> cookies = new LinkedHashMap<>();
    public final Map<String, String> headers = new LinkedHashMap<>();
    public String csrf;
    public String bearer;

    ApiClient(MockMvc mockMvc, ObjectMapper mapper) {
        this.mockMvc = mockMvc;
        this.mapper = mapper;
    }

    public MockHttpServletResponse login(String email, String password) {
        return post("/api/v1/auth/login", Map.of("email", email, "password", password));
    }

    public MockHttpServletResponse get(String url) {
        return perform(MockMvcRequestBuilders.get(url), null);
    }

    public MockHttpServletResponse post(String url, Object body) {
        return perform(MockMvcRequestBuilders.post(url), body);
    }

    public MockHttpServletResponse put(String url, Object body) {
        return perform(MockMvcRequestBuilders.put(url), body);
    }

    public MockHttpServletResponse patch(String url, Object body) {
        return perform(MockMvcRequestBuilders.patch(url), body);
    }

    public MockHttpServletResponse delete(String url) {
        return perform(MockMvcRequestBuilders.delete(url), null);
    }

    public MockHttpServletResponse postMultipart(String url, Map<String, String> params, List<MockMultipartFile> files) {
        var builder = MockMvcRequestBuilders.multipart(url);
        params.forEach(builder::param);
        if (files != null) {
            for (MockMultipartFile file : files) {
                builder.file(file);
            }
        }
        return perform(builder, null);
    }

    public JsonNode json(MockHttpServletResponse response) {
        try {
            return mapper.readTree(response.getContentAsByteArray());
        } catch (Exception ex) {
            throw new IllegalStateException("Response is not valid JSON: " + safeBody(response), ex);
        }
    }

    private MockHttpServletResponse perform(MockHttpServletRequestBuilder builder, Object body) {
        if (!cookies.isEmpty()) {
            Cookie[] array = cookies.entrySet().stream()
                    .map(e -> new Cookie(e.getKey(), e.getValue()))
                    .toArray(Cookie[]::new);
            builder.cookie(array);
        }
        headers.forEach(builder::header);
        if (bearer != null) {
            builder.header("Authorization", "Bearer " + bearer);
        }
        if (csrf != null) {
            builder.header("X-CSRF-Token", csrf);
        }
        if (body != null) {
            try {
                builder.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body));
            } catch (Exception ex) {
                throw new IllegalStateException("Could not serialise request body", ex);
            }
        }
        try {
            MockHttpServletResponse response = mockMvc.perform(builder).andReturn().getResponse();
            captureCookies(response);
            captureCsrf(response);
            return response;
        } catch (Exception ex) {
            throw new IllegalStateException("MockMvc request failed", ex);
        }
    }

    private void captureCookies(MockHttpServletResponse response) {
        for (String header : response.getHeaders("Set-Cookie")) {
            String pair = header.split(";", 2)[0];
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String name = pair.substring(0, eq).trim();
            String value = pair.substring(eq + 1).trim();
            if (value.isEmpty()) {
                cookies.remove(name);
            } else {
                cookies.put(name, value);
            }
        }
    }

    private void captureCsrf(MockHttpServletResponse response) {
        String contentType = response.getContentType();
        if (contentType == null || !contentType.contains("application/json") || response.getContentAsByteArray().length == 0) {
            return;
        }
        try {
            JsonNode node = mapper.readTree(response.getContentAsByteArray());
            if (node != null && node.hasNonNull("csrfToken") && !node.get("csrfToken").asText().isBlank()) {
                csrf = node.get("csrfToken").asText();
            }
        } catch (Exception ignored) {
            // Error or export bodies are not JSON; nothing to do.
        }
    }

    private static String safeBody(MockHttpServletResponse response) {
        try {
            return response.getContentAsString();
        } catch (Exception ex) {
            return "<unreadable>";
        }
    }
}
